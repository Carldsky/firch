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
    val speechAfterUnlock: String = "",
    /** Diisi jika yang dicari tidak ketemu (nama kontak/aplikasi/tombol): bahan Firch belajar dari perbaikanmu. */
    val missed: String? = null,
    /** Jawaban dari otak AI: percakapan berikutnya juga dijawab AI. */
    val aiChat: Boolean = false
)

/**
 * Menerjemahkan perintah suara (Indonesia atau Inggris) menjadi aksi di HP.
 * Setiap fungsi perintah mengembalikan null jika kalimatnya bukan untuknya.
 */
class CommandHandler(internal val context: Context) {

    internal val contacts = Contacts(context)

    /** Aplikasi yang tertunda karena HP terkunci; dibuka setelah kunci dibuka. */
    internal var deferred: Intent? = null

    /** true jika perintah terakhir membuka aplikasi (langkah berikutnya perlu menunggu aplikasinya siap). */
    internal var launched = false
    internal val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Aplikasi yang terakhir dibuka Firch: "cari kucing" sesudahnya mencari di aplikasi itu. */
    internal var lastAppPkg: String? = null
    internal var lastAppName = ""
    internal var lastAppAt = 0L

    /** Orang yang chat-nya baru dibuka/dikirimi: "kirim pesan aku kangen" tanpa menyebut nama lagi. */
    internal var activeContact: Contacts.Contact? = null
    internal var activeAt = 0L
    internal var whatsappOpenedAt = 0L

    /** Perintah terakhir yang berhasil ("ulangi" / "sekali lagi"). */
    internal var lastCommand: String? = null
    /** Kalimat terakhir yang diucapkan Firch ("apa tadi?"). */
    var lastSpoken = ""

    /** Bahasa gaul & angka dalam kata dirapikan, kecuali isi pesan (supaya pesanmu terkirim apa adanya). */
    private fun tidy(text: String): String {
        val first = Phrases.simplify(text).split(" ").firstOrNull()
        return if (first in messageStarts) text else Slang.apply(text)
    }

    fun execute(alternatives: List<String>): Reply {
        val texts = alternatives.map { tidy(WakeWord.normalize(it)) }.filter { it.isNotBlank() }.distinct()
        if (texts.isEmpty()) return Reply(Talk.didntCatch())
        // Jawab dalam bahasa yang kamu pakai.
        Lang.follow(texts.first())
        usedLearned = emptyList()
        correctedWith = null
        correctedCommand = null

        // 1. Kalimat yang pernah dipelajari utuh ("matiin lampu hp" → "matikan senter").
        val phrases = Learned.phrases(context)
        for (text in texts) {
            val key = Phrases.simplify(text)
            val e = phrases[key] ?: continue
            return learnedReply(key, listOf(true to key), e.to, e.sure)
        }

        var result: Reply? = null
        var said = ""
        for (text in texts) {
            deferred = null
            result = handle(text) ?: continue
            said = Phrases.simplify(text)
            break
        }
        // 2. Tidak paham / tidak ketemu: coba potongan kata yang dipelajari ("ayangku" → "sayang").
        if (result == null || result.missed != null) {
            val aliases = Learned.aliases(context)
            if (aliases.isNotEmpty()) for (text in texts) {
                val key = Phrases.simplify(text)
                val (rewritten, used) = Learned.applyAliases(key, aliases.mapValues { it.value.to })
                if (used.isEmpty() || rewritten == key) continue
                return learnedReply(key, used.map { false to it }, rewritten, used.all { aliases.getValue(it).sure })
            }
        }
        if (result != null) return noteResult(said, finish(result))

        // Tidak cocok dengan perintah apa pun, tapi baru saja ada perintah: anggap ini lanjutannya
        // (mis. Firch salah dengar "wa" lalu kamu bilang "whatsapp").
        val guess = Phrases.simplify(texts.first())
        if (guess.split(" ").size <= 3) recentRedo()?.let { fn ->
            deferred = null
            fn(guess)?.let { return noteResult(guess, finish(it)) }
        }
        lastMiss = Miss(Phrases.simplify(texts.first()), null, System.currentTimeMillis(), rejected = false)
        Misses.add(context, Phrases.simplify(texts.first()))
        // Pelayan yang baik tidak langsung menyerah: kalimat yang cukup panjang ditawarkan untuk dicari di Google.
        val q = Phrases.simplify(texts.first())
        if (q.split(" ").size >= 3) return Reply(Talk.offerSearch(), pending = { googleIt(q) }, understood = false)
        return Reply(Talk.dontKnow(), understood = false)
    }

