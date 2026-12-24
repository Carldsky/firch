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

internal val playVerbs = setOf(
    "putar", "putarkan", "putarin", "puter", "puterin", "puterkan", "play", "playing", "setel", "setelin", "mainkan", "nyetel",
        "mutar", "muter", "mutarin", "setelkan", "mainin", "stream", "blast"
)
internal val songWords = setOf(
    "lagu", "lagunya", "song", "songs", "music", "musik", "the", "a", "some", "dong", "tolong", "coba", "aku", "saya", "me"
)
internal val trailingWords = setOf("di", "on", "pakai", "pake", "lewat", "via", "in", "with", "using", "dong", "ya", "app", "aplikasi")

/** [pkg] kosong = dicari dari nama aplikasi di HP ([labels]), untuk aplikasi tanpa package tetap. */
internal data class MusicApp(val name: String, val pkg: String, val labels: List<String> = emptyList())

private val archiveMusic = MusicApp("ArchiveMusic", "", listOf("archivemusic", "archivemusik", "archivetune", "archive"))

/** Kata yang diucapkan → aplikasi musik. Urutan = pilihan otomatis jika tidak disebut (ArchiveMusic dulu). */
internal val musicApps = linkedMapOf(
    "archive music" to archiveMusic,
    "archivemusic" to archiveMusic,
    "archive musik" to archiveMusic,
    "arsip musik" to archiveMusic,
    "archive" to archiveMusic,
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

internal fun CommandHandler.installed(pkg: String) = pkg.isNotEmpty() && context.packageManager.getLaunchIntentForPackage(pkg) != null

/** Package aplikasi musik di HP ini (ArchiveMusic dicari lewat namanya), atau null jika tidak terpasang. */
internal fun CommandHandler.resolve(app: MusicApp): MusicApp? {
    if (app.labels.isEmpty()) return app.takeIf { installed(it.pkg) }
    val found = installedApps().firstOrNull { (label, _) ->
        val l = label.lowercase().replace(" ", "")
        app.labels.any { l.contains(it) }
    } ?: return null
    return MusicApp(found.first, found.second)
}

internal fun CommandHandler.defaultMusicApp(): MusicApp? = musicApps.values.distinct().firstNotNullOfOrNull { resolve(it) }

private val anySong = setOf(
    "terserah", "bebas", "apa aja", "apa saja", "random", "acak", "anything", "whatever", "surprise me", "terserah kamu", "yang mana aja"
)

internal fun CommandHandler.playMusic(text: String): Reply {
    val named = musicApps.entries.filter { text.contains(it.key) }.maxByOrNull { it.key.length }
    val query = (named?.let { text.replace(it.key, " ") } ?: text)
        .split(" ").filter { it.isNotEmpty() }
        .dropWhile { it in playVerbs || it in songWords }
        .dropLastWhile { it in trailingWords }
        .dropWhile { it in trailingWords }
        .joinToString(" ")
    remember { s -> playMusic("play $s" + (named?.let { " on ${it.key}" } ?: "")) }

    val app = when {
        named != null -> resolve(named.value) ?: return Reply(t("${named.value.name} is not installed, sir.", "${named.value.name} belum terpasang."))
        else -> defaultMusicApp()
    }
    if (app == null) {
        if (query.isEmpty()) return mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, t("Resuming.", "Dilanjutkan."))
        return youtube("putar $query di youtube")
    }
    if (query.isEmpty()) {
        // "play music": buka aplikasinya, lalu tanya mau lagu apa.
        val open = context.packageManager.getLaunchIntentForPackage(app.pkg)
        if (open == null || !start(open)) return Reply(t("I couldn't open ${app.name}, sir.", "${app.name} gak bisa dibuka."))
        noteApp(app)
        Habits.record(context, "putar musik", "music:${app.name}")
        return followUp(t("${app.name} is open. What song should I play, sir?", "${app.name} sudah terbuka. Mau lagu apa?")) { ans ->
            if (ans in anySong) {
                ensurePlaying(null)
                Reply(t("Alright, playing something on ${app.name}.", "Oke, kuputarkan musik di ${app.name}."))
            } else playSong(app, ans.split(" ").dropWhile { it in playVerbs || it in songWords }.joinToString(" ").ifEmpty { ans })
        }
    }
    return playSong(app, query)
}

private fun CommandHandler.noteApp(app: MusicApp) {
    lastAppPkg = app.pkg
    lastAppName = app.name
    lastAppAt = System.currentTimeMillis()
}

