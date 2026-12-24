package com.firch.agent

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.firch.agent.Ui.background
import com.firch.agent.Ui.card
import com.firch.agent.Ui.dp
import com.firch.agent.Ui.dpf
import com.firch.agent.Ui.label
import com.firch.agent.Ui.primaryButton
import com.firch.agent.Ui.styleWindow

/** Daftar rutinitas: nama yang diucapkan + langkah-langkahnya (satu perintah per baris). */
class RoutinesActivity : Activity() {

    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        styleWindow()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(28), dp(18), dp(18))
            background = background()
        }
        root.addView(label("‹  Kembali", 14f, Ui.MUTED, bold = true).apply {
            setPadding(0, 0, 0, dp(10))
            setOnClickListener { finish() }
        })
        root.addView(label("Rutinitas", 26f, Ui.TEXT).apply { typeface = Typeface.create("sans-serif-black", Typeface.NORMAL) })
        root.addView(label(
            "Ucapkan namanya, misalnya \"Firch, mode tidur\". Firch bertanya sekali, lalu menjalankan semua langkahnya. " +
                "Tiap langkah ditulis seperti perintah biasa.", 13f, Ui.MUTED
        ).apply { setPadding(0, dp(6), 0, dp(14)) })
        root.addView(primaryButton("+  Buat rutinitas") { showForm(null) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(4) })
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val items = Routines.all(this)
        if (items.isEmpty()) {
            list.addView(label("Belum ada rutinitas.", 13.5f, Ui.MUTED).apply { setPadding(0, dp(16), 0, 0) })
            return
        }
        for (r in items) {
            val c = card().apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10)
            }
            c.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(label("\"${r.name}\"", 17f, Ui.TEXT, bold = true))
                addView(label(r.steps.joinToString("\n") { "•  $it" }, 13.5f, Ui.ACCENT).apply { setPadding(0, dp(4), 0, 0) })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            c.addView(action("Ubah", Ui.ACCENT) { showForm(r) })
            c.addView(action("Hapus", Ui.DANGER) {
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setMessage("Hapus rutinitas \"${r.name}\"?")
                    .setPositiveButton("Hapus") { _, _ ->
                        Routines.remove(this, r.name)
                        refresh()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            })
            list.addView(c)
        }
    }

    private fun showForm(existing: Routines.Routine?) {
        val nameField = EditText(this).apply {
            hint = "Nama yang diucapkan (mis. mode tidur)"
            setText(existing?.name ?: "")
        }
        val stepsField = EditText(this).apply {
            hint = "Satu perintah per baris, mis.\njangan ganggu sampai jam 6\nalarm jam 6 pagi"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            gravity = Gravity.TOP
            setText(existing?.steps?.joinToString("\n") ?: "")
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(nameField)
            addView(stepsField)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (existing == null) "Buat rutinitas" else "Ubah rutinitas")
            .setView(form)
            .setPositiveButton("Simpan") { _, _ ->
                val name = Routines.clean(nameField.text.toString())
                val steps = stepsField.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
                when {
                    name.isEmpty() -> toast("Nama rutinitas masih kosong")
                    steps.isEmpty() -> toast("Tulis minimal satu langkah")
                    else -> {
                        Routines.put(this, Routines.Routine(name, steps), existing?.name)
                        toast("Tersimpan. Coba bilang \"Firch, $name\"")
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

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
