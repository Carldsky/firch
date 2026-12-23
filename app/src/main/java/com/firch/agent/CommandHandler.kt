package com.firch.agent

import android.Manifest
import android.app.KeyguardManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.MediaStore
import android.view.KeyEvent
import android.provider.AlarmClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Hasil satu perintah: kalimat jawaban Firch, dan apakah Firch harus berhenti.
 * [pending] diisi jika Firch bertanya dulu ("Open WhatsApp?"): aksinya baru dijalankan setelah dijawab "ya".
 * [afterUnlock] diisi jika HP terkunci: aplikasi baru dibuka setelah sidik jari.
 */
data class Reply(
    val speech: String,
    val stop: Boolean = false,
    val pending: (() -> Reply)? = null,
    /** Firch bertanya balik ("What should I say?"); jawabanmu diteruskan ke sini. */
    val followUp: ((String) -> Reply?)? = null,
    /** false = Firch tidak paham; saat percakapan berlanjut, Firch diam saja dan kembali menunggu "Hello Firch". */
    val understood: Boolean = true,
    /** true = percakapan selesai ("that's all"), kembali menunggu "Hello Firch". */
    val endConversation: Boolean = false,
    val afterUnlock: Intent? = null,
    val speechAfterUnlock: String = ""
)

/**
 * Menerjemahkan perintah suara (Indonesia atau Inggris) menjadi aksi di HP.
 * Setiap fungsi perintah mengembalikan null jika kalimatnya bukan untuknya.
 */
class CommandHandler(private val context: Context) {

    private val contacts = Contacts(context)

    /** Aplikasi yang tertunda karena HP terkunci; dibuka setelah kunci dibuka. */
    private var deferred: Intent? = null

    fun execute(alternatives: List<String>): Reply {
        val texts = alternatives.map { WakeWord.normalize(it) }.filter { it.isNotBlank() }
        if (texts.isEmpty()) return Reply("Sorry sir, I didn't catch that.")
        for (text in texts) {
            deferred = null
            return finish(handle(text) ?: continue)
        }
        // Tidak cocok dengan perintah apa pun, tapi baru saja ada perintah: anggap ini lanjutannya
        // (mis. Firch salah dengar "wa" lalu kamu bilang "whatsapp").
        val guess = Phrases.simplify(texts.first())
        if (guess.split(" ").size <= 3) recentRedo()?.let { fn ->
            deferred = null
            fn(guess)?.let { return finish(it) }
        }
        return Reply("Sorry sir, I don't know how to do that yet.", understood = false)
    }

    // ---- Ingatan singkat: koreksi perintah sebelumnya ----

    /** Mengulang perintah terakhir dengan subjek baru ("bukan, instagram"). */
    private var redo: ((String) -> Reply?)? = null
    private var redoAt = 0L
    private val memoryMs = 20_000L

    private fun remember(fn: (String) -> Reply?) {
        redo = fn
        redoAt = System.currentTimeMillis()
    }

    private fun recentRedo() = redo?.takeIf { System.currentTimeMillis() - redoAt < memoryMs }

    /** Kata pembuka koreksi; yang bisa berdiri sendiri ("bukan") langsung ditanya "maksudnya apa?". */
    private val correctionMarkers = listOf(
        "no i mean", "no i meant", "i mean", "i meant", "not that", "bukan itu", "bukan", "maksudku", "maksud aku",
        "maksud saya", "maksudnya", "salah", "eh", "no", "nope", "instead", "ganti", "yang bener", "sorry"
    )
    private val standaloneMarkers = setOf("bukan", "bukan itu", "salah", "not that", "maksudnya")
    private val correctionFillers = setOf(
        "i", "mean", "meant", "maksudku", "maksud", "aku", "saya", "yang", "itu", "ke", "to", "the", "one", "but", "tapi",
        "eh", "no", "bukan", "salah", "sorry", "maaf", "jadi", "aja", "saja", "instead", "please"
    )

