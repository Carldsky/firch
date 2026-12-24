package com.firch.agent

import kotlin.random.Random

/**
 * Membuat jawaban Firch lebih hidup: kalimat bervariasi, komentar kecil sesuai aplikasi/jam,
 * sadar perintah yang diulang, dan singkat saja kalau kamu terburu-buru.
 * Fungsi murni (jam, waktu, dan acak dari luar) supaya bisa dites.
 */
object Flavor {
    private val hurryWords = listOf("cepat", "cepet", "buruan", "buru buru", "quick", "quickly", "fast", "hurry", "asap", "sekarang juga", "right now")
    private val politeWords = setOf("tolong", "please", "pls", "plis", "minta", "mohon")

    private var lastSpeech = ""
    private var lastAt = 0L
    private var streak = 0
    private var streakAt = 0L

    fun reset() { lastSpeech = ""; lastAt = 0L; streak = 0; streakAt = 0L }

    fun hurried(said: String) = hurryWords.any { Regex("\\b$it\\b").containsMatchIn(said) }

    /**
     * [said] perintahmu, [speech] jawaban biasa Firch, [indo] bahasanya, [hour] 0..23, [now] milidetik.
     * Mengembalikan jawaban yang sudah "dibumbui".
     */
    fun liven(said: String, speech: String, indo: Boolean, hour: Int, now: Long, rnd: Random = Random.Default): String {
        if (speech.isBlank()) return speech
        val again = speech == lastSpeech && now - lastAt < 3 * 60_000L
        lastSpeech = speech
        lastAt = now
        streak = if (now - streakAt < 5 * 60_000L) streak + 1 else 1
        streakAt = now

        // Terburu-buru: jawaban paling singkat, tanpa basa-basi.
        if (hurried(said)) return short(speech, indo) ?: speech

        fun tr(en: String, id: String) = if (indo) id else en
        fun <T> List<T>.any1() = this[rnd.nextInt(size)]

        var out = rephrase(speech, indo, again, rnd) ?: speech

        val app = appOf(speech)?.lowercase()
        val tail: String? = when {
            again -> null
            app != null -> appComment(app, indo, hour, rnd)
            else -> null
        } ?: when {
            (hour >= 23 || hour <= 3) && rnd.nextInt(5) == 0 ->
                listOf(tr("Don't stay up too late, sir.", "Jangan begadang kelamaan ya."), tr("It's getting late, sir.", "Udah malam lho, bos.")).any1()
            streak == 6 -> tr("Busy day, sir?", "Lagi sibuk ya, bos?")
            streak == 10 -> tr("You're keeping me busy today, sir. I like it.", "Hari ini aku sibuk banget, bos. Seru.")
            app != null && rnd.nextInt(6) == 0 -> listOf(
                tr("Easy.", "Gampang."), tr("Piece of cake, sir.", "Kecil, bos."), tr("As always, sir.", "Seperti biasa."),
                tr("Anything for you, sir.", "Apa sih yang nggak."), tr("Another job well done, if I may say so.", "Beres lagi, bos."),
                tr("Smooth.", "Mulus.")
            ).any1()
            else -> null
        }
        if (tail != null) out = "$out $tail"

        // "tolong …": kadang dibalas dengan "Of course." di depan.
        if (said.split(" ").any { it in politeWords } && rnd.nextInt(3) == 0 && !out.startsWith(tr("Of course", "Tentu"))) {
            out = tr("Of course. ", "Tentu. ") + out
        }
        return out
    }

    /** Nama aplikasi dari jawaban "Opening X." / "Playing … on X." / "Membuka X." / "… di X.". */
    fun appOf(speech: String): String? {
        Regex("^(?:Opening|Membuka) (.+?)\\.$").find(speech)?.let { return it.groupValues[1] }
        Regex("^(?:Playing|Memutar|Looking for|Mencari) .+? (?:on|di) (.+?)\\.$").find(speech)?.let { return it.groupValues[1] }
        return null
    }

