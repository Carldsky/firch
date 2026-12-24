package com.firch.agent

/** Membaca lama waktu ("10 menit", "1 jam 30 menit", "setengah jam", "90 seconds") dan mengucapkannya kembali. */
object Durations {
    private val numbers = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "forty five" to 45,
        "satu" to 1, "se" to 1, "dua" to 2, "tiga" to 3, "empat" to 4, "lima" to 5, "enam" to 6, "tujuh" to 7, "delapan" to 8,
        "sembilan" to 9, "sepuluh" to 10, "lima belas" to 15, "dua puluh" to 20, "tiga puluh" to 30, "empat puluh lima" to 45
    )
    private val num = "(\\d+|" + numbers.keys.sortedByDescending { it.length }.joinToString("|") + ")"
    private val part = Regex("\\b$num\\s*(jam|hours?|hrs?|menit|minutes?|mins?|detik|seconds?|secs?)\\b")

    /** Jumlah detik dari kalimat, atau null jika tidak ada lama waktu. */
    fun seconds(text: String): Int? {
        val t = text.lowercase()
        var total = 0
        var found = false
        for (m in part.findAll(t)) {
            val n = numbers[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull() ?: continue
            total += n * unit(m.groupValues[2])
            found = true
        }
        when {
            Regex("\\b(setengah jam|half an hour|half hour)\\b").containsMatchIn(t) -> { total += 1800; found = true }
            Regex("\\b(setengah menit|half a minute)\\b").containsMatchIn(t) -> { total += 30; found = true }
            Regex("\\b(sejam|an hour)\\b").containsMatchIn(t) && !found -> { total += 3600; found = true }
            Regex("\\bsemenit\\b").containsMatchIn(t) && !found -> { total += 60; found = true }
        }
        // "1 jam setengah" = 1,5 jam.
        if (found && Regex("\\bjam setengah\\b").containsMatchIn(t)) total += 1800
        return total.takeIf { found && it > 0 }
    }

    private fun unit(u: String) = when {
        u.startsWith("jam") || u.startsWith("h") -> 3600
        u.startsWith("menit") || u.startsWith("min") -> 60
        else -> 1
    }

    /** 135 → "2 minutes 15 seconds" / "2 menit 15 detik". */
    fun say(total: Int, indo: Boolean): String {
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        val parts = mutableListOf<String>()
        if (indo) {
            if (h > 0) parts += "$h jam"
            if (m > 0) parts += "$m menit"
            if (s > 0 || parts.isEmpty()) parts += "$s detik"
        } else {
            if (h > 0) parts += "$h hour" + if (h > 1) "s" else ""
            if (m > 0) parts += "$m minute" + if (m > 1) "s" else ""
            if (s > 0 || parts.isEmpty()) parts += "$s second" + if (s != 1) "s" else ""
        }
        return parts.joinToString(" ")
    }
}
