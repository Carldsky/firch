package com.firch.agent

/** Mengenali jawaban "ya" atau "tidak" (Indonesia atau Inggris) saat Firch bertanya. */
object YesNo {
    private val no = setOf(
        "tidak", "tdk", "gak", "ga", "gk", "nggak", "ngga", "enggak", "engga", "jangan", "batal", "batalkan",
        "no", "nope", "nah", "cancel", "stop", "dont", "don", "never", "salah", "bukan", "tolak", "decline", "reject", "abaikan",
        "gausah", "jgn", "ngak", "gajadi", "negative", "nevermind", "skip", "later", "nanti", "ntar", "nehi", "ogah", "nay"
    )
    private val yes = setOf(
        "ya", "iya", "iyaa", "yaa", "yes", "yeah", "yep", "yup", "ok", "oke", "okay", "okey", "okei", "boleh", "lanjut",
        "lanjutkan", "betul", "benar", "bener", "sure", "go", "gas", "silakan", "silahkan", "kirim", "send", "do",
        "yoi", "sip", "siap", "please", "correct", "right", "absolutely", "call", "buka", "open", "jalankan", "angkat", "answer", "terima", "jawab", "pick",
        "yea", "yeh", "yess", "yesss", "yas", "ofc", "course", "definitely", "certainly", "affirmative", "proceed", "ayo", "ayok", "yuk", "hayuk", "gass", "gaskeun", "mantap", "okee", "okeh", "sipp", "oce", "aye", "roger", "totally", "iye", "iyo", "iyah", "yoa", "indeed", "exactly"
    )

    /** true = ya, false = tidak, null = tidak jelas. "Tidak" diperiksa dulu supaya "ya jangan" tidak dianggap ya. */
    fun parse(text: String): Boolean? {
        val words = WakeWord.normalize(text).split(" ")
        return when {
            words.any { it in no } -> false
            words.any { it in yes } -> true
            else -> null
        }
    }
}
