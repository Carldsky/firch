package com.firch.agent

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.firch.agent.Ui.background
import com.firch.agent.Ui.card
import com.firch.agent.Ui.dpf
import com.firch.agent.Ui.label
import com.firch.agent.Ui.primaryButton
import com.firch.agent.Ui.styleWindow

/** Daftar nama panggilan kontak ("babe" → "Sayang❤️"): tambah, ubah, dan hapus. */
class NicknamesActivity : Activity() {

    private lateinit var contacts: Contacts
    private lateinit var list: LinearLayout
    private val accent = Color.parseColor("#38C6F4")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Nama panggilan"
        styleWindow()
        contacts = Contacts(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(28), dp(18), dp(18))
            background = background()
        }
        root.addView(label("‹  Kembali", 14f, Ui.MUTED, bold = true).apply {
            setPadding(0, 0, 0, dp(10))
            setOnClickListener { finish() }
        })
        root.addView(label("Nama panggilan", 26f, Ui.TEXT).apply {
            typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        })
        root.addView(label(
            "Contoh: \"babe\" untuk kontak Sayang, lalu bilang \"Firch, call my babe on WhatsApp\". " +
                "Pesan WA dari kontak di sini juga dibacakan.", 13f, Ui.MUTED
        ).apply { setPadding(0, dp(6), 0, dp(14)) })
        root.addView(primaryButton("+  Tambah nama panggilan") { showForm(null) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (!contacts.hasPermission) requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 1)
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        if (!contacts.hasPermission) {
            list.addView(note("Firch butuh izin Kontak. Izinkan dulu, lalu buka halaman ini lagi."))
            return
        }
        val entries = contacts.nicknameEntries()
        if (entries.isEmpty()) {
            list.addView(note("Belum ada nama panggilan. Tekan \"+ Tambah nama panggilan\"."))
            return
        }
        for (entry in entries) list.addView(row(entry))
    }

    private fun row(entry: Contacts.NicknameEntry): LinearLayout {
        val row = card().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10)
        }
        row.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(entry.nickname, 17f, Ui.TEXT, bold = true))
            addView(label(
                "→ " + if (entry.found) entry.contactName else "${entry.contactName} (kontak tidak ditemukan)",
                13.5f, if (entry.found) Ui.ACCENT else Ui.WARN
            ))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(action("Ubah", Ui.ACCENT) { showForm(entry) })
        row.addView(action("Hapus", Ui.DANGER) {
            run {
                AlertDialog.Builder(this@NicknamesActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage("Hapus nama panggilan \"${entry.nickname}\"?")
                    .setPositiveButton("Hapus") { _, _ ->
                        contacts.removeNickname(entry.nickname)
                        refresh()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
        })
        return row
    }

    /** Form tambah (entry = null) atau ubah. */
    private fun showForm(entry: Contacts.NicknameEntry?) {
        val nickField = EditText(this).apply {
            hint = "Nama panggilan (mis. babe)"
            setText(entry?.nickname ?: "")
        }
        val nameField = EditText(this).apply {
            hint = "Nama di Kontak (mis. Sayang)"
            setText(entry?.contactName ?: "")
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(nickField)
            addView(nameField)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (entry == null) "Tambah nama panggilan" else "Ubah nama panggilan")
            .setView(form)
            .setPositiveButton("Simpan") { _, _ ->
                val nick = Contacts.normalize(nickField.text.toString())
                val contact = contacts.findByName(nameField.text.toString())
                when {
                    nick.isEmpty() -> toast("Nama panggilan masih kosong")
                    contact == null -> AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Kontak \"${nameField.text}\" tidak ditemukan")
                        .setMessage(
                            contacts.diagnose(nameField.text.toString()) + ".\n\n" +
                                "Firch hanya bisa membaca kontak di aplikasi Kontak HP. Kontak yang disimpan " +
                                "\"hanya di WhatsApp\" tidak terlihat oleh Firch."
                        )
                        .setPositiveButton("OK", null)
                        .show()
                    else -> {
                        if (entry != null && entry.nickname != nick) contacts.removeNickname(entry.nickname)
                        contacts.setNickname(nick, contact)
                        toast("\"$nick\" sekarang berarti ${contact.name}")
                    }
                }
                refresh()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun action(text: String, color: Int, onClick: () -> Unit) = label(text, 13.5f, color, bold = true).apply {
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = Ui.ripple(null, Ui.round(Color.WHITE, dpf(12)))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun note(text: String) = label(text, 13.5f, Ui.MUTED).apply {
        setPadding(0, dp(16), 0, 0)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
