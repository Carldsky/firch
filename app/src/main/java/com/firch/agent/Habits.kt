package com.firch.agent

import android.content.Context
import java.util.Calendar

/**
 * Firch belajar kebiasaanmu: perintah yang sering kamu ucapkan di jam yang sama (mis. tiap pagi buka ArchiveMusic)
 * ditawarkan sendiri saat kamu memanggil Firch di jam itu. Semua tersimpan di HP saja.
 */
object Habits {
    data class Event(val cmd: String, val label: String, val at: Long)
    data class Offer(val cmd: String, val label: String)

    private const val KEY = "habit_events"
    private const val DAY = 24 * 60 * 60 * 1000L
    private fun prefs(c: Context) = c.getSharedPreferences("firch", Context.MODE_PRIVATE)

    fun enabled(c: Context) = prefs(c).getBoolean("habits_on", true)
    fun setEnabled(c: Context, on: Boolean) = prefs(c).edit().putBoolean("habits_on", on).apply()

    fun load(c: Context): List<Event> = (prefs(c).getString(KEY, "") ?: "").lines().mapNotNull { line ->
        val p = line.split("\t")
        if (p.size == 3) p[0].toLongOrNull()?.let { Event(p[1], p[2], it) } else null
    }

    fun record(c: Context, cmd: String, label: String, now: Long = System.currentTimeMillis()) {
        if (cmd.isBlank()) return
        val keep = load(c).filter { now - it.at < 30 * DAY }.takeLast(299) + Event(cmd.trim(), label.trim(), now)
        prefs(c).edit().putString(KEY, keep.joinToString("\n") { "${it.at}\t${it.cmd.replace("\t", " ")}\t${it.label.replace("\t", " ")}" }).apply()
    }

    fun clear(c: Context) = prefs(c).edit().remove(KEY).remove("habit_offered").apply()

    fun count(c: Context) = load(c).map { it.cmd }.distinct().size

    private fun cal(at: Long) = Calendar.getInstance().apply { timeInMillis = at }
    private fun minuteOfDay(at: Long) = cal(at).let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
    private fun dayKey(at: Long) = cal(at).let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }

    /**
     * Perintah yang biasa kamu lakukan sekitar jam ini (±45 menit) pada ≥3 hari berbeda dalam 14 hari terakhir,
     * tapi belum dilakukan dalam 3 jam terakhir. Murni (tanpa Context) supaya bisa dites.
     */
    fun suggest(events: List<Event>, now: Long, offeredToday: Set<String> = emptySet()): Offer? {
        val nowMin = minuteOfDay(now)
        fun near(at: Long): Boolean {
            val d = Math.abs(minuteOfDay(at) - nowMin)
            return minOf(d, 24 * 60 - d) <= 45
        }
        val today = dayKey(now)
        return events.filter { now - it.at < 14 * DAY && it.at < now }
            .groupBy { it.cmd }
            .filter { (cmd, list) ->
                cmd !in offeredToday &&
                    list.none { now - it.at < 3 * 60 * 60 * 1000L } &&
                    list.filter { near(it.at) && dayKey(it.at) != today }.map { dayKey(it.at) }.distinct().size >= 3
            }
            .maxByOrNull { (_, list) -> list.count { near(it.at) } }
            ?.let { (cmd, list) -> Offer(cmd, list.last().label) }
    }

    /** Tawaran untuk sekarang (sekali per perintah per hari), atau null. */
    fun offer(c: Context, now: Long = System.currentTimeMillis()): Offer? {
        if (!enabled(c)) return null
        val today = dayKey(now).toString()
        val offered = (prefs(c).getString("habit_offered", "") ?: "").split("\n")
            .filter { it.startsWith("$today\t") }.map { it.substringAfter("\t") }.toSet()
        val o = suggest(load(c), now, offered) ?: return null
        prefs(c).edit().putString("habit_offered", (offered.map { "$today\t$it" } + "$today\t${o.cmd}").joinToString("\n")).apply()
        return o
    }
}
