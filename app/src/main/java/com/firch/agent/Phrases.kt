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
        "halo", "yo", "ok", "oke", "okay", "firch", "kamu", "you", "just", "quickly", "now", "sekarang"
    ).map { it.split(" ") }.sortedByDescending { it.size }

    /** Basa-basi di akhir kalimat. */
    private val suffixes = listOf(
        "for me please", "for me", "please", "pls", "dong", "ya", "yah", "deh", "sih", "thanks", "thank you", "makasih",
        "firch", "sir", "bro", "for me now", "right now", "now", "sekarang", "buat aku", "buat saya", "untuk aku",
        "untuk saya", "ok", "oke"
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
        Regex("^googling (.+)") to "search $1"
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
