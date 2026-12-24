package com.firch.agent

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Membaca notifikasi chat WhatsApp dan meminta Firch membacakannya ("New message from Sayang: …").
 * Hanya WhatsApp, hanya chat pribadi (bukan grup), dan hanya pengirim yang diizinkan [Mode].
 */
class WhatsappListener : NotificationListenerService() {

    /** Pesan siapa yang dibacakan. */
    enum class Mode(val label: String) {
        NICKNAMES("Kontak di Nama panggilan"),
        SELECTED("Kontak pilihan saja"),
        ALL("Semua chat pribadi"),
        OFF("Mati")
    }

    companion object {
        private const val PREFS = "firch"
        private const val KEY_MODE = "announce_mode"
        private const val KEY_SELECTED = "announce_selected"

        @Volatile
        private var lastKey = ""

        fun mode(context: Context): Mode =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, null)
                ?.let { runCatching { Mode.valueOf(it) }.getOrNull() } ?: Mode.NICKNAMES

        fun setMode(context: Context, mode: Mode) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode.name).apply()
        }

        /** Id kontak yang pesannya dibacakan pada mode [Mode.SELECTED]. */
        fun selectedIds(context: Context): Set<Long> =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_SELECTED, emptySet())
                .orEmpty().mapNotNull { it.toLongOrNull() }.toSet()

        fun setSelectedIds(context: Context, ids: Set<Long>) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putStringSet(KEY_SELECTED, ids.map { it.toString() }.toSet()).apply()
        }

        // Tombol "Answer"/"Decline" di notifikasi telepon WhatsApp yang sedang berdering.
        @Volatile private var answerAction: android.app.PendingIntent? = null
        @Volatile private var declineAction: android.app.PendingIntent? = null
        @Volatile private var callKey: String? = null

        private val answerTitles = Regex("answer|jawab|terima|angkat|accept", RegexOption.IGNORE_CASE)
        private val declineTitles = Regex("decline|tolak|reject|abaikan|ignore|dismiss", RegexOption.IGNORE_CASE)

        fun answerCall(): Boolean = runCatching { answerAction!!.send(); true }.getOrDefault(false)
        fun declineCall(): Boolean = runCatching { declineAction!!.send(); true }.getOrDefault(false)

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
            return enabled.split(':').any { entry ->
                val c = ComponentName.unflattenFromString(entry)
                c != null && c.packageName == context.packageName && c.className == WhatsappListener::class.java.name
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != "com.whatsapp") return
        if (sbn.notification.category == Notification.CATEGORY_CALL) {
            onWhatsappCall(sbn)
            return
        }
        val saved = mode(this)
        if (saved == Mode.OFF) return
        // Mode berkendara: semua chat pribadi dibacakan, supaya kamu tidak perlu melihat HP.
        val mode = if (Driving.active) Mode.ALL else saved
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val extras = n.extras
        if (extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) return

        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: return
        if (sender.isEmpty() || sender.equals("WhatsApp", ignoreCase = true)) return
        val (text, time) = lastMessage(extras) ?: return
        if (text.isBlank()) return

        // WhatsApp sering memperbarui notifikasi yang sama: bacakan tiap pesan sekali saja.
        val key = "$sender|$time|$text"
        if (key == lastKey) return
        lastKey = key

        if (mode == Mode.NICKNAMES && !isFavorite(sender)) return
        if (mode == Mode.SELECTED && !isSelected(sender)) return
        // Disimpan dulu: kalau tidak bisa dibacakan sekarang, nanti bisa ditanya "ada pesan dari …?".
        Inbox.add(this, sender, text)
        if (Prefs.silent(this)) {
            FirchBus.log("Pesan WA dari $sender (mode jangan ganggu, tidak dibacakan)")
            return
        }
        if (!FirchService.running) {
            FirchBus.log("Pesan WA dari $sender (Firch mati, tidak dibacakan)")
            return
        }
        startService(
            Intent(this, FirchService::class.java)
                .setAction(FirchService.ACTION_ANNOUNCE)
                .putExtra(FirchService.EXTRA_SENDER, sender)
                .putExtra(FirchService.EXTRA_TEXT, text)
        )
    }

    /** Telepon WA masuk: minta Firch bertanya "Sayang is calling on WhatsApp. Answer it?". */
    private fun onWhatsappCall(sbn: StatusBarNotification) {
        val actions = sbn.notification.actions ?: return
        val answer = actions.firstOrNull { answerTitles.containsMatchIn(it.title ?: "") } ?: return // bukan telepon masuk
        if (callKey == sbn.key) return
        callKey = sbn.key
        answerAction = answer.actionIntent
        declineAction = actions.firstOrNull { declineTitles.containsMatchIn(it.title ?: "") }?.actionIntent
        val caller = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val video = sbn.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.contains("video", true) == true
        if (!FirchService.running || Prefs.silent(this)) return
        startService(
            Intent(this, FirchService::class.java).setAction(FirchService.ACTION_ANNOUNCE_CALL)
                .putExtra(FirchService.EXTRA_SENDER, caller.ifEmpty { "Someone" })
                .putExtra(FirchService.EXTRA_WHATSAPP, true)
                .putExtra(FirchService.EXTRA_VIDEO, video)
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key != callKey) return
        callKey = null
        answerAction = null
        declineAction = null
        if (FirchService.running) startService(Intent(this, FirchService::class.java).setAction(FirchService.ACTION_CALL_ENDED))
    }

    /** Pesan terakhir di notifikasi (gaya percakapan WhatsApp), atau teks biasanya. */
    private fun lastMessage(extras: Bundle): Pair<String, Long>? {
        @Suppress("DEPRECATION")
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        val last = messages?.lastOrNull() as? Bundle
        if (last != null) {
            val text = last.getCharSequence("text")?.toString() ?: return null
            return text to last.getLong("time")
        }
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return null
        return text to 0L
    }

    /** Pengirim adalah salah satu kontak pilihan (dicocokkan dengan namanya sekarang, jadi tetap jalan walau kontak diganti nama). */
    private fun isSelected(sender: String): Boolean {
        val ids = selectedIds(this)
        if (ids.isEmpty()) return false
        val target = Contacts.normalize(sender)
        return Contacts(this).all().any { it.id in ids && Contacts.normalize(it.name) == target }
    }

    /** Pengirim adalah kontak yang punya nama panggilan di Firch. */
    private fun isFavorite(sender: String): Boolean {
        val target = Contacts.normalize(sender)
        return Contacts(this).nicknameEntries().any { it.found && Contacts.normalize(it.contactName) == target }
    }
}
