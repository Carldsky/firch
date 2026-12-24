package com.firch.agent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.firch.agent.Lang.t

// Perintah kontak: telepon, WhatsApp, pesan, dan chat yang sedang terbuka.

internal val callVerbs = setOf(
    "telepon", "telpon", "telfon", "nelpon", "nelfon", "tlp", "telp", "call", "panggil", "hubungi", "vc", "videocall",
        "dial", "nelepon", "neleponin", "telponin", "telfonin", "hubungin", "facetime", "teleponin", "nelponin", "vidcall"
)
internal val waWords = setOf("wa", "whatsapp", "watsap", "whatsap", "wasap", "wassap", "whats", "app")
internal val callFillers = setOf(
    "di", "via", "lewat", "pakai", "pake", "on", "from", "with", "using", "by", "in", "ke", "dengan", "to", "make", "a",
    "the", "my", "video", "voice", "dong", "tolong", "please", "coba", "firch", "sir", "yo", "bro", "aku", "saya", "ku",
    "gue", "gw", "ya", "deh", "sekarang", "now", "give", "beri", "kasih", "an", "phone", "quick"
)

internal fun CommandHandler.call(words: List<String>): Reply {
    val video = words.any { it == "vc" || it == "video" || it == "videocall" }
    val viaWa = video || words.any { it in waWords && it != "app" }

    // Nomor yang disebut langsung: "telepon 0812 3456 7890".
    val digits = words.filter { w -> w.all { it.isDigit() || it == '+' } }.joinToString("")
    if (digits.length >= 5) {
        return ask(if (viaWa) t("Call $digits on WhatsApp?", "Telepon $digits lewat WhatsApp?") else t("Call $digits?", "Telepon $digits?")) {
            if (viaWa) openWhatsappChat(digits, digits) else phoneCall(digits, digits)
        }
    }

    val name = words.filter { it !in callVerbs && it !in waWords && it !in callFillers }.joinToString(" ")
    val extra = (if (video) listOf("video") else emptyList()) + (if (viaWa) listOf("whatsapp") else emptyList())
    remember { s -> call(listOf("call") + s.split(" ") + extra) }
    // Chat seseorang sedang terbuka: "telpon dia" / "call her" = telepon WA orang itu.
    activeChat()?.takeIf { name.isEmpty() || name in pronouns }?.let { c ->
        val number = c.numbers.firstOrNull() ?: contacts.whatsappNumber(c)
        return ask(if (video) t("Video call ${c.spokenName} on WhatsApp?", "Video call ${c.spokenName} lewat WhatsApp?") else t("Call ${c.spokenName} on WhatsApp?", "Telepon ${c.spokenName} lewat WhatsApp?")) {
            whatsappCall(c, number, video)
        }
    }
    if (name.isEmpty()) {
        return followUp(t("Who should I call, sir?", "Mau telepon siapa?")) { ans -> call(listOf("call") + ans.split(" ") + extra) }
    }
    if (!contacts.hasPermission) return noContactsPermission()
    val contact = contacts.find(name) ?: run {
        FirchBus.log("Kontak \"$name\" tidak ditemukan. " + contacts.diagnose(name))
        return Reply(notFound(name), missed = name)
    }
    // Nomor biasa jika ada; jika tidak, nomor dari data WhatsApp kontak itu.
    val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact)

    val who = contact.spokenName
    if (!viaWa) {
        return if (number != null) ask(t("Call $who?", "Telepon $who?")) { phoneCall(number, who) }
        else Reply(t("$who has no phone number, sir. Try saying on WhatsApp.", "$who gak punya nomor telepon. Coba bilang lewat WA."))
    }
    return ask(
        if (video) t("Video call $who on WhatsApp?", "Video call $who lewat WhatsApp?")
        else t("Call $who on WhatsApp?", "Telepon $who lewat WhatsApp?")
    ) { whatsappCall(contact, number, video) }
}

internal fun CommandHandler.whatsappCall(contact: Contacts.Contact, number: String?, video: Boolean): Reply {
    // Supaya konfirmasi "Start voice call?" dari WhatsApp ditekan otomatis.
    FirchAccessibility.arm(if (video) FirchAccessibility.Target.VIDEO_CALL else FirchAccessibility.Target.VOICE_CALL)
    if (!FirchAccessibility.isEnabled(context)) FirchBus.log("WA: aktifkan \"Telepon WA otomatis\" di Firch agar langsung tersambung")
    val direct = contacts.whatsappCallIntent(contact, video)
    if (direct != null && start(direct)) {
        val who = contact.spokenName
        return Reply(if (video) t("Video calling $who on WhatsApp.", "Video call $who di WhatsApp.") else t("Calling $who on WhatsApp.", "Menelepon $who di WhatsApp."))
    }
    if (direct != null) FirchBus.log("WA: panggilan langsung ditolak WhatsApp, membuka chat")
    return if (number != null) openWhatsappChat(number, contact.spokenName)
    else Reply(notOnWhatsapp(contact.spokenName))
}

