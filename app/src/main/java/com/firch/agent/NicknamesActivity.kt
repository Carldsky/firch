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

/** Daftar nama panggilan kontak ("babe" → "Sayang❤️"): tambah, ubah, dan hapus. */
class NicknamesActivity : Activity() {

    private lateinit var contacts: Contacts
    private lateinit var list: LinearLayout
    private val accent = Color.parseColor("#38C6F4")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Nama panggilan"
        contacts = Contacts(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            setBackgroundColor(Color.parseColor("#0B1622"))
        }
        root.addView(TextView(this).apply {
            text = "NAMA PANGGILAN"
            textSize = 22f
            setTextColor(accent)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = "Contoh: \"babe\" untuk kontak Sayang, lalu bilang \"Hello Firch, call my babe on WhatsApp\"."
            setTextColor(Color.parseColor("#8FA3B8"))
            textSize = 13f
            setPadding(0, dp(8), 0, dp(12))
        })
        root.addView(Button(this).apply {
            text = "+ Tambah nama panggilan"
            setOnClickListener { showForm(null) }
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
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
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(4), dp(10))
            setBackgroundColor(Color.parseColor("#13263A"))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        }
        row.addView(TextView(this).apply {
            text = "${entry.nickname}\n→ " + if (entry.found) entry.contactName else "${entry.contactName} (kontak tidak ditemukan)"
            textSize = 16f
            setTextColor(if (entry.found) Color.WHITE else Color.parseColor("#F4A338"))
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(Button(this).apply {
            text = "Ubah"
            setOnClickListener { showForm(entry) }
        })
        row.addView(Button(this).apply {
            text = "Hapus"
            setOnClickListener {
                AlertDialog.Builder(this@NicknamesActivity)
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
        AlertDialog.Builder(this)
            .setTitle(if (entry == null) "Tambah nama panggilan" else "Ubah nama panggilan")
            .setView(form)
            .setPositiveButton("Simpan") { _, _ ->
                val nick = Contacts.normalize(nickField.text.toString())
                val contact = contacts.findByName(nameField.text.toString())
                when {
                    nick.isEmpty() -> toast("Nama panggilan masih kosong")
                    contact == null -> AlertDialog.Builder(this)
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

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Color.parseColor("#8FA3B8"))
        setPadding(0, dp(16), 0, 0)
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
