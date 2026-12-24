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
        root.addView(chatCard())
        setupCard = setupCard()
        root.addView(setupCard)
        root.addView(remindersCard())
        root.addView(settingsCard())
        root.addView(examplesCard())

        setContentView(ScrollView(this).apply {
            background = background()
            isFillViewport = true
            addView(root)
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
        super.onPause()
    }

    // ---- Bagian layar ----

    private fun header() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            addView(label("FIRCH", 28f, Ui.ACCENT).apply {
                typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
                letterSpacing = 0.25f
            })
            addView(label(greetingLine(), 13f, Ui.MUTED))
        })
        addView(label("v${BuildConfig.VERSION_NAME}", 12f, Ui.MUTED, bold = true).apply {
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = Ui.round(Ui.CARD, dpf(50), Ui.CARD_STROKE, dp(1))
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
        val size = dp(168)
        ring = View(this).apply {
            background = Ui.oval(Color.TRANSPARENT, Ui.ACCENT, dp(3))
            alpha = 0f
        }
        powerIcon = label("🎙", 46f).apply { gravity = Gravity.CENTER }
        powerHint = label("", 13f, Color.WHITE, bold = true).apply { gravity = Gravity.CENTER }
        powerCircle = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(powerIcon)
            addView(powerHint)
            isClickable = true
            setOnClickListener { if (FirchService.running) stopFirch() else startFirch() }
            elevation = dpf(10)
        }
        power = FrameLayout(this).apply {
            addView(ring, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            addView(powerCircle, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
            layoutParams = LinearLayout.LayoutParams(dp(230), dp(230)).apply { gravity = Gravity.CENTER_HORIZONTAL }
        }
        statusPill = pill("", Ui.TEXT, Ui.CARD)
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
            setPadding(0, dp(10), 0, dp(4))
            addView(power)
            addView(statusPill, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(quietChip, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        }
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

    private fun settingsCard() = card("Pengaturan").apply {
        addView(row("💞", "Nama panggilan kontak", "\"babe\" → Sayang, \"mama\" → Ibu, …") {
            startActivity(Intent(this@MainActivity, NicknamesActivity::class.java))
        }.view)
        addView(row("⚡", "Rutinitas", "Satu kalimat, banyak aksi: \"mode tidur\", \"aku berangkat\", …") {
            startActivity(Intent(this@MainActivity, RoutinesActivity::class.java))
        }.view)
        brainRow = row("🤖", "Otak AI offline", "", trailing = "") { onBrainClicked() }
        addView(brainRow.view)
        learnedRow = row("🧠", "Yang dipelajari Firch", "") { showLearned() }
        addView(learnedRow.view)
        missesRow = row("❓", "Kalimat yang belum dipahami", "") { showMisses() }
        addView(missesRow.view)
        announceRow = row("🔔", "Pesan WA yang dibacakan", "", trailing = "Ganti") { chooseAnnounceMode() }
        addView(announceRow.view)
        quietRow = row("🌙", "Jangan ganggu", "", trailing = "") {
            if (Prefs.isQuiet(this@MainActivity)) Prefs.setQuietUntil(this@MainActivity, 0L)
            else Prefs.setQuietUntil(this@MainActivity, System.currentTimeMillis() + 60 * 60_000L)
            render()
        }
        addView(quietRow.view)
        addView(row("🗣", "Suara Firch", "Pilih suara yang lebih natural") {
            val tts = Intent("com.android.settings.TTS_SETTINGS")
            runCatching { startActivity(tts) }.onFailure { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }.view)
        if (transsion) addView(row("🚀", "Auto-start & kunci di Recent apps", "Kalau Firch sering mati sendiri") { openAutostart() }.view)
        offlineRow = row("📴", "Deteksi \"Firch\" offline", "", trailing = "") { onOfflineClicked() }
        addView(offlineRow.view)
        updateRow = row("⬇", "Pembaruan", "", trailing = "") { onUpdateClicked() }
        addView(updateRow.view)
    }

    private fun examplesCard() = card("Coba bilang").apply {
        val examples = listOf(
            "Firch, buka WhatsApp",
            "Buka YouTube lalu cari lagu Tulus",
            "Klik subscribe / scroll ke bawah",
            "Ketik halo, lalu tekan kirim",
            "Baca layar",
            "Telpon sayang di WA",
            "Buka chat sayang",
            "Kirim pesan aku kangen (ke chat yang terbuka)",
            "Putar lagu Tulus di Spotify",
            "Ingatkan aku minum obat jam 8",
            "Ingetin aku angkat jemuran 30 menit lagi",
            "Jangan ganggu sejam",
            "Mode tidur (rutinitas)",
            "Firch, di mana kamu?",
            "Kunci HP / screenshot",
            "Ada pesan dari sayang?",
            "Alarm jam 6 pagi",
            "Berapa 25 persen dari 80 ribu?",
            "Berapa hari lagi tanggal 17 Agustus?",
            "Siapa itu BJ Habibie? (Wikipedia)",
            "Terlalu terang / lebih keras lagi",
            "Ulangi / sekali lagi",
            "Aku bosen nih / kenapa langit biru? (otak AI)",
            "Remind me to call mom in 10 minutes",
            "What time is it?"
        )
        examples.forEach { ex ->
            addView(label("“$ex”", 14f, Ui.TEXT).apply { setPadding(0, dp(5), 0, dp(5)) })
        }
        addView(label("Setelah membuka chat seseorang, cukup bilang \"kirim pesan …\" tanpa menyebut namanya lagi.", 12f, Ui.MUTED).apply {
            setPadding(0, dp(8), 0, 0)
        })
    }

    // ---- Isi layar ----

    private fun render() {
        val running = FirchService.running
        val status = FirchBus.status

        // Tombol bulat besar.
        powerCircle.background = Ui.ripple(
            if (running) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.ACCENT, Ui.ACCENT2)).apply {
                shape = GradientDrawable.OVAL
            } else Ui.oval(Ui.CARD, Ui.CARD_STROKE, dp(2)),
            Ui.oval(Color.WHITE)
        )
        powerIcon.alpha = if (running) 1f else 0.55f
        powerHint.text = if (running) "Ketuk untuk matikan" else "Ketuk untuk aktifkan"
        powerHint.setTextColor(if (running) Color.WHITE else Ui.MUTED)
        if (running && pulse == null) {
            pulse = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1800
                repeatCount = ValueAnimator.INFINITE
                addUpdateListener {
                    val f = it.animatedValue as Float
                    ring.scaleX = 1f + 0.32f * f
                    ring.scaleY = 1f + 0.32f * f
                    ring.alpha = 0.8f * (1f - f)
                }
                start()
            }
        } else if (!running) {
            pulse?.cancel()
            pulse = null
            ring.alpha = 0f
        }

        val dot = when {
            !running -> Ui.MUTED
            status.startsWith("Mendengarkan") || status.startsWith("Menunggu jawaban") -> Ui.GOOD
            status.startsWith("Tidak ada internet") -> Ui.DANGER
            else -> Ui.ACCENT
        }
        statusPill.text = "●  " + (if (running) status else "Firch sedang mati")
        statusPill.setTextColor(dot)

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

        announceRow.view.visibility = if (canRead) View.VISIBLE else View.GONE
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
        quietRow.trailing.text = if (quiet) "ON" else "OFF"
        quietRow.trailing.setTextColor(if (quiet) Ui.WARN else Ui.MUTED)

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
        brainRow.trailing.text = if (brainOn) "ON" else "OFF"
        brainRow.trailing.setTextColor(if (brainOn) Ui.GOOD else Ui.MUTED)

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
        offlineRow.trailing.text = if (offOn) "ON" else "OFF"
        offlineRow.trailing.setTextColor(if (offOn) Ui.GOOD else Ui.MUTED)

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
        android.app.AlertDialog.Builder(this)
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
        android.app.AlertDialog.Builder(this)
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
            android.app.AlertDialog.Builder(this)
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
        android.app.AlertDialog.Builder(this)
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
            Brain.enabled(this) -> android.app.AlertDialog.Builder(this)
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
        android.app.AlertDialog.Builder(this)
            .setTitle("Pilih otak AI (sekali unduh, pakai Wi-Fi)")
            .setItems(sizes.map { it.label }.toTypedArray()) { _, which -> confirmBrain(sizes[which]) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirmBrain(size: Brain.Size) {
        android.app.AlertDialog.Builder(this)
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
            android.app.AlertDialog.Builder(this)
                .setTitle("Kalimat yang belum dipahami")
                .setMessage("Belum ada. Kalimat yang tidak dipahami Firch dicatat di sini, lalu kamu bisa mengajari artinya.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        android.app.AlertDialog.Builder(this)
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
        android.app.AlertDialog.Builder(this)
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
            else -> android.app.AlertDialog.Builder(this)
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
