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
                listOf("Welcome back, sir. What can I do for you?", "Good to hear from you again, sir."),
                listOf("Halo lagi, bos. Ada yang bisa kubantu?", "Senang dengar suaramu lagi. Mau apa?")
            )
            firstToday && h in 4..10 -> pick(
                listOf("Good morning, sir. How can I help?", "Morning, sir. What's first today?"),
                listOf("Selamat pagi, bos. Ada yang bisa kubantu?", "Pagi! Mau mulai dari mana hari ini?")
            )
            h == 23 || h in 0..3 -> pick(
                listOf("You're up late, sir. What do you need?", "Still awake, sir? How can I help?"),
                listOf("Belum tidur, bos? Butuh apa?", "Masih melek nih. Ada yang bisa kubantu?")
            )
            else -> pick(
                listOf(
                    "Yes sir?", "I'm listening, sir.", "Yes sir, how can I help?", "What can I do for you, sir?",
                    "At your service, sir.", "Right here, sir.", "Go ahead, sir."
                ),
                listOf("Ya, bos?", "Aku dengar.", "Iya, ada apa?", "Ada yang bisa kubantu?", "Siap, bos.", "Aku di sini.", "Silakan.")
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
        listOf("", "", "Alright. ", "Got it. ", "Sure thing. ", "Okay. ", "Hmm, okay. "),
        listOf("", "", "Oke. ", "Siap. ", "Baik. ", "Oke deh. ", "Hmm, oke. ")
    )

    fun ack() = pick(
        listOf("", "Sure. ", "Okay. ", "Alright. ", "On it. ", "Right away. ", "Consider it done. "),
        listOf("", "Siap. ", "Oke. ", "Baik. ", "Langsung. ", "Segera. ", "Beres. ")
    )

    fun cancelled() = pick(
        listOf("Okay, cancelled.", "No problem, I won't.", "Alright, never mind.", "Got it, cancelled.", "Sure, forget it."),
        listOf("Oke, batal.", "Siap, gak jadi.", "Oke, gak usah.", "Baik, dibatalkan.", "Oke, lupakan saja.")
    )

    fun neverMind() = pick(
        listOf("Okay, never mind.", "No worries, sir.", "Alright, let me know if you need anything."),
        listOf("Oke, gak jadi.", "Santai, bos.", "Oke, bilang aja kalau butuh sesuatu.")
    )

    fun yesOrNo() = pick(
        listOf("Sorry sir, yes or no?", "Should I go ahead, sir? Yes or no?", "I didn't catch that. Yes or no, sir?"),
        listOf("Maaf, ya atau tidak?", "Jadi lanjut gak? Ya atau tidak?", "Aku kurang dengar. Ya atau tidak?")
    )

    fun sayAgain() = pick(
        listOf("Sorry sir, say that again?", "Pardon me, sir?", "Could you repeat that, sir?", "Sorry, I missed that. Once more?"),
        listOf("Maaf, bisa diulang?", "Hah, gimana tadi?", "Coba ulangi, bos?", "Maaf, aku kelewatan. Sekali lagi?")
    )

    fun thanks() = pick(
        listOf("You're welcome, sir.", "Anytime, sir.", "My pleasure.", "Happy to help, sir.", "No problem at all."),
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
        listOf("Yes, sir?", "I'm listening.", "Yes?", "Right here, sir."),
        listOf("Ya?", "Aku dengerin.", "Iya, bos?", "Di sini.")
    )

    fun isThatAll() = pick(
        listOf("That's all, sir?", "Anything else, sir?", "Is that all, sir?"),
        listOf("Udah itu aja?", "Ada lagi?", "Itu aja, bos?")
    )

    fun thinking() = pick(
        listOf("Hmm, let me think.", "Let me think.", "One moment.", "Hmm."),
        listOf("Hmm, sebentar.", "Aku pikir dulu.", "Sebentar ya.", "Hmm.")
    )

    fun dontKnow() = pick(
        listOf(
            "Sorry sir, I don't know how to do that yet.",
            "Hmm, I'm not sure how to do that, sir.",
            "I didn't quite get that, sir. Could you say it differently?",
            "That one's beyond me for now, sir."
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
            "open" -> pick(listOf("Want me to open $what like usual, sir?", "Shall I open $what, like always?"),
                listOf("Mau buka $what seperti biasa?", "Buka $what kayak biasanya?"))
            "music" -> pick(listOf("Some music on $what like usual, sir?", "Shall I put on some music, like always?"),
                listOf("Mau putar musik di $what seperti biasa?", "Setel musik kayak biasanya?"))
            else -> pick(listOf("Want to play $what like usual, sir?", "Shall I play $what again?"),
                listOf("Mau putar $what seperti biasa?", "Putar $what lagi kayak biasanya?"))
        }
    }

    fun didntCatch() = t("Sorry sir, I didn't catch that.", "Maaf, aku gak dengar jelas.")
    fun goodbye() = t("I'll be here if you need me, sir.", "Aku standby ya, panggil aja kalau perlu.")
    fun wontDoIt() = t("Okay, I won't do it.", "Oke, gak jadi kulakukan.")
}
