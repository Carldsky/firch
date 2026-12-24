package com.firch.agent

import android.content.Context

/**
 * Bahasa percakapan: Firch menjawab dalam bahasa yang kamu pakai.
 * Kalimat Indonesia → jawaban & suara Indonesia; kalimat Inggris → Inggris.
 */
object Lang {
    /** Jawaban bahasa Indonesia dimatikan atas permintaan: Firch selalu menjawab dalam bahasa Inggris. true = nyalakan lagi. */
    private const val ENABLED = false

    @Volatile
    var indo = false
        private set

    private val idWords = setOf(
        "aku", "saya", "gue", "gw", "kamu", "buka", "bukain", "telpon", "telepon", "nelpon", "kirim", "kirimin", "pesan",
        "putar", "puter", "setel", "lagu", "cari", "carikan", "tolong", "dong", "ya", "yang", "di", "ke", "dan", "apa",
        "jam", "berapa", "tanggal", "hari", "baterai", "senter", "nyalakan", "matikan", "naikkan", "turunkan", "suara",
        "gak", "nggak", "tidak", "bisa", "mau", "ingatkan", "ingetin", "pengingat", "menit", "lagi", "jangan", "ganggu",
        "bilang", "kabar", "pagi", "siang", "sore", "malam", "sedih", "capek", "lapar", "kangen", "ini", "itu", "udah",
        "sudah", "sekarang", "dengan", "untuk", "buat", "aja", "deh", "sih", "kok", "bang", "kak", "besok", "nanti",
        "minum", "makan", "obat", "selamat", "makasih", "terima", "kasih", "siapa", "gimana", "bagaimana", "kapan",
        "sebentar", "diam", "senyap", "boleh", "lihat", "hapus", "semua", "pukul", "tau", "tahu", "kasih"
    )
    private val enWords = setOf(
        "open", "call", "send", "text", "message", "play", "song", "search", "what", "time", "date", "battery",
        "flashlight", "turn", "on", "off", "up", "down", "volume", "the", "to", "my", "me", "you", "please", "can",
        "could", "i", "is", "it", "a", "an", "remind", "minutes", "minute", "hours", "hour", "don", "disturb", "tell",
        "her", "him", "how", "are", "good", "morning", "night", "thanks", "thank", "music", "at", "in", "for", "with",
        "and", "who", "when", "show", "delete", "all", "quiet", "mode", "tomorrow", "later", "go", "back"
    )

    /** true = Indonesia, false = Inggris, null = tidak jelas (mis. hanya nama). */
    fun detect(text: String): Boolean? {
        val words = WakeWord.normalize(text).split(" ")
        val id = words.count { it in idWords }
        val en = words.count { it in enWords }
        return when {
            id > en -> true
            en > id -> false
            else -> null
        }
    }

    /** Ikuti bahasa kalimat terakhirmu (jika jelas). */
    fun follow(text: String) {
        if (ENABLED) detect(text)?.let { indo = it }
    }

    fun set(indonesian: Boolean) {
        if (ENABLED) indo = indonesian
    }

    /** Pilih kalimat sesuai bahasa percakapan. */
    fun t(en: String, id: String) = if (indo) id else en
}

/** Pengaturan kecil yang dipakai di beberapa tempat. */
object Prefs {
    private const val NAME = "firch"
    private const val KEY_QUIET_UNTIL = "quiet_until"

    private fun prefs(context: Context) = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** "Jangan ganggu": pesan WA dan pengingat tidak dibacakan sampai waktu ini (millis). */
    fun quietUntil(context: Context): Long = prefs(context).getLong(KEY_QUIET_UNTIL, 0L)

    fun setQuietUntil(context: Context, until: Long) = prefs(context).edit().putLong(KEY_QUIET_UNTIL, until).apply()

    fun isQuiet(context: Context) = System.currentTimeMillis() < quietUntil(context)

    /** Firch tidak boleh bicara sendiri: mode jangan ganggu atau jam tidur. */
    fun silent(context: Context) = isQuiet(context) || SleepHours.active(context) || Standby.active(context)

    /** Firch menyala saat HP mati/restart → setelah menyala lagi, tawarkan menyalakan Firch. */
    fun wasRunning(context: Context) = prefs(context).getBoolean("was_running", false)

    fun setWasRunning(context: Context, value: Boolean) = prefs(context).edit().putBoolean("was_running", value).apply()

    /** Pengguna sudah membuka setelan Auto-start (tidak bisa diperiksa otomatis). */
    fun autostartDone(context: Context) = prefs(context).getBoolean("autostart_done", false)

    fun setAutostartDone(context: Context) = prefs(context).edit().putBoolean("autostart_done", true).apply()
}
