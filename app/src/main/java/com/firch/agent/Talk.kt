package com.firch.agent

import android.content.Context
import android.os.BatteryManager
import android.os.SystemClock
import java.util.Calendar

/**
 * Gaya bicara Firch: kalimat bervariasi, sapaan sesuai jam dan suasana,
 * sedikit basa-basi alami, supaya terdengar seperti manusia, bukan robot.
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

    private fun hour() = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    /** Sapaan saat dipanggil: sesuai jam, "welcome back" setelah lama tidak dipakai, dan info baterai jika hampir habis. */
    fun greeting(context: Context): String {
        val now = SystemClock.elapsedRealtime()
        val longAway = lastWake != 0L && now - lastWake > 3 * 60 * 60 * 1000L
        val firstToday = lastWake == 0L
        lastWake = now
        val h = hour()
        val base = when {
            longAway -> pick("Welcome back, sir. What can I do for you?", "Good to hear from you again, sir.")
            firstToday && h in 4..10 -> pick("Good morning, sir. How can I help?", "Morning, sir. What's first today?")
            h in 23..23 || h in 0..3 -> pick("You're up late, sir. What do you need?", "Still awake, sir? How can I help?")
            else -> pick(
                "Yes sir?", "I'm listening, sir.", "Yes sir, how can I help?", "What can I do for you, sir?",
                "At your service, sir.", "Right here, sir.", "Go ahead, sir."
            )
        }
        val battery = runCatching {
            (context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).let {
                it.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) to it.isCharging
            }
        }.getOrNull()
        return if (battery != null && battery.first in 1..15 && !battery.second && Math.random() < 0.5) {
            "$base By the way, your battery is at ${battery.first} percent."
        } else base
    }

    /** Pembuka sebelum bertanya "Open WhatsApp?" supaya tidak kaku. */
    fun askLead() = pick("", "", "Alright. ", "Got it. ", "Sure thing. ", "Okay. ", "Hmm, okay. ")
    fun ack() = pick("", "Sure. ", "Okay. ", "Alright. ", "On it. ", "Right away. ", "Consider it done. ")
    fun cancelled() = pick("Okay, cancelled.", "No problem, I won't.", "Alright, never mind.", "Got it, cancelled.", "Sure, forget it.")
    fun neverMind() = pick("Okay, never mind.", "No worries, sir.", "Alright, let me know if you need anything.")
    fun yesOrNo() = pick("Sorry sir, yes or no?", "Should I go ahead, sir? Yes or no?", "I didn't catch that. Yes or no, sir?")
    fun sayAgain() = pick("Sorry sir, say that again?", "Pardon me, sir?", "Could you repeat that, sir?", "Sorry, I missed that. Once more?")
    fun thanks() = pick("You're welcome, sir.", "Anytime, sir.", "My pleasure.", "Happy to help, sir.", "No problem at all.")
    fun dontKnow() = pick(
        "Sorry sir, I don't know how to do that yet.",
        "Hmm, I'm not sure how to do that, sir.",
        "I didn't quite get that, sir. Could you say it differently?",
        "That one's beyond me for now, sir."
    )
}
