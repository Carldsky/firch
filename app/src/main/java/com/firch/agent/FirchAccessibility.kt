package com.firch.agent

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Menekan tombol "Voice call"/"Video call" di kotak konfirmasi WhatsApp secara otomatis.
 * Hanya melihat WhatsApp (lihat res/xml/firch_accessibility.xml), dan hanya aktif
 * selama 60 detik setelah Firch diminta menelepon, satu kali tekan.
 */
class FirchAccessibility : AccessibilityService() {

    companion object {
        private const val ARM_WINDOW_MS = 60_000L

        @Volatile
        private var armedUntil = 0L

        @Volatile
        private var armedVideo = false

        /** Dipanggil tepat sebelum Firch membuka panggilan WhatsApp. */
        fun arm(video: Boolean) {
            armedVideo = video
            armedUntil = SystemClock.elapsedRealtime() + ARM_WINDOW_MS
        }

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { entry ->
                val c = ComponentName.unflattenFromString(entry)
                c != null && c.packageName == context.packageName && c.className == FirchAccessibility::class.java.name
            }
        }
    }

    private val voiceLabels = listOf("voice call", "panggilan suara", "telepon suara")
    private val videoLabels = listOf("video call", "panggilan video")

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (SystemClock.elapsedRealtime() > armedUntil) return
        val root = rootInActiveWindow ?: return
        val button = findButton(root, if (armedVideo) videoLabels else voiceLabels) ?: return
        if (button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            armedUntil = 0L
            FirchBus.log("WA: tombol panggilan ditekan otomatis")
        }
    }

    /** Tombol yang teks/labelnya persis salah satu [labels] (bukan sekadar memuatnya, mis. "Start voice call?"). */
    private fun findButton(root: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        for (label in labels) {
            for (node in root.findAccessibilityNodeInfosByText(label)) {
                val text = node.text?.toString()?.trim()
                val desc = node.contentDescription?.toString()?.trim()
                if (!label.equals(text, ignoreCase = true) && !label.equals(desc, ignoreCase = true)) continue
                var clickable: AccessibilityNodeInfo? = node
                while (clickable != null && !clickable.isClickable) clickable = clickable.parent
                if (clickable != null && clickable.isEnabled) return clickable
            }
        }
        return null
    }

    override fun onInterrupt() {}
}