    private fun correction(text: String): Reply? {
        val fn = recentRedo() ?: return null
        val marker = correctionMarkers.firstOrNull { text == it || text.startsWith("$it ") } ?: return null
        if (text == marker && marker !in standaloneMarkers) return null
        val rest = text.removePrefix(marker).split(" ").filter { it.isNotEmpty() }
            .dropWhile { it in correctionFillers }.dropLastWhile { it in correctionFillers }
        if (rest.isEmpty()) return followUp("What did you mean, sir?") { ans -> fn(ans) }
        // Koreksi berisi perintah lengkap ("bukan, telpon mama"): kerjakan perintah itu.
        val verbs = openVerbs + callVerbs + messageStarts + playVerbs + setOf("cari", "search", "alarm")
        if (rest.first() in verbs) return handle(rest.joinToString(" "))
        FirchBus.log("Koreksi: ${rest.joinToString(" ")}")
        return fn(rest.joinToString(" "))
    }

    /** Jawaban atas pertanyaan balik Firch ("Who should I text?" → "sayang"). */
    fun answer(next: (String) -> Reply?, alternatives: List<String>): Reply {
        val texts = alternatives.map { Phrases.simplify(WakeWord.normalize(it)) }.filter { it.isNotBlank() }
        if (texts.isEmpty()) return Reply("Sorry sir, I didn't catch that.", understood = false)
        if (texts.any { it in cancelPhrases }) {
            return Reply("Okay, never mind.")
        }
        for (text in texts) {
            deferred = null
            return finish(next(text) ?: continue)
        }
        return Reply("Sorry sir, I didn't get that.", understood = false)
    }

    /** Membatalkan pertanyaan balik (seluruh jawaban harus persis ini, supaya pesan "gak papa" tidak dianggap batal). */
    private val cancelPhrases = setOf(
        "cancel", "batal", "batalkan", "never mind", "nevermind", "gak jadi", "ga jadi", "nggak jadi", "enggak jadi",
        "tidak jadi", "jangan", "forget it", "lupakan"
    )

    /** Firch bertanya balik dan menunggu jawabanmu. */
    private fun followUp(question: String, next: (String) -> Reply?) = Reply(question, followUp = next)

    /** Menjalankan aksi yang sudah disetujui ("ya"). */
    fun confirm(action: () -> Reply): Reply {
        deferred = null
        return finish(action())
    }

    private fun finish(reply: Reply): Reply {
        val pending = deferred ?: return reply
        deferred = null
        return Reply("Please touch the fingerprint sensor, sir.", afterUnlock = pending, speechAfterUnlock = reply.speech)
    }

    /** Firch bertanya dulu; [action] baru dijalankan setelah dijawab "ya". */
    private fun ask(question: String, action: () -> Reply) = Reply(question, pending = action)

    private fun handle(raw: String): Reply? {
        // Kalimat bebas → bentuk inti: "can you send a msg to sayang tell her i love you" → "send a msg to sayang …"
        val text = Phrases.simplify(raw)
        if (text.isEmpty()) return null
        if (text != raw) FirchBus.log("Dipahami: $text")
        val words = text.split(" ")
        val chat = SmallTalk.reply(text)
        val fix = if (text in endPhrases) null else correction(text)
        fun has(vararg keys: String) = keys.any { k -> if (k.contains(" ")) text.contains(k) else k in words }

        return when {
            has("berhenti", "tidur", "goodbye", "matikan firch", "stop listening", "selamat tinggal") ->
                ask("Shall I go to sleep, sir?") { Reply("Goodbye sir.", stop = true) }
            text in endPhrases -> Reply("Alright, sir. Call me if you need me.", endConversation = true)
            fix != null -> fix
            has("terima kasih", "makasih", "thanks", "thank you") -> Reply("You're welcome, sir.")
            has("siapa kamu", "who are you") -> Reply("I am Firch, your personal assistant.")
            chat != null -> Reply(chat)
            has("senter", "flashlight", "flash", "torch") ->
                ask(if (torchOff(words)) "Turn off the flashlight?" else "Turn on the flashlight?") { torch(words) }
            has("alarm") -> alarm(text)
            has("jam berapa", "pukul berapa", "what time") -> time()
            has("tanggal", "hari apa", "what day", "date") -> date()
            has("baterai", "battery", "batre") -> battery()
            has("volume", "suara") && volumeDirection(words) != 0 -> {
                val up = volumeDirection(words) > 0
                ask(if (up) "Turn the volume up?" else "Turn the volume down?") { volume(up) }
            }
            // "putar lagu tulus di spotify", "play shape of you" (bukan "putar video kucing di youtube")
            words.first() in playVerbs && !(has("youtube") && !has("music", "musik")) -> playMusic(text)
            has("youtube") -> youtube(text)
            // "telpon ayang di wa", "call my babe from whatsapp", "vc ayang", "telepon 0812…"
            // "text to sayang i love you", "kirim pesan ke sayang aku kangen"
            words.first() in messageStarts && words.getOrNull(1) !in setOf("me", "aku", "saya", "gue", "gw") -> sendMessage(words)
            // Kontrol musik yang sedang diputar.
            has("pause", "jeda", "stop music", "stop musik", "hentikan musik", "hentikan lagu", "matikan musik", "matikan lagu") ->
                ask("Pause the music?") { mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, "Paused.") }
            has("next", "skip", "selanjutnya", "berikutnya", "ganti lagu") ->
                ask("Next song?") { mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Next song.") }
            has("previous", "sebelumnya", "lagu tadi") ->
                ask("Previous song?") { mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous song.") }
            has("resume", "lanjutkan musik", "lanjutkan lagu") ->
                ask("Resume the music?") { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "Resuming.") }
            words.any { it in callVerbs } && words.first() !in openVerbs -> call(words)
            // Kata "buka/open" boleh di mana saja: "yo open my google bro".
            words.any { it in openVerbs } -> openApp(words.drop(words.indexOfFirst { it in openVerbs } + 1).joinToString(" "))
            words.first() in setOf("cari", "search", "google", "carikan") -> webSearch(words.drop(1).joinToString(" "))
            // Kata "buka" kadang tidak tertangkap ("my whatsapp"): buka jika namanya jelas cocok.
            else -> findApp(text, strict = true)?.let { app -> ask("Open ${app.first}?") { launch(app) } }
        }
    }

