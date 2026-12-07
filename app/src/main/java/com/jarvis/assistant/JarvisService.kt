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
import android.util.Log
import android.view.*
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

private const val SYSTEM = """You are JARVIS, a friendly Android voice assistant. The user speaks English or Hinglish. Reply in the user's language style.
Return ONLY valid JSON: {"speech":"short spoken reply","action":null | {"type":"open","app":"app name"} | {"type":"call","name":"contact name or empty","number":"digits or empty"} | {"type":"photo"} | {"type":"scroll","direction":"down|up|left|right"} | {"type":"back"} | {"type":"home"} | {"type":"recents"} | {"type":"search","query":"..."} | {"type":"url","url":"https://..."}}
Only use actions from this list. Do not claim an action was completed if it is not represented by a supported action. For unsupported tasks, explain briefly in speech and set action to null. "scroll down" or "next reel" means down; "previous reel" means up. "take photo", "photo kheencho", "click photo", or "selfie" means photo. For questions, set action to null and answer in at most 3 short sentences. For commands, keep speech very short."""

const val ACTION_CHAT = "com.jarvis.assistant.CHAT"
const val ACTION_REPLY = "com.jarvis.assistant.REPLY"
const val EXTRA_CHAT_TEXT = "chat_text"
const val EXTRA_REPLY_TEXT = "reply_text"

class JarvisService : Service() {
    private lateinit var wm: WindowManager
    private var orb: View? = null
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private val h = Handler(Looper.getMainLooper())
    private val history = mutableListOf<Pair<String, String>>()
    private var awake = false
    private var busy = false
    private var listening = false
    private var serviceStopped = false

