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
