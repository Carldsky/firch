package com.firch.agent

import android.content.Intent
import android.content.pm.PackageManager
import com.firch.agent.Lang.t

// Perintah membuka aplikasi dan mencari aplikasi yang paling cocok.

internal fun CommandHandler.openApp(name: String): Reply {
    if (name.split(" ").any { it in chatWords }) return openChat(name.split(" "))
    remember { s -> openApp(s) }
    if (cleanAppName(name).isEmpty()) return followUp(t("Which app should I open, sir?", "Mau buka aplikasi apa?")) { ans -> openApp(ans) }
    val app = findApp(name, strict = false) ?: run {
        // WhatsApp baru dibuka: "buka sayang" berarti chat Sayang.
        if (whatsappRecent() && contacts.hasPermission) contacts.find(cleanAppName(name))?.let { return openChatWith(it) }
        val wanted = cleanAppName(name).replace(" ", "")
        val similar = installedApps()
            .sortedBy { (label, _) -> score(label.lowercase().replace(" ", ""), wanted) }
            .take(3).joinToString(", ") { it.first }
        FirchBus.log("Aplikasi \"${cleanAppName(name)}\" tidak ditemukan. Paling mirip: $similar")
        return Reply(t("I couldn't find an app called ${cleanAppName(name)}, sir.", "Aplikasi ${cleanAppName(name)} gak ketemu."), missed = cleanAppName(name))
    }
    // Membuka aplikasi langsung dikerjakan tanpa bertanya (mudah ditutup lagi).
    return launch(app)
}

internal fun CommandHandler.launch(app: Pair<String, String>): Reply {
    val intent = context.packageManager.getLaunchIntentForPackage(app.second)
        ?: return Reply(t("I couldn't open ${app.first}, sir.", "${app.first} gak bisa dibuka."))
    if (app.second == "com.whatsapp") whatsappOpenedAt = System.currentTimeMillis()
    lastAppPkg = app.second
    lastAppName = app.first
    lastAppAt = System.currentTimeMillis()
    if (app.second != context.packageName) Habits.record(context, "buka ${app.first}", "open:${app.first}")
    return if (start(intent)) Reply(t("Opening ${app.first}.", "Membuka ${app.first}."))
    else Reply(t("I couldn't open ${app.first}, sir.", "${app.first} gak bisa dibuka."))
}

/** Semua aplikasi yang bisa dibuka (punya ikon di layar utama): (nama, package). */
internal fun CommandHandler.installedApps(): List<Pair<String, String>> {
    val pm = context.packageManager
    return pm.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL
    ).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
}

internal fun CommandHandler.cleanAppName(name: String): String =
    name.split(" ").filter { it.isNotEmpty() && it !in fillers }.joinToString(" ")

/**
 * Mencari aplikasi terpasang (label, package) yang paling cocok dengan [name].
 * strict = true hanya menerima kecocokan yang sangat jelas (dipakai jika kata "buka" tidak terdengar).
 */
internal fun CommandHandler.findApp(name: String, strict: Boolean): Pair<String, String>? {
    val wanted = cleanAppName(name)
    if (wanted.isEmpty() || (strict && wanted.split(" ").size > 2)) return null
    val apps = installedApps()

    val candidates = (aliases[wanted.replace(" ", "")] ?: emptyList()) + wanted
    for (candidate in candidates) {
        val target = candidate.replace(" ", "")
        if (strict && target.length < 4) continue
        val limit = if (strict) 1 else 2
        val best = apps.minByOrNull { (label, _) -> score(label.lowercase().replace(" ", ""), target) }
            ?.takeIf { (label, _) -> score(label.lowercase().replace(" ", ""), target) <= limit }
        if (best != null) return best
    }
    return null
}

/** 0 = sama persis, 1 = salah satu memuat yang lain, selebihnya jarak edit + 1. */
internal fun score(label: String, target: String): Int = when {
    label == target -> 0
    target.length >= 3 && (label.contains(target) || target.contains(label) && label.length >= 3) -> 1
    else -> levenshtein(label, target) + 1
}

internal fun levenshtein(a: String, b: String): Int {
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

// ---- Menutup aplikasi ----

internal val closeVerbs = setOf("tutup", "close", "exit", "quit", "keluar", "keluarkan", "tutupkan", "keluar dari")

private val thisApp = setOf(
    "", "ini", "itu", "this", "it", "that", "aplikasi ini", "app ini", "yang ini", "sekarang", "dari sini", "lagi", "aja",
    "saja", "aplikasinya", "apknya", "apk nya", "appnya", "nya", "yang tadi", "tadi", "it now", "it down", "that app",
    "the app", "this app", "it please", "itu lagi", "aja deh",
        "shut", "kill", "tutupin", "keluarin", "minimize", "close up"
)

/**
 * "tutup youtube", "close whatsapp", "tutup aplikasi ini", "keluar".
 * Android tidak mengizinkan menutup paksa aplikasi lain: Firch kembali ke layar utama lalu
 * menghentikan aplikasi itu di latar belakang (seperti membersihkan dari memori).
 */
internal fun CommandHandler.closeApp(rest: List<String>): Reply {
    val words = rest.dropWhile { it in setOf("dari", "from", "out", "of") }
    // "tutup chat" = keluar dari chat yang sedang terbuka.
    if (words.firstOrNull() in setOf("chat", "obrolan", "percakapan")) {
        return if (FirchAccessibility.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            Reply(t("Closed the chat.", "Chat ditutup."))
        else Reply(t("Please turn on the Firch accessibility service first, sir.", "Aktifkan dulu layanan aksesibilitas Firch."))
    }
    val name = cleanAppName(words.joinToString(" "))
    val app: Pair<String, String> = if (name in thisApp) {
        // "buka youtube" lalu "close it": yang ditutup aplikasi yang baru dibuka Firch.
        val recent = lastAppPkg?.takeIf { System.currentTimeMillis() - lastAppAt < 10 * 60_000L }
        val front = ScreenControl.foregroundPackage()?.takeIf { it != context.packageName && it != "com.android.systemui" }
        val pkg = recent ?: front
            ?: return followUp(t("Which app should I close, sir?", "Mau tutup aplikasi apa?")) { ans -> closeApp(ans.split(" ")) }
        val label = runCatching {
            context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault("the app")
        label to pkg
    } else findApp(name, strict = false) ?: return Reply(
        t("I couldn't find an app called $name, sir.", "Aplikasi $name gak ketemu."), missed = name
    )
    if (app.second == context.packageName) return Reply(t("I'll stay right here, sir.", "Aku tetap di sini."))
    // Kembali ke layar utama dulu, supaya aplikasinya pindah ke latar belakang.
    if (!FirchAccessibility.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)) {
        context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    val am = context.getSystemService(android.app.ActivityManager::class.java)
    main.postDelayed({ runCatching { am.killBackgroundProcesses(app.second) } }, 900)
    if (lastAppPkg == app.second) lastAppPkg = null
    if (app.second == "com.whatsapp") whatsappOpenedAt = 0L
    return Reply(t("Closed ${app.first}.", "${app.first} ditutup."))
}
