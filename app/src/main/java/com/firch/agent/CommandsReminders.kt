package com.firch.agent

import com.firch.agent.Lang.t

// Perintah pengingat dan mode jangan ganggu.

// ---- Pengingat ----

internal val remindWords = setOf(
    "ingatkan", "ingetin", "ingatin", "ingetkan", "remind", "reminder", "reminders", "pengingat", "pengingatku"
)
internal val remindVerbs = setOf("ingatkan", "ingetin", "ingatin", "ingetkan", "remind")
internal val deleteWords = setOf("hapus", "delete", "clear", "cancel", "batalkan", "batal", "remove", "hilangkan")
internal val taskLead = remindWords + setOf(
    "me", "aku", "saya", "gue", "gw", "ku", "to", "untuk", "buat", "biar", "supaya", "agar", "set", "a", "an", "bikin",
    "buatkan", "tolong", "about", "for", "that", "bahwa", "kalau", "kalo", "nanti", "ya", "dong", "please", "i", "should",
    "need", "harus", "perlu", "ke", "soal", "tentang", "new", "baru"
)
internal val taskTrail = setOf(
    "di", "on", "at", "ya", "dong", "nanti", "please", "pada", "tolong", "later", "lagi", "today", "hari", "ini", "pukul",
    "jam", "in", "dalam", "and", "dan", "yang"
)

internal fun taskOf(text: String) = text.split(" ").filter { it.isNotEmpty() }
    .dropWhile { it in taskLead }.dropLastWhile { it in taskTrail }.joinToString(" ")

internal fun CommandHandler.reminder(text: String): Reply {
    val words = text.split(" ")
    val found = TimeWords.find(text)
    if (found == null && words.none { it in remindVerbs }) {
        // "pengingat apa saja", "my reminders", "hapus semua pengingat"
        return if (words.any { it in deleteWords }) clearReminders() else listReminders()
    }
    val task = taskOf(found?.rest ?: text)
    remember { s -> reminder("ingatkan $task $s") }
    if (found == null) {
        return followUp(t("When should I remind you, sir?", "Kapan aku harus mengingatkan?")) { ans ->
            val f = TimeWords.find(ans) ?: TimeWords.find("jam $ans")
            if (f == null) Reply(t("Sorry, I didn't get the time.", "Maaf, jamnya kurang jelas."))
            else scheduleReminder(task, f.at, f.relative)
        }
    }
    return scheduleReminder(task, found.at, found.relative)
}

internal fun CommandHandler.scheduleReminder(task: String, at: Long, relative: Boolean): Reply {
    if (task.isEmpty()) {
        return followUp(t("What should I remind you about?", "Mau diingatkan soal apa?")) { ans ->
            taskOf(ans).takeIf { it.isNotEmpty() }?.let { scheduleReminder(it, at, relative) }
        }
    }
    val whenText = if (relative) t("in ", "dalam ") + TimeWords.duration(at - System.currentTimeMillis()) else TimeWords.clock(at)
    return ask(t("Remind you to $task $whenText?", "Kuingatkan $task $whenText?")) {
        Reminders.add(context, at, task)
        Reply(t("Done. I'll remind you to $task $whenText.", "Siap, nanti kuingatkan $task $whenText."))
    }
}

internal fun CommandHandler.listReminders(): Reply {
    val items = Reminders.all(context)
    if (items.isEmpty()) return Reply(t("You have no reminders, sir.", "Belum ada pengingat."))
    val list = items.take(5).joinToString(", ") { "${it.text} ${TimeWords.clock(it.at)}" }
    val count = items.size
    return Reply(t("You have $count reminder" + (if (count == 1) "" else "s") + ": $list.", "Ada $count pengingat: $list."))
}

internal fun CommandHandler.clearReminders(): Reply {
    val count = Reminders.all(context).size
    if (count == 0) return Reply(t("You have no reminders, sir.", "Belum ada pengingat."))
    return ask(t("Delete all $count reminder" + (if (count == 1) "" else "s") + "?", "Hapus semua $count pengingat?")) {
        Reminders.clear(context)
        Reply(t("All reminders deleted.", "Semua pengingat sudah dihapus."))
    }
}

// ---- Jangan ganggu ----

internal val quietOnKeys = arrayOf(
    "jangan ganggu", "jangan diganggu", "don t disturb", "dont disturb", "do not disturb", "mode senyap", "quiet mode",
    "mode diam", "be quiet", "diam dulu",
        "silent mode", "jangan berisik", "mute yourself", "keep quiet", "stay quiet", "no interruptions", "lagi rapat", "i m in a meeting", "lagi meeting", "jangan bacain pesan", "hold my messages"
)
internal val quietOffKeys = arrayOf(
    "boleh ganggu", "boleh diganggu", "quiet mode off", "turn off quiet", "matikan mode senyap", "matikan jangan ganggu",
    "matikan mode diam", "mode senyap mati", "you can disturb", "disturb me again", "nonaktifkan mode senyap",
    "selesai mode senyap", "end quiet", "stop quiet", "stop do not disturb",
        "you can talk again", "speak again", "boleh ngomong lagi", "meeting selesai", "rapat selesai", "unmute yourself", "i m out of the meeting", "udah gak rapat"
)

internal fun CommandHandler.quietOn(text: String): Reply {
    val now = System.currentTimeMillis()
    val found = TimeWords.find(text, now)
    val until = found?.at ?: (now + 60 * 60_000L)
    val span = if (found == null || found.relative) t("for ", "selama ") + TimeWords.duration(until - now)
    else t("until " + TimeWords.clock(until).removePrefix("at "), "sampai " + TimeWords.clock(until))
    return ask(t("Turn on do not disturb $span?", "Aktifkan mode jangan ganggu $span?")) {
        Prefs.setQuietUntil(context, until)
        FirchBus.changed()
        Reply(
            t(
                "Okay. I won't read your messages or reminders out loud $span. Reminders will still show as notifications.",
                "Oke, $span aku gak bacakan pesan atau pengingat. Pengingat tetap muncul di notifikasi."
            )
        )
    }
}

internal fun CommandHandler.quietOff(): Reply {
    if (!Prefs.isQuiet(context)) return Reply(t("Do not disturb is already off, sir.", "Mode jangan ganggu memang sudah mati."))
    Prefs.setQuietUntil(context, 0L)
    FirchBus.changed()
    return Reply(t("Do not disturb is off. I'll read your messages again.", "Mode jangan ganggu mati. Pesan akan kubacakan lagi."))
}
