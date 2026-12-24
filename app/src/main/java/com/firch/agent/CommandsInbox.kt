package com.firch.agent

import com.firch.agent.Lang.t

// Perintah kotak pesan: "ada pesan dari sayang?", "read my messages".

internal val inboxKeys = listOf(
    "ada pesan", "pesan baru", "pesan masuk", "any messages", "any new messages", "new messages", "new message",
    "read my messages", "read messages", "read my message", "bacakan pesan", "baca pesan", "pesan dari", "messages from",
    "message from", "did she text", "did he text", "ada chat", "chat baru", "chat dari", "my messages",
        "any texts", "any chats", "who texted me", "who messaged me", "siapa yang chat", "siapa yang wa", "ada wa", "wa masuk", "check my messages", "cek pesan", "cek wa", "check whatsapp", "ada chat masuk", "unread messages", "pesan belum dibaca"
)
internal val sendingVerbs = setOf("kirim", "kirimin", "kirimkan", "send", "text", "tulis", "write", "bilang", "tell")

internal fun isInboxQuestion(words: List<String>, text: String) =
    words.first() !in sendingVerbs && inboxKeys.any { text.contains(it) }

/** Bacakan pesan yang belum didengar (atau pesan terakhir dari orang yang disebut), lalu tawarkan membalas. */
internal fun CommandHandler.inbox(text: String): Reply {
    val name = Regex("\\b(?:dari|from)\\s+(.+)$").find(text)?.groupValues?.get(1)
        ?.split(" ")?.filter { it !in setOf("my", "ku", "aku", "saya", "the", "di", "wa", "whatsapp", "gak", "nggak", "ga", "belum", "yet", "today", "hari", "ini") }
        ?.joinToString(" ")?.takeIf { it.isNotBlank() }
    val all = Inbox.all(context)

    val picked: List<Inbox.Message> = if (name != null) {
        // Cocokkan lewat kontak (nama panggilan ikut), atau langsung dengan nama pengirim.
        val contactName = if (contacts.hasPermission) contacts.find(name)?.name else null
        val target = Contacts.normalize(contactName ?: name)
        val fromThem = all.filter { Contacts.normalize(it.sender) == target || Contacts.normalize(it.sender).contains(target) }
        val unread = fromThem.filter { !it.read }
        unread.ifEmpty { fromThem.takeLast(1) }
    } else {
        all.filter { !it.read }
    }

    if (picked.isEmpty()) {
        return Reply(
            if (name != null) t("No messages from $name, sir.", "Belum ada pesan dari $name.")
            else t("No new messages, sir.", "Belum ada pesan baru.")
        )
    }
    val shown = picked.takeLast(5)
    picked.map { it.sender }.distinct().forEach { Inbox.markRead(context, it) }
    val lines = shown.joinToString(" ") { m ->
        t("${Inbox.spokenName(m.sender)} said: ${Inbox.spokenText(m.text)}.", "${Inbox.spokenName(m.sender)}: ${Inbox.spokenText(m.text)}.")
    }
    val lead = when {
        picked.size == 1 -> ""
        picked.size > shown.size -> t("You have ${picked.size} messages. Here are the last ${shown.size}. ", "Ada ${picked.size} pesan, ini ${shown.size} terakhir. ")
        else -> t("You have ${picked.size} messages. ", "Ada ${picked.size} pesan. ")
    }
    val last = shown.last().sender
    return ask(lead + lines + " " + t("Do you want to reply to ${Inbox.spokenName(last)}?", "Mau balas ${Inbox.spokenName(last)}?")) {
        replyTo(last)
    }
}
