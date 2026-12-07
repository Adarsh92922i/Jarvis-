package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private lateinit var chatLog: TextView
    private lateinit var chatScroll: ScrollView
    private lateinit var apiKey: EditText
    private var receiverRegistered = false

    private val replyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val reply = intent?.getStringExtra(EXTRA_REPLY_TEXT).orEmpty()
            if (reply.isNotBlank()) appendMessage("JARVIS", reply)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("j", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 20)
            setBackgroundColor(0xFF10131B.toInt())
        }

        root.addView(TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 27f
            setTextColor(0xFF63C7FF.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(TextView(this).apply {
            text = "Your personal voice assistant"
            textSize = 13f
            setTextColor(0xFFB8C5D6.toInt())
        })

        apiKey = EditText(this).apply {
            hint = "Gemini API key"
            setSingleLine(true)
            setText(prefs.getString("gemini_key", ""))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF8793A5.toInt())
        }
        root.addView(apiKey, LinearLayout.LayoutParams(-1, -2))
        root.addView(makeButton("Save Gemini API key") {
            val value = apiKey.text.toString().trim()
            if (value.isBlank()) toast("Paste your Gemini API key first")
            else {
                prefs.edit().putString("gemini_key", value).apply()
                toast("Gemini API key saved on this phone")
            }
        })

        val setupRow1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        setupRow1.addView(makeButton("Permissions") { requestAppPermissions() }, LinearLayout.LayoutParams(0, -2, 1f))
        setupRow1.addView(makeButton("Overlay") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(setupRow1)

        val setupRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        setupRow2.addView(makeButton("Accessibility") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, LinearLayout.LayoutParams(0, -2, 1f))
        setupRow2.addView(makeButton("Start JARVIS") { startJarvis() }, LinearLayout.LayoutParams(0, -2, 1f))
        setupRow2.addView(makeButton("Stop") { stopService(Intent(this@MainActivity, JarvisService::class.java)); toast("JARVIS stopped") }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(setupRow2)

        root.addView(TextView(this).apply {
            text = "CHAT"
            textSize = 12f
            setTextColor(0xFF63C7FF.toInt())
            setPadding(0, 12, 0, 6)
        })
        chatLog = TextView(this).apply {
            text = "JARVIS: Hello! Save your Gemini API key, start JARVIS, or type a message below.\n\n"
            textSize = 15f
            setTextColor(0xFFEAF1FA.toInt())
            setPadding(12, 12, 12, 12)
        }
        chatScroll = ScrollView(this).apply {
            setBackgroundColor(0xFF191F2B.toInt())
            addView(chatLog)
        }
        root.addView(chatScroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val message = EditText(this).apply {
            hint = "Message JARVIS..."
            setSingleLine(false)
            maxLines = 3
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF8793A5.toInt())
        }
        composer.addView(message, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(makeButton("Send") {
            val text = message.text.toString().trim()
            if (text.isNotEmpty()) {
                appendMessage("You", text)
                message.setText("")
                sendTextToJarvis(text)
            }
        })
        root.addView(composer)
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        textSize = 11f
        setOnClickListener { action() }
    }

    private fun requestAppPermissions() {
        val permissions = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 33) permissions.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(permissions.toTypedArray(), 100)
    }

    private fun startJarvis() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast("Grant microphone permission first")
            requestAppPermissions()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow Display over other apps first")
            return
        }
        val serviceIntent = Intent(this, JarvisService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
        toast("JARVIS started. Say Hey JARVIS.")
    }

    private fun sendTextToJarvis(text: String) {
        if (getSharedPreferences("j", MODE_PRIVATE).getString("gemini_key", "").isNullOrBlank()) {
            appendMessage("JARVIS", "Please save your Gemini API key first.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            appendMessage("JARVIS", "Please grant microphone permission before starting the assistant.")
            requestAppPermissions()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            appendMessage("JARVIS", "Please allow Display over other apps, then start again.")
            return
        }
        val intent = Intent(this, JarvisService::class.java).apply {
            action = ACTION_CHAT
            putExtra(EXTRA_CHAT_TEXT, text)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
    }

    private fun appendMessage(sender: String, text: String) {
        chatLog.append("$sender: $text\n\n")
        chatScroll.post { chatScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(ACTION_REPLY)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(replyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(replyReceiver, filter)
        }
        receiverRegistered = true
    }

    override fun onStop() {
        if (receiverRegistered) {
            unregisterReceiver(replyReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
