package com.firch.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Rutinitas: satu kalimat untuk banyak perintah ("mode tidur" → jangan ganggu, alarm, volume turun).
 * Setiap langkah adalah kalimat perintah biasa, persis seperti yang kamu ucapkan ke Firch.
 */
object Routines {
    data class Routine(val name: String, val steps: List<String>)

    private const val PREFS = "firch"
    private const val KEY = "routines"

    /** Contoh awal; bisa diubah atau dihapus di layar Rutinitas. */
    private val defaults = listOf(
        Routine("mode tidur", listOf("jangan ganggu sampai jam 6", "alarm jam 6 pagi", "volume turun")),
        Routine("aku berangkat", listOf("kirim pesan ke sayang aku berangkat ya"))
    )

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<Routine> {
        val json = prefs(context).getString(KEY, null) ?: return defaults
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val steps = o.getJSONArray("steps")
                Routine(o.getString("name"), (0 until steps.length()).map { steps.getString(it) })
            }
        }.getOrDefault(defaults)
    }

    private fun save(context: Context, items: List<Routine>) {
        val arr = JSONArray()
        items.forEach { r -> arr.put(JSONObject().put("name", r.name).put("steps", JSONArray(r.steps))) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    /** Simpan (ganti jika [oldName] diisi). */
    fun put(context: Context, routine: Routine, oldName: String? = null) {
        val rest = all(context).filter { it.name != routine.name && it.name != oldName }
        save(context, rest + routine)
    }

    fun remove(context: Context, name: String) = save(context, all(context).filter { it.name != name })

    fun clean(text: String) = WakeWord.normalize(text)

    /** Rutinitas yang dipanggil: nama persis, atau nama dengan paling banyak 2 kata tambahan ("aktifkan mode tidur"). */
    fun match(context: Context, text: String): Routine? = all(context).firstOrNull { r ->
        val name = clean(r.name)
        name.isNotEmpty() && (text == name ||
            (text.split(" ").size <= name.split(" ").size + 2 && Regex("\\b${Regex.escape(name)}\\b").containsMatchIn(text)))
    }
}
