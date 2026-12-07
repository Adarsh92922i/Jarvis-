package com.jarvis.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class JarvisAccessibility : AccessibilityService() {
    companion object { var instance: JarvisAccessibility? = null }

    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long) {
        val p = Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }
        dispatchGesture(GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build(), null, null)
    }

    // "scroll down" = content neeche jaye = finger upar swipe karti hai (Reels me next reel)
    fun scroll(dir: String) {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        when (dir) {
            "up" -> gesture(w / 2, h * 0.30f, w / 2, h * 0.75f, 250)
            "left" -> gesture(w * 0.25f, h / 2, w * 0.80f, h / 2, 250)
            "right" -> gesture(w * 0.80f, h / 2, w * 0.25f, h / 2, 250)
            else -> gesture(w / 2, h * 0.75f, w / 2, h * 0.30f, 250)
        }
    }
    fun tapFraction(fx: Float, fy: Float) {
        val m = resources.displayMetrics
        gesture(m.widthPixels * fx, m.heightPixels * fy, m.widthPixels * fx, m.heightPixels * fy, 60)
    }
    fun back() = performGlobalAction(GLOBAL_ACTION_BACK)
    fun home() = performGlobalAction(GLOBAL_ACTION_HOME)
    fun recents() = performGlobalAction(GLOBAL_ACTION_RECENTS)
}
