package com.firch.agent

/** Variasi kalimat supaya Firch terdengar seperti manusia, bukan robot yang mengulang kalimat yang sama. */
object Talk {
    private var last = ""

    /** Pilih acak, tapi jangan sama dengan kalimat sebelumnya. */
    private fun pick(vararg options: String): String {
        val choice = options.filter { it != last }.ifEmpty { options.toList() }.random()
        last = choice
        return choice
    }

    fun greeting() = pick("Yes sir?", "I'm listening, sir.", "Yes sir, how can I help?", "What can I do for you, sir?", "At your service, sir.")
    fun ack() = pick("", "Sure. ", "Okay. ", "Alright. ", "On it. ", "Right away. ")
    fun cancelled() = pick("Okay, cancelled.", "No problem, I won't.", "Alright, never mind.", "Got it, cancelled.")
    fun neverMind() = pick("Okay, never mind.", "No worries, sir.", "Alright, let me know if you need anything.")
    fun yesOrNo() = pick("Sorry sir, yes or no?", "Should I go ahead, sir? Yes or no?", "I didn't catch that. Yes or no, sir?")
    fun sayAgain() = pick("Sorry sir, say that again?", "Pardon me, sir?", "Could you repeat that, sir?", "Sorry, I missed that. Once more?")
}
