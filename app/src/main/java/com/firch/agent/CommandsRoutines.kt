package com.firch.agent

import com.firch.agent.Lang.t

// Perintah rutinitas: "mode tidur", "aku berangkat", atau rutinitas buatanmu sendiri.

/** Satu konfirmasi untuk seluruh rutinitas, lalu setiap langkah dijalankan tanpa ditanya lagi. */
internal fun CommandHandler.routine(r: Routines.Routine): Reply {
    val count = r.steps.size
    if (count == 0) return Reply(t("The routine ${r.name} has no steps yet, sir.", "Rutinitas ${r.name} belum ada langkahnya."))
    return ask(t("Run ${r.name}? That's $count step" + (if (count == 1) "" else "s") + ".", "Jalankan ${r.name}? Ada $count langkah.")) {
        runSteps(r.steps, r.name)
    }
}
