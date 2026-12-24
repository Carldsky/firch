package com.firch.agent

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import com.firch.agent.Lang.t
import java.util.Calendar

/**
 * Gaya bicara Firch: kalimat bervariasi, sapaan sesuai jam dan suasana,
 * sedikit basa-basi alami, supaya terdengar seperti manusia, bukan robot.
 * Semua kalimat ada versi Inggris dan Indonesia (ikut bahasa yang kamu pakai).
 */
object Talk {
    private var last = ""
    private var lastWake = 0L

    /** Pilih acak, tapi jangan sama dengan kalimat sebelumnya. */
    private fun pick(vararg options: String): String {
        val choice = options.filter { it != last }.ifEmpty { options.toList() }.random()
        last = choice
        return choice
    }

    /** Pilih dari daftar sesuai bahasa: [en] dan [id] sama panjang. */
    private fun pick(en: List<String>, id: List<String>) = pick(*(if (Lang.indo) id else en).toTypedArray())

    private fun hour() = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    /** Sapaan saat dipanggil: sesuai jam, "welcome back" setelah lama tidak dipakai, dan info baterai jika hampir habis. */
    fun greeting(context: Context): String {
        val now = SystemClock.elapsedRealtime()
        val longAway = lastWake != 0L && now - lastWake > 3 * 60 * 60 * 1000L
        val firstToday = lastWake == 0L
        lastWake = now
        val h = hour()
        val base = when {
            longAway -> pick(
                listOf("Welcome back, sir. What can I do for you?", "Good to hear from you again, sir.", "Long time no see, sir. What's up?",
                    "There you are, sir. What do you need?", "Missed you, sir. How can I help?", "Back again, sir? What's the plan?"),
                listOf("Halo lagi, bos. Ada yang bisa kubantu?", "Senang dengar suaramu lagi. Mau apa?", "Lama gak ngobrol, bos. Ada apa?")
            )
            firstToday && h in 4..10 -> pick(
                listOf("Good morning, sir. How can I help?", "Morning, sir. What's first today?", "Good morning, sir. Ready for the day?",
                    "Rise and shine, sir. What do you need?", "Morning! How did you sleep, sir?", "Good morning. Let's make today a good one, sir."),
                listOf("Selamat pagi, bos. Ada yang bisa kubantu?", "Pagi! Mau mulai dari mana hari ini?", "Pagi, bos. Siap tempur?")
            )
            h == 23 || h in 0..3 -> pick(
                listOf("You're up late, sir. What do you need?", "Still awake, sir? How can I help?", "Late night, sir? What can I do?",
                    "Burning the midnight oil, sir?", "Can't sleep, sir? I'm here.", "Night owl mode, sir. What's up?"),
                listOf("Belum tidur, bos? Butuh apa?", "Masih melek nih. Ada yang bisa kubantu?", "Begadang ya, bos? Ada apa?")
            )
            else -> pick(
                listOf(
                    "Yes sir?", "I'm listening, sir.", "Yes sir, how can I help?", "What can I do for you, sir?",
                    "At your service, sir.", "Right here, sir.", "Go ahead, sir.", "What's up, sir?", "How can I help, sir?",
                    "Ready when you are, sir.", "You called, sir?", "I'm all ears, sir.", "What do you need, sir?",
                    "Firch here. What's up?", "Standing by, sir.", "Talk to me, sir.", "Hey, sir. What's the plan?",
                    "Yes? What can I do?", "Here, sir. Fire away.", "Reporting in, sir."
                ),
                listOf("Ya, bos?", "Aku dengar.", "Iya, ada apa?", "Ada yang bisa kubantu?", "Siap, bos.", "Aku di sini.", "Silakan.", "Kenapa, bos?")
            )
        }
        val battery = runCatching {
            (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).let {
                it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) to it.isCharging
            }
        }.getOrNull()
        return if (battery != null && battery.first in 1..15 && !battery.second && Math.random() < 0.5) {
            base + " " + t("By the way, your battery is at ${battery.first} percent.", "Oh ya, baterainya tinggal ${battery.first} persen.")
        } else base
    }

    /** Pembuka sebelum bertanya "Open WhatsApp?" supaya tidak kaku. */
    fun askLead() = pick(
        listOf("", "", "Alright. ", "Got it. ", "Sure thing. ", "Okay. ", "Hmm, okay. ", "Right. ", "Understood. ", "Noted. ", "All right. "),
        listOf("", "", "Oke. ", "Siap. ", "Baik. ", "Oke deh. ", "Hmm, oke. ", "Sip. ")
    )

    fun ack() = pick(
        listOf("", "Sure. ", "Okay. ", "Alright. ", "On it. ", "Right away. ", "Consider it done. ", "You got it. ", "No problem. ",
            "Coming right up. ", "Done and done. ", "As you wish. ", "Absolutely. ", "Roger. ", "With pleasure. "),
        listOf("", "Siap. ", "Oke. ", "Baik. ", "Langsung. ", "Segera. ", "Beres. ", "Gas. ")
    )

    fun cancelled() = pick(
        listOf("Okay, cancelled.", "No problem, I won't.", "Alright, never mind.", "Got it, cancelled.", "Sure, forget it.",
            "Cancelled, sir.", "Okay, scrapping that.", "Fine by me, cancelled.", "All right, I'll drop it.", "Consider it cancelled."),
        listOf("Oke, batal.", "Siap, gak jadi.", "Oke, gak usah.", "Baik, dibatalkan.", "Oke, lupakan saja.")
    )

    fun neverMind() = pick(
        listOf("Okay, never mind.", "No worries, sir.", "Alright, let me know if you need anything.", "Sure thing. I'm here if you change your mind.",
            "No problem, sir.", "All good, sir.", "Okay. Just say the word if you need me."),
        listOf("Oke, gak jadi.", "Santai, bos.", "Oke, bilang aja kalau butuh sesuatu.")
    )

    fun yesOrNo() = pick(
        listOf("Sorry sir, yes or no?", "Should I go ahead, sir? Yes or no?", "I didn't catch that. Yes or no, sir?",
            "Is that a yes or a no, sir?", "Just to be sure, yes or no?", "Shall I do it, sir? Yes or no?", "Sorry, go ahead or not, sir?"),
        listOf("Maaf, ya atau tidak?", "Jadi lanjut gak? Ya atau tidak?", "Aku kurang dengar. Ya atau tidak?")
    )

    fun sayAgain() = pick(
        listOf("Sorry sir, say that again?", "Pardon me, sir?", "Could you repeat that, sir?", "Sorry, I missed that. Once more?",
            "Come again, sir?", "One more time, sir?", "I didn't quite get that. Again, please?", "Sorry, the mic missed that. Repeat, sir?",
            "Hmm? Say that once more, sir.", "Excuse me, sir? I didn't catch it."),
        listOf("Maaf, bisa diulang?", "Hah, gimana tadi?", "Coba ulangi, bos?", "Maaf, aku kelewatan. Sekali lagi?")
    )

    fun thanks() = pick(
        listOf("You're welcome, sir.", "Anytime, sir.", "My pleasure.", "Happy to help, sir.", "No problem at all.",
            "Don't mention it, sir.", "Always a pleasure, sir.", "Glad I could help.", "That's what I'm here for, sir.",
            "You got it, sir.", "Sure thing, sir.", "No worries."),
        listOf("Sama-sama, bos.", "Kapan aja.", "Dengan senang hati.", "Senang bisa bantu.", "Santai aja.")
    )

    /** "oke all done": percakapan selesai, Firch kembali menunggu dipanggil. */
    fun allDone() = pick(
        listOf(
            "Alright, sir. Call me if you need me.", "Got it. I'll be here, sir.", "Okay, sir. Just say Firch when you need me.",
            "Understood. I'll be around, sir.", "Very well, sir. Standing by.", "Anytime, sir. Just call my name.",
            "Okay. I'm here whenever you need me.", "Roger that, sir.", "Sure thing. Holler if you need anything.",
            "All right, sir. Enjoy your day.", "Noted, sir. I'll wait for your call."
        ),
        listOf("Oke, panggil aja kalau perlu.", "Siap, panggil Firch kalau butuh.", "Oke, aku nunggu di sini.", "Sip, kabarin aja kalau perlu.")
    )

    /** Masuk standby. */
    fun standby() = pick(
        listOf(
            "Going to standby, sir. Say wake up Firch when you need me.", "Systems off, sir. Just say wake up Firch.",
            "Alright, sleeping now. Wake me up when you need me, sir.", "Powering down, sir. Say wake up Firch to bring me back.",
            "Entering sleep mode. Good night, sir.", "Okay, taking a nap. Wake me up anytime, sir.",
            "Shutting down all systems, sir. I'll only answer to wake up Firch.", "Going quiet now, sir. Sweet dreams.",
            "Standby mode on. Just say wake up Firch, sir.", "Resting now, sir. You know how to wake me."
        ),
        listOf("Oke, aku standby. Bilang wake up Firch kalau perlu.", "Sistem mati. Bilang wake up Firch ya.", "Oke, aku tidur dulu. Bangunin aja kalau perlu.")
    )

    /** Bangun dari standby. */
    fun wokeUp() = pick(
        listOf(
            "Systems online, sir. What can I do for you?", "I'm up, sir. All systems running.", "Good to be back, sir. What do you need?",
            "Back online, sir. Ready when you are.", "Rise and shine! What's the plan, sir?", "All systems go, sir. How can I help?",
            "I'm awake, sir. What can I do?", "Booting up... done. At your service, sir.", "Hello again, sir. Firch is fully online.",
            "Reporting for duty, sir.", "Wide awake, sir. What do you need?"
        ),
        listOf("Sistem nyala lagi. Mau apa, bos?", "Aku bangun. Semua sistem jalan.", "Aku udah bangun. Ada apa, bos?")
    )

    /** Dipanggil lagi saat Firch masih mendengarkan. */
    fun stillHere() = pick(
        listOf("Yes, sir?", "I'm listening.", "Yes?", "Right here, sir.", "Still here, sir.", "I'm with you, sir.", "Go on, sir.",
            "Yep, I'm here.", "Listening, sir.", "Here, sir. What's up?", "Never left, sir."),
        listOf("Ya?", "Aku dengerin.", "Iya, bos?", "Di sini.")
    )

    fun isThatAll() = pick(
        listOf("That's all, sir?", "Anything else, sir?", "Is that all, sir?", "Anything more, sir?", "Need anything else?",
            "Will that be all, sir?", "Something else, sir?", "All set, sir?"),
        listOf("Udah itu aja?", "Ada lagi?", "Itu aja, bos?")
    )

    fun thinking() = pick(
        listOf("Hmm, let me think.", "Let me think.", "One moment.", "Hmm.", "Give me a second.", "Let me see.", "Thinking...", "Just a sec, sir."),
        listOf("Hmm, sebentar.", "Aku pikir dulu.", "Sebentar ya.", "Hmm.")
    )

    fun dontKnow() = pick(
        listOf(
            "Sorry sir, I don't know how to do that yet.",
            "Hmm, I'm not sure how to do that, sir.",
            "I didn't quite get that, sir. Could you say it differently?",
            "That one's beyond me for now, sir.",
            "I'm not sure what you mean, sir. Try saying it another way?",
            "Sorry, that's not something I can do yet.",
            "Hmm, you lost me there, sir.",
            "I haven't learned that one yet, sir. You can teach me in the app."
        ),
        listOf(
            "Maaf, aku belum bisa melakukan itu.",
            "Hmm, aku belum tahu caranya.",
            "Aku kurang paham. Coba bilang dengan cara lain?",
            "Yang itu belum bisa kulakukan, bos."
        )
    )

    /** Tawaran kebiasaan: "Mau buka ArchiveMusic seperti biasa?" */
    fun habitOffer(label: String): String {
        val kind = label.substringBefore(":")
        val what = label.substringAfter(":")
        return when (kind) {
            "open" -> pick(listOf("Want me to open $what like usual, sir?", "Shall I open $what, like always?", "The usual $what, sir?", "$what time, sir? Shall I open it?"),
                listOf("Mau buka $what seperti biasa?", "Buka $what kayak biasanya?"))
            "music" -> pick(listOf("Some music on $what like usual, sir?", "Shall I put on some music, like always?", "Music time, sir? The usual on $what?"),
                listOf("Mau putar musik di $what seperti biasa?", "Setel musik kayak biasanya?"))
            else -> pick(listOf("Want to play $what like usual, sir?", "Shall I play $what again?", "Your usual song, $what, sir?"),
                listOf("Mau putar $what seperti biasa?", "Putar $what lagi kayak biasanya?"))
        }
    }

    /** Tidak paham: tawarkan cari di Google. */
    fun offerSearch() = pick(
        listOf("That one's not in my toolkit yet, sir. Want me to Google it?", "Not something I can do myself, sir. Shall I look it up?",
            "Hmm, I can't do that one directly. Want me to search it for you?", "I'm drawing a blank, sir. Google it?",
            "Out of my league for now, sir. Should I search the web?"),
        listOf("Yang itu belum bisa kulakukan. Mau kucarikan di Google?", "Hmm, aku belum bisa. Cari di Google aja?")
    )

    fun searching(q: String) = pick(
        listOf("Here's what Google says about $q.", "Searching for $q, sir.", "Let's see what the internet thinks about $q.", "Looking it up, sir."),
        listOf("Kucarikan $q.", "Ini hasil pencarian $q.")
    )

    /** Lagu sudah benar-benar berbunyi. [song] = judul + penyanyi. */
    fun nowPlaying(song: String) = pick(
        listOf("There you go, sir. Now playing $song.", "Got it playing, sir. $song.", "And we're live. $song.",
            "Music's on, sir. $song.", "Now playing $song. Enjoy, sir."),
        listOf("Sudah diputar: $song.", "Lagunya jalan: $song.")
    )

    fun didntCatch() = pick(
        listOf("Sorry sir, I didn't catch that.", "Sorry, I missed that, sir.", "I couldn't hear that clearly, sir.", "That didn't come through, sir."),
        listOf("Maaf, aku gak dengar jelas.", "Maaf, kurang jelas.")
    )
    fun goodbye() = pick(
        listOf("I'll be here if you need me, sir.", "Call me anytime, sir.", "I'll be around, sir.", "Just say Firch when you need me."),
        listOf("Aku standby ya, panggil aja kalau perlu.", "Panggil aja kalau perlu.")
    )
    fun wontDoIt() = pick(
        listOf("Okay, I won't do it.", "Alright, I'll leave it.", "Okay, not doing it.", "Fine, I'll hold off."),
        listOf("Oke, gak jadi kulakukan.", "Oke, gak kulakukan.")
    )
}
