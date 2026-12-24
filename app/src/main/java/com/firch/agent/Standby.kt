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

    /** Perintah masuk standby (bagian kalimat). */
    val keys = arrayOf(
        "you can sleep", "go to sleep", "sleep now", "sleep firch", "firch sleep", "time to sleep", "go sleep",
        "turn off system", "turn off the system", "turn off systems", "turnoff system", "turn off your system",
        "system off", "systems off", "shut down system", "shutdown system", "shut down the system", "power down",
        "standby", "stand by", "standby mode", "go standby", "sleep mode on", "matikan sistem", "sistem mati",
        "tidur dulu", "kamu boleh tidur", "boleh tidur", "istirahat dulu", "istirahat"
    )

    /** Seluruh kalimat berupa perintah standby ("tidur", "sleep"), atau mengandung salah satu [keys]. */
    fun isCommand(text: String): Boolean {
        val t = WakeWord.normalize(text)
        if (t in setOf("sleep", "tidur", "sleep firch", "tidur firch", "firch tidur")) return true
        return keys.any { k -> Regex("\\b" + Regex.escape(k) + "\\b").containsMatchIn(t) }
    }
}
