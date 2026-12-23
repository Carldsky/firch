package com.firch.agent

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.firch.agent.Lang.t

// Perintah sistem lewat layanan aksesibilitas Firch: kunci HP, screenshot, kembali, home, notifikasi.

private class SystemAction(val keys: List<String>, val action: Int, val done: String, val minSdk: Int = 0, val delayMs: Long = 0)

private val systemActions = listOf(
    SystemAction(
        listOf("kunci hp", "kunci layar", "kunci handphone", "lock phone", "lock my phone", "lock the phone", "lock screen", "lock the screen"),
        AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, "Locking your phone.", Build.VERSION_CODES.P, delayMs = 1500
    ),
    SystemAction(
        listOf("screenshot", "tangkap layar", "take a screenshot", "ss layar", "screen shot"),
        AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "Screenshot taken.", Build.VERSION_CODES.P
    ),
    SystemAction(listOf("kembali", "go back", "back"), AccessibilityService.GLOBAL_ACTION_BACK, "Going back."),
    SystemAction(
        listOf("home", "layar utama", "ke home", "go home", "home screen", "beranda"),
        AccessibilityService.GLOBAL_ACTION_HOME, "Going home."
    ),
    SystemAction(
        listOf("buka notifikasi", "notifikasi", "notifications", "show notifications", "open notifications"),
        AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Here are your notifications."
    ),
    SystemAction(
        listOf("recent apps", "aplikasi terbaru", "recents", "show recent apps"),
        AccessibilityService.GLOBAL_ACTION_RECENTS, "Here are your recent apps."
    ),
    SystemAction(
        listOf("quick settings", "pengaturan cepat", "panel cepat"),
        AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Here are your quick settings."
    )
)

/** Seluruh kalimat harus persis salah satu kunci, supaya "aku back" atau "buka notifikasi WA" tidak salah tangkap. */
internal fun systemCommand(text: String): Int? =
    systemActions.indexOfFirst { a -> a.keys.any { it == text } }.takeIf { it >= 0 }

internal fun CommandHandler.runSystem(index: Int): Reply {
    val a = systemActions[index]
    if (Build.VERSION.SDK_INT < a.minSdk) return Reply(t("This phone doesn't support that, sir.", "HP ini belum mendukung itu."))
    if (!FirchAccessibility.isEnabled(context)) {
        return Reply(t("Please turn on the Firch accessibility service in the Firch app first, sir.", "Aktifkan dulu layanan aksesibilitas Firch."))
    }
    // Kunci HP sedikit ditunda supaya Firch selesai bicara dulu.
    if (a.delayMs > 0) {
        Handler(Looper.getMainLooper()).postDelayed({ FirchAccessibility.global(a.action) }, a.delayMs)
        return Reply(t(a.done, a.done))
    }
    return if (FirchAccessibility.global(a.action)) Reply(t(a.done, a.done))
    else Reply(t("I couldn't do that, sir. Try turning the accessibility service off and on again.", "Gagal. Coba matikan lalu nyalakan lagi layanan aksesibilitas Firch."))
}
