package com.firch.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.BatteryManager
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Inti Firch: berjalan di latar belakang, terus mendengarkan "Hello Firch",
 * menjawab "Yes sir, can I help you?", lalu mendengarkan dan menjalankan satu perintah.
 */
class FirchService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_STOP = "com.firch.agent.STOP"
        /** Jam tidur diubah di aplikasi: cek ulang apakah Firch harus tidur / bangun. */
        const val ACTION_RECHECK_SLEEP = "com.firch.agent.RECHECK_SLEEP"
        const val ACTION_SAY = "com.firch.agent.SAY"
        const val EXTRA_TEXT = "text"
        /** Bahasa suara untuk ACTION_SAY (true = Indonesia). */
        const val EXTRA_INDO = "indo"
        const val ACTION_ANNOUNCE = "com.firch.agent.ANNOUNCE"
        const val EXTRA_SENDER = "sender"
        /** Telepon WA masuk (dari WhatsappListener) dan telepon WA selesai berdering. */
        const val ACTION_ANNOUNCE_CALL = "com.firch.agent.ANNOUNCE_CALL"
        const val ACTION_CALL_ENDED = "com.firch.agent.CALL_ENDED"
        const val EXTRA_WHATSAPP = "whatsapp"
        const val EXTRA_VIDEO = "video"
        private const val CHANNEL_ID = "firch"
        private const val NOTIFICATION_ID = 1
        private const val LANGUAGE = "id-ID"

        @Volatile
        var running = false
            private set
    }

    private enum class Mode { IDLE, WAKE, COMMAND, CONFIRM, SPEAKING }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var tts: TextToSpeech
    private lateinit var commands: CommandHandler
    private lateinit var audio: AudioManager
    private var recognizer: SpeechRecognizer? = null
    private var ttsReady = false
    private var mode = Mode.IDLE
    private var useDeviceLanguage = false
    /** Mengenali campuran Indonesia–Inggris dalam satu kalimat (Android 14+, jika didukung). */
    private var languageSwitch = false

    /** Nama yang sering kamu ucapkan (panggilan, kontak, aplikasi): pengenal suara lebih mudah menangkapnya. */
    @Volatile private var biasing: ArrayList<String> = arrayListOf("Firch", "WhatsApp", "YouTube")
    private var biasingAt = 0L

    private fun refreshBiasing() {
        val now = SystemClock.elapsedRealtime()
        if (biasingAt != 0L && now - biasingAt < 10 * 60_000L) return
        biasingAt = now
        Thread {
            val out = LinkedHashSet<String>()
            out += listOf("Firch", "Hello Firch", "WhatsApp", "YouTube", "Spotify", "Instagram")
            runCatching { commands.contacts.nicknameEntries().forEach { out += it.nickname } }
            runCatching { Routines.all(this).forEach { out += it.name } }
            runCatching {
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                packageManager.queryIntentActivities(launcher, 0).take(40)
                    .forEach { out += it.loadLabel(packageManager).toString() }
            }
            // Daftar pendek saja: terlalu banyak nama membuat pengenal suara malah salah tangkap.
            biasing = ArrayList(out.filter { it.length in 2..30 }.take(60))
        }.start()
    }
    private var commandRetries = 0

    /** Aksi yang menunggu jawaban "ya"/"tidak". */
    private var pendingAction: (() -> Reply)? = null
    private var confirmRetries = 0

    /** Pertanyaan balik Firch yang menunggu jawaban ("What should I say to Sayang?"). */
    private var followUp: ((String) -> Reply?)? = null

    /** true = percakapan masih berjalan: perintah berikutnya tidak perlu "Hello Firch". */
    private var continuing = false

    /** Batas waktu percakapan berlanjut; selama itu Firch terus mendengarkan tanpa "Hello Firch". */
    private var windowUntil = 0L
    /** Setelah "Hello Firch", Firch tetap mendengarkan 1 menit sejak perintah terakhir. */
    private val windowMs = 60_000L

    private fun inWindow() = SystemClock.elapsedRealtime() < windowUntil

    /** Firch sudah bertanya "That's all, sir?" setelah kamu diam 1 menit; tidak dijawab 15 detik = selesai. */
    private var askedDone = false
    private val askDoneMs = 15_000L

    private fun endSession() {
        askedDone = false
        windowUntil = 0L
        continuing = false
        followUp = null
        listen(Mode.WAKE)
    }

    /** Kembali mendengarkan perintah jika masih dalam 1 menit itu; jika tidak, tunggu "Hello Firch". */
    private fun resume() {
        if (inWindow()) {
            continuing = true
            listen(Mode.COMMAND)
        } else listen(Mode.WAKE)
    }

    /** Pesan WhatsApp masuk (pengirim, isi) yang belum dibacakan. */
    private val announcements = ArrayDeque<Pair<String, String>>()

    /** "New message from Sayang: … Do you want to reply?" — "ya" membuka balasan. */
    private fun announceNext() {
        val (sender, text) = announcements.removeFirst()
        Inbox.markRead(this, sender)
        val who = sender.replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().ifEmpty { sender }
        val spokenText = text.replace(Regex("[^\\p{L}\\p{N}\\p{P} ]"), " ").replace(Regex("\\s+"), " ").trim()
        // Dibacakan dengan suara sesuai bahasa pesannya; percakapan balasannya ikut bahasa itu.
        Lang.set(Lang.detect(text) ?: Lang.indo)
        pendingAction = { commands.replyTo(sender) }
        softOffer = false
        declineAction = null
        confirmRetries = 0
        continuing = false
        say(Lang.t("New message from $who: $spokenText. Do you want to reply?", "Pesan baru dari $who: $spokenText. Mau dibalas?")) {
            listen(Mode.CONFIRM)
        }
    }
    private var mutedBeep = false
    private var utteranceCounter = 0
    private val pendingAfterSpeech = HashMap<String, () -> Unit>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        commands = CommandHandler(this)
        startInForeground()
        tts = TextToSpeech(this, this)
        // Langsung berhenti begitu telepon mulai (Android 12+); versi lama tertangkap saat mendengarkan berikutnya.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val l = AudioManager.OnModeChangedListener {
                if (inCall() && !pausedForCall) {
                    main.removeCallbacksAndMessages(null)
                    pendingAfterSpeech.clear()
                    if (ttsReady) tts.stop()
                    listen(Mode.WAKE)
                }
            }
            audio.addOnModeChangedListener(mainExecutor, l)
            modeListener = l
        }
        Prefs.setWasRunning(this, true)
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        runCatching { audio.registerAudioDeviceCallback(deviceCallback, main) }
        registerReceiver(phoneReceiver, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED))
        if (OfflineWake.enabled(this)) {
            offline = OfflineWake.Listener(this) { heard ->
                main.post {
                    if (mode != Mode.WAKE || !running) return@post
                    offline?.stop()
                    onWake(heard, "")
                }
            }.also { l ->
                l.load { ok ->
                    main.post {
                        if (ok) FirchBus.log("Deteksi \"Firch\" offline siap")
                        // Sedang menunggu panggilan lewat Google: pindah ke offline.
                        if (ok && running && mode == Mode.WAKE) {
                            recognizer?.cancel()
                            listen(Mode.WAKE)
                        }
                    }
                }
            }
        }
        // Jika mesin suara lambat siap, tetap mulai mendengarkan.
        main.postDelayed({ if (mode == Mode.IDLE) listen(Mode.WAKE) }, 4000)
        FirchBus.log("Firch dinyalakan")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        if (intent?.action == ACTION_RECHECK_SLEEP && mode == Mode.WAKE) {
            recognizer?.cancel()
            listen(Mode.WAKE)
        }
        // Kalimat dari layar sidik jari, mis. "Opening WhatsApp." setelah HP dibuka.
        if (intent?.action == ACTION_SAY && mode != Mode.IDLE && !inCall()) {
            val text = intent.getStringExtra(EXTRA_TEXT)
            if (!text.isNullOrBlank()) {
                pendingAfterSpeech.clear()
                say(text, intent.getBooleanExtra(EXTRA_INDO, Lang.indo)) { resume() }
            }
        }
        if (intent?.action == ACTION_ANNOUNCE_CALL && mode != Mode.IDLE && !callPrompt) {
            announceCall(
                intent.getStringExtra(EXTRA_SENDER)?.let { Inbox.spokenName(it) },
                whatsapp = true, video = intent.getBooleanExtra(EXTRA_VIDEO, false)
            )
        }
        if (intent?.action == ACTION_CALL_ENDED) endCallPrompt()
        // Pesan WhatsApp masuk: dibacakan begitu Firch sedang tidak sibuk bercakap.
        if (intent?.action == ACTION_ANNOUNCE && mode != Mode.IDLE) {
            val sender = intent.getStringExtra(EXTRA_SENDER)
            val text = intent.getStringExtra(EXTRA_TEXT)
            if (!sender.isNullOrBlank() && !text.isNullOrBlank()) {
                FirchBus.log("Pesan WA dari $sender: $text")
                announcements.addLast(sender to text)
                if (mode == Mode.WAKE && !inCall()) {
                    recognizer?.cancel()
                    announceNext()
                }
            }
        }
        // Tidak dihidupkan ulang otomatis: Android melarang mikrofon dibuka dari latar belakang.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        // Dimatikan dengan sengaja (bukan HP restart / dihentikan sistem).
        Prefs.setWasRunning(this, false)
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { unregisterReceiver(phoneReceiver) }
        endCallPrompt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (modeListener as? AudioManager.OnModeChangedListener)?.let { audio.removeOnModeChangedListener(it) }
        }
        mode = Mode.IDLE
