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
import com.firch.agent.Lang.t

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
        if (texts.isEmpty()) return Reply(Talk.didntCatch())
        // Jawab dalam bahasa yang kamu pakai.
        Lang.follow(texts.first())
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
        return Reply(Talk.dontKnow(), understood = false)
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
        if (rest.isEmpty()) return followUp(t("What did you mean, sir?", "Maksudnya apa?")) { ans -> fn(ans) }
        // Koreksi berisi perintah lengkap ("bukan, telpon mama"): kerjakan perintah itu.
        val verbs = openVerbs + callVerbs + messageStarts + playVerbs + setOf("cari", "search", "alarm")
        if (rest.first() in verbs) return handle(rest.joinToString(" "))
        FirchBus.log("Koreksi: ${rest.joinToString(" ")}")
        return fn(rest.joinToString(" "))
    }

    /** Jawaban atas pertanyaan balik Firch ("Who should I text?" → "sayang"). */
    fun answer(next: (String) -> Reply?, alternatives: List<String>): Reply {
        val texts = alternatives.map { Phrases.simplify(WakeWord.normalize(it)) }.filter { it.isNotBlank() }
        if (texts.isEmpty()) return Reply(Talk.didntCatch(), understood = false)
        Lang.follow(texts.first())
        if (texts.any { it in cancelPhrases }) {
            return Reply(Talk.neverMind())
        }
        for (text in texts) {
            deferred = null
            return finish(next(text) ?: continue)
        }
        return Reply(t("Sorry sir, I didn't get that.", "Maaf, aku kurang paham."), understood = false)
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
        return Reply(t("Please touch the fingerprint sensor, sir.", "Sentuh sensor sidik jarinya, ya."), afterUnlock = pending, speechAfterUnlock = reply.speech)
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
            // "ingatkan aku minum obat jam 8", "remind me to call mom in 10 minutes", "pengingat apa saja?"
            words.any { it in remindWords } -> reminder(text)
            // "jangan ganggu sejam", "don't disturb me until 5", "boleh ganggu lagi"
            has(*quietOffKeys) -> quietOff()
            has(*quietOnKeys) -> quietOn(text)
            has("berhenti", "tidur", "goodbye", "matikan firch", "stop listening", "selamat tinggal") ->
                ask(t("Shall I go to sleep, sir?", "Aku istirahat dulu?")) { Reply(t("Goodbye sir.", "Dadah, bos."), stop = true) }
            text in endPhrases -> Reply(t("Alright, sir. Call me if you need me.", "Oke, panggil aja kalau perlu."), endConversation = true)
            fix != null -> fix
            has("terima kasih", "makasih", "thanks", "thank you") -> Reply(Talk.thanks())
            has("siapa kamu", "who are you") -> Reply(t("I am Firch, your personal assistant.", "Aku Firch, asisten pribadimu."))
            chat != null -> Reply(chat)
            has("senter", "flashlight", "flash", "torch") ->
                ask(
                    if (torchOff(words)) t("Turn off the flashlight?", "Matikan senter?")
                    else t("Turn on the flashlight?", "Nyalakan senter?")
                ) { torch(words) }
            has("alarm") -> alarm(text)
            has("jam berapa", "pukul berapa", "what time") -> time()
            has("tanggal", "hari apa", "what day", "date") -> date()
            has("baterai", "battery", "batre") -> battery()
            has("volume", "suara") && volumeDirection(words) != 0 -> {
                val up = volumeDirection(words) > 0
                ask(if (up) t("Turn the volume up?", "Naikkan volume?") else t("Turn the volume down?", "Turunkan volume?")) { volume(up) }
            }
            // "putar lagu tulus di spotify", "play shape of you" (bukan "putar video kucing di youtube")
            words.first() in playVerbs && !(has("youtube") && !has("music", "musik")) -> playMusic(text)
            has("youtube") -> youtube(text)
            // "telpon ayang di wa", "call my babe from whatsapp", "vc ayang", "telepon 0812…"
            // "text to sayang i love you", "kirim pesan ke sayang aku kangen"
            // Chat sedang terbuka: "bilang aku kangen" langsung ke orang itu.
            words.first() in messageStarts && (activeChat() != null || words.getOrNull(1) !in setOf("me", "aku", "saya", "gue", "gw")) ->
                sendMessage(words)
            // Kontrol musik yang sedang diputar.
            has("pause", "jeda", "stop music", "stop musik", "hentikan musik", "hentikan lagu", "matikan musik", "matikan lagu") ->
                ask(t("Pause the music?", "Jeda musiknya?")) { mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, t("Paused.", "Dijeda.")) }
            has("next", "skip", "selanjutnya", "berikutnya", "ganti lagu") ->
                ask(t("Next song?", "Lagu berikutnya?")) { mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, t("Next song.", "Lagu berikutnya.")) }
            has("previous", "sebelumnya", "lagu tadi") ->
                ask(t("Previous song?", "Lagu sebelumnya?")) { mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, t("Previous song.", "Lagu sebelumnya.")) }
            has("resume", "lanjutkan musik", "lanjutkan lagu") ->
                ask(t("Resume the music?", "Lanjutkan musiknya?")) { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, t("Resuming.", "Dilanjutkan.")) }
            words.any { it in callVerbs } && words.first() !in openVerbs -> call(words)
            // Kata "buka/open" boleh di mana saja: "yo open my google bro".
            words.any { it in openVerbs } -> openApp(words.drop(words.indexOfFirst { it in openVerbs } + 1).joinToString(" "))
            words.first() in setOf("cari", "search", "google", "carikan") -> webSearch(words.drop(1).joinToString(" "))
            // Kata "buka" kadang tidak tertangkap ("my whatsapp"): buka jika namanya jelas cocok.
            else -> findApp(text, strict = true)?.let { app -> ask(t("Open ${app.first}?", "Buka ${app.first}?")) { launch(app) } }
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
        val clock = String.format(Locale.US, "%d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        return Reply(t("It's $clock, sir.", "Sekarang jam $clock."))
    }

    private fun date(): Reply {
        val fmt = SimpleDateFormat("EEEE, d MMMM yyyy", if (Lang.indo) Locale("id", "ID") else Locale.US).format(Date())
        return Reply(t("Today is $fmt, sir.", "Hari ini $fmt."))
    }

    private fun battery(): Reply {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return Reply(
            if (bm.isCharging) t("Battery is at $level percent and charging, sir.", "Baterai $level persen, lagi dicas.")
            else t("Battery is at $level percent, sir.", "Baterai $level persen.")
        )
    }

    private fun torchOff(words: List<String>) = words.any { it in setOf("mati", "matikan", "off", "padamkan", "padam") }

    private fun torch(words: List<String>): Reply {
        val off = torchOff(words)
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return try {
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return Reply(t("This phone has no flashlight, sir.", "HP ini gak punya senter."))
            cm.setTorchMode(id, !off)
            Reply(if (off) t("Flashlight off.", "Senter mati.") else t("Flashlight on.", "Senter nyala."))
        } catch (e: Exception) {
            Reply(t("I couldn't control the flashlight, sir.", "Maaf, senternya gak bisa kuatur."))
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
        return Reply(if (up) t("Volume up.", "Volume naik.") else t("Volume down.", "Volume turun."))
    }

    private fun alarm(text: String): Reply {
        remember { s -> alarm("alarm $s") }
        val m = Regex("(\\d{1,2})(?:[:. ](\\d{2}))?").find(text)
            ?: return followUp(t("What time should I set the alarm for, sir?", "Alarmnya jam berapa?")) { ans -> alarm("alarm $ans") }
        var hour = m.groupValues[1].toInt()
        val minute = m.groupValues[2].toIntOrNull() ?: 0
        val afternoon = Regex("\\b(sore|malam|pm|siang)\\b").containsMatchIn(text)
        if (afternoon && hour in 1..11 && !(text.contains("siang") && hour >= 10)) hour += 12
        if (hour > 23 || minute > 59) return Reply(t("That is not a valid time, sir.", "Jamnya gak valid."))
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Firch")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val clock = String.format(Locale.US, "%d:%02d", hour, minute)
        return ask(t("Set an alarm for $clock?", "Pasang alarm jam $clock?")) {
            if (start(intent)) Reply(t("Alarm set for $clock, sir.", "Alarm jam $clock sudah dipasang."))
            else Reply(t("I couldn't find a clock app, sir.", "Aplikasi jamnya gak ketemu."))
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
        return ask(t("Search YouTube for $query?", "Cari $query di YouTube?")) {
            if (start(app) || start(web)) Reply(t("Searching YouTube for $query.", "Mencari $query di YouTube."))
            else Reply(t("I couldn't open YouTube, sir.", "YouTube-nya gak bisa dibuka."))
        }
    }

    // ---- Pengingat ----

    private val remindWords = setOf(
        "ingatkan", "ingetin", "ingatin", "ingetkan", "remind", "reminder", "reminders", "pengingat", "pengingatku"
    )
    private val remindVerbs = setOf("ingatkan", "ingetin", "ingatin", "ingetkan", "remind")
    private val deleteWords = setOf("hapus", "delete", "clear", "cancel", "batalkan", "batal", "remove", "hilangkan")
    private val taskLead = remindWords + setOf(
        "me", "aku", "saya", "gue", "gw", "ku", "to", "untuk", "buat", "biar", "supaya", "agar", "set", "a", "an", "bikin",
        "buatkan", "tolong", "about", "for", "that", "bahwa", "kalau", "kalo", "nanti", "ya", "dong", "please", "i", "should",
        "need", "harus", "perlu", "ke", "soal", "tentang", "new", "baru"
    )
    private val taskTrail = setOf(
        "di", "on", "at", "ya", "dong", "nanti", "please", "pada", "tolong", "later", "lagi", "today", "hari", "ini", "pukul",
        "jam", "in", "dalam", "and", "dan", "yang"
    )

    private fun taskOf(text: String) = text.split(" ").filter { it.isNotEmpty() }
        .dropWhile { it in taskLead }.dropLastWhile { it in taskTrail }.joinToString(" ")

    private fun reminder(text: String): Reply {
        val words = text.split(" ")
        val found = TimeWords.find(text)
        if (found == null && words.none { it in remindVerbs }) {
            // "pengingat apa saja", "my reminders", "hapus semua pengingat"
            return if (words.any { it in deleteWords }) clearReminders() else listReminders()
        }
        val task = taskOf(found?.rest ?: text)
        remember { s -> reminder("ingatkan $task $s") }
        if (found == null) {
            return followUp(t("When should I remind you, sir?", "Kapan aku harus mengingatkan?")) { ans ->
                val f = TimeWords.find(ans) ?: TimeWords.find("jam $ans")
                if (f == null) Reply(t("Sorry, I didn't get the time.", "Maaf, jamnya kurang jelas."))
                else scheduleReminder(task, f.at, f.relative)
            }
        }
        return scheduleReminder(task, found.at, found.relative)
    }

    private fun scheduleReminder(task: String, at: Long, relative: Boolean): Reply {
        if (task.isEmpty()) {
            return followUp(t("What should I remind you about?", "Mau diingatkan soal apa?")) { ans ->
                taskOf(ans).takeIf { it.isNotEmpty() }?.let { scheduleReminder(it, at, relative) }
            }
        }
        val whenText = if (relative) t("in ", "dalam ") + TimeWords.duration(at - System.currentTimeMillis()) else TimeWords.clock(at)
        return ask(t("Remind you to $task $whenText?", "Kuingatkan $task $whenText?")) {
            Reminders.add(context, at, task)
            Reply(t("Done. I'll remind you to $task $whenText.", "Siap, nanti kuingatkan $task $whenText."))
        }
    }

    private fun listReminders(): Reply {
        val items = Reminders.all(context)
        if (items.isEmpty()) return Reply(t("You have no reminders, sir.", "Belum ada pengingat."))
        val list = items.take(5).joinToString(", ") { "${it.text} ${TimeWords.clock(it.at)}" }
        val count = items.size
        return Reply(t("You have $count reminder" + (if (count == 1) "" else "s") + ": $list.", "Ada $count pengingat: $list."))
    }

    private fun clearReminders(): Reply {
        val count = Reminders.all(context).size
        if (count == 0) return Reply(t("You have no reminders, sir.", "Belum ada pengingat."))
        return ask(t("Delete all $count reminder" + (if (count == 1) "" else "s") + "?", "Hapus semua $count pengingat?")) {
            Reminders.clear(context)
            Reply(t("All reminders deleted.", "Semua pengingat sudah dihapus."))
        }
    }

    // ---- Jangan ganggu ----

    private val quietOnKeys = arrayOf(
        "jangan ganggu", "jangan diganggu", "don t disturb", "dont disturb", "do not disturb", "mode senyap", "quiet mode",
        "mode diam", "be quiet", "diam dulu"
    )
    private val quietOffKeys = arrayOf(
        "boleh ganggu", "boleh diganggu", "quiet mode off", "turn off quiet", "matikan mode senyap", "matikan jangan ganggu",
        "matikan mode diam", "mode senyap mati", "you can disturb", "disturb me again", "nonaktifkan mode senyap",
        "selesai mode senyap", "end quiet", "stop quiet", "stop do not disturb"
    )

    private fun quietOn(text: String): Reply {
        val now = System.currentTimeMillis()
        val found = TimeWords.find(text, now)
        val until = found?.at ?: (now + 60 * 60_000L)
        val span = if (found == null || found.relative) t("for ", "selama ") + TimeWords.duration(until - now)
        else t("until " + TimeWords.clock(until).removePrefix("at "), "sampai " + TimeWords.clock(until))
        return ask(t("Turn on do not disturb $span?", "Aktifkan mode jangan ganggu $span?")) {
            Prefs.setQuietUntil(context, until)
            FirchBus.changed()
            Reply(
                t(
                    "Okay. I won't read your messages or reminders out loud $span. Reminders will still show as notifications.",
                    "Oke, $span aku gak bacakan pesan atau pengingat. Pengingat tetap muncul di notifikasi."
                )
            )
        }
    }

    private fun quietOff(): Reply {
        if (!Prefs.isQuiet(context)) return Reply(t("Do not disturb is already off, sir.", "Mode jangan ganggu memang sudah mati."))
        Prefs.setQuietUntil(context, 0L)
        FirchBus.changed()
        return Reply(t("Do not disturb is off. I'll read your messages again.", "Mode jangan ganggu mati. Pesan akan kubacakan lagi."))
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
        if (query.isEmpty()) return ask(t("Resume the music?", "Lanjutkan musiknya?")) { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, t("Resuming.", "Dilanjutkan.")) }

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
            if (start(intent)) Reply(t("Playing $query$where.", "Memutar $query$where."))
            else Reply(t("I couldn't play music, sir.", "Musiknya gak bisa diputar."))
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
        if (query.isBlank()) return followUp(t("What should I search for, sir?", "Mau cari apa?")) { ans -> webSearch(ans) }
        val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query)
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)))
        return ask(t("Search Google for $query?", "Cari $query di Google?")) {
            if (start(search) || start(web)) Reply(t("Searching for $query.", "Mencari $query."))
            else Reply(t("I couldn't open a browser, sir.", "Browser-nya gak bisa dibuka."))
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
            return ask(if (viaWa) t("Call $digits on WhatsApp?", "Telepon $digits lewat WhatsApp?") else t("Call $digits?", "Telepon $digits?")) {
                if (viaWa) openWhatsappChat(digits, digits) else phoneCall(digits, digits)
            }
        }

        val name = words.filter { it !in callVerbs && it !in waWords && it !in callFillers }.joinToString(" ")
        val extra = (if (video) listOf("video") else emptyList()) + (if (viaWa) listOf("whatsapp") else emptyList())
        remember { s -> call(listOf("call") + s.split(" ") + extra) }
        // Chat seseorang sedang terbuka: "telpon dia" / "call her" = telepon WA orang itu.
        activeChat()?.takeIf { name.isEmpty() || name in pronouns }?.let { c ->
            val number = c.numbers.firstOrNull() ?: contacts.whatsappNumber(c)
            return ask(if (video) t("Video call ${c.spokenName} on WhatsApp?", "Video call ${c.spokenName} lewat WhatsApp?") else t("Call ${c.spokenName} on WhatsApp?", "Telepon ${c.spokenName} lewat WhatsApp?")) {
                whatsappCall(c, number, video)
            }
        }
        if (name.isEmpty()) {
            return followUp(t("Who should I call, sir?", "Mau telepon siapa?")) { ans -> call(listOf("call") + ans.split(" ") + extra) }
        }
        if (!contacts.hasPermission) return noContactsPermission()
        val contact = contacts.find(name) ?: run {
            FirchBus.log("Kontak \"$name\" tidak ditemukan. " + contacts.diagnose(name))
            return Reply(notFound(name))
        }
        // Nomor biasa jika ada; jika tidak, nomor dari data WhatsApp kontak itu.
        val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact)

        val who = contact.spokenName
        if (!viaWa) {
            return if (number != null) ask(t("Call $who?", "Telepon $who?")) { phoneCall(number, who) }
            else Reply(t("$who has no phone number, sir. Try saying on WhatsApp.", "$who gak punya nomor telepon. Coba bilang lewat WA."))
        }
        return ask(
            if (video) t("Video call $who on WhatsApp?", "Video call $who lewat WhatsApp?")
            else t("Call $who on WhatsApp?", "Telepon $who lewat WhatsApp?")
        ) { whatsappCall(contact, number, video) }
    }

    private fun whatsappCall(contact: Contacts.Contact, number: String?, video: Boolean): Reply {
        // Supaya konfirmasi "Start voice call?" dari WhatsApp ditekan otomatis.
        FirchAccessibility.arm(if (video) FirchAccessibility.Target.VIDEO_CALL else FirchAccessibility.Target.VOICE_CALL)
        if (!FirchAccessibility.isEnabled(context)) FirchBus.log("WA: aktifkan \"Telepon WA otomatis\" di Firch agar langsung tersambung")
        val direct = contacts.whatsappCallIntent(contact, video)
        if (direct != null && start(direct)) {
            val who = contact.spokenName
            return Reply(if (video) t("Video calling $who on WhatsApp.", "Video call $who di WhatsApp.") else t("Calling $who on WhatsApp.", "Menelepon $who di WhatsApp."))
        }
        if (direct != null) FirchBus.log("WA: panggilan langsung ditolak WhatsApp, membuka chat")
        return if (number != null) openWhatsappChat(number, contact.spokenName)
        else Reply(notOnWhatsapp(contact.spokenName))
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

    // ---- Konteks: chat yang sedang terbuka ----

    /** Orang yang chat-nya baru dibuka/dikirimi: "kirim pesan aku kangen" tanpa menyebut nama lagi. */
    private var activeContact: Contacts.Contact? = null
    private var activeAt = 0L
    private var whatsappOpenedAt = 0L
    private val contextMs = 5 * 60_000L

    private fun setActive(contact: Contacts.Contact) {
        activeContact = contact
        activeAt = System.currentTimeMillis()
        whatsappOpenedAt = activeAt
    }

    private fun activeChat() = activeContact?.takeIf { System.currentTimeMillis() - activeAt < contextMs }
    private fun whatsappRecent() = System.currentTimeMillis() - whatsappOpenedAt < contextMs

    private val chatWords = setOf("chat", "chatnya", "obrolan", "percakapan", "conversation", "chatroom", "room")
    private val pronouns = setOf("dia", "her", "him", "them", "she", "he", "doi", "orangnya")

    /** "buka chat sayang", "open my chat with sayang". */
    private fun openChat(nameWords: List<String>): Reply {
        val name = nameWords.filter { it !in chatWords && it !in waWords && it !in callFillers && it !in fillers && it != "s" }
            .joinToString(" ")
        if (name.isEmpty() || name in pronouns) {
            activeChat()?.let { return openChatWith(it) }
            return followUp(t("Whose chat should I open, sir?", "Buka chat siapa?")) { ans -> openChat(ans.split(" ")) }
        }
        if (!contacts.hasPermission) return noContactsPermission()
        remember { s -> openChat(s.split(" ")) }
        val contact = contacts.find(name) ?: run {
            FirchBus.log("Kontak \"$name\" tidak ditemukan. " + contacts.diagnose(name))
            return Reply(notFound(name))
        }
        return openChatWith(contact)
    }

    private fun openChatWith(contact: Contacts.Contact): Reply {
        val who = contact.spokenName
        val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact) ?: return Reply(notOnWhatsapp(who))
        return ask(t("Open your chat with $who?", "Buka chat $who?")) {
            if (!start(contacts.whatsappChatIntent(number))) return@ask Reply(cantOpenWhatsapp())
            setActive(contact)
            // Langsung tanya isi pesannya; perintah lain ("buka youtube") tetap dijalankan sebagai perintah.
            followUp(t("Your chat with $who is open. What should I send?", "Chat $who sudah terbuka. Mau kirim apa?")) { ans ->
                val first = ans.split(" ").first()
                if (first in openVerbs || first in callVerbs || first in playVerbs || first in messageStarts) handle(ans)
                else confirmMessage(contact, ans.split(" "))
            }
        }
    }

    /** "text to sayang i love you": nama kontak di depan, sisanya isi pesan. */
    private fun sendMessage(words: List<String>): Reply {
        val rest = words.dropWhile { it in messageLead }
        val active = activeChat()
        if (rest.isEmpty() && active != null) return confirmMessage(active, emptyList())
        if (rest.isEmpty()) return followUp(t("Who should I text, sir?", "Mau kirim pesan ke siapa?")) { ans -> sendMessage(listOf("text") + ans.split(" ")) }
        if (!contacts.hasPermission) return noContactsPermission()

        // Coba 1–3 kata pertama sebagai nama; pilih yang paling cocok (seri: yang terpendek).
        val all = contacts.all()
        val match = (1..minOf(3, rest.size)).mapNotNull { k ->
            contacts.findScored(rest.take(k).joinToString(" "), all)?.let { Triple(it.first, it.second, k) }
        }.minWithOrNull(compareBy({ it.second }, { it.third }))
        // Tanpa "ke/to <nama>" yang jelas, pesan untuk chat yang sedang terbuka: "kirim pesan aku kangen".
        val explicit = words.take(words.size - rest.size).any { it in setOf("to", "ke", "untuk", "buat", "kepada", "sama", "pada") }
        if (active != null && !explicit && (match == null || match.second > 0)) {
            remember { s -> sendMessage(listOf("text") + s.split(" ")) }
            return confirmMessage(active, rest)
        }
        val best = match
            ?: run {
                FirchBus.log("Kontak \"${rest.first()}\" tidak ditemukan. " + contacts.diagnose(rest.first()))
                remember { s -> sendMessage(listOf("text") + s.split(" ") + rest.drop(1)) }
                return Reply(notFound(rest.first()))
            }
        val (contact, _, nameWords) = best
        remember { s -> sendMessage(listOf("text") + s.split(" ") + rest.drop(nameWords)) }
        return confirmMessage(contact, rest.drop(nameWords))
    }

    /** Membalas pesan WhatsApp yang baru dibacakan: tanya isi balasannya. */
    fun replyTo(senderName: String): Reply {
        val contact = contacts.find(senderName) ?: return Reply(notFound(senderName))
        setActive(contact)
        return followUp(whatToSay(contact.spokenName)) { ans -> confirmMessage(contact, ans.split(" ")) }
    }

    private fun confirmMessage(contact: Contacts.Contact, messageWords: List<String>): Reply {
        val message = messageWords.dropWhile { it in messageSeparators }.joinToString(" ")
            .replaceFirstChar { it.uppercase() }
        if (message.isEmpty()) {
            return followUp(whatToSay(contact.spokenName)) { ans -> confirmMessage(contact, ans.split(" ")) }
        }

        val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact)
            ?: return Reply(notOnWhatsapp(contact.spokenName))
        val who = contact.spokenName
        return ask(t("Send \"$message\" to $who?", "Kirim \"$message\" ke $who?")) {
            FirchBus.log("Pesan ke ${contact.name}: $message")
            setActive(contact)
            FirchAccessibility.arm(FirchAccessibility.Target.SEND)
            if (!start(contacts.whatsappChatIntent(number, message))) Reply(cantOpenWhatsapp())
            else if (FirchAccessibility.isEnabled(context)) Reply(t("Sending to $who: $message.", "Mengirim ke $who: $message."))
            else Reply(t("Your message to $who is ready. Tap send, sir.", "Pesan ke $who sudah siap. Tinggal tekan kirim."))
        }
    }

    private fun openWhatsappChat(number: String, who: String): Reply =
        if (start(contacts.whatsappChatIntent(number))) Reply(t("I opened your WhatsApp chat with $who. Tap call, sir.", "Chat WA dengan $who sudah kubuka. Tinggal tekan telepon."))
        else Reply(cantOpenWhatsapp())

    private fun notFound(name: String) = t("I couldn't find $name in your contacts, sir.", "$name gak ketemu di kontakmu.")
    private fun notOnWhatsapp(who: String) = t("$who is not on WhatsApp in your contacts, sir.", "$who gak ada di WhatsApp kontakmu.")
    private fun cantOpenWhatsapp() = t("I couldn't open WhatsApp, sir.", "WhatsApp-nya gak bisa dibuka.")
    private fun whatToSay(who: String) = t("What should I say to $who, sir?", "Mau bilang apa ke $who?")
    private fun noContactsPermission() =
        Reply(t("I need permission to read your contacts. Please open Firch, sir.", "Aku butuh izin baca kontak. Buka aplikasi Firch dulu, ya."))

    /** Langsung menelepon jika izin Telepon diberikan; jika tidak, membuka layar telepon dengan nomornya. */
    private fun phoneCall(number: String, who: String): Reply {
        val canCall = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val uri = Uri.parse("tel:" + Uri.encode(number))
        return when {
            canCall && start(Intent(Intent.ACTION_CALL, uri)) -> Reply(t("Calling $who.", "Menelepon $who."))
            start(Intent(Intent.ACTION_DIAL, uri)) -> Reply(t("Dialing $who. Tap call, sir.", "Nomor $who sudah siap. Tinggal tekan panggil."))
            else -> Reply(t("I couldn't open the dialer, sir.", "Aplikasi teleponnya gak bisa dibuka."))
        }
    }

    private fun openApp(name: String): Reply {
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
            return Reply(t("I couldn't find an app called ${cleanAppName(name)}, sir.", "Aplikasi ${cleanAppName(name)} gak ketemu."))
        }
        return ask(t("Open ${app.first}?", "Buka ${app.first}?")) { launch(app) }
    }

    private fun launch(app: Pair<String, String>): Reply {
        val intent = context.packageManager.getLaunchIntentForPackage(app.second)
            ?: return Reply(t("I couldn't open ${app.first}, sir.", "${app.first} gak bisa dibuka."))
        if (app.second == "com.whatsapp") whatsappOpenedAt = System.currentTimeMillis()
        return if (start(intent)) Reply(t("Opening ${app.first}.", "Membuka ${app.first}."))
        else Reply(t("I couldn't open ${app.first}, sir.", "${app.first} gak bisa dibuka."))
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
