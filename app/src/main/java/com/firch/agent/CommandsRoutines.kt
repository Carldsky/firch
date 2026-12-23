package com.firch.agent

import com.firch.agent.Lang.t

// Perintah rutinitas: "mode tidur", "aku berangkat", atau rutinitas buatanmu sendiri.

/** Satu konfirmasi untuk seluruh rutinitas, lalu setiap langkah dijalankan tanpa ditanya lagi. */
internal fun CommandHandler.routine(r: Routines.Routine): Reply {
    val count = r.steps.size
    if (count == 0) return Reply(t("The routine ${r.name} has no steps yet, sir.", "Rutinitas ${r.name} belum ada langkahnya."))
    return ask(t("Run ${r.name}? That's $count step" + (if (count == 1) "" else "s") + ".", "Jalankan ${r.name}? Ada $count langkah.")) {
        val done = mutableListOf<String>()
        for (step in r.steps) {
            val text = Phrases.simplify(WakeWord.normalize(step))
            // Rutinitas di dalam rutinitas tidak dijalankan, supaya tidak berputar terus.
            if (Routines.match(context, text) != null) continue
            val first = handle(text)
            if (first == null) {
                FirchBus.log("Rutinitas ${r.name}: \"$step\" tidak dipahami")
                continue
            }
            var reply: Reply = first
            // Langkah yang biasanya bertanya "ya/tidak" langsung disetujui.
            reply.pending?.let { reply = it() }
            if (reply.followUp != null) {
                FirchBus.log("Rutinitas ${r.name}: \"$step\" butuh info tambahan, dilewati")
                continue
            }
            if (reply.speech.isNotBlank()) done += reply.speech.trimEnd('.')
        }
        Reply(
            if (done.isEmpty()) t("I couldn't run any step of ${r.name}, sir.", "Tidak ada langkah ${r.name} yang berhasil.")
            else t("${r.name.replaceFirstChar { it.uppercase() }} done. ", "${r.name} selesai. ") + done.joinToString(". ") + "."
        )
    }
}
