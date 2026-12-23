package com.firch.agent

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Layar kendali Firch: nyalakan/matikan, berikan izin, dan lihat apa yang didengar. */
class MainActivity : Activity() {

    private lateinit var statusView: TextView
    private lateinit var toggleButton: Button
    private lateinit var overlayButton: Button
    private lateinit var batteryButton: Button
    private lateinit var updateButton: Button
    private var latest: Updater.Release? = null
    private var updating = false
    private lateinit var logView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(20)
        val accent = Color.parseColor("#38C6F4")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            setBackgroundColor(Color.parseColor("#0B1622"))
        }
        root.addView(TextView(this).apply {
            text = "FIRCH"
            textSize = 36f
            setTextColor(accent)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.3f
            gravity = Gravity.CENTER
        })
        statusView = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(20))
        }
        root.addView(statusView)

        toggleButton = button { if (FirchService.running) stopFirch() else startFirch() }
        overlayButton = button {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }.apply { text = "Izinkan membuka aplikasi lain" }
        batteryButton = button {
            @Suppress("BatteryLife")
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }.apply { text = "Jangan dihentikan penghemat baterai" }
        root.addView(toggleButton)
        root.addView(overlayButton)
        root.addView(batteryButton)
        root.addView(button { showNicknames() }.apply { text = "Nama panggilan kontak" })
        updateButton = button { onUpdateClicked() }
        root.addView(updateButton)

        root.addView(TextView(this).apply {
            text = "Contoh: \"Hello Firch\" → \"Yes sir, can I help you?\" → \"buka YouTube\", \"jam berapa\", " +
                "\"nyalakan senter\", \"telpon ayang di WA\", \"alarm jam 6 pagi\", \"baterai\", \"cari resep nasi goreng\", \"berhenti\"."
            setTextColor(Color.parseColor("#8FA3B8"))
            textSize = 13f
            setPadding(0, dp(16), 0, dp(8))
        })
        logView = TextView(this).apply {
            setTextColor(Color.parseColor("#C9D6E3"))
            typeface = Typeface.MONOSPACE
            textSize = 12f
        }
        root.addView(ScrollView(this).apply { addView(logView) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        requestBasicPermissions()
        checkForUpdate(silent = true)
        handleInstallStatus(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleInstallStatus(intent)
    }

    override fun onResume() {
        super.onResume()
        FirchBus.listener = { render() }
        render()
    }

    override fun onPause() {
        FirchBus.listener = null
        super.onPause()
    }

    private fun render() {
        statusView.text = FirchBus.status
        toggleButton.text = if (FirchService.running) "Matikan Firch" else "Aktifkan Firch"
        overlayButton.visibility = if (Settings.canDrawOverlays(this)) android.view.View.GONE else android.view.View.VISIBLE
        val pm = getSystemService(PowerManager::class.java)
        batteryButton.visibility =
            if (pm.isIgnoringBatteryOptimizations(packageName)) android.view.View.GONE else android.view.View.VISIBLE
        logView.text = FirchBus.log.joinToString("\n")
        if (!updating) {
            val newer = latest
            updateButton.text = if (newer != null) "Perbarui ke v${newer.version}"
            else "Cek pembaruan (v${BuildConfig.VERSION_NAME})"
        }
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
                    if (percent >= 0) runOnUiThread { updateButton.text = "Mengunduh v${release.version}… $percent%" }
                }
                runOnUiThread { updateButton.text = "Memasang…" }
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

    // ---- Nama panggilan kontak ("babe" → "Ayng❤️") ----

    private fun showNicknames() {
        val contacts = Contacts(this)
        if (!contacts.hasPermission) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 2)
            toast("Firch butuh izin Kontak untuk nama panggilan")
            return
        }
        val entries = contacts.nicknames().entries.sortedBy { it.key }
        val builder = AlertDialog.Builder(this)
            .setTitle("Nama panggilan kontak")
            .setPositiveButton("Tambah") { _, _ -> addNickname(contacts) }
            .setNegativeButton("Tutup", null)
        if (entries.isEmpty()) {
            builder.setMessage("Belum ada. Contoh: \"babe\" untuk kontak \"Ayng\", lalu bilang \"Hello Firch, call my babe on WhatsApp\".")
        } else {
            builder.setItems(entries.map { "${it.key}  →  ${it.value}" }.toTypedArray()) { _, i ->
                val nick = entries[i].key
                AlertDialog.Builder(this)
                    .setMessage("Hapus nama panggilan \"$nick\"?")
                    .setPositiveButton("Hapus") { _, _ -> contacts.removeNickname(nick); showNicknames() }
                    .setNegativeButton("Batal") { _, _ -> showNicknames() }
                    .show()
            }
        }
        builder.show()
    }

    private fun addNickname(contacts: Contacts) {
        val nickField = EditText(this).apply { hint = "Nama panggilan (mis. babe)" }
        val nameField = EditText(this).apply { hint = "Nama di Kontak (mis. Ayng)" }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(nickField)
            addView(nameField)
        }
        AlertDialog.Builder(this)
            .setTitle("Tambah nama panggilan")
            .setView(form)
            .setPositiveButton("Simpan") { _, _ ->
                val nick = Contacts.normalize(nickField.text.toString())
                val contact = contacts.findByName(nameField.text.toString())
                when {
                    nick.isEmpty() -> toast("Nama panggilan masih kosong")
                    contact == null -> toast("Kontak \"${nameField.text}\" tidak ditemukan")
                    else -> {
                        contacts.setNickname(nick, contact.name)
                        toast("\"$nick\" sekarang berarti ${contact.name}")
                    }
                }
                showNicknames()
            }
            .setNegativeButton("Batal") { _, _ -> showNicknames() }
            .show()
    }

    private fun setUpdating(text: String) {
        updating = true
        updateButton.text = text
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
        statusView.postDelayed({ render() }, 300)
    }

    private fun stopFirch() {
        startService(Intent(this, FirchService::class.java).setAction(FirchService.ACTION_STOP))
        statusView.postDelayed({ render() }, 300)
    }

    private fun requestBasicPermissions() {
        val wanted = mutableListOf(
            Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 33) wanted += Manifest.permission.POST_NOTIFICATIONS
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    private fun button(onClick: () -> Unit) = Button(this).apply {
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