/**
 * Memutar [query] di [app]. Aplikasi yang mendukung "putar dari pencarian" (Spotify, …) langsung memutar;
 * yang lain (ArchiveMusic, …) dibuka, lalu Firch mengetik judulnya di kolom cari dan menekan hasil yang cocok.
 */
internal fun CommandHandler.playSong(app: MusicApp, query: String): Reply {
    val where = t(" on ${app.name}", " di ${app.name}")
    val search = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        .putExtra(SearchManager.QUERY, query)
        .setPackage(app.pkg)
    val direct = app.labels.isEmpty() && context.packageManager.resolveActivity(search, 0) != null
    noteApp(app)
    Habits.record(context, "putar $query", "song:$query")
    if (direct) {
        if (!start(search)) return Reply(t("I couldn't play music, sir.", "Musiknya gak bisa diputar."))
        ensurePlaying(query)
        return Reply(t("Playing $query$where.", "Memutar $query$where."))
    }
    if (!ScreenControl.available) return needAccessibility()
    val inFront = ScreenControl.foregroundPackage() == app.pkg
    if (!inFront) {
        val open = context.packageManager.getLaunchIntentForPackage(app.pkg)
        if (open == null || !start(open)) return Reply(t("I couldn't open ${app.name}, sir.", "${app.name} gak bisa dibuka."))
    }
    main.postDelayed({
        ScreenControl.searchInApp(query) { ok ->
            if (ok) ensurePlaying(query, force = true)
            else sayLater(t("I couldn't find the search box in ${app.name}, sir.", "Kolom cari di ${app.name} gak ketemu."))
        }
    }, if (inFront) 300L else 2500L)
    return Reply(t("Looking for $query$where.", "Mencari $query$where."))
}

/** Tombol media (pause, next, …) ke aplikasi musik yang sedang aktif; jalan juga saat HP terkunci. */
internal fun CommandHandler.mediaKey(code: Int, done: String): Reply {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    return Reply(done)
}

/** Langsung cari di Google (sudah ditanyakan sebelumnya). */
internal fun CommandHandler.googleIt(query: String): Reply {
    val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
    return if (start(search) || start(web)) Reply(Talk.searching(query))
    else Reply(t("I couldn't open a browser, sir.", "Browser-nya gak bisa dibuka."))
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
internal fun CommandHandler.ensurePlaying(query: String?, force: Boolean = false) {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    if (query != null) { lastSongQuery = query; lastSongAt = System.currentTimeMillis() }
    val playButtons = listOf("Play", "Putar", "Shuffle", "Acak", "Play all", "Putar semua", "Shuffle play", "Mainkan")
    fun pressPlayButton() = playButtons.firstNotNullOfOrNull { ScreenControl.click(it) }
    fun mediaPlay() {
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY))
    }
    // Dicoba beberapa kali dan dicek apakah lagunya benar-benar berbunyi:
    // tekan pertama bisa saja hanya mengenai saran pencarian, bukan lagunya.
    fun attempt(round: Int) {
        if (!FirchService.running || needsUnlock()) return
        // force + percobaan pertama: lagu lain yang masih berbunyi tidak dihitung, kecuali judulnya cocok.
        if (playingOk(am, query, strict = force && round == 0)) {
            if (round > 0) FirchBus.log("Musik sudah berbunyi")
            // Seperti pelayan: lapor kalau lagunya sudah jalan (hanya kalau tadi harus dicari/ditekan dulu).
            if (query != null && (force || round > 0)) playingTitle()?.let { sayLater(Talk.nowPlaying(it.trim())) }
            return
        }
        if (round >= 3 || !ScreenControl.available) {
            mediaPlay()
            FirchBus.log("Musik belum mulai: tombol media Play")
            main.postDelayed({
                if (FirchService.running && !am.isMusicActive && query != null) sayLater(
                    t("I found $query but it won't start. Please tap the song, sir.", "$query sudah ketemu tapi belum mau diputar. Tolong tekan lagunya ya.")
                )
            }, 2500)
            return
        }
        val hit = when (round) {
            0 -> query?.let { ScreenControl.clickResult(it) } ?: pressPlayButton()
            1 -> query?.let { ScreenControl.clickResult(it) } ?: ScreenControl.clickNth(1) ?: pressPlayButton()
            else -> pressPlayButton() ?: ScreenControl.clickNth(1)
        }
        FirchBus.log("Musik belum mulai (coba ${round + 1}): " + (hit?.let { "menekan \"${it.take(30)}\"" } ?: "tidak ada yang bisa ditekan"))
        main.postDelayed({ attempt(round + 1) }, if (hit != null) 2500L else 800L)
    }
    main.postDelayed({ attempt(0) }, if (force) 3000L else 4000L)
}

