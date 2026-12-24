package com.firch.agent

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.firch.agent.Ui.background
import com.firch.agent.Ui.card
import com.firch.agent.Ui.chip
import com.firch.agent.Ui.dialog
import com.firch.agent.Ui.stat
import com.firch.agent.Ui.tile
import com.firch.agent.Ui.divider
import com.firch.agent.Ui.dp
import com.firch.agent.Ui.dpf
import com.firch.agent.Ui.label
import com.firch.agent.Ui.pill
import com.firch.agent.Ui.row
import com.firch.agent.Ui.styleWindow
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Layar kendali Firch: tombol nyala/mati, pengaturan yang perlu, pengingat, dan percakapan terakhir. */
class MainActivity : Activity() {

    companion object {
        /** Dari notifikasi setelah HP restart: langsung nyalakan Firch. */
        const val ACTION_START_FIRCH = "com.firch.agent.START_FIRCH"
    }

    private lateinit var root: LinearLayout
    private lateinit var power: FrameLayout
    private lateinit var powerCircle: LinearLayout
    private lateinit var powerIcon: TextView
    private lateinit var powerHint: TextView
    private lateinit var ring: View
    private lateinit var ring2: View
    private lateinit var glowView: View
    private lateinit var liveText: TextView
    private lateinit var statReminders: Ui.Stat
    private lateinit var statLearned: Ui.Stat
    private lateinit var statMissed: Ui.Stat
    private var breathe: ValueAnimator? = null
    private lateinit var statusPill: TextView
    private lateinit var quietChip: TextView
    private lateinit var chatList: LinearLayout
    private lateinit var chatToggle: TextView
    private lateinit var setupCard: LinearLayout
    private lateinit var overlayRow: Ui.Row
    private lateinit var batteryRow: Ui.Row
    private lateinit var waAutoRow: Ui.Row
    private lateinit var waReadRow: Ui.Row
    private lateinit var autostartRow: Ui.Row
    private lateinit var crashCard: LinearLayout
    private lateinit var crashText: TextView
    private lateinit var reminderList: LinearLayout
    private lateinit var announceRow: Ui.Row
    private lateinit var quietRow: Ui.Row
    private lateinit var updateRow: Ui.Row
    private lateinit var sleepRow: Ui.Row
    private lateinit var driveRow: Ui.Row
    private lateinit var habitRow: Ui.Row
    private lateinit var offlineRow: Ui.Row
    private lateinit var brainRow: Ui.Row
    private var brainProgress: String? = null
    private lateinit var learnedRow: Ui.Row
    private lateinit var missesRow: Ui.Row
    private var offlineProgress: String? = null
    private var pulse: ValueAnimator? = null
    private var chatExpanded = false
    private var latest: Updater.Release? = null
    private var updating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        styleWindow()

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(28), dp(18), dp(28))
        }
        root.addView(header())
        root.addView(hero())
        crashCard = crashCard()
        root.addView(crashCard)
        setupCard = setupCard()
        root.addView(setupCard)
        root.addView(statsRow())
        root.addView(quickTiles())
        root.addView(chatCard())
        root.addView(remindersCard())
        settingsCards().forEach { root.addView(it) }
        root.addView(examplesCard())
        root.addView(label("Firch v${BuildConfig.VERSION_NAME} · gratis · semua di HP-mu", 11.5f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(22), 0, dp(6))
        })

        setContentView(ScrollView(this).apply {
            background = background()
            isFillViewport = true
            addView(root)
            // Android 15+ menggambar sampai ke balik status bar: beri jarak sesuai tinggi bar.
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                root.setPadding(dp(18), insets.systemWindowInsetTop + dp(16), dp(18), insets.systemWindowInsetBottom + dp(24))
                insets
            }
        })

        requestBasicPermissions()
        checkForUpdate(silent = true)
        handleInstallStatus(intent)
        handleStartRequest(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInstallStatus(intent)
        handleStartRequest(intent)
    }

    private fun handleStartRequest(intent: Intent?) {
        if (intent?.action != ACTION_START_FIRCH) return
        intent.action = null
        if (!FirchService.running) startFirch()
    }

    private fun crashCard() = card("Firch sempat error").apply {
        background = Ui.round(Color.argb(30, 255, 107, 122), dpf(22), Ui.DANGER, dp(1))
        addView(label("Kirim screenshot bagian ini supaya bisa diperbaiki.", 13f, Ui.TEXT))
        crashText = label("", 11f, Ui.MUTED).apply {
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(8), 0, dp(8))
            setTextIsSelectable(true)
        }
        addView(crashText)
        addView(label("Hapus catatan", 13f, Ui.DANGER, bold = true).apply {
            setPadding(0, dp(4), 0, dp(2))
            setOnClickListener {
                CrashLog.clear(this@MainActivity)
                render()
            }
        })
    }

    private val transsion = Build.MANUFACTURER.lowercase(Locale.US) in setOf("infinix", "tecno", "itel")

    /** Setelan Auto-start XOS/HiOS (letaknya beda-beda tiap versi, jadi dicoba satu per satu). */
    private fun openAutostart() {
        Prefs.setAutostartDone(this)
        toast("Cari Firch lalu aktifkan Auto-start. Juga kunci Firch di Recent apps: buka daftar aplikasi terbaru, tahan/tarik kartu Firch, pilih kunci.")
        val candidates = listOf(
            Intent().setClassName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
            Intent().setClassName("com.transsion.phonemaster", "com.cyin.himgr.applicationmanager.view.activities.AutoStartActivity"),
            packageManager.getLaunchIntentForPackage("com.transsion.phonemaster"),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
        for (c in candidates.filterNotNull()) {
            if (runCatching { startActivity(c.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) break
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        FirchBus.listener = { render() }
        render()
    }

    override fun onPause() {
        FirchBus.listener = null
        pulse?.cancel()
        pulse = null
        breathe?.cancel()
        breathe = null
        super.onPause()
    }

    // ---- Bagian layar ----

    private fun header() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(label("F", 20f, Color.WHITE).apply {
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = Ui.ovalGradient(Ui.ACCENT, Ui.ACCENT2, Ui.ACCENT3)
            elevation = dpf(6)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(12) }
        })
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            addView(label("Firch", 24f, Ui.TEXT).apply {
                typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
                letterSpacing = 0.02f
            })
            addView(label(greetingLine(), 13f, Ui.MUTED))
        })
        addView(label("v${BuildConfig.VERSION_NAME}", 12f, Ui.ACCENT, bold = true).apply {
            setPadding(dp(11), dp(5), dp(11), dp(5))
            background = Ui.round(Ui.withAlpha(Ui.ACCENT, 26), dpf(50), Ui.withAlpha(Ui.ACCENT, 70), dp(1))
            setOnClickListener { onUpdateClicked() }
        })
    }

    private fun greetingLine(): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val part = when (h) {
            in 4..10 -> "Selamat pagi"
            in 11..14 -> "Selamat siang"
            in 15..17 -> "Selamat sore"
            else -> "Selamat malam"
        }
        return "$part · asisten suaramu"
    }

    private fun hero(): View {
        val size = dp(164)
        glowView = View(this).apply { background = Ui.glow(Ui.ACCENT, dpf(130)) }
        ring = View(this).apply { background = Ui.oval(Color.TRANSPARENT, Ui.ACCENT, dp(2)); alpha = 0f }
        ring2 = View(this).apply { background = Ui.oval(Color.TRANSPARENT, Ui.ACCENT2, dp(2)); alpha = 0f }
        powerIcon = label("🎙", 44f).apply { gravity = Gravity.CENTER }
        powerHint = label("", 12.5f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }
        powerCircle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(powerIcon)
            addView(powerHint)
            isClickable = true
            setOnClickListener { if (FirchService.running) stopFirch() else startFirch() }
            elevation = dpf(14)
        }
        power = FrameLayout(this).apply {
            addView(glowView, FrameLayout.LayoutParams(dp(260), dp(260), Gravity.CENTER))
            addView(ring, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            addView(ring2, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            addView(powerCircle, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(260), dp(250)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        }
        statusPill = pill("", Ui.TEXT, Ui.CARD)
        liveText = label("", 16f, Ui.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(18), dp(10), dp(18), 0)
        }
        quietChip = pill("", Ui.WARN, Color.argb(40, 255, 181, 71)).apply {
            isClickable = true
            setOnClickListener {
                Prefs.setQuietUntil(this@MainActivity, 0L)
                toast("Mode jangan ganggu dimatikan")
                render()
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(6), 0, dp(4))
            addView(power)
            addView(statusPill, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(liveText, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(quietChip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        }
    }

    private fun statsRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) }
        statReminders = stat("Pengingat", Ui.ACCENT) { toast("Bilang: \"ingatkan aku … jam 8\"") }
        statLearned = stat("Dipelajari", Ui.GOOD) { showLearned() }
        statMissed = stat("Belum paham", Ui.WARN) { showMisses() }
        addView(statReminders.view)
        addView(statLearned.view.apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(10) })
        addView(statMissed.view.apply { (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(10) })
    }

    private fun quickTiles() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(18) }
        addView(Ui.run { sectionTitle("Pintasan") })
        addView(android.widget.HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(tile("🤖", "Otak AI", Ui.ACCENT2) { onBrainClicked() })
                addView(tile("⚡", "Rutinitas", Ui.WARN) { startActivity(Intent(this@MainActivity, RoutinesActivity::class.java)) })
                addView(tile("💞", "Nama panggilan", Ui.ACCENT3) { startActivity(Intent(this@MainActivity, NicknamesActivity::class.java)) })
                addView(tile("🎓", "Ajari Firch", Ui.GOOD) { showMisses() })
                addView(tile("🔔", "Pesan WA", Ui.ACCENT) { chooseAnnounceMode() })
                addView(tile("🗣", "Suara", Ui.ACCENT2) { openVoiceSettings() })
            })
        })
    }

    private fun openVoiceSettings() {
        runCatching { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
            .onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    private fun chatCard() = card("Percakapan").apply {
        chatList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(chatList)
        chatToggle = label("", 13f, Ui.ACCENT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(2))
            setOnClickListener {
                chatExpanded = !chatExpanded
                render()
            }
        }
        addView(chatToggle)
    }

    private fun setupCard() = card("Perlu diatur").apply {
        overlayRow = row("🪟", "Tampil di atas aplikasi lain", "Supaya Firch bisa membuka aplikasi") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        batteryRow = row("🔋", "Abaikan penghemat baterai", "Supaya Firch tidak dihentikan di latar") {
            @Suppress("BatteryLife")
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        waAutoRow = row("📞", "Kendali aplikasi & WA otomatis", "Aksesibilitas: \"Firch: telepon WA otomatis\" (klik, scroll, ketik, kunci HP)") {
            toast("Pilih \"Firch: telepon WA otomatis\" lalu aktifkan")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        autostartRow = row("🚀", "Auto-start (HP Infinix)", "Supaya XOS tidak mematikan Firch diam-diam") { openAutostart() }
        waReadRow = row("💬", "Bacakan pesan WA", "Izinkan akses notifikasi untuk Firch") {
            toast("Pilih \"Firch\" lalu izinkan akses notifikasi")
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        listOf(overlayRow, batteryRow, autostartRow, waAutoRow, waReadRow).forEach { addView(it.view) }
    }

    private fun remindersCard() = card("Pengingat").apply {
        reminderList = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        addView(reminderList)
    }

    private fun LinearLayout.rows(vararg items: Ui.Row) {
        items.forEachIndexed { i, r ->
            if (i > 0) addView(divider().also { d -> r.view.tag = d })
            addView(r.view)
        }
    }

    private fun settingsCards(): List<LinearLayout> {
        brainRow = row("🤖", "Otak AI offline", "", switch = true, tint = Ui.ACCENT2) { onBrainClicked() }
        learnedRow = row("🧠", "Yang dipelajari Firch", "", tint = Ui.GOOD) { showLearned() }
        missesRow = row("❓", "Kalimat yang belum dipahami", "", tint = Ui.WARN) { showMisses() }
        habitRow = row("🔁", "Belajar kebiasaan", "", switch = true, tint = Ui.GOOD) { chooseHabits() }
        val smart = card("Kecerdasan").apply { rows(brainRow, learnedRow, habitRow, missesRow) }

        val nick = row("💞", "Nama panggilan kontak", "\"babe\" → Sayang, \"mama\" → Ibu, …", tint = Ui.ACCENT3) {
            startActivity(Intent(this@MainActivity, NicknamesActivity::class.java))
        }
        announceRow = row("🔔", "Pesan WA yang dibacakan", "", trailing = "Ganti") { chooseAnnounceMode() }
        quietRow = row("🌙", "Jangan ganggu", "", switch = true, tint = Ui.WARN) {
            if (Prefs.isQuiet(this@MainActivity)) Prefs.setQuietUntil(this@MainActivity, 0L)
            else Prefs.setQuietUntil(this@MainActivity, System.currentTimeMillis() + 60 * 60_000L)
            render()
        }
        driveRow = row("🚗", "Mode berkendara", "", switch = true, tint = Ui.ACCENT) { chooseDriving() }
        val people = card("Pesan & panggilan").apply { rows(nick, announceRow, driveRow, quietRow) }

        val voice = row("🗣", "Suara Firch", "Pilih suara yang lebih natural", tint = Ui.ACCENT2) { openVoiceSettings() }
        offlineRow = row("📴", "Deteksi \"Firch\" offline", "", switch = true) { onOfflineClicked() }
        sleepRow = row("😴", "Jam tidur Firch", "", switch = true, tint = Ui.ACCENT2) { chooseSleep() }
        val hearing = card("Suara & deteksi").apply {
            if (transsion) rows(voice, offlineRow, sleepRow, row("🚀", "Auto-start & kunci di Recent apps", "Kalau Firch sering mati sendiri", tint = Ui.WARN) { openAutostart() })
            else rows(voice, offlineRow, sleepRow)
        }

        val routines = row("⚡", "Rutinitas", "Satu kalimat, banyak aksi: \"mode tidur\", \"aku berangkat\", …", tint = Ui.WARN) {
            startActivity(Intent(this@MainActivity, RoutinesActivity::class.java))
        }
        updateRow = row("⬇", "Pembaruan", "", trailing = "", tint = Ui.GOOD) { onUpdateClicked() }
        val report = row("📋", "Kirim laporan", "Firch salah dengar / tidak jawab? Salin lognya untuk diperbaiki", tint = Ui.ACCENT) { sendReport() }
        val app = card("Aplikasi").apply { rows(routines, report, updateRow) }
        return listOf(smart, people, hearing, app)
    }

    private fun examplesCard() = card("Coba bilang").apply {
        val groups = linkedMapOf(
            "📱 Aplikasi & layar" to listOf("Firch, buka WhatsApp", "Close it", "Klik subscribe", "Scroll ke bawah", "Tekan yang kedua", "Ke paling atas", "Ketik halo", "Aku harus ngapain?", "Baca layar"),
            "💬 Pesan & telepon" to listOf("Telpon sayang di WA", "Buka chat sayang", "Kirim pesan aku kangen", "Ada pesan dari sayang?"),
            "🎵 Musik" to listOf("Putar lagu Tulus di Spotify", "Play music", "Lagu apa ini?", "Abis ini putar Noah", "Next", "Lebih keras lagi", "Pause"),
            "⏰ Waktu" to listOf("Ingatkan aku minum obat jam 8", "Mode berkendara", "Alarm jam 6 pagi", "Timer 10 menit", "Mulai stopwatch", "Besok hujan gak?", "Jangan ganggu sejam", "Berapa hari lagi 17 Agustus?"),
            "✨ Tanya" to listOf("Berapa 25 persen dari 80 ribu?", "Siapa itu BJ Habibie?", "Aku bosen nih", "Ulangi"),
            "🔦 HP" to listOf("Nyalakan senter", "Matikan senter", "Terlalu terang", "Kunci HP", "Firch, di mana kamu?")
        )
        for ((group, items) in groups) {
            addView(label(group, 12.5f, Ui.MUTED, bold = true).apply { setPadding(dp(2), dp(8), 0, dp(6)) })
            addView(android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    items.forEach { ex -> addView(chip("“$ex”") { toast("Bilang: \"$ex\"") }) }
                })
            })
        }
        addView(label("Setelah dipanggil, Firch mendengarkan sampai kamu diam 1 menit. Tidak perlu memanggil lagi.", 12f, Ui.MUTED).apply {
            setPadding(0, dp(12), 0, 0)
        })
    }

    // ---- Isi layar ----

    private fun render() {
        val running = FirchService.running
        val status = FirchBus.status

        // Tombol bulat besar: warnanya mengikuti keadaan Firch.
        val (stateName, c1, c2) = when {
            !running -> Triple("Mati", Ui.CARD_STROKE, Ui.CARD)
            status.startsWith("Berpikir") -> Triple("Berpikir", Ui.ACCENT2, Ui.ACCENT3)
            status.startsWith("Berbicara") -> Triple("Berbicara", Ui.ACCENT, Ui.ACCENT2)
            status.startsWith("Mendengar") || status.startsWith("Masih mendengarkan") || status.startsWith("Menunggu jawaban") ->
                Triple("Mendengarkan", Ui.GOOD, Ui.ACCENT)
            status.startsWith("Tidak ada internet") -> Triple("Tidak ada internet", Ui.DANGER, Ui.ACCENT3)
            status.startsWith("Dijeda") -> Triple("Dijeda", Ui.WARN, Ui.ACCENT3)
            else -> Triple("Siaga", Ui.ACCENT2, Ui.ACCENT)
        }
        powerCircle.background = Ui.ripple(
            if (running) Ui.ovalGradient(c1, c2) else Ui.oval(Ui.CARD, Ui.CARD_STROKE, dp(2)),
            Ui.oval(Color.WHITE)
        )
        glowView.background = Ui.glow(if (running) c1 else Ui.CARD_STROKE, dpf(130))
        glowView.alpha = if (running) 1f else 0.35f
        ring.background = Ui.oval(Color.TRANSPARENT, c1, dp(2))
        ring2.background = Ui.oval(Color.TRANSPARENT, c2, dp(2))
        powerIcon.alpha = if (running) 1f else 0.5f
        powerHint.text = if (running) "Ketuk untuk matikan" else "Ketuk untuk aktifkan"
        powerHint.setTextColor(if (running) Color.WHITE else Ui.MUTED)
        if (running && pulse == null) {
            pulse = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 2200
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    val f = it.animatedValue as Float
                    val g = (f + 0.5f) % 1f
                    ring.scaleX = 1f + 0.38f * f; ring.scaleY = ring.scaleX; ring.alpha = 0.75f * (1f - f)
                    ring2.scaleX = 1f + 0.38f * g; ring2.scaleY = ring2.scaleX; ring2.alpha = 0.6f * (1f - g)
                }
                start()
            }
            breathe = ValueAnimator.ofFloat(0f, 1f, 0f).apply {
                duration = 3200
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    val f = it.animatedValue as Float
                    powerCircle.scaleX = 1f + 0.035f * f; powerCircle.scaleY = powerCircle.scaleX
                    glowView.scaleX = 1f + 0.08f * f; glowView.scaleY = glowView.scaleX
                }
                start()
            }
        } else if (!running) {
            pulse?.cancel(); pulse = null
            breathe?.cancel(); breathe = null
            ring.alpha = 0f; ring2.alpha = 0f
            powerCircle.scaleX = 1f; powerCircle.scaleY = 1f
        }

        statusPill.text = "●  $stateName"
        statusPill.setTextColor(if (running) c1 else Ui.MUTED)
        statusPill.background = Ui.round(Ui.withAlpha(if (running) c1 else Ui.CARD_STROKE, 28), dpf(50), Ui.withAlpha(if (running) c1 else Ui.CARD_STROKE, 80), dp(1))
        liveText.text = when {
            !running -> "Ketuk tombol untuk menyalakan Firch"
            status.startsWith("Mendengar: ") -> "“" + status.removePrefix("Mendengar: ").removeSuffix("…") + "”"
            else -> status
        }
        liveText.setTextColor(if (status.startsWith("Mendengar: ")) Color.WHITE else Ui.MUTED)

        val quiet = Prefs.isQuiet(this)
        val quietUntil = clock(Prefs.quietUntil(this))
        quietChip.visibility = if (quiet) View.VISIBLE else View.GONE
        quietChip.text = "🌙  Jangan ganggu sampai $quietUntil  ·  matikan"

        renderChat()

        val crash = CrashLog.read(this)
        crashCard.visibility = if (crash != null) View.VISIBLE else View.GONE
        crashText.text = crash ?: ""

        // Pengaturan yang belum diberikan.
        val pm = getSystemService(PowerManager::class.java)
        val canRead = WhatsappListener.isEnabled(this)
        overlayRow.view.visibility = if (Settings.canDrawOverlays(this)) View.GONE else View.VISIBLE
        batteryRow.view.visibility = if (pm.isIgnoringBatteryOptimizations(packageName)) View.GONE else View.VISIBLE
        waAutoRow.view.visibility = if (FirchAccessibility.isEnabled(this)) View.GONE else View.VISIBLE
        waReadRow.view.visibility = if (canRead) View.GONE else View.VISIBLE
        autostartRow.view.visibility = if (transsion && !Prefs.autostartDone(this)) View.VISIBLE else View.GONE
        setupCard.visibility =
            if (listOf(overlayRow, batteryRow, autostartRow, waAutoRow, waReadRow).any { it.view.visibility == View.VISIBLE }) View.VISIBLE
            else View.GONE

        renderReminders()
        statReminders.value.text = Reminders.all(this).size.toString()
        statLearned.value.text = (Learned.phrases(this).size + Learned.aliases(this).size).toString()
        statMissed.value.text = Misses.all(this).size.toString()

        announceRow.view.visibility = if (canRead) View.VISIBLE else View.GONE
        (announceRow.view.tag as? View)?.visibility = announceRow.view.visibility
        val mode = WhatsappListener.mode(this)
        announceRow.subtitle.text = if (mode == WhatsappListener.Mode.SELECTED) {
            val ids = WhatsappListener.selectedIds(this)
            val names = if (ids.isEmpty()) emptyList()
            else runCatching { Contacts(this).all().filter { it.id in ids }.map { it.name } }.getOrDefault(emptyList())
            if (names.isEmpty()) "Kontak pilihan: belum dipilih" else "Hanya dari: " + names.joinToString(", ")
        } else mode.label
        announceRow.subtitle.visibility = View.VISIBLE
        quietRow.subtitle.text = if (quiet) "Aktif sampai $quietUntil · ketuk untuk matikan" else "Mati · ketuk untuk 1 jam"
        quietRow.subtitle.visibility = View.VISIBLE
        quietRow.setOn(quiet)
        val sleepOn = SleepHours.enabled(this)
        val span = "${SleepHours.clock(SleepHours.from(this))}–${SleepHours.clock(SleepHours.to(this))}"
        sleepRow.subtitle.text = when {
            SleepHours.active(this) -> "Sedang tidur ($span) · ketuk untuk bangunkan"
            sleepOn -> "$span · berhenti mendengarkan, hemat baterai"
            else -> "Mati · ketuk untuk atur"
        }
        sleepRow.subtitle.visibility = View.VISIBLE
        sleepRow.setOn(sleepOn)
        val devices = Driving.devices(this)
        driveRow.subtitle.text = when {
            Driving.active -> "Sedang aktif" + (Driving.device?.let { " · $it" } ?: "") + " · ketuk untuk atur"
            Driving.auto(this) -> "Otomatis saat " + (if (devices.isEmpty()) "Bluetooth audio tersambung" else devices.joinToString(", ") + " tersambung")
            else -> "Mati · semua pesan WA dibacakan saat nyetir"
        }
        driveRow.subtitle.visibility = View.VISIBLE
        driveRow.setOn(Driving.auto(this) || Driving.active)
        val habits = Habits.count(this)
        habitRow.subtitle.text = if (Habits.enabled(this)) "$habits kebiasaan tercatat · Firch menawarkan di jam yang biasa" else "Mati"
        habitRow.subtitle.visibility = View.VISIBLE
        habitRow.setOn(Habits.enabled(this))

        val learned = Learned.phrases(this).size + Learned.aliases(this).size
        learnedRow.subtitle.text = if (learned == 0) "Belum ada. Firch belajar sendiri saat kamu memperbaiki perintah"
        else "$learned kata/kalimat · ketuk untuk melihat atau menghapus"
        learnedRow.subtitle.visibility = View.VISIBLE

        val brainOn = Brain.enabled(this)
        val brainSize = Brain.installed(this)
        brainRow.subtitle.text = brainProgress ?: when {
            brainOn -> "Aktif · ${brainSize!!.label}. Firch berpikir sendiri saat perintah tidak dikenali"
            brainSize != null -> "Terpasang tapi mati · ketuk untuk menyalakan"
            else -> "Firch jadi AI sendiri: ngobrol & paham kalimat bebas. Gratis, tanpa internet setelah diunduh"
        }
        brainRow.subtitle.visibility = View.VISIBLE
        brainRow.setOn(brainOn)

        val missed = Misses.all(this).size
        missesRow.subtitle.text = if (missed == 0) "Belum ada. Yang gagal dipahami Firch muncul di sini"
        else "$missed kalimat · ketuk untuk mengajari artinya"
        missesRow.subtitle.visibility = View.VISIBLE

        val offOn = OfflineWake.enabled(this)
        offlineRow.subtitle.text = offlineProgress ?: when {
            offOn -> "Aktif (eksperimen) · tanpa internet & tanpa bip. Ucapkan \"Firch\""
            OfflineWake.isInstalled(this) -> "Mati · ketuk untuk menyalakan"
            else -> "Eksperimen · ketuk untuk mengunduh model (±40 MB, sekali saja)"
        }
        offlineRow.subtitle.visibility = View.VISIBLE
        offlineRow.setOn(offOn)

        if (!updating) {
            val newer = latest
            updateRow.subtitle.text = if (newer != null) "Versi baru v${newer.version} tersedia" else "Versi v${BuildConfig.VERSION_NAME} · ketuk untuk cek"
            updateRow.subtitle.visibility = View.VISIBLE
            updateRow.trailing.text = if (newer != null) "Perbarui" else ""
        }
    }

    /** Pilih siapa yang pesannya dibacakan; "Kontak pilihan saja" lanjut ke daftar kontak. */
    private fun chooseAnnounceMode() {
        val modes = WhatsappListener.Mode.values()
        val current = WhatsappListener.mode(this).ordinal
        dialog()
            .setTitle("Bacakan pesan WA dari")
            .setSingleChoiceItems(modes.map { it.label }.toTypedArray(), current) { dialog, which ->
                dialog.dismiss()
                if (modes[which] == WhatsappListener.Mode.SELECTED) chooseContacts()
                else {
                    WhatsappListener.setMode(this, modes[which])
                    render()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun chooseContacts() {
        val contacts = Contacts(this)
        if (!contacts.hasPermission) {
            toast("Firch butuh izin Kontak dulu")
            requestBasicPermissions()
            return
        }
        val selected = WhatsappListener.selectedIds(this).toMutableSet()
        // Yang sudah dipilih di atas, sisanya urut abjad.
        val all = contacts.all().sortedWith(compareBy({ it.id !in selected }, { it.name.lowercase() }))
        if (all.isEmpty()) {
            toast("Tidak ada kontak")
            return
        }
        val checked = BooleanArray(all.size) { all[it].id in selected }
        dialog()
            .setTitle("Pilih kontak")
            .setMultiChoiceItems(all.map { it.name }.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) selected += all[which].id else selected -= all[which].id
            }
            .setPositiveButton("Simpan") { _, _ ->
                if (selected.isEmpty()) {
                    toast("Belum ada kontak yang dipilih")
                    return@setPositiveButton
                }
                WhatsappListener.setSelectedIds(this, selected)
                WhatsappListener.setMode(this, WhatsappListener.Mode.SELECTED)
                toast("Hanya pesan dari kontak pilihan yang dibacakan")
                render()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun chooseDriving() {
        val auto = Driving.auto(this)
        val items = mutableListOf(
            if (auto) "Matikan otomatis" else "Nyalakan otomatis saat Bluetooth tersambung",
            "Pilih perangkat (mobil/headset)…",
            if (Driving.active) "Matikan mode berkendara sekarang" else "Nyalakan sekarang"
        )
        dialog().setTitle("Mode berkendara")
            .setItems(items.toTypedArray()) { _, i ->
                when (i) {
                    0 -> { Driving.setAuto(this, !auto); render() }
                    1 -> chooseDriveDevices()
                    2 -> { if (Driving.active) Driving.stop() else Driving.start(null); render() }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun chooseDriveDevices() {
        val seen = Driving.seen(this).toList()
        if (seen.isEmpty()) {
            dialog().setTitle("Belum ada perangkat")
                .setMessage("Sambungkan HP ke Bluetooth mobil atau headset sekali saat Firch menyala, lalu buka menu ini lagi.\n\nSelama belum dipilih, semua perangkat Bluetooth audio memicu mode berkendara.")
                .setPositiveButton("Oke", null).show()
            return
        }
        val chosen = Driving.devices(this)
        val checked = seen.map { it in chosen }.toBooleanArray()
        dialog().setTitle("Perangkat pemicu")
            .setMultiChoiceItems(seen.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Simpan") { _, _ ->
                Driving.setDevices(this, seen.filterIndexed { i, _ -> checked[i] }.toSet())
                render()
            }
            .setNeutralButton("Semua perangkat") { _, _ -> Driving.setDevices(this, emptySet()); render() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun chooseHabits() {
        val on = Habits.enabled(this)
        dialog().setTitle("Belajar kebiasaan")
            .setMessage(
                "Firch mencatat aplikasi dan musik yang kamu buka lewat suara, beserta jamnya. Kalau 3 hari atau lebih kamu " +
                    "melakukan hal yang sama di jam yang mirip, Firch menawarkannya saat kamu memanggilnya.\n\n" +
                    "Contoh: \"Good morning, sir. Mau buka ArchiveMusic seperti biasa?\"\n\nSemua tersimpan di HP saja."
            )
            .setPositiveButton(if (on) "Matikan" else "Nyalakan") { _, _ -> Habits.setEnabled(this, !on); render() }
            .setNeutralButton("Hapus catatan") { _, _ -> Habits.clear(this); render() }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun recheckSleep() {
        if (FirchService.running) runCatching {
            startService(Intent(this, FirchService::class.java).setAction(FirchService.ACTION_RECHECK_SLEEP))
        }
        render()
    }

    /** Jam tidur: nyalakan/matikan, ubah jam mulai & selesai, atau bangunkan Firch untuk malam ini. */
    private fun chooseSleep() {
        val on = SleepHours.enabled(this)
        val from = SleepHours.from(this)
        val to = SleepHours.to(this)
        val items = mutableListOf(
            if (on) "Matikan jam tidur" else "Nyalakan jam tidur",
            "Mulai tidur: ${SleepHours.clock(from)}",
            "Bangun: ${SleepHours.clock(to)}"
        )
        if (SleepHours.active(this)) items += "Bangunkan Firch sekarang"
        dialog().setTitle("Jam tidur Firch")
            .setItems(items.toTypedArray()) { _, i ->
                when (i) {
                    0 -> { SleepHours.setEnabled(this, !on); recheckSleep() }
                    1 -> android.app.TimePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, h, m ->
                        SleepHours.setFrom(this, h * 60 + m); recheckSleep()
                    }, from / 60, from % 60, true).show()
                    2 -> android.app.TimePickerDialog(this, android.R.style.Theme_DeviceDefault_Dialog_Alert, { _, h, m ->
                        SleepHours.setTo(this, h * 60 + m); recheckSleep()
                    }, to / 60, to % 60, true).show()
                    3 -> { SleepHours.wakeNow(this); recheckSleep() }
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    /** Laporan disalin ke clipboard dan bisa langsung dibagikan (WA, email, …). */
    private fun sendReport() {
        val text = Report.build(this)
        dialog().setTitle("Kirim laporan")
            .setMessage(
                "Laporan berisi versi Firch, izin, pengaturan, dan ${FirchBus.log.size} baris log terakhir.\n\n" +
                    "Log bisa memuat nama kontak dan isi pesan yang dibacakan. Periksa dulu sebelum dikirim.\n\n" +
                    "Tips: tekan ini tepat setelah Firch bermasalah."
            )
            .setPositiveButton("Salin & bagikan") { _, _ ->
                val cm = getSystemService(android.content.ClipboardManager::class.java)
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Laporan Firch", text))
                Toast.makeText(this, "Laporan disalin", Toast.LENGTH_SHORT).show()
                val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Laporan Firch v${BuildConfig.VERSION_NAME}")
                    .putExtra(Intent.EXTRA_TEXT, text)
                runCatching { startActivity(Intent.createChooser(share, "Kirim laporan lewat…")) }
            }
            .setNeutralButton("Lihat") { _, _ ->
                dialog().setTitle("Isi laporan").setMessage(text).setPositiveButton("Tutup", null).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private enum class Who { USER, FIRCH, SYSTEM }

    /** Log Firch sebagai gelembung chat: kamu di kanan, Firch di kiri, catatan sistem di tengah. */
    private fun renderChat() {
        chatList.removeAllViews()
        val all = FirchBus.log
        val shown = all.take(if (chatExpanded) 60 else 8).reversed()
        if (shown.isEmpty()) {
            chatList.addView(label("Belum ada percakapan. Aktifkan Firch lalu panggil \"Firch\".", 13f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(12), 0, dp(12))
            })
        }
        for (line in shown) {
            val time = line.substringBefore("  ")
            val text = line.substringAfter("  ")
            val userPrefixes = listOf("Perintah: ", "Lanjut: ", "Jawaban: ", "Terdengar: ")
            val (who, body) = when {
                text.startsWith("Firch: ") -> Who.FIRCH to text.removePrefix("Firch: ")
                userPrefixes.any { text.startsWith(it) } -> Who.USER to text.substringAfter(": ")
                else -> Who.SYSTEM to text
            }
            chatList.addView(bubble(time.take(5), body, who))
        }
        chatToggle.visibility = if (all.size > 8) View.VISIBLE else View.GONE
        chatToggle.text = if (chatExpanded) "Ringkas" else "Lihat semua (${all.size})"
    }

    private fun bubble(time: String, text: String, who: Who): View {
        if (who == Who.SYSTEM) {
            return label("$text · $time", 11.5f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(4), dp(12), dp(4))
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            }
        }
        val r = dpf(18)
        val small = dpf(5)
        val mine = who == Who.USER
        val shape = (if (mine) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.ACCENT, Ui.ACCENT2))
        else GradientDrawable().apply { setColor(Ui.FIRCH_BUBBLE) }).apply {
            cornerRadii = if (mine) floatArrayOf(r, r, r, r, small, small, r, r) else floatArrayOf(r, r, r, r, r, r, small, small)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = shape
            setPadding(dp(14), dp(9), dp(14), dp(7))
            addView(label(text, 14.5f, Color.WHITE).apply { maxWidth = (resources.displayMetrics.widthPixels * 0.62).toInt() })
            addView(label(time, 10.5f, if (mine) Color.argb(190, 255, 255, 255) else Ui.MUTED).apply {
                gravity = if (mine) Gravity.END else Gravity.START
                setPadding(0, dp(2), 0, 0)
            })
        }
        return LinearLayout(this).apply {
            gravity = if (mine) Gravity.END else Gravity.START
            setPadding(0, dp(4), 0, dp(4))
            addView(content, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
    }

    private fun renderReminders() {
        reminderList.removeAllViews()
        val items = Reminders.all(this)
        if (items.isEmpty()) {
            reminderList.addView(label("Belum ada. Coba bilang: \"ingatkan aku minum obat jam 8\".", 13f, Ui.MUTED).apply {
                setPadding(0, dp(6), 0, dp(6))
            })
            return
        }
        items.forEachIndexed { i, item ->
            if (i > 0) reminderList.addView(divider())
            val r = row("⏰", item.text.replaceFirstChar { it.uppercase() }, whenText(item.at), trailing = "✕") {
                Reminders.remove(this, item.id)
                toast("Pengingat dihapus")
            }
            r.trailing.setTextColor(Ui.DANGER)
            reminderList.addView(r.view)
        }
    }

    private fun clock(at: Long) = SimpleDateFormat("HH:mm", Locale.US).format(Date(at))

    private fun whenText(at: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = at }
        val today = Calendar.getInstance()
        val days = c.get(Calendar.DAY_OF_YEAR) - today.get(Calendar.DAY_OF_YEAR) +
            365 * (c.get(Calendar.YEAR) - today.get(Calendar.YEAR))
        val day = when (days) {
            0 -> "Hari ini"
            1 -> "Besok"
            else -> SimpleDateFormat("EEE, d MMM", Locale("id", "ID")).format(Date(at))
        }
        return "$day, ${clock(at)}"
    }

    // ---- Yang dipelajari ----

    private fun showLearned() {
        val items = Learned.phrases(this).values.map { true to it } + Learned.aliases(this).values.map { false to it }
        if (items.isEmpty()) {
            dialog()
                .setTitle("Yang dipelajari Firch")
                .setMessage(
                    "Belum ada.\n\nCaranya otomatis: kalau Firch gagal paham lalu kamu mengulang dengan kata lain " +
                        "(atau bilang \"bukan, maksudku …\"), Firch mengingatnya. Lain kali Firch bertanya \"Did you mean …?\" " +
                        "dulu; jawab \"ya\" supaya Firch yakin, \"tidak\" supaya dilupakan."
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val labels = items.map { (phrase, e) ->
            "\"${e.from}\" → \"${e.to}\"" + (if (phrase) "" else "  (kata)") + if (e.sure) "  ✓" else "  · belum yakin"
        }.toTypedArray()
        dialog()
            .setTitle("Yang dipelajari Firch (ketuk untuk menghapus)")
            .setItems(labels) { _, which ->
                val (phrase, e) = items[which]
                Learned.remove(this, phrase, e.from)
                toast("Dilupakan: \"${e.from}\"")
                render()
            }
            .setNeutralButton("Hapus semua") { _, _ ->
                Learned.clear(this)
                render()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    // ---- Otak AI offline ----

    private fun onBrainClicked() {
        if (brainProgress != null) return
        when {
            Brain.enabled(this) -> dialog()
                .setTitle("Otak AI offline")
                .setMessage("Model: ${Brain.installed(this)!!.label}")
                .setPositiveButton("Matikan") { _, _ ->
                    Brain.setOn(this, false)
                    Thread { Brain.unload() }.start()
                    toast("Otak AI dimatikan")
                    render()
                }
                .setNeutralButton("Ganti model") { _, _ -> chooseBrain() }
                .setNegativeButton("Hapus model") { _, _ ->
                    Thread { Brain.remove(this) }.start()
                    toast("Model AI dihapus")
                    root.postDelayed({ render() }, 300)
                }
                .show()
            Brain.installed(this) != null -> {
                Brain.setOn(this, true)
                toast("Otak AI dinyalakan")
                render()
            }
            else -> chooseBrain()
        }
    }

    private fun chooseBrain() {
        val sizes = Brain.Size.values()
        dialog()
            .setTitle("Pilih otak AI (sekali unduh, pakai Wi-Fi)")
            .setItems(sizes.map { it.label }.toTypedArray()) { _, which -> confirmBrain(sizes[which]) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirmBrain(size: Brain.Size) {
        dialog()
            .setTitle(size.label)
            .setMessage(
                "Firch akan mengunduh model bahasa Qwen2.5 (gratis, lisensi Apache 2.0) sekitar ${size.approxMb} MB. " +
                    "Setelah itu AI berjalan langsung di HP: tanpa internet, tanpa layanan AI berbayar.\n\n" +
                    "• Perintah biasa tetap dikerjakan cepat seperti sekarang.\n" +
                    "• Kalau kalimatmu tidak dikenali, Firch berpikir sendiri (beberapa detik): memilih perintah yang cocok atau menjawab/ngobrol.\n" +
                    "• Yang berhasil dipahami AI ikut dipelajari, jadi lain kali lebih cepat.\n\n" +
                    "\"Cepat\" lebih ringan; \"Pintar\" lebih paham tapi lebih lambat dan butuh RAM lebih besar. " +
                    "Kalau unduhan terputus, ketuk lagi untuk melanjutkan."
            )
            .setPositiveButton("Unduh") { _, _ -> downloadBrain(size) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun downloadBrain(size: Brain.Size) {
        brainProgress = "Mengunduh…"
        render()
        Thread {
            val result = runCatching {
                Brain.download(this, size) { pct ->
                    runOnUiThread {
                        brainProgress = if (pct >= 0) "Mengunduh… $pct% (jangan tutup Firch)" else "Mengunduh…"
                        render()
                    }
                }
            }
            runOnUiThread {
                brainProgress = null
                result.onSuccess { toast("Otak AI terpasang dan aktif") }
                    .onFailure { toast("Gagal mengunduh: ${it.message}") }
                render()
            }
        }.start()
    }

    // ---- Kalimat yang belum dipahami ----

    private fun showMisses() {
        val items = Misses.all(this)
        if (items.isEmpty()) {
            dialog()
                .setTitle("Kalimat yang belum dipahami")
                .setMessage("Belum ada. Kalimat yang tidak dipahami Firch dicatat di sini, lalu kamu bisa mengajari artinya.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        dialog()
            .setTitle("Ketuk untuk mengajari Firch")
            .setItems(items.map { "\"$it\"" }.toTypedArray()) { _, which -> teach(items[which]) }
            .setPositiveButton("Bagikan") { _, _ ->
                val text = "Kalimat yang belum dipahami Firch:\n" + items.joinToString("\n") { "- $it" }
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Bagikan"))
            }
            .setNeutralButton("Hapus semua") { _, _ ->
                Misses.clear(this)
                render()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    /** "matiin lampu hp" artinya "matikan senter": langsung diingat sebagai yakin. */
    private fun teach(sentence: String) {
        val input = android.widget.EditText(this).apply {
            hint = "mis. buka whatsapp / telpon sayang"
            setSingleLine()
        }
        val box = android.widget.FrameLayout(this).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        dialog()
            .setTitle("\"$sentence\" artinya…")
            .setMessage("Tulis perintah yang dimengerti Firch.")
            .setView(box)
            .setPositiveButton("Ajari") { _, _ ->
                val meaning = Phrases.simplify(WakeWord.normalize(input.text.toString()))
                if (meaning.isBlank()) return@setPositiveButton
                Learned.learn(this, sentence, meaning)
                Learned.confirm(this, listOf(true to sentence))
                Misses.remove(this, sentence)
                toast("Firch ingat: \"$sentence\" → \"$meaning\"")
                render()
            }
            .setNeutralButton("Hapus") { _, _ ->
                Misses.remove(this, sentence)
                render()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---- Deteksi offline ----

    private fun onOfflineClicked() {
        if (offlineProgress != null) return
        when {
            OfflineWake.enabled(this) -> {
                OfflineWake.setOn(this, false)
                afterOfflineChange("Deteksi offline dimatikan")
            }
            OfflineWake.isInstalled(this) -> {
                OfflineWake.setOn(this, true)
                afterOfflineChange("Deteksi offline dinyalakan")
            }
            else -> dialog()
                .setTitle("Deteksi offline (eksperimen)")
                .setMessage(
                    "Firch akan mengunduh model suara gratis Vosk (±40 MB, sebaiknya pakai Wi-Fi). Setelah itu, saat menunggu " +
                        "panggilan Firch tidak memakai internet dan tidak berbunyi bip.\n\nUcapkan \"Firch\" (sapaan seperti \"Hello\" boleh dipakai, boleh juga tidak). " +
                        "Perintah setelahnya tetap dikenali Google. Kalau sering salah dengar, matikan lagi di sini."
                )
                .setPositiveButton("Unduh") { _, _ -> downloadOfflineModel() }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun downloadOfflineModel() {
        offlineProgress = "Mengunduh…"
        render()
        Thread {
            val result = runCatching {
                OfflineWake.download(this) { pct ->
                    runOnUiThread {
                        offlineProgress = if (pct >= 100) "Memasang…" else if (pct >= 0) "Mengunduh… $pct%" else "Mengunduh…"
                        render()
                    }
                }
            }
            runOnUiThread {
                offlineProgress = null
                result.onSuccess {
                    OfflineWake.setOn(this, true)
                    afterOfflineChange("Model terpasang, deteksi offline dinyalakan")
                }.onFailure {
                    toast("Gagal mengunduh: ${it.message}")
                    render()
                }
            }
        }.start()
    }

    /** Perubahan berlaku setelah Firch dinyalakan ulang. */
    private fun afterOfflineChange(message: String) {
        if (FirchService.running) {
            stopFirch()
            root.postDelayed({ startFirch() }, 800)
            toast("$message. Firch dinyalakan ulang.")
        } else toast(message)
        render()
    }

    // ---- Pembaruan ----

    private fun onUpdateClicked() {
        if (updating) return
        val newer = latest
        if (newer == null) checkForUpdate(silent = false) else downloadAndInstall(newer)
    }

    private fun checkForUpdate(silent: Boolean) {
        if (!Updater.configured) {
            if (!silent) toast("Alamat pembaruan belum diatur. Rilis Firch lewat release.ps1 dulu.")
            return
        }
        setUpdating("Memeriksa pembaruan…")
        Thread {
            val result = runCatching { Updater.fetchLatest() }
            runOnUiThread {
                updating = false
                result.onSuccess { release ->
                    latest = release.takeIf { Updater.isNewer(it.version) }
                    if (!silent && latest == null) toast("Firch sudah versi terbaru (v${BuildConfig.VERSION_NAME})")
                    if (latest != null) toast("Ada pembaruan: v${release.version}")
                }.onFailure {
                    if (!silent) toast("Gagal cek pembaruan: ${it.message}")
                }
                render()
            }
        }.start()
    }

    private fun downloadAndInstall(release: Updater.Release) {
        if (!packageManager.canRequestPackageInstalls()) {
            toast("Izinkan Firch memasang aplikasi, lalu tekan tombol pembaruan lagi")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        setUpdating("Mengunduh v${release.version}…")
        Thread {
            val result = runCatching {
                val apk = Updater.download(this, release) { percent ->
                    if (percent >= 0) runOnUiThread { updateRow.subtitle.text = "Mengunduh v${release.version}… $percent%" }
                }
                runOnUiThread { updateRow.subtitle.text = "Memasang…" }
                Updater.install(this, apk)
            }
            runOnUiThread {
                updating = false
                result.onFailure { toast("Pembaruan gagal: ${it.message}") }
                render()
            }
        }.start()
    }

    private fun handleInstallStatus(intent: Intent?) {
        if (intent?.action != Updater.ACTION_INSTALL_STATUS) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> toast("Firch berhasil diperbarui")
            else -> toast("Pembaruan gagal: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "dibatalkan"))
        }
    }

    private fun setUpdating(text: String) {
        updating = true
        updateRow.subtitle.text = text
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun startFirch() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestBasicPermissions()
            Toast.makeText(this, "Firch butuh izin mikrofon", Toast.LENGTH_SHORT).show()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "HP ini tidak punya layanan pengenal suara (pasang aplikasi Google)", Toast.LENGTH_LONG).show()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Tanpa izin \"tampil di atas aplikasi lain\", Firch tidak bisa membuka aplikasi", Toast.LENGTH_LONG).show()
        }
        startForegroundService(Intent(this, FirchService::class.java))
        root.postDelayed({ render() }, 300)
    }

    private fun stopFirch() {
        startService(Intent(this, FirchService::class.java).setAction(FirchService.ACTION_STOP))
        root.postDelayed({ render() }, 300)
    }

    private fun requestBasicPermissions() {
        val wanted = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.ANSWER_PHONE_CALLS
        )
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

}