    private fun rephrase(speech: String, indo: Boolean, again: Boolean, rnd: Random): String? {
        val open = Regex("^(?:Opening|Membuka) (.+?)\\.$").find(speech)?.groupValues?.get(1) ?: return null
        if (again) return if (indo) "Membuka $open lagi." else "Opening $open again."
        val en = listOf("Opening $open.", "Here's $open.", "$open, coming up.", "Sure, opening $open.", "On it, opening $open.",
            "Launching $open.", "$open is on its way.", "Pulling up $open.", "Here you go, $open.", "Firing up $open.",
            "$open, right away.", "Got it, $open.", "One $open, coming right up.", "Opening $open for you, sir.")
        val id = listOf("Membuka $open.", "Oke, $open dibuka.", "Siap, buka $open.", "Ini $open-nya.", "$open, meluncur.")
        val list = if (indo) id else en
        return list[rnd.nextInt(list.size)]
    }

    private fun short(speech: String, indo: Boolean): String? {
        val open = Regex("^(?:Opening|Membuka) (.+?)\\.$").find(speech)?.groupValues?.get(1)
        return when {
            open != null -> "$open."
            speech.length > 40 -> null
            else -> if (indo) "Beres." else "Done."
        }
    }

    private fun appComment(app: String, indo: Boolean, hour: Int, rnd: Random): String? {
        // Tidak selalu berkomentar, supaya tidak menyebalkan.
        if (rnd.nextInt(5) >= 2) return null
        fun tr(en: String, id: String) = if (indo) id else en
        val late = hour >= 23 || hour <= 3
        val list = when {
            listOf("music", "musik", "spotify", "joox", "resso", "deezer", "soundcloud", "archive").any { app.contains(it) } ->
                if (late) listOf(tr("Something calm for the night, maybe?", "Lagu santai buat malam, mungkin?"))
                else listOf(tr("Enjoy the music, sir.", "Selamat menikmati lagunya."), tr("Good choice.", "Pilihan bagus."), tr("Turn it up!", "Gaskeun!"),
                    tr("Great taste, sir.", "Selera bagus."), tr("Let's get this party started.", "Ayo goyang."), tr("This one's a banger.", "Ini enak nih."))
            app.contains("youtube") -> listOf(tr("Enjoy the video.", "Selamat nonton."), tr("Popcorn ready, sir?", "Popcorn udah siap?"),
                tr("Just one video, right sir?", "Satu video aja kan, bos?"))
            listOf("instagram", "tiktok", "facebook", "twitter", " x").any { app.contains(it) } ->
                if (late) listOf(tr("Don't scroll too long, it's late.", "Jangan kelamaan scroll ya, udah malam."))
                else listOf(tr("Happy scrolling.", "Selamat scroll."), tr("Don't get lost in there, sir.", "Jangan kelamaan ya."))
            listOf("maps", "waze").any { app.contains(it) } -> listOf(tr("Drive safe, sir.", "Hati-hati di jalan."), tr("Where to, sir?", "Mau ke mana, bos?"))
            app.contains("camera") || app.contains("kamera") -> listOf(tr("Say cheese.", "Senyum dulu."))
            listOf("gojek", "grab", "shopee", "tokopedia", "lazada").any { app.contains(it) } ->
                listOf(tr("Don't spend too much, sir.", "Jangan boros ya, bos."))
            app.contains("whatsapp") -> listOf(tr("Say hi for me.", "Salam ya dari aku."), tr("Someone waiting for your reply, sir?", "Ada yang nunggu balasan?"))
            listOf("game", "mobile legends", "pubg", "free fire", "genshin").any { app.contains(it) } ->
                listOf(tr("Good luck, have fun.", "Semoga menang, bos."), tr("Go get that win, sir.", "Menang ya!"), tr("Don't rage quit, sir.", "Jangan emosi ya."))
            else -> return null
        }
        return list[rnd.nextInt(list.size)]
    }
}
