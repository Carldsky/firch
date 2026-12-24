package com.firch.agent

/**
 * Merapikan kalimat bebas sebelum dicocokkan dengan perintah (gratis, tanpa internet):
 * membuang basa-basi di depan/belakang ("can you", "tolong", "bisa gak", "please", "dong")
 * dan menyederhanakan pola umum, misalnya "give sayang a call" → "call sayang".
 */
object Phrases {
    /** Basa-basi di awal kalimat; dicoba berulang, yang terpanjang dulu. */
    private val prefixes = listOf(
        "i would like you to", "i want you to", "i need you to", "would you mind", "do you mind", "is it possible to",
        "could you please", "can you please", "would you please", "will you please", "can you", "could you",
        "would you", "will you", "i want to", "i wanna", "i need to", "lets", "let s", "help me", "help me to",
        "tolong dong", "tolong ya", "tolong", "bisa gak", "bisa nggak", "bisa ga", "bisa tolong", "bisakah", "bisa",
        "boleh minta", "boleh", "minta", "coba", "aku mau", "saya mau", "gue mau", "aku ingin", "saya ingin", "mau",
        "pengen", "pingin", "bantu aku", "bantu saya", "bantu", "please", "pls", "hey", "hei", "hi", "hai", "hello",
        "halo", "yo", "ok", "oke", "okay", "firch", "kamu", "you", "just", "quickly", "now", "sekarang",
        "i d like you to", "i d like to", "go ahead and", "kindly", "could you kindly", "real quick", "hey firch", "yo firch", "ok firch", "okay firch", "alright firch", "alright", "um", "uh", "umm", "hmm", "well", "so", "dude", "tolongin", "bisa minta tolong", "minta tolong", "aku pengen", "gue pengen", "gw mau", "coba deh", "sekalian", "mind", "quick", "bro"
    ).map { it.split(" ") }.sortedByDescending { it.size }

    /** Basa-basi di akhir kalimat. */
    private val suffixes = listOf(
        "for me please", "for me", "please", "pls", "dong", "ya", "yah", "deh", "sih", "thanks", "thank you", "makasih",
        "firch", "sir", "bro", "for me now", "right now", "now", "sekarang", "buat aku", "buat saya", "untuk aku",
        "untuk saya", "ok", "oke",
        "real quick", "asap", "if you can", "if you don t mind", "when you can", "for a sec", "for a second", "buddy", "mate", "man", "dude", "boss", "bos", "bang", "kak", "please firch", "thanks firch", "dulu", "yaa", "thx", "tq", "makasih ya"
    ).map { it.split(" ") }.sortedByDescending { it.size }

    /** Pola yang disederhanakan: kiri → kanan (dicocokkan per kata). */
    private val rewrites = listOf(
        Regex("^(give|make) (.+) a (call|ring)\\b") to "call $2",
        Regex("^(make|start) a (video )?call to (.+)") to "call $3 $2",
        Regex("^(make|start) a (whatsapp|wa) call to (.+)") to "call $3 on whatsapp",
        Regex("^ring (.+)") to "call $1",
        Regex("^(drop|shoot) (.+) a (message|msg|text)\\b") to "text $2",
        Regex("^kasih tau (.+)") to "tell $1",
        Regex("^kasih tahu (.+)") to "tell $1",
        Regex("^(listen to|dengerin|dengar) (.+)") to "play $2",
        Regex("^(turn|switch) on (the )?(flashlight|torch|flash)") to "nyalakan senter",
        Regex("^(turn|switch) off (the )?(flashlight|torch|flash)") to "matikan senter",
        Regex("^(turn|crank) (it |the volume |volume )?up") to "volume up",
        Regex("^(turn|crank) (it |the volume |volume )?down") to "volume down",
        Regex("^wake me up (at )?(.+)") to "alarm $2",
        Regex("^bangunin (aku |saya )?(jam )?(.+)") to "alarm $3",
        Regex("^look up (.+)") to "search $1",
        Regex("^googling (.+)") to "search $1",
        Regex("^(fire up|pull up|bring up|boot up|load up) (.+)") to "open $2",
        Regex("^go to (.+) app$") to "open $1",
        Regex("^(put on|throw on|queue up|let me hear|play me) (.+)") to "play $2",
        Regex("^(dial|buzz|hit up) (.+)") to "call $2",
        Regex("^(dm|pm) (.+)") to "text $2",
        Regex("^(stop|kill|cut|mute) (the )?(music|song|lagu|musik)$") to "pause",
        Regex("^(nyalain|hidupin|idupin|hidupkan) (.+)") to "nyalakan $2",
        Regex("^(matiin|padamin|padamkan) (.+)") to "matikan $2",
        Regex("^(what s|whats|what is) the time.*") to "what time",
        Regex("^(got|do you have|you got) the time.*") to "what time",
        Regex("^(sekarang )?jam (brp|berapa)( sekarang)?$") to "jam berapa",
        Regex("^(how much|how s my|how is my|check my|cek) (battery|baterai|batre)(.*)") to "battery"
    )

    fun simplify(text: String): String {
        var words = text.split(" ").filter { it.isNotEmpty() }
        var changed = true
        while (changed && words.isNotEmpty()) {
            changed = false
            for (p in prefixes) {
                if (words.size > p.size && words.take(p.size) == p) {
                    words = words.drop(p.size)
                    changed = true
                    break
                }
            }
            for (s in suffixes) {
                if (words.size > s.size && words.takeLast(s.size) == s) {
                    words = words.dropLast(s.size)
                    changed = true
                    break
                }
            }
        }
        var result = words.joinToString(" ")
        for ((pattern, replacement) in rewrites) {
            if (pattern.containsMatchIn(result)) {
                result = pattern.replace(result, replacement).replace(Regex("\\s+"), " ").trim()
                break
            }
        }
        return result
    }
}
