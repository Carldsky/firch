package com.firch.agent

import android.content.Context
import org.json.JSONArray

/** Kalimat yang belum dipahami Firch (terbaru dulu): bisa kamu ajarkan artinya di aplikasi. */
object Misses {
    private const val KEY = "missed_sentences"
    private const val MAX = 40

    private fun prefs(context: Context) = context.getSharedPreferences("firch", Context.MODE_PRIVATE)

    fun all(context: Context): List<String> = runCatching {
        val a = JSONArray(prefs(context).getString(KEY, "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun save(context: Context, items: List<String>) {
        prefs(context).edit().putString(KEY, JSONArray(items.take(MAX)).toString()).apply()
        FirchBus.changed()
    }

    fun add(context: Context, text: String) {
        if (text.isBlank()) return
        save(context, listOf(text) + all(context).filter { it != text })
    }

    fun remove(context: Context, text: String) = save(context, all(context).filter { it != text })

    fun clear(context: Context) = save(context, emptyList())
}
