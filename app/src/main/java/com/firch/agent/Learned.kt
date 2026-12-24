package com.firch.agent

import android.content.Context
import org.json.JSONObject

/**
 * Kata-kata yang dipelajari Firch sendiri dari perbaikanmu (tanpa AI, hanya di HP):
 * - kalimat utuh: "matiin lampu hp" → "matikan senter"
 * - potongan kata: "ayangku" → "sayang" (berlaku di perintah lain juga)
 * Ingatan baru masih "belum yakin": Firch bertanya dulu. Dijawab "ya" → yakin; "tidak" → dilupakan.
 */
object Learned {
    data class Entry(val from: String, val to: String, val hits: Int) {
        /** Sudah pernah dibenarkan; dipakai langsung tanpa bertanya. */
        val sure get() = hits >= 2
    }

    private const val PREFS = "firch"
    private const val KEY_PHRASES = "learned_phrases"
    private const val KEY_ALIASES = "learned_aliases"
    private const val MAX = 200

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun load(context: Context, key: String): Map<String, Entry> {
        val json = prefs(context).getString(key, null) ?: return emptyMap()
        return runCatching {
            val o = JSONObject(json)
            o.keys().asSequence().associateWith { k ->
                val e = o.getJSONObject(k)
                Entry(k, e.getString("to"), e.optInt("hits", 1))
            }
        }.getOrDefault(emptyMap())
    }

    private fun save(context: Context, key: String, items: Map<String, Entry>) {
        val o = JSONObject()
        items.values.sortedByDescending { it.hits }.take(MAX).forEach { o.put(it.from, JSONObject().put("to", it.to).put("hits", it.hits)) }
        prefs(context).edit().putString(key, o.toString()).apply()
    }

    fun phrases(context: Context) = load(context, KEY_PHRASES)
    fun aliases(context: Context) = load(context, KEY_ALIASES)

    /** Mencatat bahwa [from] (yang gagal) berarti [to] (yang berhasil). */
    fun learn(context: Context, from: String, to: String) {
        if (from == to || from.isBlank() || to.isBlank()) return
        val p = phrases(context).toMutableMap()
        if (p[from]?.to != to) p[from] = Entry(from, to, 1)
        save(context, KEY_PHRASES, p)
        diffAlias(from, to)?.let { (a, b) ->
            val al = aliases(context).toMutableMap()
            if (al[a]?.to != b) al[a] = Entry(a, b, 1)
            save(context, KEY_ALIASES, al)
        }
        FirchBus.log("Dipelajari: \"$from\" → \"$to\"")
        FirchBus.changed()
    }

    /** Dibenarkan ("ya"): makin yakin. */
    fun confirm(context: Context, used: List<Pair<Boolean, String>>) = adjust(context, used, +1)

    /** Ditolak ("tidak"): kurang yakin; yang belum yakin langsung dilupakan. */
    fun reject(context: Context, used: List<Pair<Boolean, String>>) = adjust(context, used, -1)

    /** [used]: (true = kalimat utuh / false = potongan kata, kuncinya). */
    private fun adjust(context: Context, used: List<Pair<Boolean, String>>, delta: Int) {
        for (isPhrase in listOf(true, false)) {
            val keys = used.filter { it.first == isPhrase }.map { it.second }
            if (keys.isEmpty()) continue
            val key = if (isPhrase) KEY_PHRASES else KEY_ALIASES
            val items = load(context, key).toMutableMap()
            for (k in keys) {
                val e = items[k] ?: continue
                val hits = e.hits + delta
                if (hits <= 0) {
                    items.remove(k)
                    FirchBus.log("Dilupakan: \"${e.from}\" → \"${e.to}\"")
                } else items[k] = e.copy(hits = minOf(hits, 9))
            }
            save(context, key, items)
        }
        FirchBus.changed()
    }

    fun remove(context: Context, isPhrase: Boolean, from: String) {
        val key = if (isPhrase) KEY_PHRASES else KEY_ALIASES
        save(context, key, load(context, key) - from)
        FirchBus.changed()
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY_PHRASES).remove(KEY_ALIASES).apply()
        FirchBus.changed()
    }

    // ---- Bagian murni (tanpa HP), dites di ParsingTest ----

    private val stop = setOf(
        "di", "ke", "dan", "yang", "the", "a", "an", "to", "on", "in", "my", "ya", "dong", "aku", "saya", "me", "i", "itu", "ini"
    )

    /**
     * Potongan kata yang berbeda: "telpon ayangku di wa" vs "telpon sayang di wa" → ("ayangku", "sayang").
     * Hanya jika awal/akhirnya sama dan bedanya 1–3 kata, supaya tidak asal menebak.
     */
    fun diffAlias(from: String, to: String): Pair<String, String>? {
        val a = from.split(" ").filter { it.isNotEmpty() }
        val b = to.split(" ").filter { it.isNotEmpty() }
        var start = 0
        while (start < a.size && start < b.size && a[start] == b[start]) start++
        var end = 0
        while (end < a.size - start && end < b.size - start && a[a.size - 1 - end] == b[b.size - 1 - end]) end++
        if (start + end == 0) return null // tidak ada yang sama: bukan perbaikan kata
        val midA = a.subList(start, a.size - end)
        val midB = b.subList(start, b.size - end)
        if (midA.isEmpty() || midB.isEmpty() || midA.size > 3 || midB.size > 3) return null
        val x = midA.joinToString(" ")
        val y = midB.joinToString(" ")
        if (x.length < 3 || midA.all { it in stop }) return null
        return x to y
    }

    /**
     * Dua kalimat masih berhubungan: ada kata yang sama ("buka" = "buka") atau hampir sama ("telpon" ~ "telepon").
     * Supaya obrolan di sekitar yang tertangkap tidak ikut dipelajari.
     */
    fun related(a: String, b: String): Boolean {
        val wa = a.split(" ").filter { it.length >= 3 && it !in stop }
        val wb = b.split(" ").filter { it.length >= 3 && it !in stop }
        return wa.any { x -> wb.any { y -> x == y || (x.length >= 4 && y.length >= 4 && levenshtein(x, y) <= 2) } }
    }

    /** Ganti potongan kata yang dipelajari (kata utuh saja). Mengembalikan teks baru dan kunci yang dipakai. */
    fun applyAliases(text: String, aliases: Map<String, String>): Pair<String, List<String>> {
        var out = " $text "
        val used = mutableListOf<String>()
        for ((from, to) in aliases.entries.sortedByDescending { it.key.length }) {
            val pattern = " $from "
            if (out.contains(pattern)) {
                out = out.replace(pattern, " $to ")
                used += from
            }
        }
        return out.trim() to used
    }
}