    // ---- Belajar otomatis dari perbaikanmu ----

    /** Kalimat yang barusan gagal (tidak paham / tidak ketemu / jawabannya kamu tolak). */
    private data class Miss(val text: String, val subject: String?, val at: Long, val rejected: Boolean)

    private var lastMiss: Miss? = null
    private var pendingLearn: Pair<String, String>? = null
    private var lastAskText: String? = null
    private var lastAskAt = 0L
    /** Ingatan yang dipakai untuk perintah ini; ditolak → dikurangi/dilupakan. */
    private var usedLearned: List<Pair<Boolean, String>> = emptyList()
    internal var correctedWith: String? = null
    internal var correctedCommand: String? = null
    private val learnWindowMs = 45_000L

    /** Memakai yang dipelajari: yang sudah yakin langsung dikerjakan, yang belum yakin ditanyakan dulu. */
    private fun learnedReply(said: String, used: List<Pair<Boolean, String>>, target: String, sure: Boolean): Reply {
        usedLearned = used
        lastAskText = said
        lastAskAt = System.currentTimeMillis()
        FirchBus.log("Dipahami (belajar): $target")
        // Ingatan yang hasilnya cuma membuka aplikasi: langsung dibuka, tanpa "Did you mean…?".
        val opensApp = target.split(" ").firstOrNull() in openVerbs
        if (opensApp && !sure) Learned.confirm(context, used)
        if (sure || opensApp) {
            deferred = null
            return finish(handle(target) ?: return Reply(Talk.dontKnow(), understood = false))
        }
        return ask(t("Did you mean \"$target\"?", "Maksudnya \"$target\"?")) {
            Learned.confirm(context, used)
            usedLearned = emptyList()
            val r = handle(target) ?: Reply(Talk.dontKnow(), understood = false)
            // Sudah dibenarkan sekali; pertanyaan "ya/tidak" perintahnya tidak diulang.
            r.pending?.invoke() ?: r
        }
    }

    /** Mencatat hasil perintah: gagal → diingat; berhasil setelah gagal → dipelajari. */
    private fun noteResult(said: String, reply: Reply): Reply {
        val now = System.currentTimeMillis()
        if (reply.missed != null) {
            lastMiss = Miss(said, reply.missed.ifEmpty { null }, now, rejected = false)
            return reply
        }
        if (!reply.understood) return reply
        if (said !in repeatCommandPhrases && said !in repeatSpeechPhrases && reply.followUp == null) lastCommand = said
        if (reply.pending != null) {
            lastAskText = said
            lastAskAt = now
        }
        val miss = lastMiss?.takeIf { now - it.at < learnWindowMs && it.text != said }
        lastMiss = null
        if (miss != null) {
            val target = when {
                correctedCommand != null -> correctedCommand
                // "telpon ayangku" (tidak ketemu) → "maksudku sayang": ganti bagian yang tidak ketemu.
                correctedWith != null && miss.subject != null && miss.text.contains(miss.subject) ->
                    miss.text.replace(miss.subject, correctedWith!!)
                correctedWith != null -> null
                // Jawaban yang kamu tolak hanya dipelajari dari koreksi ("bukan, …"), bukan perintah berikutnya.
                miss.rejected -> null
                // Perbaikan biasanya masih mirip ("buka wasap" → "buka whatsapp"); yang tidak mirip mungkin obrolan lain.
                Learned.related(miss.text, said) -> said
                else -> null
            }
            if (target != null && target != miss.text) {
                if (reply.pending != null) pendingLearn = miss.text to target
                else Learned.learn(context, miss.text, target)
            }
        }
        return reply
    }

