package com.jarvis.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val prefs = getSharedPreferences("j", 0)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 60, 40, 40) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() }; col.addView(this) }
        col.addView(TextView(this).apply { text = "JARVIS setup"; textSize = 24f })
        val key = EditText(this).apply {
            hint = "Anthropic API key (sk-ant-...)"; setText(prefs.getString("key", ""))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        col.addView(key)
        btn("1. Save API key") { prefs.edit().putString("key", key.text.toString().trim()).apply(); toast("Saved") }
        btn("2. Mic / Contacts / Call permission") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        btn("3. Allow 'Display over other apps'") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btn("4. Turn on Accessibility (Jarvis)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("5. START JARVIS") {
            if (!Settings.canDrawOverlays(this)) toast("Step 3 pehle karo")
            else { startForegroundService(Intent(this, JarvisService::class.java)); toast("Jarvis chalu. Orb screen par dikhega.") }
        }
        btn("STOP JARVIS") { stopService(Intent(this, JarvisService::class.java)) }
        setContentView(ScrollView(this).apply { addView(col) })
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
