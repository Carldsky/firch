package com.firch.agent

import android.content.Context

/**
 * Mode berkendara: menyala otomatis saat Bluetooth (mobil/headset) tersambung, atau lewat suara.
 * Selama menyala, semua chat WA pribadi dibacakan dan bisa langsung dibalas lewat suara.
 */
object Driving {
    @Volatile var active = false
        private set
    @Volatile var device: String? = null
        private set

    private fun prefs(c: Context) = c.getSharedPreferences("firch", Context.MODE_PRIVATE)

    fun auto(c: Context) = prefs(c).getBoolean("drive_auto", false)
    fun setAuto(c: Context, on: Boolean) = prefs(c).edit().putBoolean("drive_auto", on).apply()

    /** Perangkat yang memicu mode berkendara; kosong = semua perangkat Bluetooth audio. */
    fun devices(c: Context): Set<String> = prefs(c).getStringSet("drive_devices", emptySet()) ?: emptySet()
    fun setDevices(c: Context, names: Set<String>) = prefs(c).edit().putStringSet("drive_devices", names).apply()

    /** Perangkat Bluetooth audio yang pernah tersambung (untuk dipilih di pengaturan). */
    fun seen(c: Context): Set<String> = prefs(c).getStringSet("drive_seen", emptySet()) ?: emptySet()
    fun addSeen(c: Context, name: String) {
        val all = seen(c)
        if (name !in all) prefs(c).edit().putStringSet("drive_seen", (all + name).toSortedSet().toList().takeLast(12).toSet()).apply()
    }

    fun triggers(c: Context, name: String) = auto(c) && (devices(c).isEmpty() || name in devices(c))

    fun start(name: String?) {
        active = true
        device = name
        FirchBus.log("Mode berkendara ON" + (name?.let { " ($it)" } ?: ""))
        FirchBus.changed()
    }

    fun stop() {
        if (!active) return
        active = false
        device = null
        FirchBus.log("Mode berkendara OFF")
        FirchBus.changed()
    }

    private val onKeys = listOf(
        "mode berkendara", "mode nyetir", "mode mobil", "driving mode", "car mode", "aku lagi nyetir", "aku mau nyetir",
        "lagi nyetir", "i m driving", "im driving", "i am driving", "mode motor", "lagi di jalan"
    )
    private val offWords = Regex("\\b(matikan|matiin|nonaktifkan|off|stop|selesai|udahan|keluar|disable|end)\\b")
    private val arrived = listOf("udah sampai", "sudah sampai", "aku sampai", "i ve arrived", "i have arrived", "we re here")

    /** true = nyalakan, false = matikan, null = bukan perintah mode berkendara. */
    fun command(text: String): Boolean? = when {
        arrived.any { text.contains(it) } && active -> false
        onKeys.any { text.contains(it) } -> !offWords.containsMatchIn(text)
        else -> null
    }
}
