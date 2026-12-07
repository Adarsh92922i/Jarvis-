package com.jarvis.assistant

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.ContactsContract
import android.provider.MediaStore
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.*
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

const val SYSTEM = """You are Jarvis, a friendly voice assistant on the user's Android phone. User speaks English or Hinglish. Reply in the user's language style.
Reply ONLY with JSON: {"speech":"short spoken reply","action":null | {"type":"open","app":"<app name>"} | {"type":"call","name":"<contact name or empty>","number":"<digits or empty>"} | {"type":"photo"} | {"type":"scroll","direction":"down|up|left|right"} | {"type":"back"} | {"type":"home"} | {"type":"recents"} | {"type":"search","query":"..."} | {"type":"url","url":"https://..."}}
Rules: "scroll down"/"next reel" = scroll down; "previous reel" = scroll up. "photo kheencho/click photo/selfie" = photo. Questions: answer in speech (max 3 short sentences) with action null. Keep speech very short for commands (e.g. "Okay")."""

class JarvisService : Service() {
    private lateinit var wm: WindowManager
    private var orb: View? = null
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private val h = Handler(Looper.getMainLooper())
    private val history = mutableListOf<Pair<String, String>>()
    private var awake = false
    private var busy = false
    private val sleepTask = Runnable { awake = false; color(Color.parseColor("#00d9ff")) }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("j", "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "j").setContentTitle("Jarvis chal raha hai")
            .setContentText("'Jarvis' bolo").setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this) { tts?.language = Locale("en", "IN") }
        addOrb()
        listen()
    }

    private var coreD: GradientDrawable? = null
    private var glowD: GradientDrawable? = null

    private fun color(c: Int) { coreD?.setColor(c); glowD?.setColor(c) }

    private fun addOrb() {
        val d = resources.displayMetrics.density
        val size = (88 * d).toInt()
        val coreSize = (44 * d).toInt()
        val glow = View(this)
        glowD = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#00d9ff")) }
        glow.background = glowD
        val core = View(this)
        coreD = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(Color.parseColor("#00d9ff"))
            setStroke((2 * d).toInt(), Color.parseColor("#c8fbff"))
        }
        core.background = coreD
        val v = android.widget.FrameLayout(this)
        v.addView(glow, android.widget.FrameLayout.LayoutParams(size, size))
        v.addView(core, android.widget.FrameLayout.LayoutParams(coreSize, coreSize, Gravity.CENTER))
        for (p in listOf("scaleX", "scaleY", "alpha")) {
            val from = if (p == "alpha") 0.55f else 0.5f
            val to = if (p == "alpha") 0.12f else 1f
            android.animation.ObjectAnimator.ofFloat(glow, p, from, to).apply {
                duration = 1100; repeatCount = android.animation.ValueAnimator.INFINITE
                repeatMode = android.animation.ValueAnimator.REVERSE; start()
            }
        }
        val lp = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; x = 20; y = 300 }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - sx) > 10 || Math.abs(e.rawY - sy) > 10) moved = true
                    lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt(); wm.updateViewLayout(v, lp)
                }
                MotionEvent.ACTION_UP -> if (!moved) wake()
            }
            true
        }
        wm.addView(v, lp); orb = v
    }

    private fun wake() {
        awake = true; color(Color.parseColor("#b8f7ff"))
        h.removeCallbacks(sleepTask); h.postDelayed(sleepTask, 8000)
    }

    // ---------- listening ----------
    private fun listen() {
        if (busy) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        rec?.destroy()
        rec = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onResults(b: Bundle?) {
                    val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (t.isNullOrBlank()) again() else handle(t)
                }
                override fun onError(error: Int) = again()
                override fun onReadyForSpeech(p: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(r: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN"))
        }
    }
    private fun again(delay: Long = 300) { h.postDelayed({ listen() }, delay) }

    private fun handle(t: String) {
        if (awake) { ask(t); return }
        val i = t.lowercase().indexOf("jarvis")
        if (i < 0) { again(); return }
        val rest = t.substring(i + 6).trim(' ', ',', '.')
        if (rest.isNotEmpty()) ask(rest) else { wake(); again() }
    }

    // ---------- Claude ----------
    private fun ask(text: String) {
        busy = true; awake = false; h.removeCallbacks(sleepTask); color(Color.parseColor("#ff9d1a"))
        Thread {
            val out = try { callGemini(this, history, text) } catch (e: Exception) { JSONObject().put("speech", "Network ya API key ka issue hai.") }
            h.post {
                val speech = out.optString("speech", "")
                history.add("user" to text); history.add("assistant" to out.toString())
                Toast.makeText(this, speech, Toast.LENGTH_LONG).show()
                act(out.optJSONObject("action"))
                speak(speech)
            }
        }.start()
    }

    private fun callClaude(text: String): JSONObject {
        val key = getSharedPreferences("j", 0).getString("key", "") ?: ""
        val msgs = JSONArray()
        history.takeLast(8).forEach { msgs.put(JSONObject().put("role", it.first).put("content", it.second)) }
        msgs.put(JSONObject().put("role", "user").put("content", text))
        val body = JSONObject().put("model", "claude-sonnet-5-5").put("max_tokens", 400)
            .put("system", SYSTEM).put("messages", msgs)
        val c = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 30000
        c.setRequestProperty("content-type", "application/json")
        c.setRequestProperty("x-api-key", key)
        c.setRequestProperty("anthropic-version", "2023-06-01")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val resp = JSONObject(c.inputStream.bufferedReader().readText())
        val raw = resp.getJSONArray("content").getJSONObject(0).getString("text")
        return try { JSONObject(raw.replace("```json", "").replace("```", "").trim()) }
        catch (e: Exception) { JSONObject().put("speech", raw) }
    }

    private fun speak(t: String) {
        if (t.isBlank()) { done(); return }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { h.post { done() } }
            @Deprecated("") override fun onError(id: String?) { h.post { done() } }
        })
        tts?.speak(t, TextToSpeech.QUEUE_FLUSH, null, "u")
    }
    private fun done() { busy = false; color(Color.parseColor("#00d9ff")); listen() }

    // ---------- actions ----------
    private fun s(a: JSONObject, k: String) = if (a.isNull(k)) "" else a.optString(k)
    private fun launch(i: Intent) { try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { toast("Nahi ho paya") } }
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private fun act(a: JSONObject?) {
        if (a == null) return
        val acc = JarvisAccessibility.instance
        fun needAcc(f: (JarvisAccessibility) -> Unit) { if (acc == null) toast("Accessibility ON karo") else f(acc) }
        when (s(a, "type")) {
            "open" -> openApp(s(a, "app"))
            "url" -> launch(Intent(Intent.ACTION_VIEW, Uri.parse(s(a, "url"))))
            "search" -> launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(s(a, "query")))))
            "call" -> call(s(a, "name"), s(a, "number"))
            "scroll" -> needAcc { it.scroll(s(a, "direction")) }
            "back" -> needAcc { it.back() }
            "home" -> needAcc { it.home() }
            "recents" -> needAcc { it.recents() }
            "photo" -> {
                launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
                // shutter button ~ screen ke neeche beech me; phone ke hisaab se adjust karna pad sakta hai
                h.postDelayed({ JarvisAccessibility.instance?.tapFraction(0.5f, 0.88f) }, 2500)
            }
        }
    }

    private fun openApp(name: String) {
        val n = name.lowercase().replace(" ", "")
        val pm = packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val m = list.firstOrNull { it.loadLabel(pm).toString().lowercase().replace(" ", "") == n }
            ?: list.firstOrNull { it.loadLabel(pm).toString().lowercase().replace(" ", "").contains(n) }
        val i = m?.let { pm.getLaunchIntentForPackage(it.activityInfo.packageName) }
        if (i != null) launch(i) else toast("$name app nahi mila")
    }

    private fun call(name: String, number: String) {
        var num = number
        if (num.isBlank() && name.isNotBlank() &&
            checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?", arrayOf("%$name%"), null)?.use {
                if (it.moveToFirst()) num = it.getString(0)
            }
        }
        if (num.isBlank()) { toast("'$name' contact nahi mila"); return }
        val uri = Uri.parse("tel:" + Uri.encode(num))
        val ok = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        launch(Intent(if (ok) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri))
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        rec?.destroy(); tts?.shutdown()
        orb?.let { wm.removeView(it) }
        super.onDestroy()
    }
}
