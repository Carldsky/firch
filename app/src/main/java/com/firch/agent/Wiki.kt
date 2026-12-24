package com.firch.agent

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Jawaban pengetahuan umum dari Wikipedia (gratis, tanpa kunci API, perlu internet).
 * "siapa itu bj habibie", "apa itu fotosintesis", "who is albert einstein", "tell me about mars".
 */
object Wiki {
    private val starts = listOf(
        "apa yang dimaksud dengan ", "apa yang dimaksud ", "ceritakan tentang ", "ceritain tentang ", "jelaskan tentang ",
        "jelasin tentang ", "siapa itu ", "siapakah ", "apa itu ", "apakah itu ", "apa sih ", "siapa sih ", "jelaskan ",
        "jelasin ", "tell me about ", "what is a ", "what is an ", "what is the ", "what is ", "what s a ", "what s ",
        "whats ", "what are ", "who is ", "who s ", "who was ", "who are ", "explain ", "define ", "arti kata ", "arti ",
        "siapa "
    )
    private val ends = listOf(" itu apa", " itu siapa", " itu apaan", " artinya apa", " apa artinya")
    /** Bukan pertanyaan pengetahuan: ditangani perintah lain atau obrolan. */
    private val notTopics = setOf(
        "kamu", "you", "your name", "nama kamu", "namamu", "saya", "aku", "me", "i", "the time", "the date", "today",
        "time", "date", "jam", "tanggal", "hari ini", "that", "this", "it", "itu", "ini", "yang telpon", "yang nelpon",
        "calling", "weather", "cuaca", "baterai", "battery", "kabar", "kabarmu"
    )

    /** Topik yang ditanyakan, atau null jika bukan pertanyaan pengetahuan. */
    fun topic(text: String): String? {
        var t = text.trim().removeSuffix("?").trim()
        val s = starts.firstOrNull { t.startsWith(it) }
        val e = ends.firstOrNull { t.endsWith(it) }
        t = when {
            s != null -> t.removePrefix(s)
            e != null -> t.removeSuffix(e)
            else -> return null
        }
        t = t.split(" ").filter { it.isNotEmpty() }
            .dropWhile { it in setOf("itu", "sih", "the", "a", "an", "tentang", "about") }
            .dropLastWhile { it in setOf("itu", "sih", "dong", "ya", "please", "firch", "sir", "bro") }
            .joinToString(" ")
        val personal = setOf("you", "your", "kamu", "kau", "lu", "my", "me", "aku", "saya", "gue", "up", "happening", "new")
        if (t.isEmpty() || t in notTopics || t.split(" ").size > 6 || t.split(" ").any { it in personal }) return null
        if (t.any { it.isDigit() } && Calc.evaluate(t) != null) return null
        return t
    }

    data class Summary(val title: String, val text: String, val indo: Boolean)

    /** Mencari di Wikipedia Inggris dulu, lalu Indonesia. Jalan di thread latar (jaringan). */
    fun lookup(topic: String): Summary? {
        for (lang in listOf("en", "id")) {
            val title = search(lang, topic) ?: continue
            val extract = summary(lang, title) ?: continue
            return Summary(title, shorten(extract), lang == "id")
        }
        return null
    }

    private fun get(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "FirchAssistant/1.0 (personal Android voice assistant)")
        c.setRequestProperty("Accept", "application/json")
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private fun search(lang: String, q: String): String? {
        val url = "https://$lang.wikipedia.org/w/api.php?action=query&list=search&format=json&srlimit=1&srsearch=" +
            URLEncoder.encode(q, "UTF-8")
        val json = get(url) ?: return null
        return runCatching {
            JSONObject(json).getJSONObject("query").getJSONArray("search").optJSONObject(0)?.getString("title")
        }.getOrNull()
    }

    private fun summary(lang: String, title: String): String? {
        val url = "https://$lang.wikipedia.org/api/rest_v1/page/summary/" +
            URLEncoder.encode(title.replace(" ", "_"), "UTF-8").replace("+", "%20")
        val json = get(url) ?: return null
        return runCatching {
            val o = JSONObject(json)
            if (o.optString("type") == "disambiguation") null else o.optString("extract").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    /** Dua kalimat pertama saja, supaya tidak kepanjangan saat diucapkan. */
    fun shorten(text: String): String {
        val clean = text.replace(Regex("\\s*\\([^)]*\\)"), "").replace(Regex("\\s+"), " ").trim()
        val sentences = Regex("(?<=[.!?])\\s+(?=[A-Z])").split(clean)
        val out = StringBuilder()
        for (s in sentences) {
            if (out.isNotEmpty() && out.length + s.length > 320) break
            if (out.isNotEmpty()) out.append(' ')
            out.append(s)
            if (out.length > 160) break
        }
        return out.toString()
    }
}
