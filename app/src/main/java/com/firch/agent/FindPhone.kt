package com.firch.agent

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import com.firch.agent.Ui.background
import com.firch.agent.Ui.dp
import com.firch.agent.Ui.label
import com.firch.agent.Ui.primaryButton

/**
 * "Firch, di mana kamu?": HP berbunyi keras (suara alarm, tetap terdengar walau mode senyap/getar)
 * dan senter berkedip, sampai tombol "Ketemu!" ditekan atau 30 detik berlalu.
 */
object FindPhone {
    private const val DURATION_MS = 30_000L

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var savedVolume = -1
    private var torchId: String? = null
    private var torchOn = false

    val active get() = player != null

    fun start(context: Context) {
        if (active) return
        val app = context.applicationContext
        val am = app.getSystemService(AudioManager::class.java)
        savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        runCatching { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) }

        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setDataSource(app, uri)
                isLooping = true
                prepare()
                start()
            }
        }.onFailure { FirchBus.log("Cari HP: bunyi gagal (${it.message})") }.getOrNull()
        // Tanpa bunyi pun tetap dianggap aktif (senter tetap berkedip) supaya bisa dihentikan.
        if (player == null) player = MediaPlayer()

        val cm = app.getSystemService(CameraManager::class.java)
        torchId = runCatching {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull()
        blink(cm)
        main.postDelayed({ stop(app) }, DURATION_MS)

        FirchBus.log("Cari HP: berbunyi")
        runCatching {
            app.startActivity(Intent(app, FindPhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun blink(cm: CameraManager) {
        val id = torchId ?: return
        torchOn = !torchOn
        runCatching { cm.setTorchMode(id, torchOn) }
        main.postDelayed({ if (player != null) blink(cm) }, 350)
    }

    fun stop(context: Context) {
        val p = player ?: return
        player = null
        main.removeCallbacksAndMessages(null)
        runCatching { p.stop() }
        runCatching { p.release() }
        val app = context.applicationContext
        torchId?.let { id -> runCatching { app.getSystemService(CameraManager::class.java).setTorchMode(id, false) } }
        torchOn = false
        if (savedVolume >= 0) {
            runCatching { app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) }
        }
        savedVolume = -1
        FindPhoneActivity.close()
        FirchBus.log("Cari HP: berhenti")
    }
}

/** Layar di atas layar kunci dengan tombol besar untuk menghentikan bunyi. */
class FindPhoneActivity : Activity() {
    companion object {
        private var current: FindPhoneActivity? = null
        fun close() {
            current?.finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.statusBarColor = Ui.BG_TOP
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            background = background()
            addView(label("📍", 64f).apply { gravity = Gravity.CENTER })
            addView(label("Aku di sini!", 30f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(6))
            })
            addView(label("Firch sedang berbunyi supaya HP-mu ketemu.", 15f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(32))
            })
            addView(primaryButton("Ketemu! Hentikan") {
                FindPhone.stop(this@FindPhoneActivity)
                finish()
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        })
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }
}
