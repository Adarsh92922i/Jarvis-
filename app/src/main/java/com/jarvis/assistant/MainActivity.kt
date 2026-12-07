package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.*

class MainActivity : Activity() {
    private val cyan = Color.parseColor("#00d9ff")
    private val bg = Color.parseColor("#050B14")
    private val panel = Color.parseColor("#0B1A2B")
    private val red = Color.parseColor("#ff5c7a")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun shape(fill: Int, stroke: Int) = GradientDrawable().apply {
        cornerRadius = dp(14).toFloat(); setColor(fill); setStroke(dp(1), stroke)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val prefs = getSharedPreferences("j", 0)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(36), dp(20), dp(30))
            setBackgroundColor(bg)
        }
        fun btn(t: String, primary: Boolean = false, danger: Boolean = false, f: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; textSize = 15f
            setTextColor(if (primary) bg else if (danger) red else cyan)
            background = shape(if (primary) cyan else panel, if (danger) red else cyan)
            setOnClickListener { f() }
            col.addView(this, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
        }
        col.addView(ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) },
            LinearLayout.LayoutParams(dp(96), dp(96)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        col.addView(TextView(this).apply {
            text = "J.A.R.V.I.S"; textSize = 26f; setTextColor(cyan); gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); letterSpacing = 0.3f
        })
        col.addView(TextView(this).apply {
            text = "voice assistant  -  setup"; textSize = 12f; gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#6f8aa3")); setPadding(0, dp(4), 0, dp(20))
        })
        val key = EditText(this).apply {
            hint = "Google Gemini API key (AIza...)"; setText(prefs.getString("key", ""))
            setHintTextColor(Color.parseColor("#4f6a82")); setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            background = shape(panel, Color.parseColor("#1c3a55")); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        col.addView(key, LinearLayout.LayoutParams(-1, -2))
        btn("1. Save API key") { prefs.edit().putString("key", key.text.toString().trim()).apply(); toast("Saved") }
        btn("2. Mic / Contacts / Call permission") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        btn("3. Allow 'Display over other apps'") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btn("4. Turn on Accessibility (Jarvis)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("5. START JARVIS", primary = true) {
            if (!Settings.canDrawOverlays(this)) toast("Step 3 pehle karo")
            else { startForegroundService(Intent(this, JarvisService::class.java)); toast("Jarvis chalu. Orb screen par dikhega.") }
        }
        btn("STOP JARVIS", danger = true) { stopService(Intent(this, JarvisService::class.java)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(col) })
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
