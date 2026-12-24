package com.firch.agent

import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Laporan untuk memperbaiki Firch: versi, HP, izin, pengaturan, log terakhir, kalimat yang belum dipahami, crash. */
object Report {
    fun build(context: Context): String = buildString {
        val time = SimpleDateFormat("d MMM yyyy HH:mm", Locale.US).format(Date())
        appendLine("=== Laporan Firch v${BuildConfig.VERSION_NAME} · $time ===")
        appendLine("HP: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Mode berkendara: ${if (Driving.active) "aktif" else "mati"} (otomatis ${onOff(Driving.auto(context))}) · kebiasaan ${Habits.count(context)} (${onOff(Habits.enabled(context))})")
        appendLine("Jam tidur: ${if (SleepHours.enabled(context)) SleepHours.clock(SleepHours.from(context)) + "–" + SleepHours.clock(SleepHours.to(context)) else "mati"}")
        appendLine("Standby: ${if (Standby.active(context)) "ya (bangun dengan \"Wake up Firch\")" else "tidak"}")
        appendLine("Status: ${FirchBus.status} · service ${if (FirchService.running) "jalan" else "mati"}")
        appendLine(
            "Izin: aksesibilitas ${onOff(ScreenControl.available)} · notifikasi ${onOff(WhatsappListener.isEnabled(context))} · " +
                "mikrofon ${onOff(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)}"
        )
        appendLine(
            "Pengaturan: otak AI ${onOff(Brain.enabled(context))} · deteksi offline ${onOff(OfflineWake.enabled(context))} · " +
                "pesan WA ${WhatsappListener.mode(context).label} · bahasa ${if (Lang.indo) "Indonesia" else "Inggris"}"
        )
        val misses = Misses.all(context)
        if (misses.isNotEmpty()) {
            appendLine()
            appendLine("--- Belum dipahami (${misses.size}) ---")
            misses.take(15).forEach { appendLine("• $it") }
        }
        CrashLog.read(context)?.let {
            appendLine()
            appendLine("--- Crash terakhir ---")
            appendLine(it)
        }
        appendLine()
        appendLine("--- Log (terbaru di atas) ---")
        FirchBus.log.take(150).forEach { appendLine(it) }
    }

    private fun onOff(b: Boolean) = if (b) "ON" else "OFF"
}
