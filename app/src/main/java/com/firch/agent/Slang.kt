package com.firch.agent

/**
 * Merapikan cara bicara sehari-hari sebelum dicocokkan dengan perintah:
 * - bahasa gaul / singkatan / salah dengar yang umum: "nyalain" → "nyalakan", "bukak" → "buka", "tlg" → "tolong"
 * - angka dalam kata untuk waktu & hitungan: "jam delapan" → "jam 8", "sepuluh menit" → "10 menit",
 *   "jam setengah delapan" → "jam 7:30", "lima kali tujuh" → "5 kali 7"
 */
object Slang {
    private val words = mapOf(
        // kata kerja gaul
        "nyalain" to "nyalakan", "nyalakan" to "nyalakan", "idupin" to "nyalakan", "hidupin" to "nyalakan",
        "hidupkan" to "nyalakan", "matiin" to "matikan", "mateng" to "matikan", "padamin" to "matikan",
        "gedein" to "besarkan", "gedeiin" to "besarkan", "kerasin" to "keraskan", "kencengin" to "keraskan",
        "kecilin" to "kecilkan", "pelanin" to "pelankan", "naikin" to "naikkan", "turunin" to "turunkan",
        "bukak" to "buka", "bukaa" to "buka", "bukain" to "buka", "bukakan" to "buka", "tutupin" to "tutup",
        "telfonin" to "telpon", "telponin" to "telpon", "teleponin" to "telpon", "nelfon" to "telpon",
        "kirimin" to "kirim", "kirimkan" to "kirim", "puterin" to "putar", "puterkan" to "putar", "setelin" to "setel",
        "cariin" to "cari", "cariin" to "cari", "ingetin" to "ingatkan", "ingatin" to "ingatkan", "bacain" to "bacakan",
        "ketikin" to "ketik", "pencetin" to "pencet", "klikin" to "klik", "scrollin" to "scroll", "fotoin" to "foto",
        // singkatan
        "tlg" to "tolong", "tolongin" to "tolong", "bsa" to "bisa", "bs" to "bisa", "gmn" to "gimana", "gmna" to "gimana",
        "brp" to "berapa", "brapa" to "berapa", "skrg" to "sekarang", "skrang" to "sekarang", "sy" to "saya", "ak" to "aku",
        "yg" to "yang", "dgn" to "dengan", "utk" to "untuk", "jg" to "juga", "lg" to "lagi", "aja" to "aja", "aj" to "aja",
        "dong" to "dong", "donk" to "dong", "pls" to "please", "plis" to "please", "plz" to "please",
        // salah dengar umum
        "watsap" to "whatsapp", "wasap" to "whatsapp", "wasapp" to "whatsapp", "whatsap" to "whatsapp", "wassap" to "whatsapp",
        "yutub" to "youtube", "yutube" to "youtube", "youtub" to "youtube", "spotifai" to "spotify", "spotipy" to "spotify",
        "instagrem" to "instagram", "insta" to "instagram", "tiktok" to "tiktok", "tik" to "tik", "senternya" to "senter",
        "flashlightnya" to "flashlight",
        "ytmusic" to "youtube music", "ytmusik" to "youtube music", "ytm" to "youtube music", "youtubemusic" to "youtube music"
    )

    private val ones = mapOf(
        "nol" to 0, "kosong" to 0, "satu" to 1, "dua" to 2, "tiga" to 3, "empat" to 4, "lima" to 5, "enam" to 6,
        "tujuh" to 7, "delapan" to 8, "sembilan" to 9, "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9
    )
    private val teens = mapOf(
        "sepuluh" to 10, "sebelas" to 11, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
        "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19
    )
    private val tensEn = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60)
    private val scale = mapOf("seratus" to 100, "seribu" to 1000)

    /**
     * Membaca angka dalam kata mulai dari [i]: mengembalikan (nilai, jumlah kata yang dipakai) atau null.
     * Contoh: "dua puluh lima" → 25, "sebelas" → 11, "tiga belas" → 13, "twenty five" → 25.
     */
    fun readNumber(w: List<String>, i: Int): Pair<Int, Int>? {
        val a = w.getOrNull(i) ?: return null
        a.toIntOrNull()?.let { return it to 1 }
        scale[a]?.let { return it to 1 }
        teens[a]?.let { return it to 1 }
        tensEn[a]?.let { t ->
            val o = ones[w.getOrNull(i + 1)]
            return if (o != null && o > 0) (t + o) to 2 else t to 1
        }
        val o = ones[a] ?: return null
        return when (w.getOrNull(i + 1)) {
            "belas" -> (10 + o) to 2
            "puluh" -> {
                val next = ones[w.getOrNull(i + 2)]
                if (next != null && next > 0) (o * 10 + next) to 3 else (o * 10) to 2
            }
            "ratus" -> (o * 100) to 2
            "ribu" -> (o * 1000) to 2
            else -> o to 1
        }
    }

    private val timeCues = setOf("jam", "pukul", "at", "alarm")
    private val unitWords = setOf(
        "menit", "minute", "minutes", "detik", "second", "seconds", "jam", "hour", "hours", "hari", "days", "day",
        "persen", "percent", "kali", "times", "tambah", "plus", "kurang", "minus", "bagi", "dibagi", "divided", "x",
        "ribu", "juta", "lewat", "lebih"
    )

    /** Angka dalam kata diubah ke digit hanya jika dekat dengan petunjuk waktu/hitungan, supaya "satu lagi" tetap utuh. */
    fun numbers(text: String): String {
        val w = text.split(" ").filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        var i = 0
        while (i < w.size) {
            // "jam setengah delapan" = 7:30
            if (w[i] == "setengah" && out.lastOrNull() in timeCues) {
                val n = readNumber(w, i + 1)
                if (n != null && n.first in 1..24) {
                    out += "${n.first - 1}:30"
                    i += 1 + n.second
                    continue
                }
            }
            val n = readNumber(w, i)
            if (n != null && w[i].toIntOrNull() == null) {
                val before = out.lastOrNull()
                val after = w.getOrNull(i + n.second)
                // "jam 8 tiga puluh": menit sesudah jam.
                val minuteOfHour = before?.toIntOrNull() != null && out.getOrNull(out.size - 2) in timeCues
                val near = minuteOfHour || before in timeCues || after in unitWords || before in unitWords ||
                    before in setOf("berapa", "hitung", "is", "what", "lagi", "dari", "of", "akar", "pangkat")
                if (near) {
                    out += n.first.toString()
                    i += n.second
                    continue
                }
            }
            out += w[i]
            i++
        }
        // "jam 8 lewat 30" / "jam 8 30" → "jam 8:30"
        return out.joinToString(" ")
            .replace(Regex("\\b(jam|pukul|at) (\\d{1,2}) (?:lewat |lebih )?(\\d{2})\\b(?! (?:menit|minutes?|detik|hari))"), "$1 $2:$3")
    }

    /** Kata gaul → kata baku (per kata), lalu angka dalam kata → digit. */
    fun apply(text: String): String =
        numbers(text.split(" ").joinToString(" ") { words[it] ?: it })
}
