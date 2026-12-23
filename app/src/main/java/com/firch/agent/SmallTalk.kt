package com.firch.agent

import java.util.Calendar

/** Obrolan ringan tanpa internet: sapaan, apa kabar, kamu bisa apa, lelucon, dll. */
object SmallTalk {

    private class Topic(val keys: List<String>, val answers: () -> List<String>)

    private val topics = listOf(
        Topic(listOf("how are you", "how are you doing", "apa kabar", "gimana kabar", "kabar kamu", "how s it going")) {
            listOf("I'm doing great, sir. Ready when you are.", "All systems running smoothly, sir. How about you?")
        },
        Topic(listOf("good morning", "selamat pagi", "pagi")) {
            listOf("Good morning, sir. I hope you slept well.", "Good morning, sir. Ready to start the day?")
        },
        Topic(listOf("good afternoon", "selamat siang", "selamat sore", "siang", "sore")) {
            listOf("Good afternoon, sir.")
        },
        Topic(listOf("good evening", "selamat malam", "malam")) { listOf("Good evening, sir.") },
        Topic(listOf("good night", "night", "met tidur", "selamat tidur", "aku mau tidur", "i m going to sleep")) {
            listOf("Good night, sir. Sleep well.", "Good night, sir. I'll be here if you need me.")
        },
        Topic(listOf("i m fine", "im fine", "i am fine", "baik", "aku baik", "saya baik", "i m good too", "good")) {
            listOf("Glad to hear that, sir.")
        },
        Topic(listOf("what can you do", "kamu bisa apa", "bisa apa aja", "help", "bantuan", "what are your features")) {
            listOf(
                "I can open apps, call or message your contacts on WhatsApp, play music, set alarms, " +
                    "control the flashlight and volume, search the web, and tell you the time, date and battery. Just ask, sir."
            )
        },
        Topic(listOf("who made you", "who created you", "siapa yang buat kamu", "siapa pembuatmu", "siapa yang bikin kamu")) {
            listOf("I was built for you, sir, as your personal assistant.")
        },
        Topic(listOf("what is your name", "what s your name", "nama kamu siapa", "siapa nama kamu")) {
            listOf("My name is Firch, sir.")
        },
        Topic(listOf("i love you", "aku sayang kamu", "love you")) {
            listOf("That's very kind, sir. I'm always here for you.")
        },
        Topic(listOf("tell me a joke", "joke", "cerita lucu", "lelucon", "bikin aku ketawa", "make me laugh", "say something funny")) {
            listOf(
                "Why don't programmers like nature? It has too many bugs.",
                "I told my phone a joke. It didn't laugh. It just vibrated.",
                "Why was the phone wearing glasses? Because it lost its contacts.",
                "I would tell you a UDP joke, but you might not get it."
            )
        },
        Topic(listOf("are you there", "kamu di sana", "you there", "masih di sana", "test", "tes", "testing")) {
            listOf("Yes sir, I'm here.", "Always, sir.")
        },
        Topic(listOf("i m bored", "im bored", "aku bosan", "bosen", "gabut")) {
            listOf("How about some music, sir? Just say play, and the song name.")
        },
        Topic(listOf("i m tired", "im tired", "aku capek", "capek", "lelah")) {
            listOf("You should take a break, sir. Want me to play some relaxing music?")
        },
        Topic(listOf("you re awesome", "you are awesome", "good job", "nice", "mantap", "keren", "pinter")) {
            listOf("Thank you, sir. I try my best.")
        },
        Topic(listOf("hello", "hi", "hai", "halo", "hey")) {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            listOf(if (h < 11) "Good morning, sir." else if (h < 18) "Hello, sir." else "Good evening, sir.")
        }
    )

    /** Jawaban jika [text] adalah obrolan ringan (kalimat pendek yang cocok dengan salah satu topik), selain itu null. */
    fun reply(text: String): String? {
        val words = text.split(" ").size
        for (topic in topics) {
            for (key in topic.keys) {
                val keyWords = key.split(" ").size
                // Kata tunggal ("malam", "pagi") harus diucapkan sendirian, supaya "alarm 7 malam" tidak dianggap sapaan.
                val hit = text == key ||
                    (keyWords > 1 && words <= keyWords + 2 && Regex("\\b${Regex.escape(key)}\\b").containsMatchIn(text))
                if (hit) return topic.answers().random()
            }
        }
        return null
    }
}
