package com.firch.agent

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/**
 * Muncul di atas layar kunci saat perintah butuh HP terbuka (buka WA, YouTube, dst.):
 * menyalakan layar, meminta sidik jari/PIN, lalu menjalankan perintah yang tertunda.
 */
class UnlockActivity : Activity() {

    companion object {
        private var pendingIntent: Intent? = null
        private var pendingSpeech: String? = null

        fun launch(context: Context, intent: Intent, speechAfter: String) {
            pendingIntent = intent
            pendingSpeech = speechAfter
            context.startActivity(
                Intent(context, UnlockActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
        }
    }

    private var asked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        setContentView(TextView(this).apply {
            text = "FIRCH\n\nSentuh sensor sidik jari\nuntuk melanjutkan"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#38C6F4"))
            setBackgroundColor(Color.parseColor("#0B1622"))
        })
    }

    override fun onResume() {
        super.onResume()
        if (asked) return
        asked = true
        val km = getSystemService(KeyguardManager::class.java)
        if (!km.isKeyguardLocked) {
            proceed()
            return
        }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = proceed()
            override fun onDismissCancelled() = cancel()
            override fun onDismissError() = cancel()
        })
    }

    private fun proceed() {
        val intent = pendingIntent
        val speech = pendingSpeech
        pendingIntent = null
        pendingSpeech = null
        if (intent != null) {
            val ok = try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            } catch (e: Exception) {
                false
            }
            say(if (ok) speech else Lang.t("I couldn't open it, sir.", "Maaf, gagal membukanya."))
        }
        finish()
    }

    private fun cancel() {
        pendingIntent = null
        pendingSpeech = null
        say(Lang.t("Unlock cancelled, sir.", "Oke, buka kunci dibatalkan."))
        finish()
    }

    private fun say(text: String?) {
        if (text.isNullOrBlank() || !FirchService.running) return
        startService(Intent(this, FirchService::class.java).setAction(FirchService.ACTION_SAY).putExtra(FirchService.EXTRA_TEXT, text))
    }
}