    /** Ucapan penutup percakapan (seluruh kalimat). */
    private val endPhrases = setOf(
        "no", "nope", "nothing", "that s all", "thats all", "that is all", "no thanks", "nothing else", "i m good",
        "im good", "udah", "sudah", "udah itu aja", "itu aja", "itu saja", "cukup", "gak ada", "nggak ada", "tidak ada",
        "enggak", "gak", "nggak", "tidak", "bye", "dadah", "see you", "later", "nanti aja", "done", "selesai"
    )

    private val openVerbs = setOf("buka", "bukain", "bukakan", "open", "jalankan", "launch")

    /** Kata pengisi yang bukan bagian dari nama aplikasi. */
    private val fillers = setOf(
        "my", "the", "a", "app", "application", "please", "yo", "bro", "sir", "firch", "for", "me", "up",
        "aplikasi", "apk", "dong", "tolong", "coba", "ya", "deh", "sih", "kan", "saya", "aku", "gue", "gw", "bang", "kak"
    )

    /** Singkatan yang umum diucapkan → kemungkinan nama aplikasinya. */
    private val aliases = mapOf(
        "wa" to listOf("whatsapp"), "whatsapp" to listOf("whatsapp"), "watsap" to listOf("whatsapp"),
        "ig" to listOf("instagram"), "insta" to listOf("instagram"),
        "yt" to listOf("youtube"), "fb" to listOf("facebook"), "tele" to listOf("telegram"),
        "gmail" to listOf("gmail"), "email" to listOf("gmail"),
        "maps" to listOf("maps", "peta"), "gmaps" to listOf("maps", "peta"), "peta" to listOf("maps", "peta"),
        "playstore" to listOf("play store"), "kamera" to listOf("kamera", "camera"), "camera" to listOf("camera", "kamera"),
        "galeri" to listOf("galeri", "gallery", "foto", "photos"), "gallery" to listOf("gallery", "galeri", "photos"),
        "setting" to listOf("setelan", "settings", "pengaturan"), "settings" to listOf("settings", "setelan", "pengaturan"),
        "pengaturan" to listOf("pengaturan", "setelan", "settings"), "setelan" to listOf("setelan", "pengaturan", "settings"),
        "kalkulator" to listOf("kalkulator", "calculator"), "calculator" to listOf("calculator", "kalkulator"),
        "chrome" to listOf("chrome"), "browser" to listOf("chrome", "browser")
    )

    // ---- Perintah ----