internal val messageStarts = setOf(
    "text", "chat", "message", "msg", "pesan", "kirim", "send", "sms", "kirimin", "kirimkan", "tell", "bilang",
    "bilangin", "kabari", "kabarin", "kasih", "write", "tulis",
        "dm", "chatin", "chattin", "japri", "kabarkan", "sampaikan", "sampein", "sampaiin"
)
internal val messageLead = messageStarts + setOf(
    "a", "an", "pesan", "message", "msg", "massage", "wa", "whatsapp", "to", "ke", "untuk", "buat", "my", "the", "on",
    "di", "lewat", "via", "tau", "tahu", "sama", "pada", "kepada", "sebuah"
)
/** Kata penyambung antara nama dan isi pesan: "… sayang and tell her i love you". */
internal val messageSeparators = setOf(
    "saying", "say", "says", "that", "and", "dan", "tell", "her", "him", "them", "bilang", "bilangin", "isinya",
    "pesannya", "katakan", "bahwa", "kalau", "kalo", "a", "an", "message", "msg", "pesan", "on", "via", "lewat",
    "wa", "whatsapp", "di", "with", "dengan"
)

// ---- Konteks: chat yang sedang terbuka ----

internal val contextMs = 5 * 60_000L

internal fun CommandHandler.setActive(contact: Contacts.Contact) {
    activeContact = contact
    activeAt = System.currentTimeMillis()
    whatsappOpenedAt = activeAt
}

internal fun CommandHandler.activeChat() = activeContact?.takeIf { System.currentTimeMillis() - activeAt < contextMs }
internal fun CommandHandler.whatsappRecent() = System.currentTimeMillis() - whatsappOpenedAt < contextMs

internal val chatWords = setOf("chat", "chatnya", "obrolan", "percakapan", "conversation", "chatroom", "room")
internal val pronouns = setOf("dia", "her", "him", "them", "she", "he", "doi", "orangnya")

/** "buka chat sayang", "open my chat with sayang". */
internal fun CommandHandler.openChat(nameWords: List<String>): Reply {
    val name = nameWords.filter { it !in chatWords && it !in waWords && it !in callFillers && it !in fillers && it != "s" }
        .joinToString(" ")
    if (name.isEmpty() || name in pronouns) {
        activeChat()?.let { return openChatWith(it) }
        return followUp(t("Whose chat should I open, sir?", "Buka chat siapa?")) { ans -> openChat(ans.split(" ")) }
    }
    if (!contacts.hasPermission) return noContactsPermission()
    remember { s -> openChat(s.split(" ")) }
    val contact = contacts.find(name) ?: run {
        FirchBus.log("Kontak \"$name\" tidak ditemukan. " + contacts.diagnose(name))
        return Reply(notFound(name), missed = name)
    }
    return openChatWith(contact)
}

internal fun CommandHandler.openChatWith(contact: Contacts.Contact): Reply {
    val who = contact.spokenName
    val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact) ?: return Reply(notOnWhatsapp(who))
    // Membuka chat langsung dikerjakan; yang mengirim pesan tetap ditanya dulu.
    return run {
        if (!start(contacts.whatsappChatIntent(number))) return@run Reply(cantOpenWhatsapp())
        setActive(contact)
        // Langsung tanya isi pesannya; perintah lain ("buka youtube") tetap dijalankan sebagai perintah.
        followUp(t("Your chat with $who is open. What should I send?", "Chat $who sudah terbuka. Mau kirim apa?")) { ans ->
            val first = ans.split(" ").first()
            if (first in openVerbs || first in callVerbs || first in playVerbs || first in messageStarts) handle(ans)
            else confirmMessage(contact, ans.split(" "))
        }
    }
}

