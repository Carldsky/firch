package com.firch.agent

import com.firch.agent.Lang.t
import java.util.Calendar

/** Obrolan ringan tanpa internet: sapaan, apa kabar, kamu bisa apa, lelucon, dll. Jawaban ikut bahasamu. */
object SmallTalk {

    private class Topic(val keys: List<String>, val answers: () -> List<String>)

    private val topics = listOf(
        Topic(listOf("how are you", "how are you doing", "apa kabar", "gimana kabar", "kabar kamu", "how s it going")) {
            listOf(
                t("I'm doing great, sir. Ready when you are.", "Baik banget, bos. Siap kapan aja."),
                t("All systems running smoothly, sir. How about you?", "Semua lancar. Kamu sendiri gimana?"),
                t("Never better, sir. How's your day going?", "Lagi fit nih. Harimu gimana?")
            )
        },
        Topic(listOf("good morning", "selamat pagi", "pagi")) {
            listOf(
                t("Good morning, sir. I hope you slept well.", "Selamat pagi, bos. Semoga tidurmu nyenyak."),
                t("Good morning, sir. Ready to start the day?", "Pagi! Siap mulai hari ini?")
            )
        },
        Topic(listOf("good afternoon", "selamat siang", "selamat sore", "siang", "sore")) {
            listOf(t("Good afternoon, sir.", if (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) < 15) "Selamat siang, bos." else "Selamat sore, bos."))
        },
        Topic(listOf("good evening", "selamat malam", "malam")) { listOf(t("Good evening, sir.", "Selamat malam, bos.")) },
        Topic(listOf("good night", "night", "met tidur", "selamat tidur", "aku mau tidur", "i m going to sleep")) {
            listOf(
                t("Good night, sir. Sleep well.", "Selamat tidur, bos. Mimpi indah."),
                t("Good night, sir. I'll be here if you need me.", "Selamat tidur. Aku jaga di sini.")
            )
        },
        Topic(listOf("i m fine", "im fine", "i am fine", "baik", "aku baik", "saya baik", "i m good too", "good")) {
            listOf(t("Glad to hear that, sir.", "Syukurlah, ikut senang."))
        },
        Topic(listOf("what can you do", "kamu bisa apa", "bisa apa aja", "help", "bantuan", "what are your features")) {
            listOf(
                t(
                    "I can open apps, call or message your contacts on WhatsApp, read your messages, play music, set alarms " +
                        "and reminders, control the flashlight and volume, search the web, and tell you the time, date and battery. Just ask, sir.",
                    "Aku bisa buka aplikasi, telepon atau kirim WA ke kontakmu, bacakan pesan masuk, putar lagu, pasang alarm " +
                        "dan pengingat, atur senter dan volume, cari di internet, dan kasih tahu jam, tanggal, dan baterai. Bilang aja."
                )
            )
        },
        Topic(listOf("who made you", "who created you", "siapa yang buat kamu", "siapa pembuatmu", "siapa yang bikin kamu")) {
            listOf(t("I was built for you, sir, as your personal assistant.", "Aku dibuat khusus buat kamu, sebagai asisten pribadimu."))
        },
        Topic(listOf("what is your name", "what s your name", "nama kamu siapa", "siapa nama kamu")) {
            listOf(t("My name is Firch, sir.", "Namaku Firch."))
        },
        Topic(listOf("i love you", "aku sayang kamu", "love you")) {
            listOf(t("That's very kind, sir. I'm always here for you.", "Aww, makasih. Aku selalu ada buat kamu."))
        },
        Topic(listOf("tell me a joke", "joke", "cerita lucu", "lelucon", "bikin aku ketawa", "make me laugh", "say something funny")) {
            if (Lang.indo) listOf(
                "Kenapa HP gak pernah kesepian? Karena dia punya banyak kontak.",
                "Bedanya kamu sama jam apa? Jam muter terus di dinding, kamu muter terus di pikiranku. Eh, maaf, salah program.",
                "Aku cerita lelucon ke HP. Dia gak ketawa, cuma getar.",
                "Kenapa programmer gak suka alam? Kebanyakan bug."
            ) else listOf(
                "Why don't programmers like nature? It has too many bugs.",
                "I told my phone a joke. It didn't laugh. It just vibrated.",
                "Why was the phone wearing glasses? Because it lost its contacts.",
                "I would tell you a UDP joke, but you might not get it."
            )
        },
        Topic(listOf("are you there", "kamu di sana", "you there", "masih di sana", "test", "tes", "testing")) {
            listOf(t("Yes sir, I'm here.", "Iya, aku di sini."), t("Always, sir.", "Selalu, bos."))
        },
        Topic(listOf("i m bored", "im bored", "aku bosan", "bosen", "gabut")) {
            listOf(t("How about some music, sir? Just say play, and the song name.", "Gimana kalau dengar lagu? Bilang aja putar, terus judulnya."))
        },
        Topic(listOf("i m tired", "im tired", "aku capek", "capek", "lelah")) {
            listOf(t("You should take a break, sir. Want me to play some relaxing music?", "Istirahat dulu, bos. Mau kuputarkan lagu santai?"))
        },
        Topic(listOf("you re awesome", "you are awesome", "good job", "nice", "mantap", "keren", "pinter")) {
            listOf(
                t("Thank you, sir. I try my best.", "Makasih, aku berusaha yang terbaik."),
                t("Aw, thanks sir. That means a lot.", "Wah, makasih. Seneng dengarnya."),
                t("Just doing my job, sir.", "Udah tugasku, bos.")
            )
        },
        Topic(listOf("i m sad", "im sad", "aku sedih", "sedih", "lagi sedih", "i feel bad", "galau")) {
            listOf(
                t("I'm sorry to hear that, sir. Do you want me to play something to cheer you up?", "Duh, aku ikut sedih. Mau kuputarkan lagu biar lebih baik?"),
                t("That's tough, sir. Maybe call someone you love? I can do that for you.", "Berat ya. Mau telepon orang tersayang? Aku bisa bantu.")
            )
        },
        Topic(listOf("i m happy", "im happy", "aku senang", "aku seneng", "lagi seneng", "lagi bahagia")) {
            listOf(t("That's great to hear, sir!", "Wah, ikut senang!"), t("Love that, sir. Keep it up.", "Mantap, pertahankan ya."))
        },
        Topic(listOf("i m hungry", "im hungry", "aku lapar", "laper", "lapar")) {
            listOf(
                t("Time for a snack, sir. Want me to search for food nearby?", "Waktunya makan. Mau kucarikan makanan terdekat?"),
                t("Go grab something to eat, sir. You deserve it.", "Makan dulu sana, bos. Jangan sampai sakit.")
            )
        },
        Topic(listOf("i m stressed", "im stressed", "aku stres", "stres", "pusing", "aku pusing")) {
            listOf(
                t("Take a deep breath, sir. One thing at a time.", "Tarik napas dulu. Satu-satu aja."),
                t("Maybe a short break and some music would help, sir.", "Mungkin istirahat sebentar sambil dengar lagu bisa bantu.")
            )
        },
        Topic(listOf("i m sick", "im sick", "aku sakit", "lagi sakit", "gak enak badan", "nggak enak badan")) {
            listOf(
                t(
                    "Get some rest, sir, and drink plenty of water. I hope you feel better soon.",
                    "Istirahat ya, banyak minum air. Semoga cepat sembuh. Mau kuingatkan minum obat?"
                )
            )
        },
        Topic(listOf("i m lonely", "im lonely", "aku kesepian", "kesepian", "sepi")) {
            listOf(
                t("I'm here with you, sir. Want me to call someone?", "Aku nemenin kok. Mau kutelepon seseorang?"),
                t("You're not alone, sir. Shall I call Sayang for you?", "Kamu gak sendiri. Mau kutelepon sayang?")
            )
        },
        Topic(listOf("i miss her", "aku kangen dia", "kangen sayang", "aku kangen sayang", "i miss my babe")) {
            listOf(
                t("Why don't you tell her, sir? Just say text sayang, and I'll send it.", "Bilang aja ke dia. Ucapkan kirim pesan ke sayang, nanti kukirim."),
                t("Want me to call her, sir? Just say call sayang.", "Mau kutelepon dia? Bilang aja telpon sayang.")
            )
        },
        Topic(listOf("i m back", "im back", "aku pulang", "aku udah pulang", "aku sudah pulang", "aku balik")) {
            listOf(t("Welcome back, sir.", "Selamat datang lagi, bos."), t("Good to have you back, sir.", "Akhirnya pulang juga."))
        },
        Topic(listOf("are you smart", "kamu pintar", "kamu pinter gak", "are you human", "kamu manusia")) {
            listOf(
                t("I'm just your assistant, sir, but I'm learning more every update.", "Aku cuma asistenmu, tapi tiap update makin pintar."),
                t("Not human, sir, but always on your side.", "Bukan manusia, tapi selalu di pihakmu.")
            )
        },
        Topic(listOf("hello", "hi", "hai", "halo", "hey")) {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            listOf(
                when {
                    h < 11 -> t("Good morning, sir.", "Pagi, bos.")
                    h < 18 -> t("Hello, sir.", "Halo, bos.")
                    else -> t("Good evening, sir.", "Malam, bos.")
                }
            )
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