    private fun time(): Reply {
        val c = Calendar.getInstance()
        return Reply(String.format(Locale.US, "It's %d:%02d, sir.", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)))
    }

    private fun date(): Reply =
        Reply("Today is " + SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date()) + ", sir.")

    private fun battery(): Reply {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val charging = if (bm.isCharging) " and charging" else ""
        return Reply("Battery is at $level percent$charging, sir.")
    }

    private fun torchOff(words: List<String>) = words.any { it in setOf("mati", "matikan", "off", "padamkan", "padam") }

    private fun torch(words: List<String>): Reply {
        val off = torchOff(words)
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return Reply("This phone has no flashlight, sir.")
            cm.setTorchMode(id, !off)
            Reply(if (off) "Flashlight off." else "Flashlight on.")
        } catch (e: Exception) {
            Reply("I couldn't control the flashlight, sir.")
        }
    }

    /** 1 = naik, -1 = turun, 0 = tidak jelas. */
    private fun volumeDirection(words: List<String>): Int = when {
        words.any { it in setOf("naik", "naikkan", "besar", "besarkan", "keras", "kerasin", "up", "tambah") } -> 1
        words.any { it in setOf("turun", "turunkan", "kecil", "kecilkan", "pelan", "pelankan", "down", "kurangi") } -> -1
        else -> 0
    }

    private fun volume(up: Boolean): Reply {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val dir = if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(3) { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0) }
        return Reply(if (up) "Volume up." else "Volume down.")
    }

    private fun alarm(text: String): Reply {
        remember { s -> alarm("alarm $s") }
        val m = Regex("(\\d{1,2})(?:[:. ](\\d{2}))?").find(text)
            ?: return followUp("What time should I set the alarm for, sir?") { ans -> alarm("alarm $ans") }
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        val afternoon = Regex("\\b(sore|malam|pm|siang)\\b").containsMatchIn(text)
        if (afternoon && hour in 1..11 && !(text.contains("siang") && hour >= 10)) hour += 12
        if (hour > 23 || minute > 59) return Reply("That is not a valid time, sir.")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Firch")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return ask(String.format(Locale.US, "Set an alarm for %d:%02d?", hour, minute)) {
            if (start(intent)) Reply(String.format(Locale.US, "Alarm set for %d:%02d, sir.", hour, minute))
            else Reply("I couldn't find a clock app, sir.")
        }
    }

    private fun youtube(text: String): Reply {
        remember { s -> youtube("putar $s di youtube") }
        val query = text
            .replace(Regex("\\b(putar|putarkan|play|cari|carikan|search|buka|open|di|on|youtube|video)\\b"), " ")
            .replace(Regex("\\s+"), " ").trim()
        if (query.isEmpty()) return openApp("youtube")
        val app = Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra(SearchManager.QUERY, query)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
        return ask("Search YouTube for $query?") {
            if (start(app) || start(web)) Reply("Searching YouTube for $query.") else Reply("I couldn't open YouTube, sir.")
        }
    }

    // ---- Musik ----

    private val playVerbs = setOf("putar", "putarkan", "puter", "puterin", "play", "setel", "setelin", "mainkan", "nyetel")
    private val songWords = setOf(
        "lagu", "lagunya", "song", "songs", "music", "musik", "the", "a", "some", "dong", "tolong", "coba", "aku", "saya", "me"
    )
    private val trailingWords = setOf("di", "on", "pakai", "pake", "lewat", "via", "in", "with", "using", "dong", "ya", "app", "aplikasi")

    private data class MusicApp(val name: String, val pkg: String)

    /** Kata yang diucapkan → aplikasi musik. Urutan = pilihan otomatis jika tidak disebut. */
    private val musicApps = linkedMapOf(
        "spotify" to MusicApp("Spotify", "com.spotify.music"),
        "youtube music" to MusicApp("YouTube Music", "com.google.android.apps.youtube.music"),
        "yt music" to MusicApp("YouTube Music", "com.google.android.apps.youtube.music"),
        "joox" to MusicApp("JOOX", "com.tencent.ibg.joox"),
        "resso" to MusicApp("Resso", "com.moonvideo.android.resso"),
        "apple music" to MusicApp("Apple Music", "com.apple.android.music"),
        "deezer" to MusicApp("Deezer", "deezer.android.app"),
        "soundcloud" to MusicApp("SoundCloud", "com.soundcloud.android")
    )

    private fun installed(pkg: String) = context.packageManager.getLaunchIntentForPackage(pkg) != null

    private fun playMusic(text: String): Reply {
        val named = musicApps.entries.firstOrNull { text.contains(it.key) }
        val query = (named?.let { text.replace(it.key, " ") } ?: text)
            .split(" ").filter { it.isNotEmpty() }
            .dropWhile { it in playVerbs || it in songWords }
            .dropLastWhile { it in trailingWords }
            .joinToString(" ")
        remember { s -> playMusic("play $s" + (named?.let { " on ${it.key}" } ?: "")) }
        if (query.isEmpty()) return ask("Resume the music?") { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, "Resuming.") }

        val app = when {
            named != null && installed(named.value.pkg) -> named.value
            named != null -> return Reply("${named.value.name} is not installed, sir.")
            else -> musicApps.values.distinct().firstOrNull { installed(it.pkg) }
        }
        val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .putExtra(SearchManager.QUERY, query)
        if (app != null) intent.setPackage(app.pkg)
        else if (context.packageManager.resolveActivity(intent, 0) == null) return youtube("putar $query di youtube")

        val where = app?.let { " on ${it.name}" } ?: ""
        return ask("Play $query$where?") {
            if (start(intent)) Reply("Playing $query$where.") else Reply("I couldn't play music, sir.")
        }
    }

    /** Tombol media (pause, next, …) ke aplikasi musik yang sedang aktif; jalan juga saat HP terkunci. */
    private fun mediaKey(code: Int, done: String): Reply {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return Reply(done)
    }

    private fun webSearch(query: String): Reply {
        remember { s -> webSearch(s) }
        if (query.isBlank()) return followUp("What should I search for, sir?") { ans -> webSearch(ans) }
        val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
        return ask("Search Google for $query?") {
            if (start(search) || start(web)) Reply("Searching for $query.") else Reply("I couldn't open a browser, sir.")
        }
    }

    private val callVerbs = setOf(
        "telepon", "telpon", "telfon", "nelpon", "nelfon", "tlp", "telp", "call", "panggil", "hubungi", "vc", "videocall"
    )
    private val waWords = setOf("wa", "whatsapp", "watsap", "whatsap", "wasap", "wassap", "whats", "app")
    private val callFillers = setOf(
        "di", "via", "lewat", "pakai", "pake", "on", "from", "with", "using", "by", "in", "ke", "dengan", "to", "make", "a",
        "the", "my", "video", "voice", "dong", "tolong", "please", "coba", "firch", "sir", "yo", "bro", "aku", "saya", "ku",
        "gue", "gw", "ya", "deh", "sekarang", "now", "give", "beri", "kasih", "an", "phone", "quick"
    )

    private fun call(words: List<String>): Reply {
        val video = words.any { it == "vc" || it == "video" || it == "videocall" }
        val viaWa = video || words.any { it in waWords && it != "app" }

        // Nomor yang disebut langsung: "telepon 0812 3456 7890".
        val digits = words.filter { w -> w.all { it.isDigit() || it == '+' } }.joinToString("")
        if (digits.length >= 5) {
            return ask("Call $digits" + (if (viaWa) " on WhatsApp?" else "?")) {
                if (viaWa) openWhatsappChat(digits, digits) else phoneCall(digits, digits)
            }
        }

        val name = words.filter { it !in callVerbs && it !in waWords && it !in callFillers }.joinToString(" ")
        val extra = (if (video) listOf("video") else emptyList()) + (if (viaWa) listOf("whatsapp") else emptyList())
        remember { s -> call(listOf("call") + s.split(" ") + extra) }
        if (name.isEmpty()) {
            return followUp("Who should I call, sir?") { ans -> call(listOf("call") + ans.split(" ") + extra) }
        }
        if (!contacts.hasPermission) return Reply("I need permission to read your contacts. Please open Firch, sir.")
        val contact = contacts.find(name) ?: run {
            FirchBus.log("Kontak \"$name\" tidak ditemukan. " + contacts.diagnose(name))
            return Reply("I couldn't find $name in your contacts, sir.")
        }
        // Nomor biasa jika ada; jika tidak, nomor dari data WhatsApp kontak itu.
        val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact)

        val who = contact.spokenName
        if (!viaWa) {
            return if (number != null) ask("Call $who?") { phoneCall(number, who) }
            else Reply("$who has no phone number, sir. Try saying on WhatsApp.")
        }
        return ask((if (video) "Video call " else "Call ") + "$who on WhatsApp?") { whatsappCall(contact, number, video) }
    }

    private fun whatsappCall(contact: Contacts.Contact, number: String?, video: Boolean): Reply {
        // Supaya konfirmasi "Start voice call?" dari WhatsApp ditekan otomatis.
        FirchAccessibility.arm(if (video) FirchAccessibility.Target.VIDEO_CALL else FirchAccessibility.Target.VOICE_CALL)
        if (!FirchAccessibility.isEnabled(context)) FirchBus.log("WA: aktifkan \"Telepon WA otomatis\" di Firch agar langsung tersambung")
        val direct = contacts.whatsappCallIntent(contact, video)
        if (direct != null && start(direct)) {
            return Reply((if (video) "Video calling " else "Calling ") + "${contact.spokenName} on WhatsApp.")
        }
        if (direct != null) FirchBus.log("WA: panggilan langsung ditolak WhatsApp, membuka chat")
        return if (number != null) openWhatsappChat(number, contact.spokenName)
        else Reply("${contact.spokenName} is not on WhatsApp in your contacts, sir.")
    }

    private val messageStarts = setOf(
        "text", "chat", "message", "msg", "pesan", "kirim", "send", "sms", "kirimin", "kirimkan", "tell", "bilang",
        "bilangin", "kabari", "kabarin", "kasih", "write", "tulis"
    )
    private val messageLead = messageStarts + setOf(
        "a", "an", "pesan", "message", "msg", "massage", "wa", "whatsapp", "to", "ke", "untuk", "buat", "my", "the", "on",
        "di", "lewat", "via", "tau", "tahu", "sama", "pada", "kepada", "sebuah"
    )
    /** Kata penyambung antara nama dan isi pesan: "… sayang and tell her i love you". */
    private val messageSeparators = setOf(
        "saying", "say", "says", "that", "and", "dan", "tell", "her", "him", "them", "bilang", "bilangin", "isinya",
        "pesannya", "katakan", "bahwa", "kalau", "kalo", "a", "an", "message", "msg", "pesan", "on", "via", "lewat",
        "wa", "whatsapp", "di", "with", "dengan"
    )

    /** "text to sayang i love you": nama kontak di depan, sisanya isi pesan. */
    private fun sendMessage(words: List<String>): Reply {
        val rest = words.dropWhile { it in messageLead }
        if (rest.isEmpty()) return followUp("Who should I text, sir?") { ans -> sendMessage(listOf("text") + ans.split(" ")) }
        if (!contacts.hasPermission) return Reply("I need permission to read your contacts. Please open Firch, sir.")

        // Coba 1–3 kata pertama sebagai nama; pilih yang paling cocok (seri: yang terpendek).
        val all = contacts.all()
        val match = (1..minOf(3, rest.size)).mapNotNull { k ->
            contacts.findScored(rest.take(k).joinToString(" "), all)?.let { Triple(it.first, it.second, k) }
        }.minWithOrNull(compareBy({ it.second }, { it.third }))
            ?: run {
                FirchBus.log("Kontak \"${rest.first()}\" tidak ditemukan. " + contacts.diagnose(rest.first()))
                remember { s -> sendMessage(listOf("text") + s.split(" ") + rest.drop(1)) }
                return Reply("I couldn't find ${rest.first()} in your contacts, sir.")
            }
        val (contact, _, nameWords) = match
        remember { s -> sendMessage(listOf("text") + s.split(" ") + rest.drop(nameWords)) }
        return confirmMessage(contact, rest.drop(nameWords))
    }

    /** Membalas pesan WhatsApp yang baru dibacakan: tanya isi balasannya. */
    fun replyTo(senderName: String): Reply {
        val contact = contacts.find(senderName) ?: return Reply("I couldn't find $senderName in your contacts, sir.")
        return followUp("What should I say to ${contact.spokenName}, sir?") { ans -> confirmMessage(contact, ans.split(" ")) }
    }

    private fun confirmMessage(contact: Contacts.Contact, messageWords: List<String>): Reply {
        val message = messageWords.dropWhile { it in messageSeparators }.joinToString(" ")
            .replaceFirstChar { it.uppercase() }
        if (message.isEmpty()) {
            return followUp("What should I say to ${contact.spokenName}, sir?") { ans -> confirmMessage(contact, ans.split(" ")) }
        }

        val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact)
            ?: return Reply("${contact.spokenName} is not on WhatsApp in your contacts, sir.")
        return ask("Send \"$message\" to ${contact.spokenName}?") {
            FirchBus.log("Pesan ke ${contact.name}: $message")
            FirchAccessibility.arm(FirchAccessibility.Target.SEND)
            if (!start(contacts.whatsappChatIntent(number, message))) Reply("I couldn't open WhatsApp, sir.")
            else if (FirchAccessibility.isEnabled(context)) Reply("Sending to ${contact.spokenName}: $message.")
            else Reply("Your message to ${contact.spokenName} is ready. Tap send, sir.")
        }
    }

    private fun openWhatsappChat(number: String, who: String): Reply =
        if (start(contacts.whatsappChatIntent(number))) Reply("I opened your WhatsApp chat with $who. Tap call, sir.")
        else Reply("I couldn't open WhatsApp, sir.")

    /** Langsung menelepon jika izin Telepon diberikan; jika tidak, membuka layar telepon dengan nomornya. */
    private fun phoneCall(number: String, who: String): Reply {
        val canCall = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val uri = Uri.parse("tel:" + Uri.encode(number))
        return when {
            canCall && start(Intent(Intent.ACTION_CALL, uri)) -> Reply("Calling $who.")
            start(Intent(Intent.ACTION_DIAL, uri)) -> Reply("Dialing $who. Tap call, sir.")
            else -> Reply("I couldn't open the dialer, sir.")
        }
    }

    private fun openApp(name: String): Reply {
        remember { s -> openApp(s) }
        if (cleanAppName(name).isEmpty()) return followUp("Which app should I open, sir?") { ans -> openApp(ans) }
        val app = findApp(name, strict = false) ?: run {
            val wanted = cleanAppName(name).replace(" ", "")
            val similar = installedApps()
                .sortedBy { (label, _) -> score(label.lowercase().replace(" ", ""), wanted) }
                .take(3).joinToString(", ") { it.first }
            FirchBus.log("Aplikasi \"${cleanAppName(name)}\" tidak ditemukan. Paling mirip: $similar")
            return Reply("I couldn't find an app called ${cleanAppName(name)}, sir.")
        }
        return ask("Open ${app.first}?") { launch(app) }
    }

    private fun launch(app: Pair<String, String>): Reply {
        val intent = context.packageManager.getLaunchIntentForPackage(app.second)
            ?: return Reply("I couldn't open ${app.first}, sir.")
        return if (start(intent)) Reply("Opening ${app.first}.") else Reply("I couldn't open ${app.first}, sir.")
    }

    /** Semua aplikasi yang bisa dibuka (punya ikon di layar utama): (nama, package). */
    private fun installedApps(): List<Pair<String, String>> {
        val pm = context.packageManager
        return pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL
        ).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
    }

    private fun cleanAppName(name: String): String =
        name.split(" ").filter { it.isNotEmpty() && it !in fillers }.joinToString(" ")

    /**
     * Mencari aplikasi terpasang (label, package) yang paling cocok dengan [name].
     * strict = true hanya menerima kecocokan yang sangat jelas (dipakai jika kata "buka" tidak terdengar).
     */
    private fun findApp(name: String, strict: Boolean): Pair<String, String>? {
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
    private fun score(label: String, target: String): Int = when {
        label == target -> 0
        target.length >= 3 && (label.contains(target) || target.contains(label) && label.length >= 3) -> 1
        else -> levenshtein(label, target) + 1
    }

    private fun levenshtein(a: String, b: String): Int {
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

    /** Telepon biasa dan alarm tetap jalan di layar kunci; yang lain menunggu sidik jari. */
    private val worksWhenLocked = setOf(Intent.ACTION_CALL, AlarmClock.ACTION_SET_ALARM)

    private fun start(intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (needsUnlock() && intent.action !in worksWhenLocked) {
            // Hanya ditunda jika memang ada aplikasi yang bisa membukanya.
            if (context.packageManager.resolveActivity(intent, 0) == null) throw ActivityNotFoundException()
            deferred = intent
        } else {
            context.startActivity(intent)
        }
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private fun needsUnlock(): Boolean {
        val km = context.getSystemService(KeyguardManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        return km.isKeyguardLocked || !pm.isInteractive
    }
}