    /** Kamu menjawab "tidak": ingatan yang dipakai dikurangi, dan kalimatnya ditandai salah paham. */
    fun rejected() {
        if (usedLearned.isNotEmpty()) Learned.reject(context, usedLearned)
        usedLearned = emptyList()
        pendingLearn = null
        val now = System.currentTimeMillis()
        lastMiss = lastAskText?.takeIf { now - lastAskAt < 30_000L }?.let { Miss(it, null, now, rejected = true) }
        lastAskText = null
    }

    // ---- Ingatan singkat: koreksi perintah sebelumnya ----

    /** Mengulang perintah terakhir dengan subjek baru ("bukan, instagram"). */
    internal var redo: ((String) -> Reply?)? = null
    internal var redoAt = 0L
    internal val memoryMs = 20_000L

    internal fun remember(fn: (String) -> Reply?) {
        redo = fn
        redoAt = System.currentTimeMillis()
    }

    internal fun recentRedo() = redo?.takeIf { System.currentTimeMillis() - redoAt < memoryMs }

    /** Kata pembuka koreksi; yang bisa berdiri sendiri ("bukan") langsung ditanya "maksudnya apa?". */
    internal val correctionMarkers = listOf(
        "no i mean", "no i meant", "i mean", "i meant", "not that", "bukan itu", "bukan", "maksudku", "maksud aku",
        "maksud saya", "maksudnya", "salah", "eh", "no", "nope", "instead", "ganti", "yang bener", "sorry"
    )
    internal val standaloneMarkers = setOf("bukan", "bukan itu", "salah", "not that", "maksudnya")
    internal val correctionFillers = setOf(
        "i", "mean", "meant", "maksudku", "maksud", "aku", "saya", "yang", "itu", "ke", "to", "the", "one", "but", "tapi",
        "eh", "no", "bukan", "salah", "sorry", "maaf", "jadi", "aja", "saja", "instead", "please"
    )

    internal fun correction(text: String): Reply? {
        val fn = recentRedo() ?: return null
        val marker = correctionMarkers.firstOrNull { text == it || text.startsWith("$it ") } ?: return null
        if (text == marker && marker !in standaloneMarkers) return null
        val rest = text.removePrefix(marker).split(" ").filter { it.isNotEmpty() }
            .dropWhile { it in correctionFillers }.dropLastWhile { it in correctionFillers }
        if (rest.isEmpty()) return followUp(t("What did you mean, sir?", "Maksudnya apa?")) { ans -> fn(ans) }
        // Koreksi berisi perintah lengkap ("bukan, telpon mama"): kerjakan perintah itu.
        val verbs = openVerbs + callVerbs + messageStarts + playVerbs + setOf("cari", "search", "alarm")
        if (rest.first() in verbs) {
            correctedCommand = rest.joinToString(" ")
            return handle(rest.joinToString(" "))
        }
        FirchBus.log("Koreksi: ${rest.joinToString(" ")}")
        correctedWith = rest.joinToString(" ")
        return fn(rest.joinToString(" "))
    }

