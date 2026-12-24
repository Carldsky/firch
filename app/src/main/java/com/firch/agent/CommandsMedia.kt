package com.firch.agent

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent
import com.firch.agent.Lang.t

// Perintah media: musik, YouTube, tombol media, pencarian web.

internal fun CommandHandler.youtube(text: String): Reply {
    remember { s -> youtube("putar $s di youtube") }
    val query = text
        .replace(Regex("\\b(putar|putarkan|play|cari|carikan|search|buka|open|di|on|youtube|video)\\b"), " ")
        .replace(Regex("\\s+"), " ").trim()
    if (query.isEmpty()) return openApp("youtube")
    val app = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra(SearchManager.QUERY, query)
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
    // "putar video kucing di youtube": setelah hasil muncul, video teratas yang cocok diputar.
    val wantsPlay = text.split(" ").any { it in playVerbs }
    return ask(if (wantsPlay) t("Play $query on YouTube?", "Putar $query di YouTube?") else t("Search YouTube for $query?", "Cari $query di YouTube?")) {
        if (start(app) || start(web)) {
            if (wantsPlay) ensurePlaying(query)
            Reply(if (wantsPlay) t("Playing $query on YouTube.", "Memutar $query di YouTube.") else t("Searching YouTube for $query.", "Mencari $query di YouTube."))
        }
        else Reply(t("I couldn't open YouTube, sir.", "YouTube-nya gak bisa dibuka."))
    }
}

// ---- Musik ----

internal val playVerbs = setOf("putar", "putarkan", "puter", "puterin", "play", "setel", "setelin", "mainkan", "nyetel")
internal val songWords = setOf(
    "lagu", "lagunya", "song", "songs", "music", "musik", "the", "a", "some", "dong", "tolong", "coba", "aku", "saya", "me"
)
internal val trailingWords = setOf("di", "on", "pakai", "pake", "lewat", "via", "in", "with", "using", "dong", "ya", "app", "aplikasi")

internal data class MusicApp(val name: String, val pkg: String)

/** Kata yang diucapkan → aplikasi musik. Urutan = pilihan otomatis jika tidak disebut. */
internal val musicApps = linkedMapOf(
    "spotify" to MusicApp("Spotify", "com.spotify.music"),
    "youtube music" to MusicApp("YouTube Music", "com.google.android.apps.youtube.music"),
    "yt music" to MusicApp("YouTube Music", "com.google.android.apps.youtube.music"),
    "youtube musik" to MusicApp("YouTube Music", "com.google.android.apps.youtube.music"),
    "joox" to MusicApp("JOOX", "com.tencent.ibg.joox"),
    "resso" to MusicApp("Resso", "com.moonvideo.android.resso"),
    "apple music" to MusicApp("Apple Music", "com.apple.android.music"),
    "deezer" to MusicApp("Deezer", "deezer.android.app"),
    "soundcloud" to MusicApp("SoundCloud", "com.soundcloud.android")
)

internal fun CommandHandler.installed(pkg: String) = context.packageManager.getLaunchIntentForPackage(pkg) != null

