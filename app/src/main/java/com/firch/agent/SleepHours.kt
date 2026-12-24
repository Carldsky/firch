package com.firch.agent

import android.content.Context
import java.util.Calendar

/**
 * Jam tidur Firch: di jam ini Firch berhenti mendengarkan (mikrofon dilepas, hemat baterai)
 * dan tidak membacakan pesan. Default 01:00–06:00, bisa dimatikan atau "dibangunkan" untuk malam ini.
 */
object SleepHours {
    private fun prefs(c: Context) = c.getSharedPreferences("firch", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("sleep_on", false)
    fun from(c: Context) = prefs(c).getInt("sleep_from", 60)      // menit sejak 00:00
    fun to(c: Context) = prefs(c).getInt("sleep_to", 6 * 60)

    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("sleep_on", on).putLong("sleep_skip", 0L).apply()
    fun setFrom(c: Context, minutes: Int) = prefs(c).edit().putInt("sleep_from", minutes).apply()
    fun setTo(c: Context, minutes: Int) = prefs(c).edit().putInt("sleep_to", minutes).apply()

    /** "Bangunkan sekarang": abaikan jam tidur sampai jam tidur kali ini selesai. */
    fun wakeNow(c: Context) = prefs(c).edit().putLong("sleep_skip", System.currentTimeMillis() + minutesLeft(c, Calendar.getInstance()) * 60_000L).apply()

    fun active(c: Context, now: Calendar = Calendar.getInstance()): Boolean =
        enabled(c) && System.currentTimeMillis() >= prefs(c).getLong("sleep_skip", 0L) && inWindow(minuteOf(now), from(c), to(c))

    fun minuteOf(cal: Calendar) = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

    /** Apakah [m] (menit sejak 00:00) di dalam jam tidur; jam tidur boleh melewati tengah malam (23:00–06:00). */
    fun inWindow(m: Int, from: Int, to: Int): Boolean = when {
        from == to -> false
        from < to -> m in from until to
        else -> m >= from || m < to
    }

    /** Menit sampai jam tidur selesai. */
    fun minutesLeft(c: Context, now: Calendar): Int = ((to(c) - minuteOf(now)) + 24 * 60) % (24 * 60)

    fun clock(minutes: Int) = String.format(java.util.Locale.US, "%02d:%02d", minutes / 60, minutes % 60)
}