runCatching { audio.unregisterAudioDeviceCallback(deviceCallback) }
        Driving.stop()
                main.removeCallbacksAndMessages(null)
        Thread { Brain.unload() }.start()
        releaseDuck()
        unmuteBeep()
        recognizer?.destroy()
        recognizer = null
        offline?.close()
        offline = null
        tts.stop()
        tts.shutdown()
        FirchBus.setStatus("Mati")
        FirchBus.log("Firch dimatikan")
        super.onDestroy()
    }

    // ---- Suara keluar (TTS) ----

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            FirchBus.log("Mesin suara (TTS) tidak tersedia")
            if (mode == Mode.IDLE) listen(Mode.WAKE)
            return
        }
        applyVoice(false)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {}
            override fun onDone(utteranceId: String) = finishSpeech(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = finishSpeech(utteranceId)
        })
        ttsReady = true
        if (mode == Mode.IDLE) say("Firch online.") { listen(Mode.WAKE) }
    }

    /** Suara terbaik yang terpasang untuk tiap bahasa (false = Inggris, true = Indonesia). */
    private val voices = HashMap<Boolean, Voice?>()
    private var voiceIndo: Boolean? = null

    private fun applyVoice(indo: Boolean) {
        if (voiceIndo == indo) return
        voiceIndo = indo
        val locale = if (indo) Locale("id", "ID") else Locale.US
        val voice = voices.getOrPut(indo) {
            bestVoice(locale).also { v -> if (v != null) FirchBus.log("Suara " + (if (indo) "Indonesia" else "Inggris") + ": ${v.name}") }
        }
        val ok = voice != null && runCatching { tts.setVoice(voice) == TextToSpeech.SUCCESS }.getOrDefault(false)
        if (!ok && tts.setLanguage(locale) < 0) {
            if (indo) FirchBus.log("Suara Bahasa Indonesia belum terpasang. Pasang di Setelan > Teks ke ucapan")
            tts.language = Locale.US
        }
        // Sedikit lebih cepat dari bawaan terdengar lebih alami, tidak seperti membaca.
        tts.setSpeechRate(if (indo) 1.0f else 1.05f)
        tts.setPitch(1.0f)
    }

    /** Kualitas tertinggi; suara offline didahulukan supaya tidak lambat tanpa internet. */
    private fun bestVoice(locale: Locale): Voice? = runCatching {
        fun lang(l: Locale) = if (l.language == "in") "id" else l.language
        tts.voices.orEmpty()
            .filter { lang(it.locale) == lang(locale) }
            .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
            .sortedWith(
                compareBy<Voice> { it.isNetworkConnectionRequired }
                    .thenByDescending { it.locale.country.equals(locale.country, ignoreCase = true) }
                    .thenByDescending { it.quality }
                    .thenBy { it.latency }
            )
            .firstOrNull()
    }.getOrNull()

    private fun say(text: String, indo: Boolean = Lang.indo, then: () -> Unit) {
        mode = Mode.SPEAKING
        recognizer?.cancel()
        offline?.stop()
        unmuteBeep()
        FirchBus.setStatus("Berbicara")
        FirchBus.log("Firch: $text")
        if (::commands.isInitialized && text.isNotBlank()) commands.lastSpoken = text
        if (!ttsReady) {
            then()
            return
        }
        applyVoice(indo)
        val id = "u${++utteranceCounter}"
        pendingAfterSpeech[id] = then
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
        // Cadangan jika TTS tidak pernah melapor selesai.
        main.postDelayed({ finishSpeech(id) }, 4000L + text.length * 120L)
    }

    private fun finishSpeech(id: String) {
        main.post {
            val next = pendingAfterSpeech.remove(id) ?: return@post
            if (running) next()
        }
    }

    // ---- Suara masuk (pengenalan suara) ----

    /** Sedang telepon biasa / telepon WA / HP berdering: Firch tidak boleh mendengarkan atau bicara. */
    private fun inCall() = !callPrompt && (audio.mode == AudioManager.MODE_IN_CALL ||
        audio.mode == AudioManager.MODE_IN_COMMUNICATION || audio.mode == AudioManager.MODE_RINGTONE)

    private var pausedForCall = false
    private var sleeping = false
    private val sleepCheck = Runnable { if (running && sleeping && mode == Mode.WAKE) listen(Mode.WAKE) }


    // ---- Telepon masuk: "Sayang is calling. Answer it?" ----

    /** Dijalankan jika jawabanmu "tidak" (menolak telepon). */
    private var declineAction: (() -> Unit)? = null

    /** true selama Firch menanyakan telepon yang sedang berdering (boleh mendengarkan walau HP berdering). */
    private var callPrompt = false
    private var callAnnounced = false
    private var savedRing = -1

    private val phoneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    @Suppress("DEPRECATION")
                    val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                    if (callAnnounced) return
                    if (number != null) {
                        val name = Contacts(this@FirchService).nameForNumber(number)
                        announceCall(name?.let { Inbox.spokenName(it) } ?: number.toList().joinToString(" "), whatsapp = false, video = false)
                    } else {
                        // Nomor biasanya menyusul di siaran kedua; kalau tidak ada, umumkan tanpa nama.
                        main.postDelayed({ if (!callAnnounced && phoneRinging()) announceCall(null, false, false) }, 1500)
                    }
                }
                else -> {
                    callAnnounced = false
                    endCallPrompt()
                }
            }
        }
    }

    private fun phoneRinging() =
        getSystemService(TelephonyManager::class.java)?.let { runCatching { it.callState == TelephonyManager.CALL_STATE_RINGING }.getOrNull() } ?: false

    private fun announceCall(who: String?, whatsapp: Boolean, video: Boolean) {
        if (mode == Mode.IDLE || Prefs.silent(this) || FindPhone.active) return
        callAnnounced = true
        callPrompt = true
        // Pelankan nada dering supaya pertanyaan Firch dan jawabanmu terdengar.
        runCatching {
            savedRing = audio.getStreamVolume(AudioManager.STREAM_RING)
            audio.setStreamVolume(AudioManager.STREAM_RING, minOf(savedRing, 1), 0)
        }
        main.removeCallbacksAndMessages(null)
        pendingAfterSpeech.clear()
        recognizer?.cancel()
        offline?.stop()
        followUp = null
        continuing = false
        confirmRetries = 0
        val telecom = getSystemService(TelecomManager::class.java)
        softOffer = false
        pendingAction = {
            val ok = if (whatsapp) WhatsappListener.answerCall() else runCatching {
                @Suppress("DEPRECATION", "MissingPermission")
                telecom.acceptRingingCall()
                true
            }.getOrDefault(false)
            endCallPrompt()
            Reply(if (ok) "" else "I couldn't answer it, sir. Please answer on the screen.")
        }
        declineAction = {
            if (whatsapp) WhatsappListener.declineCall()
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching {
                @Suppress("DEPRECATION", "MissingPermission")
                telecom.endCall()
            }
            endCallPrompt()
        }
        val caller = who ?: "Someone"
        val how = if (whatsapp) (if (video) " on WhatsApp video" else " on WhatsApp") else ""
        FirchBus.log("Telepon masuk dari $caller" + if (whatsapp) " (WA)" else "")
        say("$caller is calling$how. Answer it?") { listen(Mode.CONFIRM) }
    }

    /** Telepon diangkat/ditolak/berhenti berdering: kembalikan nada dering, batalkan pertanyaannya. */
    private fun endCallPrompt() {
        if (!callPrompt) return
        callPrompt = false
        if (savedRing >= 0) runCatching { audio.setStreamVolume(AudioManager.STREAM_RING, savedRing, 0) }
        savedRing = -1
        // Masih menunggu jawaban (telepon diangkat di layar / penelepon menutup): batalkan pertanyaannya.
        if (pendingAction != null && declineAction != null) {
            pendingAction = null
            declineAction = null
            if (mode == Mode.CONFIRM) {
                recognizer?.cancel()
                listen(Mode.WAKE)
            }
        }
    }

    // ---- Peringatan baterai ----

    private var fullSaid = false
    private var lowSaid = 100

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / scale
            if (level < 0) return
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (plugged) {
                lowSaid = 100
                if (level >= 100 && !fullSaid) notice("Battery is full, sir. You can unplug the charger.") { fullSaid = true }
            } else {
                fullSaid = false
                val threshold = when {
                    level <= 5 -> 5
                    level <= 15 -> 15
                    else -> 100
                }
                if (threshold < lowSaid) {
                    notice("Heads up, sir. Battery is at $level percent. Please charge your phone.") { lowSaid = threshold }
                }
            }
        }
    }

    /** Info otomatis: hanya saat Firch sedang santai menunggu, tidak telepon, dan tidak mode jangan ganggu. */
    private fun notice(text: String, onSaid: () -> Unit) {
        if (mode != Mode.WAKE || inCall() || Prefs.silent(this) || FindPhone.active) return
        onSaid()
        recognizer?.cancel()
        say(text) { listen(Mode.WAKE) }
    }

    /** Deteksi "Hello Firch" offline (jika dinyalakan di pengaturan); null = pakai Google. */
    private var offline: OfflineWake.Listener? = null
    private var modeListener: Any? = null

    // Selama kamu memberi perintah, musik/video lain dikecilkan supaya suaramu lebih jelas terdengar.
    private var focus: android.media.AudioFocusRequest? = null

    private fun duckOthers() {
        if (focus != null || inCall()) return
        val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { }
            .build()
        if (runCatching { audio.requestAudioFocus(req) }.getOrNull() == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = req
    }

    private fun releaseDuck() {
        focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        focus = null
    }

    private fun listen(newMode: Mode) {
        if (!running || thinking) return
        if (newMode == Mode.WAKE) releaseDuck() else duckOthers()
        if (inCall()) {
            // Tunggu sampai telepon selesai, lalu kembali menunggu panggilan "Firch".
            recognizer?.cancel()
            offline?.stop()
            unmuteBeep()
            if (!pausedForCall) FirchBus.log("Sedang telepon: Firch berhenti mendengarkan")
            pausedForCall = true
            mode = Mode.WAKE
            FirchBus.setStatus("Dijeda: sedang telepon")
            main.postDelayed({ if (running && pausedForCall) listen(Mode.WAKE) }, 2000)
            return
        }
        // Jam tidur Firch: mikrofon dilepas, dicek lagi tiap menit.
        if (newMode == Mode.WAKE && SleepHours.active(this)) {
            recognizer?.cancel()
            offline?.stop()
            unmuteBeep()
            if (!sleeping) FirchBus.log("Jam tidur Firch: berhenti mendengarkan sampai ${SleepHours.clock(SleepHours.to(this))}")
            sleeping = true
            mode = Mode.WAKE
            continuing = false
            FirchBus.setStatus("Tidur sampai ${SleepHours.clock(SleepHours.to(this))}")
            main.removeCallbacks(sleepCheck)
            main.postDelayed(sleepCheck, 60_000)
            return
        }
        if (sleeping) {
            sleeping = false
            main.removeCallbacks(sleepCheck)
            FirchBus.log("Jam tidur selesai: Firch mendengarkan lagi")
        }
        if (pausedForCall) {
            pausedForCall = false
            FirchBus.log("Telepon selesai: Firch mendengarkan lagi")
            continuing = false
            followUp = null
            pendingAction = null
        }
        // Ada pesan WhatsApp yang menunggu dibacakan: bacakan dulu sebelum kembali menunggu "Hello Firch".
        if (newMode == Mode.WAKE && announcements.isNotEmpty()) {
            announceNext()
            return
        }
        mode = newMode
        FirchBus.setStatus(
            when (newMode) {
                Mode.WAKE -> if (Standby.active(this)) "Standby · bilang \"Wake up Firch\"" else "Menunggu \"Firch\""
                Mode.CONFIRM -> "Menunggu jawaban ya / tidak"
                else -> if (continuing) {
                    val left = ((windowUntil - SystemClock.elapsedRealtime()) / 1000).coerceAtLeast(0)
                    "Masih mendengarkan tanpa \"Firch\" ($left dtk)"
                } else "Mendengarkan perintah"
            }
        )
        // Menunggu panggilan secara offline: tanpa Google, tanpa bunyi bip.
        val off = offline
        if (newMode == Mode.WAKE && off != null && off.ready) {
            unmuteBeep()
            if (off.start()) {
                FirchBus.setStatus(if (Standby.active(this)) "Standby · bilang \"Wake up Firch\" (offline)" else "Menunggu \"Firch\" (offline)")
                return
            }
        }
        offline?.stop()
        // Saat masih dalam 1 menit itu, bunyi bip juga diredam supaya tidak berbunyi terus.
        if (newMode == Mode.WAKE || (newMode == Mode.COMMAND && continuing)) muteBeep() else unmuteBeep()

        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            if (!useDeviceLanguage) putExtra(RecognizerIntent.EXTRA_LANGUAGE, LANGUAGE)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            // Teks yang sedang terdengar ditampilkan langsung di aplikasi.
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (newMode != Mode.WAKE) {
                // Jeda sebentar di tengah kalimat ("kirim pesan ke sayang … aku kangen") tidak langsung memotong.
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 2000L)
            }
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            if (Build.VERSION.SDK_INT >= 33) putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS, biasing)
            if (Build.VERSION.SDK_INT >= 34 && languageSwitch && newMode != Mode.WAKE && !useDeviceLanguage) {
                val langs = arrayListOf(LANGUAGE, "en-US")
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, langs)
            }
        }
        refreshBiasing()
        try {
            r.startListening(intent)
        } catch (e: Exception) {
            resetRecognizer()
            relisten(1000)
        }
    }

    private fun relisten(delayMs: Long) {
        val target = if (mode == Mode.COMMAND || mode == Mode.CONFIRM) mode else Mode.WAKE
        main.postDelayed({ if (running && mode != Mode.SPEAKING) listen(target) }, delayMs)
    }

    private fun resetRecognizer() {
        recognizer?.destroy()
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val texts = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            if (mode == Mode.COMMAND || mode == Mode.CONFIRM) {
                texts.firstOrNull()?.takeIf { it.isNotBlank() }?.let { FirchBus.setStatus("Mendengar: $it…") }
                return
            }
            // Bereaksi cepat begitu "Hello Firch" terdengar, tanpa menunggu kalimat selesai.
            if (mode != Mode.WAKE) return
            // Standby: tunggu kalimatnya selesai ("Firch wake up"), jangan bereaksi pada "Firch" saja.
            if (Standby.active(this@FirchService)) return
            if (texts.any { WakeWord.detect(it, final = false) == "" }) {
                recognizer?.cancel()
                onWake(texts.first(), "")
            }
        }

        override fun onResults(results: Bundle?) {
            val texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
            when (mode) {
                Mode.WAKE -> {
                    val hit = if (Standby.active(this@FirchService))
                        texts.firstOrNull { WakeWord.isWakeUp(it) }?.let { it to "" }
                    else texts.firstNotNullOfOrNull { t -> WakeWord.detect(t)?.let { t to it } }
                    if (hit != null) onWake(hit.first, hit.second) else {
                        // Tampilkan yang terdengar: kalau "Firch" sering ditulis lain, kelihatan di aplikasi.
                        texts.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
                            FirchBus.setStatus("Menunggu \"Firch\" · terdengar: \"${it.take(40)}\"")
                            if (it.split(" ").size <= 3) FirchBus.log("Terdengar (bukan panggilan): $it")
                        }
                        relisten(150)
                    }
                }
                Mode.COMMAND -> onCommand(texts)
                Mode.CONFIRM -> onConfirm(texts)
                else -> {}
            }
        }

        override fun onError(error: Int) {
            if (mode == Mode.SPEAKING || mode == Mode.IDLE) return
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    FirchBus.log("Izin mikrofon belum diberikan")
                    stopSelf()
                }
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> {
                    // Coba dulu tanpa pindah bahasa otomatis; baru setelah itu pakai bahasa HP.
                    if (languageSwitch) {
                        languageSwitch = false
                        relisten(300)
                        return
                    }
                    if (!useDeviceLanguage) FirchBus.log("Bahasa Indonesia tidak tersedia, memakai bahasa HP")
                    useDeviceLanguage = true
                    relisten(300)
                }
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER -> {
                    FirchBus.setStatus("Tidak ada internet, mencoba lagi")
                    relisten(3000)
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT -> {
                    resetRecognizer()
                    relisten(500)
                }
                // Pengenal suara terputus / terlalu sering diminta: buat ulang dan beri jeda, supaya tidak macet.
                SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> {
                    resetRecognizer()
                    relisten(800)
                }
                SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> {
                    resetRecognizer()
                    relisten(2500)
                }
                else -> { // Tidak ada suara / tidak cocok: hal biasa saat menunggu.
                    when (mode) {
                        Mode.COMMAND -> onCommand(emptyList())
                        Mode.CONFIRM -> onConfirm(emptyList())
                        else -> relisten(150)
                    }
                }
            }
        }
    }

    // ---- Alur percakapan ----

    private fun onWake(heard: String, rest: String) {
        if (Standby.active(this)) {
            // Standby: hanya "wake up Firch" yang dijawab.
            if (!WakeWord.isWakeUp(heard)) {
                FirchBus.log("Standby, diabaikan: $heard")
                listen(Mode.WAKE)
                return
            }
            Standby.set(this, false)
            FirchBus.log("Terdengar: $heard")
            commandRetries = 0
            askedDone = false
            windowUntil = SystemClock.elapsedRealtime() + windowMs
            say(Talk.wokeUp()) { listen(Mode.COMMAND) }
            return
        }
        FirchBus.log("Terdengar: $heard")
        commandRetries = 0
        askedDone = false
        // Sejak dipanggil, Firch mendengarkan semua perintah sampai kamu diam 1 menit.
        windowUntil = SystemClock.elapsedRealtime() + windowMs
        if (rest.split(" ").count { it.length > 1 } >= 2) {
            // "Hello Firch, buka YouTube" dalam satu kalimat: langsung kerjakan.
            onCommand(listOf(rest))
        } else {
            // Kebiasaan di jam ini (mis. tiap pagi buka ArchiveMusic): tawarkan sekalian.
            val offer = Habits.offer(this)
            if (offer != null) {
                FirchBus.log("Kebiasaan: ${offer.cmd}")
                pendingAction = { commands.execute(listOf(offer.cmd)) }
                declineAction = null
                confirmRetries = 0
                softOffer = true
                say(Talk.greeting(this) + " " + Talk.habitOffer(offer.label)) { listen(Mode.CONFIRM) }
            } else say(Talk.greeting(this)) { listen(Mode.COMMAND) }
        }
    }

    /** Pertanyaan tawaran (kebiasaan, mode berkendara): jawaban selain ya/tidak dianggap perintah biasa. */
    private var softOffer = false

    // ---- Mode berkendara: Bluetooth audio tersambung/terputus ----

    private fun btName(d: android.media.AudioDeviceInfo): String? {
        val bt = d.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || d.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= 31 && d.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET)
        return if (bt) d.productName?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: "Bluetooth" else null
    }

    private val deviceCallback = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out android.media.AudioDeviceInfo>) {
            val name = added.firstNotNullOfOrNull { btName(it) } ?: return
            Driving.addSeen(this@FirchService, name)
            if (Driving.active || !Driving.triggers(this@FirchService, name)) return
            Driving.start(name)
            main.postDelayed({ drivingHello() }, 2500)
        }

        override fun onAudioDevicesRemoved(removed: Array<out android.media.AudioDeviceInfo>) {
            if (!Driving.active || Driving.device == null) return
            val still = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { btName(it) }
            if (Driving.device !in still) {
                Driving.stop()
                notice(Lang.t("Driving mode off.", "Mode berkendara mati.")) {}
            }
        }
    }

    /** Baru masuk mobil: sapa, dan tawarkan musik kalau belum ada yang diputar. */
    private fun drivingHello() {
        if (mode != Mode.WAKE || inCall() || Prefs.silent(this)) return
        recognizer?.cancel()
        offline?.stop()
        val hello = Lang.t("Driving mode on. I'll read your messages out loud.", "Mode berkendara nyala. Pesan WA kubacakan.")
        if (audio.isMusicActive) {
            say("$hello " + Lang.t("Drive safe, sir.", "Hati-hati di jalan.")) { listen(Mode.WAKE) }
            return
        }
        pendingAction = { commands.execute(listOf("putar musik")) }
        declineAction = null
        confirmRetries = 0
        softOffer = true
        say("$hello " + Lang.t("Want some music, sir?", "Mau sambil dengar musik?")) { listen(Mode.CONFIRM) }
    }

    private fun onCommand(texts: List<String>) {
        val wasContinuing = continuing
        continuing = false
        if (texts.isEmpty()) {
            when {
                // Belum 1 menit kamu diam: tetap dengarkan (pertanyaan Firch, mis. "mau kirim apa?", tetap menunggu).
                inWindow() -> {
                    continuing = true
                    listen(Mode.COMMAND)
                }
                // Diam 1 menit: tanya dulu "That's all, sir?" dan tunggu 15 detik.
                wasContinuing && !askedDone -> {
                    askedDone = true
                    say(Talk.isThatAll()) {
                        windowUntil = SystemClock.elapsedRealtime() + askDoneMs
                        continuing = true
                        listen(Mode.COMMAND)
                    }
                }
                // Tidak dijawab 15 detik: berarti sudah.
                wasContinuing -> endSession()
                commandRetries++ < 1 -> listen(Mode.COMMAND)
                followUp != null -> {
                    followUp = null
                    say(Talk.neverMind()) { resume() }
                }
                else -> say(Talk.goodbye()) { listen(Mode.WAKE) }
            }
            return
        }
        // Dipanggil lagi ("Firch" / "Hello Firch") saat masih mendengarkan: jawab, lalu tetap mendengarkan.
        if (followUp == null) {
            val called = texts.firstNotNullOfOrNull { WakeWord.detect(it) }
                ?: if (WakeWord.isCallout(texts.first())) "" else null
            if (called != null) {
                askedDone = false
                windowUntil = SystemClock.elapsedRealtime() + windowMs
                if (called.split(" ").count { it.length > 1 } == 0) {
                    FirchBus.log("Dipanggil lagi")
                    say(Talk.stillHere()) { continuing = true; listen(Mode.COMMAND) }
                    return
                }
                // "Firch, buka youtube": kerjakan bagian setelah nama.
                continuing = wasContinuing
                onCommand(listOf(called))
                return
            }
        }
        // Jawaban atas "That's all, sir?": "ya/udah" = selesai, "belum/no" = lanjut; perintah lain langsung dikerjakan.
        if (askedDone) {
            askedDone = false
            val first = WakeWord.normalize(texts.first())
            val notYet = first.split(" ").any { it in setOf("belum", "masih", "not", "wait", "tunggu", "bentar", "sebentar") }
            val answer = if (notYet) false else YesNo.parse(first)
            val short = first.split(" ").size <= 3
            if (short && (answer == true || first in setOf("udah", "sudah", "cukup", "selesai", "that s all", "thats all", "done"))) {
                say(Lang.t("Alright, sir. Call me if you need me.", "Oke, panggil aja kalau perlu.")) { endSession() }
                return
            }
            if (short && answer == false) {
                windowUntil = SystemClock.elapsedRealtime() + windowMs
                say(Lang.t("Okay, I'm listening.", "Oke, aku dengerin.")) { continuing = true; listen(Mode.COMMAND) }
                return
            }
        }
        // Kamu bicara: hitungan 1 menit diulang (kecuali saat musik diputar, supaya lirik lagu tidak membuatnya terus menyala).
        if (!audio.isMusicActive) windowUntil = SystemClock.elapsedRealtime() + windowMs
        val next = followUp
        followUp = null
        if (next != null) {
            FirchBus.log("Jawaban: ${texts.first()}")
            respond(commands.answer(next, texts))
        } else {
            FirchBus.log((if (wasContinuing) "Lanjut: " else "Perintah: ") + texts.first())
            val reply = commands.execute(texts)
            // Aturan biasa tidak paham: tanya otak AI (offline), kecuali saat obrolan lain di sekitar (diam saja).
            val sentence = texts.first().trim()
            if (!reply.understood && Brain.enabled(this) && sentence.split(" ").size >= 2 && (!wasContinuing || aiTalking)) {
                think(sentence)
                return
            }
            aiTalking = false
            when {
                reply.understood || !wasContinuing -> respond(reply)
                // Tidak paham saat masih mendengarkan (mungkin obrolan orang lain / TV): diam saja, tetap mendengarkan.
                else -> resume()
            }
        }
    }

    /** Percakapan sedang dengan otak AI: kalimat berikutnya yang tidak dipahami aturan juga dijawab AI. */
    private var aiTalking = false
    private var thinking = false

    private fun think(sentence: String) {
        thinking = true
        FirchBus.setStatus("Berpikir…")
        var waited = false
        var result: Reply? = null
        var delivered = false
        fun deliver(r: Reply) {
            if (delivered || !running) return
            delivered = true
            thinking = false
            aiTalking = r.aiChat
            respond(r)
        }
        say(Talk.thinking()) {
            waited = true
            mode = Mode.SPEAKING
            FirchBus.setStatus("Berpikir…")
            result?.let { deliver(it) }
        }
        Brain.think(this, sentence) { thought ->
            main.post {
                val r = commands.fromBrain(sentence, thought)
                if (waited) deliver(r) else result = r
            }
        }
        // Model terlalu lama: jangan biarkan Firch menggantung.
        main.postDelayed({ if (!delivered) deliver(Reply(Talk.dontKnow(), understood = false)) }, 45_000)
    }

    private fun respond(reply: Reply) {
        // Firch bertanya balik: tunggu jawabannya.
        reply.followUp?.let { next ->
            followUp = next
            commandRetries = 0
            say(reply.speech) { listen(Mode.COMMAND) }
            return
        }
        // Firch bertanya dulu: tunggu "ya" atau "tidak".
        reply.pending?.let { action ->
            pendingAction = action
            softOffer = false
            confirmRetries = 0
            say(Talk.askLead() + reply.speech) { listen(Mode.CONFIRM) }
            return
        }
        // HP terkunci: nyalakan layar dan minta sidik jari, aplikasinya dibuka setelah itu.
        reply.afterUnlock?.let { UnlockActivity.launch(this, it, reply.speechAfterUnlock) }
        val keepTalking = !reply.stop && !reply.endConversation && reply.afterUnlock == null
        // Jawaban dibumbui sesuai konteks (jam, aplikasi, diulang, terburu-buru) supaya tidak kaku.
        val speech = if (reply.understood && !reply.aiChat && reply.missed == null && reply.afterUnlock == null)
            Flavor.liven(commands.lastCommand ?: "", reply.speech, Lang.indo,
                java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY), System.currentTimeMillis())
        else reply.speech
        say(speech) {
            when {
                reply.stop -> stopSelf()
                reply.endConversation -> {
                    windowUntil = 0L
                    listen(Mode.WAKE)
                }
                keepTalking -> continueConversation()
                else -> listen(Mode.WAKE)
            }
        }
    }

    /** Tetap mendengarkan sebentar untuk perintah berikutnya, kecuali musik sedang diputar. */
    private fun continueConversation() {
        continuing = true
        commandRetries = 1
        windowUntil = SystemClock.elapsedRealtime() + windowMs
        listen(Mode.COMMAND)
    }

    private fun onConfirm(texts: List<String>) {
        val action = pendingAction ?: return listen(Mode.WAKE)
        if (texts.isNotEmpty()) FirchBus.log("Jawaban: ${texts.first()}")
        val answer = texts.firstNotNullOfOrNull { YesNo.parse(it) }
        // Tawaran (kebiasaan / musik saat berkendara): "tidak" = santai saja, perintah lain langsung dikerjakan.
        if (softOffer) {
            softOffer = false
            when {
                answer == true -> {}
                answer == false && texts.first().trim().split(" ").size < 3 -> {
                    pendingAction = null
                    windowUntil = SystemClock.elapsedRealtime() + windowMs
                    say(Lang.t("Alright. What can I do for you?", "Oke. Mau apa?")) { listen(Mode.COMMAND) }
                    return
                }
                texts.isEmpty() -> {
                    pendingAction = null
                    listen(Mode.COMMAND)
                    return
                }
                else -> {
                    pendingAction = null
                    onCommand(texts)
                    return
                }
            }
        }
        // Ditolak: Firch mencatatnya supaya bisa belajar dari koreksimu (bukan untuk pertanyaan telepon).
        if (answer == false && declineAction == null) commands.rejected()
        // "Bukan, instagram" / "no, I mean mama": batalkan dan kerjakan koreksinya.
        if (answer == false && !callPrompt && texts.first().trim().split(" ").size >= 2) {
            val fixed = commands.execute(texts)
            if (fixed.understood) {
                pendingAction = null
                respond(fixed)
                return
            }
        }
        when (answer) {
            true -> {
                pendingAction = null
                declineAction = null
                // Seperti asisten sungguhan: "Sure. Opening WhatsApp."
                val done = commands.confirm(action)
                // Telepon diangkat: jangan bicara ke dalam panggilan.
                if (done.speech.isBlank() && done.followUp == null && done.pending == null) {
                    listen(Mode.WAKE)
                    return
                }
                respond(if (done.followUp == null && done.pending == null) done.copy(speech = Talk.ack() + done.speech) else done)
            }
            false -> {
                pendingAction = null
                val decline = declineAction
                declineAction = null
                if (decline != null) {
                    decline()
                    say("Declined.") { listen(Mode.WAKE) }
                    return
                }
                say(Talk.cancelled()) { continueConversation() }
            }
            null -> if (confirmRetries++ < 1) {
                say(Talk.yesOrNo()) { listen(Mode.CONFIRM) }
            } else {
                pendingAction = null
                if (declineAction != null) {
                    // Tidak jelas saat telepon berdering: biarkan berdering, kamu bisa angkat sendiri.
                    declineAction = null
                    endCallPrompt()
                    listen(Mode.WAKE)
                    return
                }
                say(Talk.wontDoIt()) { resume() }
            }
        }
    }

    // Bunyi "bip" pengenal suara diredam saat menunggu panggilan, kecuali ada musik/video yang sedang diputar.
    private fun muteBeep() {
        if (mutedBeep || audio.isMusicActive) return
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
        mutedBeep = true
    }

    private fun unmuteBeep() {
        if (!mutedBeep) return
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
        mutedBeep = false
    }

    // ---- Notifikasi latar belakang ----

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Firch", NotificationManager.IMPORTANCE_LOW))
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, FirchService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_firch)
            .setContentTitle("Firch aktif")
            .setContentText("Katakan \"Firch\"")
            .setContentIntent(openApp)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Matikan", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
