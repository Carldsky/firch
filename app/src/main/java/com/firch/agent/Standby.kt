package com.firch.agent

import android.content.Context

/**
 * Mode standby: "you can sleep Firch" / "turn off system".
 * Firch tetap menyala tapi diam: tidak membacakan pesan, tidak memberi info, tidak menjawab "Firch" biasa.
 * Hanya "wake up Firch" yang menyalakan semuanya lagi. Tersimpan, jadi tetap standby walau HP restart.
 */
object Standby {
    private const val KEY = "standby"

    fun active(context: Context) = context.getSharedPreferences("firch", Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun set(context: Context, on: Boolean) {
        context.getSharedPreferences("firch", Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
        FirchBus.log(if (on) "Standby: hanya bangun dengan \"Wake up Firch\"" else "Standby selesai: semua sistem nyala")
    }

    /** Perintah masuk standby (boleh di bagian mana saja dari kalimat). */
    val keys = arrayOf(
        "you can sleep", "go to sleep", "sleep now", "sleep firch", "firch sleep", "time to sleep", "go sleep",
        "time for bed", "go to bed", "take a nap", "nap time", "time for a nap", "go rest", "you can rest", "rest now",
        "take a rest", "get some rest", "take a break", "go take a break", "sleep well firch", "good night firch",
        "goodnight firch", "night night", "sweet dreams", "go dark", "lights out",
        "turn off system", "turn off the system", "turn off systems", "turnoff system", "turn off your system",
        "turn off all systems", "turn yourself off", "switch off system", "switch yourself off", "system off",
        "systems off", "all systems off", "shut down system", "shutdown system", "shut down the system",
        "shut yourself down", "shut down firch", "firch shut down", "power down", "power off firch", "go offline",
        "offline mode", "standby", "stand by", "standby mode", "go standby", "go into standby", "sleep mode on",
        "enter sleep mode", "sleep mode", "hibernate", "deactivate", "silent mode on",
        "matikan sistem", "sistem mati", "tidur dulu", "kamu boleh tidur", "boleh tidur", "istirahat dulu",
        "istirahat", "bobo dulu", "bobo sana", "tidur sana", "rehat dulu", "off dulu", "mode tidur firch"
    )

    /** Hanya jika seluruh kalimatnya ini (bisa juga berarti hal lain, mis. "switch off the flashlight"). */
    private val exact = setOf(
        "sleep", "tidur", "rest", "nap", "bobo", "off", "shut down", "shutdown", "power off", "turn off", "switch off",
        "go away", "offline", "bye for now", "good night", "goodnight", "night", "rehat"
    )
    private val fillers = setOf("firch", "sir", "please", "now", "ok", "oke", "okay", "alright", "yeah", "ya", "dong", "deh", "dulu", "aja", "you", "can")

    fun isCommand(text: String): Boolean {
        val t = WakeWord.normalize(text)
        val core = t.split(" ").filter { it.isNotEmpty() }.dropWhile { it in fillers }.dropLastWhile { it in fillers }.joinToString(" ")
        if (core in exact) return true
        return keys.any { k -> Regex("\\b" + Regex.escape(k) + "\\b").containsMatchIn(t) }
    }
}
