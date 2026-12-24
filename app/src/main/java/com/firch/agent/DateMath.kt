package com.firch.agent

import java.util.Calendar
import java.util.Locale

/**
 * Hitungan tanggal:
 * - "berapa hari lagi tanggal 17 agustus" / "how many days until december 25"
 * - "tanggal berapa 30 hari lagi" / "what date is 30 days from now"
 * - "hari apa tanggal 17 agustus" / "what day is december 25"
 */
object DateMath {
    private val months = mapOf(
        "januari" to 0, "january" to 0, "jan" to 0, "februari" to 1, "february" to 1, "feb" to 1, "pebruari" to 1,
        "maret" to 2, "march" to 2, "mar" to 2, "april" to 3, "apr" to 3, "mei" to 4, "may" to 4, "juni" to 5,
        "june" to 5, "jun" to 5, "juli" to 6, "july" to 6, "jul" to 6, "agustus" to 7, "august" to 7, "agu" to 7,
        "aug" to 7, "agt" to 7, "september" to 8, "sep" to 8, "sept" to 8, "oktober" to 9, "october" to 9, "okt" to 9,
        "oct" to 9, "november" to 10, "nov" to 10, "nopember" to 10, "desember" to 11, "december" to 11, "des" to 11,
        "dec" to 11
    )
    private val holidays = mapOf(
        "natal" to (11 to 25), "christmas" to (11 to 25), "tahun baru" to (0 to 1), "new year" to (0 to 1),
        "kemerdekaan" to (7 to 17), "17an" to (7 to 17), "valentine" to (1 to 14), "hari kartini" to (3 to 21)
    )

    sealed class Answer {
        data class DaysUntil(val days: Int, val date: Calendar) : Answer()
        data class DateOf(val date: Calendar, val days: Int) : Answer()
        data class DayOf(val date: Calendar) : Answer()
    }

    /** Tanggal yang disebut: "17 agustus", "25 desember 2027", "december 25", "natal". Yang sudah lewat → tahun depan. */
    fun findDate(text: String, now: Calendar): Calendar? {
        val w = text.split(" ")
        var day: Int? = null
        var month: Int? = null
        var year: Int? = null
        for ((i, s) in w.withIndex()) {
            val m = months[s] ?: continue
            month = m
            day = w.getOrNull(i - 1)?.toIntOrNull()?.takeIf { it in 1..31 }
                ?: w.getOrNull(i + 1)?.removeSuffix("th")?.removeSuffix("st")?.removeSuffix("nd")?.removeSuffix("rd")
                    ?.toIntOrNull()?.takeIf { it in 1..31 }
            year = w.getOrNull(i + 1)?.toIntOrNull()?.takeIf { it in 1900..2200 }
                ?: w.getOrNull(i + 2)?.toIntOrNull()?.takeIf { it in 1900..2200 }
            break
        }
        if (month == null) holidays.entries.firstOrNull { text.contains(it.key) }?.let {
            month = it.value.first; day = it.value.second
        }
        if (month == null || day == null) return null
        val c = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.MONTH, month!!)
            if (year != null) set(Calendar.YEAR, year!!)
            set(Calendar.DAY_OF_MONTH, minOf(day!!, getActualMaximum(Calendar.DAY_OF_MONTH)))
        }
        if (year == null && c.before(startOfDay(now))) c.add(Calendar.YEAR, 1)
        return c
    }

    private fun startOfDay(now: Calendar) = (now.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    fun daysBetween(from: Calendar, to: Calendar): Int =
        Math.round((startOfDay(to).timeInMillis - startOfDay(from).timeInMillis) / 86_400_000.0).toInt()

    fun parse(text: String, now: Calendar): Answer? {
        val untilAsk = Regex("\\b(berapa hari lagi|berapa hari menuju|berapa hari sampai|how many days (until|till|to|before)|days until|days left)\\b")
        val dayAsk = Regex("\\b(hari apa|what day|which day)\\b")
        // "tanggal berapa 30 hari lagi", "30 hari lagi tanggal berapa", "what date is 30 days from now", "100 hari dari sekarang"
        val offset = Regex("(\\d+) (hari|minggu|bulan|days?|weeks?|months?) (lagi|dari sekarang|kemudian|from now|from today|later|ahead)").find(text)
        val ago = Regex("(\\d+) (hari|minggu|bulan|days?|weeks?|months?) (yang lalu|lalu|ago|sebelumnya)").find(text)
        if (offset != null || ago != null) {
            val m = offset ?: ago!!
            val n = m.groupValues[1].toInt() * (if (offset != null) 1 else -1)
            val c = startOfDay(now)
            val unit = m.groupValues[2]
            when {
                unit == "minggu" || unit.startsWith("week") -> c.add(Calendar.DAY_OF_MONTH, n * 7)
                unit == "bulan" || unit.startsWith("month") -> c.add(Calendar.MONTH, n)
                else -> c.add(Calendar.DAY_OF_MONTH, n)
            }
            if (!Regex("\\b(tanggal|date|hari apa|what day|kapan|when)\\b").containsMatchIn(text)) return null
            return Answer.DateOf(c, daysBetween(now, c))
        }
        val date = findDate(text, now) ?: return null
        return when {
            untilAsk.containsMatchIn(text) -> Answer.DaysUntil(daysBetween(now, date), date)
            dayAsk.containsMatchIn(text) -> Answer.DayOf(date)
            else -> null
        }
    }

    fun spoken(c: Calendar): String {
        val day = c.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.ENGLISH)
        val month = c.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.ENGLISH)
        return "$day, $month ${c.get(Calendar.DAY_OF_MONTH)}, ${c.get(Calendar.YEAR)}"
    }

    fun reply(a: Answer): String = when (a) {
        is Answer.DaysUntil -> when (a.days) {
            0 -> "That's today, sir."
            1 -> "That's tomorrow, ${spoken(a.date)}."
            else -> "${a.days} days to go, sir. It's ${spoken(a.date)}."
        }
        is Answer.DateOf -> if (a.days < 0) "It was ${spoken(a.date)}." else "It will be ${spoken(a.date)}."
        is Answer.DayOf -> "It's a ${a.date.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.ENGLISH)}. ${spoken(a.date)}."
    }
}
