package com.firch.agent

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToInt

/**
 * Cuaca dari Open-Meteo (gratis, tanpa akun/kunci). Lokasi = nama kota (disimpan sebagai "kotaku"),
 * jadi tidak butuh izin lokasi. Bagian penyusun kalimat murni, supaya bisa dites.
 */
object Weather {
    data class Place(val name: String, val lat: Double, val lon: Double)
    data class Day(val code: Int, val min: Int, val max: Int, val rain: Int)
    data class Forecast(val place: String, val temp: Int, val code: Int, val days: List<Day>)

    private val weatherKeys = setOf(
        "cuaca", "weather", "hujan", "rain", "raining", "gerimis", "mendung", "cerah", "panas", "dingin", "suhu",
        "temperature", "payung", "umbrella", "forecast", "prakiraan", "derajat", "sunny", "cloudy"
    )

    /** "besok hujan gak?", "cuaca di medan", "what's the weather" (bukan "turun hujan" dalam pesan). */
    fun isQuestion(words: List<String>) = words.any { it in weatherKeys } && words.size <= 9

    /** 0 = hari ini, 1 = besok, 2 = lusa. */
    fun dayOf(text: String) = when {
        Regex("\\b(lusa|day after tomorrow)\\b").containsMatchIn(text) -> 2
        Regex("\\b(besok|tomorrow|bsk)\\b").containsMatchIn(text) -> 1
        else -> 0
    }

    fun asksRain(text: String) = Regex("\\b(hujan|rain|raining|gerimis|payung|umbrella)\\b").containsMatchIn(text)

    private val cityStop = setOf(
        "hari", "ini", "besok", "lusa", "sekarang", "nanti", "malam", "pagi", "siang", "sore", "gak", "ga", "nggak", "enggak",
        "tidak", "ya", "dong", "sih", "today", "tomorrow", "now", "tonight", "gimana", "bagaimana", "like", "the", "kah", "nih"
    )

    /** "cuaca di medan besok" → "medan"; null jika tidak menyebut kota. */
    fun cityOf(text: String): String? {
        val m = Regex("\\b(?:di|in|at|daerah|kota)\\s+(.+)$").find(text) ?: return null
        val words = m.groupValues[1].split(" ").takeWhile { it !in cityStop && it !in weatherKeys }
        return words.joinToString(" ").takeIf { it.length >= 3 && words.size <= 3 }
    }

    /** "kotaku medan", "aku tinggal di bandung", "my city is jakarta" → nama kota. */
    fun homeCity(text: String): String? {
        val m = Regex("^(?:kotaku|kota aku|kota saya|aku tinggal di|saya tinggal di|aku di kota|my city is|i live in)\\s+(.+)$").find(text)
            ?: return null
        return m.groupValues[1].split(" ").filter { it !in cityStop }.joinToString(" ").takeIf { it.length >= 3 }
    }

    fun describe(code: Int, indo: Boolean): String = when (code) {
        0 -> if (indo) "cerah" else "clear"
        1, 2 -> if (indo) "cerah berawan" else "partly cloudy"
        3 -> if (indo) "berawan" else "cloudy"
        45, 48 -> if (indo) "berkabut" else "foggy"
        51, 53, 55, 56, 57 -> if (indo) "gerimis" else "drizzle"
        61, 63, 66, 80, 81 -> if (indo) "hujan" else "rain"
        65, 67, 82 -> if (indo) "hujan lebat" else "heavy rain"
        71, 73, 75, 77, 85, 86 -> if (indo) "salju" else "snow"
        95, 96, 99 -> if (indo) "badai petir" else "thunderstorms"
        else -> if (indo) "berawan" else "cloudy"
    }

    private fun rainy(code: Int) = code in 51..67 || code in 80..82 || code >= 95

    /** Kalimat jawaban: suhu sekarang (hari ini), kisaran suhu, peluang hujan, saran kecil. */
    fun reply(f: Forecast, day: Int, askRain: Boolean, indo: Boolean): String {
        val d = f.days.getOrNull(day) ?: f.days.first()
        val whenWord = when (day) {
            1 -> if (indo) "Besok" else "Tomorrow"
            2 -> if (indo) "Lusa" else "The day after tomorrow"
            else -> if (indo) "Hari ini" else "Today"
        }
        val wet = rainy(d.code) || d.rain >= 50
        val parts = mutableListOf<String>()
        if (askRain) parts += when {
            wet -> if (indo) "Kemungkinan besar iya, peluang hujannya ${d.rain} persen." else "Probably yes, there's a ${d.rain} percent chance of rain."
            d.rain >= 25 -> if (indo) "Mungkin, peluang hujannya ${d.rain} persen." else "Maybe, there's a ${d.rain} percent chance of rain."
            else -> if (indo) "Kayaknya nggak, peluang hujannya cuma ${d.rain} persen." else "Probably not, only a ${d.rain} percent chance of rain."
        }
        if (day == 0) parts += if (indo) "Sekarang di ${f.place} ${f.temp} derajat, ${describe(f.code, true)}."
        else "It's ${f.temp} degrees and ${describe(f.code, false)} in ${f.place} right now."
        parts += if (indo) "$whenWord ${describe(d.code, true)}, ${d.min} sampai ${d.max} derajat" + (if (!askRain) ", peluang hujan ${d.rain} persen." else ".")
        else "$whenWord: ${describe(d.code, false)}, ${d.min} to ${d.max} degrees" + (if (!askRain) ", ${d.rain} percent chance of rain." else ".")
        when {
            wet -> parts += if (indo) "Jangan lupa bawa payung." else "Don't forget an umbrella."
            d.max >= 33 -> parts += if (indo) "Panas, banyak minum ya." else "It'll be hot, stay hydrated."
        }
        return parts.joinToString(" ")
    }

    // ---- Jaringan (thread latar) ----

    private fun get(url: String): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "FirchAssistant/1.0 (personal Android voice assistant)")
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    fun geocode(city: String): Place? {
        val json = get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=id&format=json&name=" + URLEncoder.encode(city, "UTF-8"))
            ?: return null
        return runCatching {
            val r = JSONObject(json).getJSONArray("results").getJSONObject(0)
            Place(r.getString("name"), r.getDouble("latitude"), r.getDouble("longitude"))
        }.getOrNull()
    }

    fun forecast(p: Place): Forecast? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=${p.lat}&longitude=${p.lon}" +
            "&current=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max" +
            "&timezone=auto&forecast_days=3"
        val json = get(url) ?: return null
        return runCatching {
            val o = JSONObject(json)
            val cur = o.getJSONObject("current")
            val d = o.getJSONObject("daily")
            val codes = d.getJSONArray("weather_code")
            val days = (0 until codes.length()).map { i ->
                Day(
                    codes.getInt(i),
                    d.getJSONArray("temperature_2m_min").getDouble(i).roundToInt(),
                    d.getJSONArray("temperature_2m_max").getDouble(i).roundToInt(),
                    d.getJSONArray("precipitation_probability_max").optInt(i, 0)
                )
            }
            Forecast(p.name, cur.getDouble("temperature_2m").roundToInt(), cur.getInt("weather_code"), days)
        }.getOrNull()
    }
}
