package com.firch.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pesan WA terakhir dari pengirim yang diizinkan (hanya disimpan di HP, maksimal 30).
 * Dipakai untuk "ada pesan dari sayang?": pesan yang belum sempat dibacakan (Firch mati,
 * mode jangan ganggu, sedang telepon) tetap bisa didengar nanti.
 */
object Inbox {
    data class Message(val sender: String, val text: String, val time: Long, val read: Boolean)

    private const val PREFS = "firch"
    private const val KEY = "inbox"
    private const val MAX = 30

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun all(context: Context): List<Message> {
        val json = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                arr.getJSONObject(i).let {
                    Message(it.getString("sender"), it.getString("text"), it.getLong("time"), it.optBoolean("read"))
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun save(context: Context, items: List<Message>) {
        val arr = JSONArray()
        items.takeLast(MAX).forEach {
            arr.put(JSONObject().put("sender", it.sender).put("text", it.text).put("time", it.time).put("read", it.read))
        }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    fun add(context: Context, sender: String, text: String) {
        save(context, all(context) + Message(sender, text, System.currentTimeMillis(), false))
    }

    /** Tandai sudah dibacakan: semua pesan, atau hanya dari [sender]. */
    @Synchronized
    fun markRead(context: Context, sender: String? = null) {
        save(context, all(context).map { if (sender == null || it.sender == sender) it.copy(read = true) else it })
    }

    /** Nama pengirim untuk diucapkan (tanpa emoji). */
    fun spokenName(sender: String) = sender.replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().ifEmpty { sender }

    /** Isi pesan untuk diucapkan (emoji dibuang). */
    fun spokenText(text: String) =
        text.replace(Regex("[^\\p{L}\\p{N}\\p{P} ]"), " ").replace(Regex("\\s+"), " ").trim()
}
