package com.firch.agent

import android.content.Context
import com.firch.agent.Lang.t

// "besok hujan gak?", "cuaca di medan", "kotaku medan".

private fun CommandHandler.prefs() = context.getSharedPreferences("firch", Context.MODE_PRIVATE)

internal fun CommandHandler.savedCity(): Weather.Place? {
    val p = prefs()
    val name = p.getString("weather_city", null) ?: return null
    return Weather.Place(name, p.getFloat("weather_lat", 0f).toDouble(), p.getFloat("weather_lon", 0f).toDouble())
}

private fun CommandHandler.saveCity(place: Weather.Place) = prefs().edit()
    .putString("weather_city", place.name).putFloat("weather_lat", place.lat.toFloat()).putFloat("weather_lon", place.lon.toFloat()).apply()

/** "kotaku medan": simpan kota untuk cuaca. */
internal fun CommandHandler.setHomeCity(city: String): Reply {
    val indo = Lang.indo
    Thread {
        val place = Weather.geocode(city)
        if (place == null) sayLater(if (indo) "Kota $city gak ketemu." else "I couldn't find a city called $city, sir.", indo)
        else {
            saveCity(place)
            sayLater(if (indo) "Oke, kotamu ${place.name}. Sekarang tanya aja cuacanya." else "Got it, your city is ${place.name}.", indo)
        }
    }.start()
    return Reply(t("Let me find $city.", "Sebentar, aku cari $city."))
}

internal fun CommandHandler.weather(text: String): Reply {
    val day = Weather.dayOf(text)
    val askRain = Weather.asksRain(text)
    val named = Weather.cityOf(text)
    val home = savedCity()
    if (named == null && home == null) {
        return followUp(t("Which city are you in, sir?", "Kamu di kota mana?")) { ans ->
            val city = ans.split(" ").filter { it !in setOf("di", "kota", "aku", "saya", "in", "i", "m", "am", "kotaku") }.joinToString(" ")
            if (city.length < 3) null else {
                val indo = Lang.indo
                Thread {
                    val place = Weather.geocode(city)
                    if (place == null) sayLater(if (indo) "Kota $city gak ketemu." else "I couldn't find $city, sir.", indo)
                    else {
                        saveCity(place)
                        speakForecast(place, day, askRain, indo)
                    }
                }.start()
                Reply(t("Got it, checking the weather in $city.", "Oke, aku cek cuaca di $city."))
            }
        }
    }
    val indo = Lang.indo
    Thread {
        val place = if (named != null) Weather.geocode(named) else home
        if (place == null) sayLater(if (indo) "Kota $named gak ketemu." else "I couldn't find $named, sir.", indo)
        else speakForecast(place, day, askRain, indo)
    }.start()
    return Reply(t("Let me check the weather.", "Sebentar, aku cek cuacanya."))
}

private fun CommandHandler.speakForecast(place: Weather.Place, day: Int, askRain: Boolean, indo: Boolean) {
    val f = Weather.forecast(place)
    if (f == null) {
        sayLater(if (indo) "Maaf, data cuacanya gak bisa diambil. Cek internetnya ya." else "Sorry sir, I couldn't get the weather. Check the internet.", indo)
        return
    }
    FirchBus.log("Cuaca ${f.place}: ${f.temp}° kode ${f.code}, hari $day: ${f.days.getOrNull(day)}")
    sayLater(Weather.reply(f, day, askRain, indo), indo)
}
