package com.firch.agent

/**
 * Mengenali panggilan "Hello Firch" dari teks hasil pengenalan suara.
 * Pengenal suara sering salah menulis "Firch", jadi beberapa ejaan yang mirip ikut diterima.
 */
object WakeWord {
    /** Ejaan yang cukup dekat dengan "Firch" sehingga diterima tanpa sapaan. */
    private val strongNames = setOf(
        "firch", "ferch", "firc", "furch", "fierch", "virch", "pirch", "firsh", "fersh", "fyrch", "firchh", "phirch", "fhirch"
    )

    /** Kata biasa yang mirip "Firch": hanya diterima kalau didahului sapaan. */
    private val weakNames = setOf(
        "first", "fierce", "birch", "perch", "fitch", "fish", "fir", "fis", "fees", "furious",
        "firs", "virus", "firts", "fist", "pir", "fresh", "fork", "porch", "church", "pers", "fers", "vers", "perc",
        "ferc", "pirc", "virc", "firc", "fiers", "feerch", "furch", "fitch", "pitch", "peach", "fich", "pich"
    )

    private val greetings = setOf("hello", "halo", "hallo", "helo", "hai", "hi", "hey", "hei", "ok", "oke", "okay")

    /** Hanya nama saja ("firch", atau kata mirip seperti "first"): dipakai deteksi offline. */
    fun isNameOnly(text: String): Boolean {
        val words = normalize(text).split(" ").filter { it.isNotEmpty() }
        return words.size == 1 && (words[0] in strongNames || words[0] in weakNames)
    }

    fun normalize(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{N}:. ]"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * Mengembalikan sisa kalimat setelah nama Firch (bisa kosong) jika panggilan terdeteksi,
     * atau null jika tidak ada panggilan.
     */
    fun detect(text: String, final: Boolean = true): String? {
        val words = normalize(text).split(" ").filter { it.isNotEmpty() }
        for (i in words.indices) {
            val w = words[i]
            val greeted = i > 0 && words[i - 1] in greetings
            // "Firch" saja juga boleh: kata mirip ("first", "fish") diterima di awal kalimat,
            // tapi hanya dari hasil akhir supaya obrolan biasa tidak langsung memicu Firch.
            val atStart = final && i == 0
            if (w in strongNames || ((greeted || atStart) && w in weakNames)) {
                return words.drop(i + 1).joinToString(" ")
            }
        }
        return null
    }
}
