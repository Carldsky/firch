package com.firch.agent

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.AlarmClock
import com.firch.agent.Lang.t
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Perintah perangkat: jam, tanggal, baterai, senter, volume, alarm.

internal fun CommandHandler.time(): Reply {
    val c = Calendar.getInstance()
    val clock = String.format(Locale.US, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    return Reply(t("It's $clock, sir.", "Sekarang jam $clock."))
}

internal fun CommandHandler.date(): Reply {
    val fmt = SimpleDateFormat("EEEE, d MMMM yyyy", if (Lang.indo) Locale("id", "ID") else Locale.US).format(Date())
    return Reply(t("Today is $fmt, sir.", "Hari ini $fmt."))
}

internal fun CommandHandler.battery(): Reply {
    val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    return Reply(
        if (bm.isCharging) t("Battery is at $level percent and charging, sir.", "Baterai $level persen, lagi dicas.")
        else t("Battery is at $level percent, sir.", "Baterai $level persen.")
    )
}

/** "matikan senter", "turn off the flashlight", "senter off", "nonaktifkan flash". */
internal fun torchOff(words: List<String>) = words.any {
    it in setOf("mati", "matikan", "matiin", "off", "padamkan", "padam", "nonaktifkan", "disable", "stop", "hentikan")
} || words.windowed(2).any { it[0] == "turn" && it[1] == "of" }

internal fun CommandHandler.torch(words: List<String>): Reply {
    val off = torchOff(words)
    val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    return try {
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return Reply(t("This phone has no flashlight, sir.", "HP ini gak punya senter."))
        cm.setTorchMode(id, !off)
        Reply(if (off) t("Flashlight off.", "Senter mati.") else t("Flashlight on.", "Senter nyala."))
    } catch (e: Exception) {
        Reply(t("I couldn't control the flashlight, sir.", "Maaf, senternya gak bisa kuatur."))
    }
}

/** 1 = naik, -1 = turun, 0 = tidak jelas. */
internal fun volumeDirection(words: List<String>): Int = when {
    words.any { it in setOf("naik", "naikkan", "besar", "besarkan", "keras", "kerasin", "up", "tambah") } -> 1
    words.any { it in setOf("turun", "turunkan", "kecil", "kecilkan", "pelan", "pelankan", "down", "kurangi") } -> -1
    else -> 0
}

internal fun CommandHandler.volume(up: Boolean): Reply {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val dir = if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
    repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
    return Reply(if (up) t("Volume up.", "Volume naik.") else t("Volume down.", "Volume turun."))
}

internal fun CommandHandler.alarm(text: String): Reply {
    remember { s -> alarm("alarm $s") }
    val m = Regex("(\\d{1,2})(?:[:. ](\\d{2}))?").find(text)
        ?: return followUp(t("What time should I set the alarm for, sir?", "Alarmnya jam berapa?")) { ans -> alarm("alarm $ans") }
    var hour = m.groupValues[1].toInt()
    val minute = m.groupValues[2].toIntOrNull() ?: 0
    val afternoon = Regex("\\b(sore|malam|pm|siang)\\b").containsMatchIn(text)
    if (afternoon && hour in 1..11 && !(text.contains("siang") && hour >= 10)) hour += 12
    if (hour > 23 || minute > 59) return Reply(t("That is not a valid time, sir.", "Jamnya gak valid."))
    val intent = Intent(AlarmClock.ACTION_SET_ALARM)
        .putExtra(AlarmClock.EXTRA_HOUR, hour)
        .putExtra(AlarmClock.EXTRA_MINUTES, minute)
        .putExtra(AlarmClock.EXTRA_MESSAGE, "Firch")
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    val clock = String.format(Locale.US, "%d:%02d", hour, minute)
    return ask(t("Set an alarm for $clock?", "Pasang alarm jam $clock?")) {
        if (start(intent)) Reply(t("Alarm set for $clock, sir.", "Alarm jam $clock sudah dipasang."))
        else Reply(t("I couldn't find a clock app, sir.", "Aplikasi jamnya gak ketemu."))
    }
}

/** "matikan alarm": menghentikan alarm yang sedang berbunyi. */
internal fun CommandHandler.dismissAlarm(): Reply {
    val ok = start(Intent(AlarmClock.ACTION_DISMISS_ALARM).putExtra(AlarmClock.EXTRA_ALARM_SEARCH_MODE, AlarmClock.ALARM_SEARCH_MODE_NEXT))
    return if (ok) Reply(t("Alarm dismissed.", "Alarm dimatikan.")) else Reply(t("I couldn't stop the alarm, sir.", "Alarmnya gak bisa kumatikan."))
}
