package com.firch.agent

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Hasil satu perintah: kalimat jawaban Firch, dan apakah Firch harus berhenti. */
data class Reply(val speech: String, val stop: Boolean = false)

/**
 * Menerjemahkan perintah suara (Indonesia atau Inggris) menjadi aksi di HP.
 * Setiap fungsi perintah mengembalikan null jika kalimatnya bukan untuknya.
 */
class CommandHandler(private val context: Context) {

    fun execute(alternatives: List<String>): Reply {
        val texts = alternatives.map { WakeWord.normalize(it) }.filter { it.isNotBlank() }
        if (texts.isEmpty()) return Reply("Sorry sir, I didn't catch that.")
        for (text in texts) {
            val reply = handle(text)
            if (reply != null) return reply
        }
        return Reply("Sorry sir, I don't know how to do that yet.")
    }

    private fun handle(text: String): Reply? {
        val words = text.split(" ")
        fun has(vararg keys: String) = keys.any { k -> if (k.contains(" ")) text.contains(k) else k in words }

        return when {
            has("berhenti", "tidur", "goodbye", "matikan firch", "stop listening", "selamat tinggal") ->
                Reply("Goodbye sir.", stop = true)
            has("terima kasih", "makasih", "thanks", "thank you") -> Reply("You're welcome, sir.")
            has("siapa kamu", "who are you") -> Reply("I am Firch, your personal assistant.")
            has("senter", "flashlight", "flash", "torch") -> torch(words)
            has("alarm") -> alarm(text)
            has("jam berapa", "pukul berapa", "what time") -> time()
            has("tanggal", "hari apa", "what day", "date") -> date()
            has("baterai", "battery", "batre") -> battery()
            has("volume", "suara") && volumeDirection(words) != 0 -> volume(volumeDirection(words) > 0)
            has("youtube") -> youtube(text)
            has("telepon", "telpon", "call", "panggil") && Regex("\\d{5,}").containsMatchIn(text.replace(" ", "")) -> dial(text)
            words.first() in setOf("buka", "open", "jalankan", "launch", "bukain") -> openApp(words.drop(1).joinToString(" "))
            words.first() in setOf("cari", "search", "google", "carikan") -> webSearch(words.drop(1).joinToString(" "))
            else -> null
        }
    }

    // ---- Perintah ----

    private fun time(): Reply {
        val c = Calendar.getInstance()
        return Reply(String.format(Locale.US, "It's %d:%02d, sir.", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)))
    }

    private fun date(): Reply =
        Reply("Today is " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date()) + ", sir.")

    private fun battery(): Reply {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = if (bm.isCharging) " and charging" else ""
        return Reply("Battery is at $level percent$charging, sir.")
    }

    private fun torch(words: List<String>): Reply {
        val off = words.any { it in setOf("mati", "matikan", "off", "padamkan", "padam") }
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return Reply("This phone has no flashlight, sir.")
            cm.setTorchMode(id, !off)
            Reply(if (off) "Flashlight off." else "Flashlight on.")
        } catch (e: Exception) {
            Reply("I couldn't control the flashlight, sir.")
        }
    }

    /** 1 = naik, -1 = turun, 0 = tidak jelas. */
    private fun volumeDirection(words: List<String>): Int = when {
        words.any { it in setOf("naik", "naikkan", "besar", "besarkan", "keras", "kerasin", "up", "tambah") } -> 1
        words.any { it in setOf("turun", "turunkan", "kecil", "kecilkan", "pelan", "pelankan", "down", "kurangi") } -> -1
        else -> 0
    }

    private fun volume(up: Boolean): Reply {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val dir = if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
        return Reply(if (up) "Volume up." else "Volume down.")
    }

    private fun alarm(text: String): Reply {
        val m = Regex("(\\d{1,2})(?:[:. ](\\d{2}))?").find(text)
            ?: return Reply("What time should I set the alarm for, sir?")
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        val afternoon = Regex("\\b(sore|malam|pm|siang)\\b").containsMatchIn(text)
        if (afternoon && hour in 1..11 && !(text.contains("siang") && hour >= 10)) hour += 12
        if (hour > 23 || minute > 59) return Reply("That is not a valid time, sir.")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Firch")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (start(intent)) Reply(String.format(Locale.US, "Alarm set for %d:%02d, sir.", hour, minute))
        else Reply("I couldn't find a clock app, sir.")
    }

    private fun youtube(text: String): Reply {
        val query = text
            .replace(Regex("\\b(putar|putarkan|play|cari|carikan|search|buka|open|di|on|youtube|video)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (query.isEmpty()) return openApp("youtube")
        val app = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra(SearchManager.QUERY, query)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
        return if (start(app) || start(web)) Reply("Searching YouTube for $query.") else Reply("I couldn't open YouTube, sir.")
    }

    private fun webSearch(query: String): Reply {
        if (query.isBlank()) return Reply("What should I search for, sir?")
        val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
        return if (start(search) || start(web)) Reply("Searching for $query.") else Reply("I couldn't open a browser, sir.")
    }

    private fun dial(text: String): Reply {
        val number = Regex("[+\\d]{5,}").find(text.replace(" ", ""))?.value ?: return Reply("Which number, sir?")
        return if (start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))) Reply("Dialing.") else Reply("I couldn't open the dialer, sir.")
    }

    private fun openApp(name: String): Reply {
        val wanted = name.trim()
        if (wanted.isEmpty()) return Reply("Which app should I open, sir?")
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL
        ).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }

        val target = wanted.replace(" ", "")
        val best = apps.minByOrNull { (label, _) -> score(label.lowercase().replace(" ", ""), target) }
            ?.takeIf { (label, _) -> score(label.lowercase().replace(" ", ""), target) <= 2 }
            ?: return Reply("I couldn't find an app called $wanted, sir.")

        val intent = pm.getLaunchIntentForPackage(best.second) ?: return Reply("I couldn't open ${best.first}, sir.")
        return if (start(intent)) Reply("Opening ${best.first}.") else Reply("I couldn't open ${best.first}, sir.")
    }

    /** 0 = sama persis, 1 = salah satu memuat yang lain, selebihnya jarak edit + 1. */
    private fun score(label: String, target: String): Int = when {
        label == target -> 0
        target.length >= 3 && (label.contains(target) || target.contains(label) && label.length >= 3) -> 1
        else -> levenshtein(label, target) + 1
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