    /** Jawaban atas pertanyaan balik Firch ("Who should I text?" → "sayang"). */
    fun answer(next: (String) -> Reply?, alternatives: List<String>): Reply {
        val texts = alternatives.map { Phrases.simplify(WakeWord.normalize(it)) }.filter { it.isNotBlank() }
        if (texts.isEmpty()) return Reply(Talk.didntCatch(), understood = false)
        if (texts.first() in repeatSpeechPhrases) return Reply(lastSpoken, followUp = next)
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
    internal val cancelPhrases = setOf(
        "cancel", "batal", "batalkan", "never mind", "nevermind", "gak jadi", "ga jadi", "nggak jadi", "enggak jadi",
        "tidak jadi", "jangan", "forget it", "lupakan",
        "skip", "lupain", "gak usah", "nggak usah", "ga usah", "gausah", "batalin", "stop it", "forget that", "scratch that", "never mind that", "abort", "ignore that", "abaikan", "no forget it", "udah gak usah", "gak jadi deh"
    )

    /** Firch bertanya balik dan menunggu jawabanmu. */
    internal fun followUp(question: String, next: (String) -> Reply?) = Reply(question, followUp = next)

    /** Menjalankan aksi yang sudah disetujui ("ya"). */
    fun confirm(action: () -> Reply): Reply {
        deferred = null
        val r = action()
        // Perintah yang menggantikan kalimat gagal berhasil dijalankan: pelajari.
        pendingLearn?.let { (from, to) -> if (r.missed == null && r.understood) Learned.learn(context, from, to) }
        pendingLearn = null
        lastAskText = null
        return finish(r)
    }

    internal fun finish(reply: Reply): Reply {
        val pending = deferred ?: return reply
        deferred = null
        return Reply(t("Please touch the fingerprint sensor, sir.", "Sentuh sensor sidik jarinya, ya."), afterUnlock = pending, speechAfterUnlock = reply.speech)
    }

    /** Firch bertanya dulu; [action] baru dijalankan setelah dijawab "ya". */
    internal fun ask(question: String, action: () -> Reply) = Reply(question, pending = action)

    internal fun handle(raw: String): Reply? {
        // Kalimat bebas → bentuk inti: "can you send a msg to sayang tell her i love you" → "send a msg to sayang …"
        val text = Phrases.simplify(raw)
        if (text.isEmpty()) return null
        if (text != raw) FirchBus.log("Dipahami: $text")
        val words = text.split(" ")
        val chat = SmallTalk.reply(text)
        val ending = isEnding(text)
        val fix = if (ending) null else correction(text)
        fun has(vararg keys: String) = keys.any { k -> if (k.contains(" ")) text.contains(k) else k in words }

        val routine = Routines.match(context, text)
        val system = systemCommand(text)
        val steps = splitSteps(text)
        val bright = brightnessAction(text)
        val louder = relativeVolume(text)
        val dateAnswer = DateMath.parse(text, Calendar.getInstance())
        val sum = Calc.evaluate(text)
        return when {
            // "you can sleep Firch", "turn off system": standby, hanya bangun dengan "wake up Firch".
            routine == null && (Standby.isCommand(text) || Standby.isCommand(raw)) -> {
                Standby.set(context, true)
                Reply(Talk.standby(), endConversation = true)
            }
            // "oke all done", "that's all sir", "udah itu aja": selesai, kembali menunggu dipanggil.
            ending && words.size > 1 -> Reply(Talk.allDone(), endConversation = true)
            // "ulangi", "sekali lagi": perintah terakhir; "apa tadi?": kalimat terakhir Firch.
            text in repeatCommandPhrases -> repeatLast()
            text in repeatSpeechPhrases -> repeatSpeech()
            text in reopenPhrases && lastAppPkg != null -> reopen()
            // "buka youtube lalu cari kucing": beberapa perintah sekaligus.
            steps.size > 1 -> sequence(steps)
            // Rutinitas buatanmu ("mode tidur") didahulukan, supaya namanya bebas dipilih.
            routine != null -> routine(routine)
            // "kunci hp", "screenshot", "kembali", "home"
            system != null -> runSystem(system)
            // "Firch, di mana kamu?" / "find my phone": HP berbunyi keras dan senter berkedip.
            has(*findPhoneKeys) || text in setOf("di mana", "dimana") -> findPhone()
            // "mode berkendara", "aku lagi nyetir", "matikan mode berkendara", "udah sampai"
            Driving.command(text) != null -> driving(Driving.command(text)!!)
            // Timer & stopwatch: "timer 10 menit", "sisa timer?", "mulai stopwatch", "stopwatch berapa?"
            isStopwatchCommand(text) -> stopwatch(text)
            isTimerCommand(text) -> timer(text)
            // "abis ini putar separuh aku", "play shape of you next"
            queueQuery(text) != null -> queueSong(queueQuery(text)!!)
            // "lagu apa ini?", "siapa penyanyinya?"
            has(*nowPlayingKeys) -> nowPlaying()
            // "tekan yang kedua", "buka nomor 3", "play the first one"
            ordinalTap(words) != null -> tapNth(ordinalTap(words)!!)
            isScrollToEnd(text) -> scrollToEnd(text)
            isBareScroll(words) -> screenScroll(listOf("scroll") + words)!!
            // Mengoperasikan aplikasi yang sedang terbuka.
            words.first() in clickVerbs && words.size > 1 -> screenClick(words)
            words.first() in typeVerbs && words.size > 1 -> screenType(words)
            has(*screenGuideKeys) -> screenGuide(text)
            has(*readScreenKeys) -> screenRead()
            words.any { it in scrollWords } && scrollDirection(words) != null -> screenScroll(words)!!
            // "ingatkan aku minum obat jam 8", "remind me to call mom in 10 minutes", "pengingat apa saja?"
            // "berapa 5 kali 7", "25 persen dari 80 ribu"
            sum != null && words.first() !in remindWords -> calculate(sum)
            words.any { it in remindWords } -> reminder(text)
            // "jangan ganggu sejam", "don't disturb me until 5", "boleh ganggu lagi"
            has(*quietOffKeys) -> quietOff()
            has(*quietOnKeys) -> quietOn(text)
            has("berhenti", "tidur", "goodbye", "matikan firch", "stop listening", "selamat tinggal") ->
                ask(t("Shall I go to sleep, sir?", "Aku istirahat dulu?")) { Reply(t("Goodbye sir.", "Dadah, bos."), stop = true) }
            ending -> Reply(Talk.allDone(), endConversation = true)
            fix != null -> fix
            has("terima kasih", "makasih", "thanks", "thank you") -> Reply(Talk.thanks())
            has("siapa kamu", "who are you") -> Reply(t("I am Firch, your personal assistant.", "Aku Firch, asisten pribadimu."))
            chat != null -> Reply(chat)
            // Perintah ringan yang mudah dibatalkan langsung dikerjakan tanpa "ya/tidak".
            has("senter", "flashlight", "flash", "torch") -> torch(words)
            bright != null -> brightness(bright)
            louder != 0 && words.first() !in messageStarts -> relativeVolumeReply(louder)
            // "kotaku medan"; "besok hujan gak?", "cuaca di bandung"
            Weather.homeCity(text) != null -> setHomeCity(Weather.homeCity(text)!!)
            Weather.isQuestion(words) && words.first() !in messageStarts && words.first() !in playVerbs &&
                !text.startsWith("apa itu") && !text.startsWith("what is") -> weather(text)
            // "berapa hari lagi tanggal 17 agustus", "hari apa natal", "tanggal berapa 30 hari lagi"
            dateAnswer != null -> dateMath(dateAnswer)
            has("alarm") && (torchOff(words) || has("stop", "hentikan", "dismiss", "batalkan", "cancel")) -> dismissAlarm()
            has("alarm") -> alarm(text)
            has("jam berapa", "pukul berapa", "what time") -> time()
            has("tanggal", "hari apa", "what day", "date") -> date()
            has("baterai", "battery", "batre") -> battery()
            has("volume", "suara") && volumeDirection(words) != 0 -> volume(volumeDirection(words) > 0)
            // "start the music", "mulai lagunya", "kok gak diputar": putar lagu yang barusan dicari.
            words.size <= 5 && has(*startMusicKeys) -> startMusic()
            // "putar lagu tulus di spotify", "play shape of you" (bukan "putar video kucing di youtube")
            words.first() in playVerbs && !(has("youtube") && !has("music", "musik")) -> playMusic(text)
            has("youtube") -> youtube(text)
            // "ada pesan dari sayang?", "read my messages"
            isInboxQuestion(words, text) -> inbox(text)
            // "telpon ayang di wa", "call my babe from whatsapp", "vc ayang", "telepon 0812…"
            // "text to sayang i love you", "kirim pesan ke sayang aku kangen"
            // Chat sedang terbuka: "bilang aku kangen" langsung ke orang itu.
            words.first() in messageStarts && (activeChat() != null || words.getOrNull(1) !in setOf("me", "aku", "saya", "gue", "gw")) ->
                sendMessage(words)
            // Kontrol musik yang sedang diputar.
            has("pause", "jeda", "stop music", "stop musik", "hentikan musik", "hentikan lagu", "matikan musik", "matikan lagu",
                "stop the music", "stop the song", "hold the music", "pause it", "pause dulu", "berhentiin lagu", "stopin lagu",
                "stop lagunya", "matiin lagu", "matiin musik", "diemin lagu", "hold on the music", "kill the music", "cut the music") ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE, t("Paused.", "Dijeda."))
            has("next", "skip", "selanjutnya", "berikutnya", "ganti lagu", "lagu lain", "skip this", "next track", "next song",
                "another song", "different song", "change the song", "change song", "lagu selanjutnya", "lewatin", "lewati", "ganti dong") ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, t("Next song.", "Lagu berikutnya."))
            has("previous", "sebelumnya", "lagu tadi", "previous track", "go back a song", "last song", "the song before",
                "balik lagu", "lagu yang tadi", "mundur lagu", "back one song") ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, t("Previous song.", "Lagu sebelumnya."))
            has("resume", "lanjutkan musik", "lanjutkan lagu", "unpause", "keep playing", "continue the music", "continue playing", "lanjutin lagunya", "terusin lagunya") ->
                mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY, t("Resuming.", "Dilanjutkan."))
            // "tutup youtube", "close whatsapp", "keluar dari instagram", "tutup aplikasi ini"
            words.first() in closeVerbs -> closeApp(words.drop(1))
            words.any { it in callVerbs } && words.first() !in openVerbs -> call(words)
            // Kata "buka/open" boleh di mana saja: "yo open my google bro".
            words.any { it in openVerbs } -> openApp(words.drop(words.indexOfFirst { it in openVerbs } + 1).joinToString(" "))
            words.first() in setOf("cari", "search", "google", "carikan") -> webSearch(words.drop(1).joinToString(" "))
            // Kata "buka" kadang tidak tertangkap ("my whatsapp"): buka jika namanya jelas cocok.
            // Membuka aplikasi tidak perlu ditanya "ya/tidak".
            else -> findApp(text, strict = true)?.let { app -> launch(app) }
                // "siapa itu bj habibie", "what is photosynthesis": dicari di Wikipedia.
                ?: Wiki.topic(text)?.let { wiki(it) }
        }
    }

    private val findPhoneKeys = arrayOf(
        "di mana kamu", "dimana kamu", "kamu di mana", "kamu dimana", "where are you", "find my phone", "cari hp",
        "cari hpku", "hp ku di mana", "hpku dimana", "hp aku dimana", "where is my phone", "where s my phone", "bunyikan hp"
    )

    private fun findPhone(): Reply {
        // Mulai berbunyi setelah Firch selesai menjawab.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ FindPhone.start(context) }, 1200)
        return Reply(t("I'm right here, sir!", "Aku di sini!"), endConversation = true)
    }

    /** Ucapan penutup percakapan (seluruh kalimat). */
    internal val endPhrases = setOf(
        "no", "nope", "nothing", "that s all", "thats all", "that is all", "no thanks", "nothing else", "i m good",
        "im good", "udah", "sudah", "udah itu aja", "itu aja", "itu saja", "cukup", "gak ada", "nggak ada", "tidak ada",
        "enggak", "gak", "nggak", "tidak", "bye", "dadah", "see you", "later", "nanti aja", "done", "selesai",
        "all done", "all good", "we re done", "were done", "i m done", "im done", "i am done", "that s it", "thats it",
        "that will be all", "that ll be all", "finished", "all finished", "done for now", "nothing more", "no more",
        "udahan", "beres", "sudah selesai", "udah selesai", "udah beres", "udah cukup", "cukup itu aja", "segitu aja",
        "that s all for now", "thats all for now", "dismissed", "over and out",
        "that s everything", "thats everything", "that s enough", "thats enough", "enough for now", "all set", "i m all set",
        "im all set", "we re good", "were good", "we re all good", "we re all set", "nothing else sir", "no that s all",
        "no thats all", "that s all i need", "that s all i needed", "that s it for now", "thats it for now", "that ll do",
        "that will do", "you may go", "carry on", "as you were", "never mind that s all", "i m finished", "all done here",
        "mission complete", "job done", "done here", "good job", "nice work", "great job",
        "udah ah", "dah", "dah itu aja", "udah gitu aja", "gitu aja", "itu doang", "udah dulu", "selesai dulu", "cukup sekian",
        "sekian", "sampai sini dulu", "sampai di sini", "ya udah", "yaudah", "udah kok", "udah beres semua", "cukup dulu",
        "udah ya", "segitu dulu", "itu aja dulu", "beres semua"
    )

    private val endLead = setOf("ok", "oke", "okay", "okey", "okei", "alright", "allright", "right", "yeah", "ya", "yep",
        "sip", "oh", "well", "so", "firch", "thanks", "thank", "you", "makasih", "nah", "yup", "great", "cool", "perfect", "nice")
    private val endTail = setOf("sir", "firch", "thanks", "thank", "you", "bro", "ya", "deh", "dulu", "dong", "now", "for",
        "makasih", "buddy", "man", "kak", "bang")

    /** Seluruh kalimat berarti "sudah selesai": "oke all done", "that's all sir thanks", "udah itu aja deh". */
    internal fun isEnding(text: String): Boolean {
        if (text in endPhrases) return true
        val w = text.split(" ").filter { it.isNotEmpty() }
        val core = w.dropWhile { it in endLead }.dropLastWhile { it in endTail }.joinToString(" ")
        return core.isNotEmpty() && core in endPhrases && core !in setOf("no", "nope", "gak", "nggak", "tidak", "enggak", "later")
    }

    internal val openVerbs = setOf("buka", "bukain", "bukakan", "open", "jalankan", "launch")

    /** Kata pengisi yang bukan bagian dari nama aplikasi. */
    internal val fillers = setOf(
        "my", "the", "a", "app", "application", "please", "yo", "bro", "sir", "firch", "for", "me", "up",
        "aplikasi", "apk", "dong", "tolong", "coba", "ya", "deh", "sih", "kan", "saya", "aku", "gue", "gw", "bang", "kak",
        "bukak", "akses", "luncurkan", "bukaain"
    )

    /** Singkatan yang umum diucapkan → kemungkinan nama aplikasinya. */
    internal val aliases = mapOf(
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

    /** Telepon biasa dan alarm tetap jalan di layar kunci; yang lain menunggu sidik jari. */
    internal val worksWhenLocked = setOf(Intent.ACTION_CALL, AlarmClock.ACTION_SET_ALARM)

    internal fun start(intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (needsUnlock() && intent.action !in worksWhenLocked) {
            // Hanya ditunda jika memang ada aplikasi yang bisa membukanya.
            if (context.packageManager.resolveActivity(intent, 0) == null) throw ActivityNotFoundException()
            deferred = intent
        } else {
            context.startActivity(intent)
            launched = true
        }
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    internal fun needsUnlock(): Boolean {
        val km = context.getSystemService(KeyguardManager::class.java)
        val pm = context.getSystemService(PowerManager::class.java)
        return km.isKeyguardLocked || !pm.isInteractive
    }
}
