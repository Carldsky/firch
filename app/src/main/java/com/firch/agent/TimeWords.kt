package com.firch.agent

import java.util.Calendar
import java.util.Locale

/**
 * Membaca waktu dari ucapan: "10 menit lagi", "in an hour", "jam 8 malam", "at 7:30 pm", "besok jam 6".
 * Dipakai untuk pengingat dan mode "jangan ganggu".
 */
object TimeWords {
    data class Found(val at: Long, val rest: String, val relative: Boolean)

    private val numbers = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7,
        "eight" to 8, "nine" to 9, "ten" to 10, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "satu" to 1, "se" to 1,
        "dua" to 2, "tiga" to 3, "empat" to 4, "lima" to 5, "enam" to 6, "tujuh" to 7, "delapan" to 8, "sembilan" to 9,
        "sepuluh" to 10, "lima belas" to 15, "dua puluh" to 20, "tiga puluh" to 30, "setengah" to -1, "half an" to -1, "half" to -1
    )
    private val numberPattern = "(\\d+|" + numbers.keys.sortedByDescending { it.length }.joinToString("|") + ")"
    private val relative = Regex(
        "(?:\\b(?:in|dalam|for|selama)\\s+)?\\b$numberPattern\\s*(menit|minutes?|mins?|jam|hours?|detik|seconds?)\\b(?:\\s+(?:lagi|from now))?"
    )
    private val absolute = Regex(
        "\\b(?:at|jam|pukul|until|sampai|till)\\s+(\\d{1,2})(?:[:.](\\d{2}))?(?:\\s*(pagi|siang|sore|malam|pm|am))?\\b"
    )
    private val tomorrow = Regex("\\b(besok|tomorrow)\\b")

    fun find(text: String, now: Long = System.currentTimeMillis()): Found? {
        relative.find(text)?.let { m ->
            val n = numbers[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull() ?: return@let
            val unit = m.groupValues[2]
            val ms = when {
                unit.startsWith("detik") || unit.startsWith("second") -> 1_000L
                unit.startsWith("jam") || unit.startsWith("hour") -> 3_600_000L
                else -> 60_000L
            }
            // "setengah jam" / "half an hour" = 30 menit.
            val amount = if (n == -1) ms / 2 else n * ms
            return Found(now + amount, text.replace(m.value, " ").squash(), true)
        }
        absolute.find(text)?.let { m ->
            var hour = m.groupValues[1].toInt()
            val minute = m.groupValues[2].toIntOrNull() ?: 0
            val part = m.groupValues[3]
            if (part in setOf("pm", "sore", "malam") && hour in 1..11) hour += 12
            if (part == "siang" && hour in 1..4) hour += 12
            if (part == "am" && hour == 12) hour = 0
            if (hour > 23 || minute > 59) return null
            val c = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val isTomorrow = tomorrow.containsMatchIn(text)
            // "jam 8" saat sudah jam 2 siang: maksudnya jam 8 malam, bukan besok pagi.
            if (!isTomorrow && part.isEmpty() && hour in 1..11 && c.timeInMillis <= now) {
                c.add(Calendar.HOUR_OF_DAY, 12)
                if (c.timeInMillis <= now) c.add(Calendar.HOUR_OF_DAY, -12)
            }
            if (isTomorrow || c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
            val rest = text.replace(m.value, " ").replace(tomorrow, " ").squash()
            return Found(c.timeInMillis, rest, false)
        }
        return null
    }

    /** "8:00" atau "besok 8:00" untuk diucapkan. */
    fun clock(at: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = at }
        val today = Calendar.getInstance()
        val time = String.format(Locale.US, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        val tomorrow = c.get(Calendar.DAY_OF_YEAR) != today.get(Calendar.DAY_OF_YEAR)
        return if (tomorrow) Lang.t("tomorrow at $time", "besok jam $time") else Lang.t("at $time", "jam $time")
    }

    /** "10 minutes" / "10 menit" untuk diucapkan. */
    fun duration(ms: Long): String {
        val minutes = (ms + 30_000) / 60_000
        return when {
            minutes < 1 -> Lang.t("a few seconds", "beberapa detik")
            minutes < 60 -> Lang.t("$minutes minute" + (if (minutes == 1L) "" else "s"), "$minutes menit")
            minutes % 60 == 0L -> (minutes / 60).let { h -> Lang.t("$h hour" + (if (h == 1L) "" else "s"), "$h jam") }
            else -> {
                val h = minutes / 60
                val m = minutes % 60
                Lang.t("$h hour" + (if (h == 1L) "" else "s") + " $m minute" + (if (m == 1L) "" else "s"), "$h jam $m menit")
            }
        }
    }

    private fun String.squash() = replace(Regex("\\s+"), " ").trim()
}
