package com.firch.agent

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Menekan tombol "Voice call"/"Video call" di konfirmasi WhatsApp, atau "Send" untuk pesan dari Firch.
 * Hanya melihat WhatsApp (lihat res/xml/firch_accessibility.xml), dan hanya aktif
 * selama 60 detik setelah perintah telepon/pesan, satu kali tekan.
 */
class FirchAccessibility : AccessibilityService() {

    /** Tombol yang harus ditekan: panggilan suara, panggilan video, atau kirim pesan. */
    enum class Target { VOICE_CALL, VIDEO_CALL, SEND }

    companion object {
        private const val ARM_WINDOW_MS = 60_000L

        @Volatile
        private var armedUntil = 0L

        @Volatile
        private var target = Target.VOICE_CALL

        /** Layanan yang sedang berjalan, untuk perintah sistem ("kunci HP", "screenshot"). */
        @Volatile
        internal var instance: FirchAccessibility? = null
            private set

        /** Menjalankan aksi sistem (GLOBAL_ACTION_…); false jika layanan belum aktif. */
        fun global(action: Int): Boolean = instance?.performGlobalAction(action) ?: false

        /** Dipanggil tepat sebelum Firch membuka WhatsApp untuk menelepon atau mengirim pesan. */
        fun arm(target: Target) {
            this.target = target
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

    private val labels = mapOf(
        Target.VOICE_CALL to listOf("voice call", "panggilan suara", "telepon suara"),
        Target.VIDEO_CALL to listOf("video call", "panggilan video"),
        Target.SEND to listOf("send", "kirim")
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (SystemClock.elapsedRealtime() > armedUntil) return
        val root = rootInActiveWindow ?: return
        // Tombol otomatis hanya untuk WhatsApp, supaya "Send" di aplikasi lain tidak ikut tertekan.
        if (root.packageName?.toString() != "com.whatsapp") return
        val button = findButton(root, labels.getValue(target)) ?: return
        if (button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            armedUntil = 0L
            FirchBus.log(if (target == Target.SEND) "WA: pesan dikirim otomatis" else "WA: tombol panggilan ditekan otomatis")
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

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}
}