internal fun CommandHandler.playMusic(text: String): Reply {
    val named = musicApps.entries.firstOrNull { text.contains(it.key) }
    val query = (named?.let { text.replace(it.key, " ") } ?: text)
        .split(" ").filter { it.isNotEmpty() }
        .dropWhile { it in playVerbs || it in songWords }
        .dropLastWhile { it in trailingWords }
        .dropWhile { it in trailingWords }
        .joinToString(" ")
    remember { s -> playMusic("play $s" + (named?.let { " on ${it.key}" } ?: "")) }
    if (query.isEmpty()) {
        // "play music on youtube music": buka aplikasinya lalu mulai putar.
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // "putar musik" saja: lanjutkan yang terakhir; kalau tidak ada, buka aplikasi musik pertama dan putar.
        if (named == null && am.isMusicActive) return Reply(t("Music is already playing, sir.", "Musiknya sudah jalan."))
        val app = named?.value?.takeIf { installed(it.pkg) } ?: musicApps.values.distinct().firstOrNull { installed(it.pkg) }
            ?: return mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, t("Resuming.", "Dilanjutkan."))
        val open = context.packageManager.getLaunchIntentForPackage(app.pkg) ?: return Reply(t("I couldn't open ${app.name}, sir.", "${app.name} gak bisa dibuka."))
        if (!start(open)) return Reply(t("I couldn't open ${app.name}, sir.", "${app.name} gak bisa dibuka."))
        ensurePlaying(null)
        return Reply(t("Playing music on ${app.name}.", "Memutar musik di ${app.name}."))
    }

    val app = when {
        named != null && installed(named.value.pkg) -> named.value
        named != null -> return Reply(t("${named.value.name} is not installed, sir.", "${named.value.name} belum terpasang."))
        else -> musicApps.values.distinct().firstOrNull { installed(it.pkg) }
    }
    val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        .putExtra(SearchManager.QUERY, query)
    if (app != null) intent.setPackage(app.pkg)
    else if (context.packageManager.resolveActivity(intent, 0) == null) return youtube("putar $query di youtube")

    val where = app?.let { t(" on ${it.name}", " di ${it.name}") } ?: ""
    return ask(t("Play $query$where?", "Putar $query$where?")) {
        if (start(intent)) {
            ensurePlaying(query)
            Reply(t("Playing $query$where.", "Memutar $query$where."))
        }
        else Reply(t("I couldn't play music, sir.", "Musiknya gak bisa diputar."))
    }
}

/** Tombol media (pause, next, …) ke aplikasi musik yang sedang aktif; jalan juga saat HP terkunci. */
internal fun CommandHandler.mediaKey(code: Int, done: String): Reply {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    return Reply(done)
}

internal fun CommandHandler.webSearch(query: String): Reply {
    remember { s -> webSearch(s) }
    if (query.isBlank()) return followUp(t("What should I search for, sir?", "Mau cari apa?")) { ans -> webSearch(ans) }
    // Aplikasi baru saja dibuka Firch dan masih di depan: cari di dalam aplikasi itu, bukan di Google.
    val pkg = lastAppPkg?.takeIf { System.currentTimeMillis() - lastAppAt < 3 * 60_000L }
    if (pkg == "com.google.android.youtube") return youtube("cari $query di youtube")
    if (pkg != null && ScreenControl.available && ScreenControl.foregroundPackage() == pkg) return searchInApp(query, lastAppName)
    val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
    return ask(t("Search Google for $query?", "Cari $query di Google?")) {
        if (start(search) || start(web)) Reply(t("Searching for $query.", "Mencari $query."))
        else Reply(t("I couldn't open a browser, sir.", "Browser-nya gak bisa dibuka."))
    }
}

/**
 * Beberapa aplikasi (mis. YouTube Music) hanya menampilkan hasil pencarian tanpa memutar.
 * Jika setelah beberapa detik belum ada musik: tekan tombol "Play" / hasil teratas, lalu tombol media Play.
 */
internal fun CommandHandler.ensurePlaying(query: String?) {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    main.postDelayed({
        if (am.isMusicActive || needsUnlock()) return@postDelayed
        // Hasil yang cocok dengan judul dulu (paling tepat), lalu tombol Play/Shuffle.
        val tapped = ScreenControl.available && (
            (query != null && ScreenControl.clickResult(query) != null) ||
                listOf("Play", "Putar", "Shuffle", "Acak", "Play all", "Putar semua", "Shuffle play").any { ScreenControl.click(it) != null }
            )
        FirchBus.log(if (tapped) "Musik belum mulai: menekan Play" else "Musik belum mulai: tombol media Play")
        main.postDelayed({
            if (!am.isMusicActive) {
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
            }
        }, if (tapped) 2500L else 0L)
    }, 4000L)
}