/** Lagu terakhir yang dicari Firch, untuk "start the music" sesudahnya. */
private var lastSongQuery: String? = null
private var lastSongAt = 0L

/** Musik berbunyi (dan, jika judulnya terlihat, cocok dengan [query]). [strict]: judul wajib terlihat dan cocok. */
private fun CommandHandler.playingOk(am: AudioManager, query: String?, strict: Boolean): Boolean {
    if (!am.isMusicActive) return false
    if (query == null) return !strict
    val title = playingTitle() ?: return !strict
    val t = title.lowercase()
    val words = query.lowercase().split(" ").filter { it.length > 2 }
    return words.isEmpty() || words.count { t.contains(it) } * 2 >= words.size
}

/** Judul + penyanyi lagu yang sedang diputar (butuh akses notifikasi), atau null. */
internal fun CommandHandler.playingTitle(): String? {
    if (!WhatsappListener.isEnabled(context)) return null
    val msm = context.getSystemService(android.media.session.MediaSessionManager::class.java) ?: return null
    val s = runCatching { msm.getActiveSessions(android.content.ComponentName(context, WhatsappListener::class.java)) }
        .getOrNull().orEmpty()
        .firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING } ?: return null
    val m = s.metadata ?: return null
    val title = m.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: return null
    return title + " " + (m.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: "")
}

internal val startMusicKeys = arrayOf(
    "start the music", "start music", "start musik", "start the song", "star the music", "start musiknya", "start lagunya",
    "play the music", "play it", "play now", "play the song", "mulai musik", "mulai musiknya", "mulai lagu", "mulai lagunya",
    "mulai putar", "putar sekarang", "putar musiknya", "putar lagunya", "lanjut musik", "lanjutin musik", "lanjutin lagu",
    "nyalain musik", "nyalakan musik", "nyalain lagu", "nyalakan lagu", "musiknya mulai", "kok gak diputar", "kok ga diputar",
    "belum diputar", "belum muter", "gak muter", "ga muter", "not playing", "it s not playing"
)

/** "start the music": lagu yang baru dicari belum berbunyi → tekan lagunya; selain itu tombol media Play. */
internal fun CommandHandler.startMusic(): Reply {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val recent = lastSongQuery?.takeIf { System.currentTimeMillis() - lastSongAt < 10 * 60_000L }
    if (ScreenControl.available && !am.isMusicActive) {
        val q = recent
        val hit = q?.let { ScreenControl.clickResult(it) } ?: listOf("Play", "Putar", "Shuffle", "Acak", "Putar semua", "Play all")
            .firstNotNullOfOrNull { ScreenControl.click(it) }
        if (hit != null) {
            FirchBus.log("Mulai musik: menekan \"${hit.take(30)}\"")
            ensurePlaying(q)
            return Reply(t("Starting it now, sir.", "Oke, kuputar sekarang."))
        }
    }
    return mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, t("Playing.", "Diputar."))
}

// ---- "Lagu apa ini?" ----

internal val nowPlayingKeys = arrayOf(
    "lagu apa ini", "ini lagu apa", "lagu apa yang diputar", "lagu apa yang lagi diputar", "judul lagu", "judul lagunya",
    "lagunya apa", "lagu siapa ini", "ini lagu siapa", "siapa penyanyinya", "siapa yang nyanyi", "penyanyinya siapa",
    "what song is this", "what s this song", "what is this song", "what s playing", "what is playing", "who sings this",
    "who is singing", "name of this song", "song name", "lagu apa sekarang", "sekarang lagu apa"
)

