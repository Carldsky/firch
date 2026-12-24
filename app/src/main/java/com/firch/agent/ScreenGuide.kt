package com.firch.agent

/**
 * Menjelaskan apa yang terjadi di layar dan apa yang bisa kamu lakukan (tanpa AI, dari isi layar):
 * popup izin, pesan error, loading, kolom isian, atau tombol-tombol yang tersedia.
 */
object ScreenGuide {
    data class Field(val hint: String, val text: String, val focused: Boolean)
    data class Snapshot(
        val pkg: String,
        val texts: List<String>,
        val buttons: List<String>,
        val fields: List<Field>,
        val loading: Boolean,
        val popup: Boolean
    )

    private val allowWords = listOf("allow", "izinkan", "while using", "saat aplikasi digunakan", "only this time", "hanya kali ini")
    private val denyWords = listOf("don t allow", "deny", "jangan izinkan", "tolak", "tidak")
    private val errorWords = listOf(
        "error", "gagal", "failed", "tidak ada koneksi", "no internet", "no connection", "tidak dapat", "can t", "cannot",
        "unable", "something went wrong", "terjadi kesalahan", "coba lagi", "try again", "offline", "kesalahan"
    )
    private val dialogButtons = listOf(
        "ok", "oke", "cancel", "batal", "yes", "ya", "no", "tidak", "later", "nanti", "update", "perbarui", "continue",
        "lanjutkan", "close", "tutup", "skip", "lewati", "got it", "mengerti", "accept", "terima", "agree", "setuju",
        "retry", "coba lagi", "allow", "izinkan", "deny", "tolak", "not now", "lain kali", "install", "pasang"
    )

    private fun n(s: String) = WakeWord.normalize(s)
    private fun quote(list: List<String>, max: Int) = list.take(max).joinToString(", ") { "\"$it\"" }
    private fun sentence(texts: List<String>, words: Int): String {
        val w = texts.joinToString(". ").split(" ").filter { it.isNotBlank() }
        return w.take(words).joinToString(" ") + if (w.size > words) "…" else ""
    }

    /** Penjelasan singkat untuk diucapkan. [appName] = nama aplikasi yang terbuka. */
    fun describe(s: Snapshot, appName: String): String {
        val buttonsN = s.buttons.map { n(it) }
        val allText = n((s.texts + s.buttons).joinToString(" "))
        // 1. Popup izin aplikasi.
        val permission = s.pkg.contains("permissioncontroller") || buttonsN.any { b -> allowWords.any { b.contains(it) } }
        if (permission) {
            val ask = s.texts.firstOrNull { it.contains("?") } ?: sentence(s.texts, 18)
            val allow = s.buttons.firstOrNull { b -> allowWords.any { n(b).contains(it) } }
            val deny = s.buttons.firstOrNull { b -> denyWords.any { n(b).contains(it) } }
            return "A permission popup is asking: $ask " +
                listOfNotNull(allow?.let { "Say \"klik $it\" to allow" }, deny?.let { "or \"klik $it\" to refuse" }).joinToString(" ") + "."
        }
        // 2. Pesan error.
        val error = s.texts.firstOrNull { t -> errorWords.any { n(t).contains(it) } }
        if (error != null) {
            val retry = s.buttons.firstOrNull { b -> listOf("coba lagi", "try again", "retry", "muat ulang", "reload").any { n(b).contains(it) } }
            return "It looks like a problem: \"${error.take(120)}\". " +
                (retry?.let { "Say \"klik $it\" to try again." } ?: "Check your internet, then try again, or say \"kembali\" to go back.")
        }
        // 3. Popup biasa (dialog dengan sedikit tombol).
        val dialogish = s.buttons.size in 1..4 && s.buttons.count { b -> n(b) in dialogButtons } >= 1 && (s.popup || s.texts.size <= 6)
        if (dialogish) {
            return "A popup says: \"${sentence(s.texts, 25)}\". Your options are ${quote(s.buttons, 4)}. Say \"klik\" and the option."
        }
        // 4. Masih memuat.
        if (s.loading && s.texts.size <= 3) return "$appName is still loading. Wait a moment, then ask me again."
        // 5. Kolom isian.
        val field = s.fields.firstOrNull { it.focused } ?: s.fields.firstOrNull()
        val fieldTip = field?.let {
            val name = it.hint.ifEmpty { "a text box" }.let { h -> if (h == "a text box") h else "the \"$h\" box" }
            if (it.text.isEmpty()) " There's $name waiting for you. Say \"ketik\" and what to write." else ""
        } ?: ""
        // 6. Layar biasa: judul + tombol utama.
        if (s.texts.isEmpty() && s.buttons.isEmpty()) return "I can't see anything readable on the screen right now."
        val title = s.texts.firstOrNull()?.take(60)
        val where = if (title != null) "You're in $appName, on \"$title\"." else "You're in $appName."
        val buttons = if (s.buttons.isNotEmpty()) " I can see ${quote(s.buttons, 5)}. Say \"klik\" and a name, or \"scroll ke bawah\" to see more." else ""
        return where + fieldTip + buttons
    }

    /** Teks ringkas isi layar untuk otak AI. */
    fun forBrain(s: Snapshot, appName: String): String = buildString {
        append("App: ").append(appName).append('\n')
        if (s.popup) append("A popup is shown.\n")
        if (s.loading) append("Something is loading.\n")
        append("Text: ").append(s.texts.take(25).joinToString(" | ")).append('\n')
        append("Buttons: ").append(s.buttons.take(15).joinToString(" | ")).append('\n')
        s.fields.take(3).forEach { append("Text box: ").append(it.hint.ifEmpty { "(no label)" }).append(if (it.text.isEmpty()) " (empty)" else " = ${it.text}").append('\n') }
    }
}