    private val listenTask = Runnable { startListeningIfReady() }
    private val sleepTask = Runnable {
        awake = false
        showOrb(false)
        if (!busy) scheduleListen(500)
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        serviceStopped = false
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("j", "Jarvis", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "j")
            .setContentTitle("JARVIS is active")
            .setContentText("Listening for 'Hey JARVIS'. Tap Stop in the app to turn it off.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 30) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(1, n)

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.language = Locale("en", "IN")
        }
        addOrb()
        createRecognizer()
        scheduleListen(350)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CHAT) {
            val text = intent.getStringExtra(EXTRA_CHAT_TEXT).orEmpty().trim()
            if (text.isNotEmpty()) ask(text)
        }
        return START_NOT_STICKY
    }

    private fun color(c: Int) {
        (orb?.background as? GradientDrawable)?.setColor(c)
    }

    private fun addOrb() {
        val d = resources.displayMetrics.density
        val size = (56 * d).toInt()
        val v = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1aa7ff"))
                alpha = 230
            }
            visibility = View.GONE
            contentDescription = "JARVIS floating assistant"
        }
        val lp = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 20; y = 300 }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.abs(e.rawX - sx) > 10 || kotlin.math.abs(e.rawY - sy) > 10) moved = true
                    lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt()
                    try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                }
                MotionEvent.ACTION_UP -> if (!moved) wake()
            }
            true
        }
        wm.addView(v, lp)
        orb = v
    }

    private fun showOrb(show: Boolean) {
        h.post {
            orb?.visibility = if (show) View.VISIBLE else View.GONE
        }
    }

    private fun wake() {
        awake = true
        showOrb(true)
        color(Color.parseColor("#3dffb0"))
        h.removeCallbacks(sleepTask)
        h.postDelayed(sleepTask, 10000)
    }

    // SpeechRecognizer is created once and reused. Android requires startListening()
    // to wait until onResults()/onError() from the previous session has arrived.
    private fun createRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("Speech recognition is unavailable on this phone")
            return
        }
        rec = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { listening = true }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { listening = false }
                override fun onError(error: Int) {
                    listening = false
                    if (busy || serviceStopped) return
                    val delay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1400L
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> 0L
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER,
                        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> 1200L
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 650L
                        else -> 900L
                    }
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        toast("Microphone permission required")
                    } else {
                        scheduleListen(delay)
                    }
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    if (spoken.isNullOrBlank()) scheduleListen(650) else handle(spoken)
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun scheduleListen(delay: Long = 700) {
        if (busy || serviceStopped) return
        h.removeCallbacks(listenTask)
        h.postDelayed(listenTask, delay)
    }

    private fun startListeningIfReady() {
        if (busy || serviceStopped || listening) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        if (rec == null) createRecognizer()
        val recognizer = rec ?: return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try {
            recognizer.startListening(intent)
            listening = true
        } catch (e: Exception) {
            listening = false
            Log.w("JARVIS", "Could not start speech recognition", e)
            scheduleListen(1400)
        }
    }

    private fun handle(spoken: String) {
        val text = spoken.trim()
        if (awake) {
            h.removeCallbacks(sleepTask)
            ask(text)
            return
        }
        val lower = text.lowercase(Locale.ROOT)
        val index = lower.indexOf("jarvis")
        if (index < 0) {
            scheduleListen(650)
            return
        }
        val rest = text.substring(index + "jarvis".length).trim(' ', ',', '.', '!', '?')
        wake()
        if (rest.isNotEmpty()) ask(rest) else scheduleListen(500)
    }

    private fun ask(text: String) {
        if (text.isBlank() || busy) return
        busy = true
        awake = false
        h.removeCallbacks(sleepTask)
        h.removeCallbacks(listenTask)
        try { rec?.cancel() } catch (_: Exception) {}
        listening = false
        showOrb(true)
        color(Color.parseColor("#ff9d1a"))

        val quickReply = tryQuickCommand(text)
        if (quickReply != null) {
            history.add("user" to text)
            history.add("model" to JSONObject().put("speech", quickReply).toString())
            broadcastReply(quickReply)
            speak(quickReply)
            return
        }

        Thread {
            val out = try {
                callGemini(text)
            } catch (e: Exception) {
                Log.e("JARVIS", "Gemini request failed", e)
                JSONObject().put("speech", "Gemini request failed. Please check your API key and internet connection.")
            }
            h.post {
                var speech = out.optString("speech", "")
                history.add("user" to text)
                history.add("model" to out.toString())
                val action = out.optJSONObject("action")
                if (action != null && !act(action)) {
                    speech = "I couldn't complete that action. Please check the required permission or try again."
                }
                broadcastReply(speech)
                speak(speech)
            }
        }.start()
    }

    // Handle simple, predictable phone commands locally to avoid an AI round-trip.
    private fun tryQuickCommand(text: String): String? {
        val normalized = text.trim()
        val lower = normalized.lowercase(Locale.ROOT)

        val openMatch = Regex("^(?:open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE).find(normalized)
        if (openMatch != null) {
            val appName = openMatch.groupValues[1].trim()
            return if (openApp(appName)) "Opening $appName." else null
        }

        val acc = JarvisAccessibility.instance
        fun accessibilityReply(ok: Boolean): String = if (ok) "Done." else "I couldn't perform that. Check that JARVIS Accessibility is enabled."
        when {
            lower in setOf("scroll down", "next reel", "next video", "swipe down") ->
                return accessibilityReply(acc?.scroll("down") == true)
            lower in setOf("scroll up", "previous reel", "previous video", "swipe up") ->
                return accessibilityReply(acc?.scroll("up") == true)
            lower in setOf("go back", "back", "press back") ->
                return accessibilityReply(acc?.back() == true)
            lower in setOf("go home", "home screen", "press home") ->
                return accessibilityReply(acc?.home() == true)
            lower in setOf("recent apps", "show recent apps", "open recents") ->
                return accessibilityReply(acc?.recents() == true)
            lower in setOf("open camera", "camera", "take photo", "click photo", "selfie", "photo kheencho") ->
                return if (launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) "Opening the camera." else "I couldn't open the camera."
        }

        val searchMatch = Regex("^(?:search|google)\\s+(?:for\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(normalized)
        if (searchMatch != null) {
            val query = searchMatch.groupValues[1].trim()
            return if (launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))) "Searching the web for $query." else "I couldn't open search."
        }
        return null
    }

    private fun broadcastReply(text: String) {
        sendBroadcast(Intent(ACTION_REPLY).setPackage(packageName).putExtra(EXTRA_REPLY_TEXT, text))
    }

    private fun callGemini(text: String): JSONObject {
        val prefs = getSharedPreferences("j", MODE_PRIVATE)
        val key = prefs.getString("gemini_key", "").orEmpty().trim()
        if (key.isBlank()) return JSONObject().put("speech", "Please save your Gemini API key in the JARVIS app first.")

        val contents = JSONArray()
        history.takeLast(8).forEach { (role, value) ->
            contents.put(JSONObject().put("role", if (role == "model") "model" else "user")
                .put("parts", JSONArray().put(JSONObject().put("text", value))))
        }
        contents.put(JSONObject().put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", text))))

        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM))))
            .put("contents", contents)
            .put("generationConfig", JSONObject()
                .put("temperature", 0.2)
                .put("maxOutputTokens", 300)
                .put("responseMimeType", "application/json"))

        val connection = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 12000
            connection.readTimeout = 25000
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("x-goog-api-key", key)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IllegalStateException("Gemini HTTP $status: ${responseText.take(500)}")
            val response = JSONObject(responseText)
            val raw = response.getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            return try {
                JSONObject(raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim())
            } catch (_: Exception) {
                JSONObject().put("speech", raw.trim())
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun speak(text: String) {
        if (text.isBlank()) { done(); return }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { h.post { done() } }
            @Deprecated("Deprecated by Android")
            override fun onError(id: String?) { h.post { done() } }
        })
        val result = tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
        if (result == TextToSpeech.ERROR) done()
    }

    private fun done() {
        busy = false
        awake = false
        showOrb(false)
        color(Color.parseColor("#1aa7ff"))
        scheduleListen(700)
    }

    // ---------- Android actions supported by this build ----------
    private fun s(a: JSONObject, k: String) = if (a.isNull(k)) "" else a.optString(k)
    private fun launch(i: Intent): Boolean {
        return try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) {
            toast("I couldn't open that")
            false
        }
    }
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun act(a: JSONObject): Boolean {
        val acc = JarvisAccessibility.instance
        return when (s(a, "type")) {
            "open" -> openApp(s(a, "app"))
            "url" -> {
                val url = s(a, "url")
                if (url.startsWith("https://") || url.startsWith("http://")) launch(Intent(Intent.ACTION_VIEW, Uri.parse(url))) else false
            }
            "search" -> launch(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(s(a, "query")))))
            "call" -> call(s(a, "name"), s(a, "number"))
            "scroll" -> if (acc == null) { toast("Please enable JARVIS Accessibility"); false } else acc.scroll(s(a, "direction"))
            "back" -> if (acc == null) { toast("Please enable JARVIS Accessibility"); false } else acc.back()
            "home" -> if (acc == null) { toast("Please enable JARVIS Accessibility"); false } else acc.home()
            "recents" -> if (acc == null) { toast("Please enable JARVIS Accessibility"); false } else acc.recents()
            "photo" -> launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            else -> false
        }
    }

    private fun openApp(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT).replace(" ", "")
        val pm = packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val match = list.firstOrNull { it.loadLabel(pm).toString().lowercase(Locale.ROOT).replace(" ", "") == n }
            ?: list.firstOrNull { it.loadLabel(pm).toString().lowercase(Locale.ROOT).replace(" ", "").contains(n) }
        val intent = match?.let { pm.getLaunchIntentForPackage(it.activityInfo.packageName) }
        return if (intent != null) launch(intent) else {
            toast("I couldn't find $name")
            false
        }
    }

    private fun call(name: String, number: String): Boolean {
        var num = number
        if (num.isBlank() && name.isNotBlank() &&
            checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$name%"), null
            )?.use { if (it.moveToFirst()) num = it.getString(0) }
        }
        if (num.isBlank()) { toast("Contact not found: $name"); return false }
        val uri = Uri.parse("tel:" + Uri.encode(num))
        val canCall = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        return launch(Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri))
    }

    override fun onDestroy() {
        serviceStopped = true
        h.removeCallbacksAndMessages(null)
        try { rec?.cancel() } catch (_: Exception) {}
        rec?.destroy()
        rec = null
        tts?.stop()
        tts?.shutdown()
        orb?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        super.onDestroy()
    }
}