/** Judul dan penyanyi dari pemutar musik yang aktif (butuh akses notifikasi Firch). */
internal fun CommandHandler.nowPlaying(): Reply {
    if (!WhatsappListener.isEnabled(context)) return Reply(
        t(
            "I need notification access to see what's playing. Turn it on from WhatsApp messages in the Firch app, sir.",
            "Aku butuh akses notifikasi untuk tahu lagunya. Aktifkan lewat menu Pesan WA di aplikasi Firch."
        )
    )
    val msm = context.getSystemService(android.media.session.MediaSessionManager::class.java)
    val sessions = runCatching {
        msm.getActiveSessions(android.content.ComponentName(context, WhatsappListener::class.java))
    }.getOrNull().orEmpty()
    val session = sessions.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
        ?: sessions.firstOrNull()
        ?: return Reply(t("Nothing is playing right now, sir.", "Lagi gak ada lagu yang diputar."))
    val meta = session.metadata
    val title = meta?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
    val artist = (meta?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
        ?: meta?.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST))?.trim().orEmpty()
    if (title.isEmpty()) return Reply(t("I can't see the song title, sir.", "Judul lagunya gak kelihatan."))
    val playing = session.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
    FirchBus.log("Lagu: $title — $artist (${session.packageName})")
    return Reply(
        when {
            artist.isEmpty() -> t("This is $title.", "Ini lagu $title.")
            playing -> t("This is $title by $artist.", "Ini $title, dari $artist.")
            else -> t("The last song was $title by $artist. It's paused.", "Lagu terakhir $title, dari $artist. Lagi dijeda.")
        }
    )
}

// ---- Antrean: "abis ini putar separuh aku", "play shape of you next", "tambahkan noah ke antrean" ----

private val queuePatterns = listOf(
    Regex("^(?:abis|habis|setelah|sesudah|nanti|terus) ini (?:putar|putarkan|puter|puterin|play|setel|setelin|mainkan)?\\s*(?:lagu|lagunya)?\\s*(.+)$"),
    Regex("^(?:putar|putarkan|play|setel) (?:lagu )?(.+?) (?:abis ini|habis ini|setelah ini|sesudah ini|next|berikutnya|selanjutnya)$"),
    Regex("^(?:add|put) (.+?) (?:to|in|on) (?:the |my )?queue$"),
    Regex("^queue (?:up )?(.+)$"),
    Regex("^(?:tambahkan|tambahin|tambah|masukkan|masukin|taruh) (?:lagu )?(.+?) (?:ke|di) (?:antrean|antrian|queue)(?: lagu)?$"),
    Regex("^(?:antrekan|antriin|antreankan) (?:lagu )?(.+)$")
)

/** Judul lagu yang mau dimasukkan antrean, atau null jika bukan perintah antrean. */
internal fun queueQuery(text: String): String? {
    for (p in queuePatterns) {
        val q = p.find(text)?.groupValues?.get(1)?.trim() ?: continue
        val clean = q.split(" ").filter { it !in setOf("dong", "ya", "lagu", "song", "the") }.joinToString(" ")
        if (clean.isNotEmpty()) return clean
    }
    return null
}

internal fun CommandHandler.queueSong(query: String): Reply {
    if (!ScreenControl.available) return needAccessibility()
    val fg = ScreenControl.foregroundPackage()
    val app = musicApps.values.distinct().firstNotNullOfOrNull { resolve(it)?.takeIf { a -> a.pkg == fg } }
        ?: defaultMusicApp() ?: return Reply(t("I couldn't find a music app, sir.", "Aplikasi musiknya gak ketemu."))
    val inFront = fg == app.pkg
    if (!inFront) {
        val open = context.packageManager.getLaunchIntentForPackage(app.pkg)
        if (open == null || !start(open)) return Reply(t("I couldn't open ${app.name}, sir.", "${app.name} gak bisa dibuka."))
    }
    val indo = Lang.indo
    main.postDelayed({
        ScreenControl.searchInApp(query) { ok ->
            if (!ok) {
                sayLater(if (indo) "Kolom cari di ${app.name} gak ketemu." else "I couldn't find the search box in ${app.name}, sir.", indo)
                return@searchInApp
            }
            main.postDelayed({
                ScreenControl.queueResult(query) { hit ->
                    FirchBus.log(if (hit != null) "Antrean: $query ($hit)" else "Antrean gagal: $query")
                    sayLater(
                        when {
                            hit == null -> if (indo) "Maaf, aku gak nemu tombol antrean untuk $query." else "Sorry sir, I couldn't add $query to the queue."
                            else -> if (indo) "Oke, $query diputar setelah lagu ini." else "Done, $query will play next."
                        }, indo
                    )
                    // Kembali dari pencarian ke pemutar.
                    if (hit != null) main.postDelayed({ FirchAccessibility.instance?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) }, 600)
                }
            }, 3000)
        }
    }, if (inFront) 300L else 2500L)
    return Reply(t("Adding $query to the queue.", "Aku masukkan $query ke antrean."))
}