/** "text to sayang i love you": nama kontak di depan, sisanya isi pesan. */
internal fun CommandHandler.sendMessage(words: List<String>): Reply {
    val rest = words.dropWhile { it in messageLead }
    val active = activeChat()
    if (rest.isEmpty() && active != null) return confirmMessage(active, emptyList())
    if (rest.isEmpty()) return followUp(t("Who should I text, sir?", "Mau kirim pesan ke siapa?")) { ans -> sendMessage(listOf("text") + ans.split(" ")) }
    if (!contacts.hasPermission) return noContactsPermission()

    // Coba 1–3 kata pertama sebagai nama; pilih yang paling cocok (seri: yang terpendek).
    val all = contacts.all()
    val match = (1..minOf(3, rest.size)).mapNotNull { k ->
        contacts.findScored(rest.take(k).joinToString(" "), all)?.let { Triple(it.first, it.second, k) }
    }.minWithOrNull(compareBy({ it.second }, { it.third }))
    // Tanpa "ke/to <nama>" yang jelas, pesan untuk chat yang sedang terbuka: "kirim pesan aku kangen".
    val explicit = words.take(words.size - rest.size).any { it in setOf("to", "ke", "untuk", "buat", "kepada", "sama", "pada") }
    if (active != null && !explicit && (match == null || match.second > 0)) {
        remember { s -> sendMessage(listOf("text") + s.split(" ")) }
        return confirmMessage(active, rest)
    }
    val best = match
        ?: run {
            FirchBus.log("Kontak \"${rest.first()}\" tidak ditemukan. " + contacts.diagnose(rest.first()))
            remember { s -> sendMessage(listOf("text") + s.split(" ") + rest.drop(1)) }
            return Reply(notFound(rest.first()), missed = rest.first())
        }
    val (contact, _, nameWords) = best
    remember { s -> sendMessage(listOf("text") + s.split(" ") + rest.drop(nameWords)) }
    return confirmMessage(contact, rest.drop(nameWords))
}

/** Membalas pesan WhatsApp yang baru dibacakan: tanya isi balasannya. */
fun CommandHandler.replyTo(senderName: String): Reply {
    val contact = contacts.find(senderName) ?: return Reply(notFound(senderName), missed = senderName)
    setActive(contact)
    return followUp(whatToSay(contact.spokenName)) { ans -> confirmMessage(contact, ans.split(" ")) }
}

internal fun CommandHandler.confirmMessage(contact: Contacts.Contact, messageWords: List<String>): Reply {
    val message = messageWords.dropWhile { it in messageSeparators }.joinToString(" ")
        .replaceFirstChar { it.uppercase() }
    if (message.isEmpty()) {
        return followUp(whatToSay(contact.spokenName)) { ans -> confirmMessage(contact, ans.split(" ")) }
    }

    val number = contact.numbers.firstOrNull() ?: contacts.whatsappNumber(contact)
        ?: return Reply(notOnWhatsapp(contact.spokenName))
    val who = contact.spokenName
    return ask(t("Send \"$message\" to $who?", "Kirim \"$message\" ke $who?")) {
        FirchBus.log("Pesan ke ${contact.name}: $message")
        setActive(contact)
        FirchAccessibility.arm(FirchAccessibility.Target.SEND)
        if (!start(contacts.whatsappChatIntent(number, message))) Reply(cantOpenWhatsapp())
        else if (FirchAccessibility.isEnabled(context)) Reply(t("Sending to $who: $message.", "Mengirim ke $who: $message."))
        else Reply(t("Your message to $who is ready. Tap send, sir.", "Pesan ke $who sudah siap. Tinggal tekan kirim."))
    }
}

internal fun CommandHandler.openWhatsappChat(number: String, who: String): Reply =
    if (start(contacts.whatsappChatIntent(number))) Reply(t("I opened your WhatsApp chat with $who. Tap call, sir.", "Chat WA dengan $who sudah kubuka. Tinggal tekan telepon."))
    else Reply(cantOpenWhatsapp())

internal fun CommandHandler.notFound(name: String) = t("I couldn't find $name in your contacts, sir.", "$name gak ketemu di kontakmu.")
internal fun CommandHandler.notOnWhatsapp(who: String) = t("$who is not on WhatsApp in your contacts, sir.", "$who gak ada di WhatsApp kontakmu.")
internal fun CommandHandler.cantOpenWhatsapp() = t("I couldn't open WhatsApp, sir.", "WhatsApp-nya gak bisa dibuka.")
internal fun CommandHandler.whatToSay(who: String) = t("What should I say to $who, sir?", "Mau bilang apa ke $who?")
internal fun CommandHandler.noContactsPermission() =
    Reply(t("I need permission to read your contacts. Please open Firch, sir.", "Aku butuh izin baca kontak. Buka aplikasi Firch dulu, ya."))

/** Langsung menelepon jika izin Telepon diberikan; jika tidak, membuka layar telepon dengan nomornya. */
internal fun CommandHandler.phoneCall(number: String, who: String): Reply {
    val canCall = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    val uri = Uri.parse("tel:" + Uri.encode(number))
    return when {
        canCall && start(Intent(Intent.ACTION_CALL, uri)) -> Reply(t("Calling $who.", "Menelepon $who."))
        start(Intent(Intent.ACTION_DIAL, uri)) -> Reply(t("Dialing $who. Tap call, sir.", "Nomor $who sudah siap. Tinggal tekan panggil."))
        else -> Reply(t("I couldn't open the dialer, sir.", "Aplikasi teleponnya gak bisa dibuka."))
    }
}
