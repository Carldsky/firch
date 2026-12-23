package com.firch.agent

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import org.json.JSONObject

/**
 * Kontak di HP: mencari kontak dari nama yang diucapkan (toleran salah eja, emoji diabaikan),
 * nama panggilan buatan sendiri ("babe" → "Ayng❤️"), dan panggilan WhatsApp.
 * Nama panggilan hanya disimpan di HP, tidak pernah di kode.
 */
class Contacts(private val context: Context) {

    data class Contact(val id: Long, val name: String, val numbers: List<String>) {
        /** Nama tanpa emoji, untuk diucapkan Firch. */
        val spokenName: String get() = name.replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().ifEmpty { name }
    }

    companion object {
        private const val WA_VOICE = "vnd.android.cursor.item/vnd.com.whatsapp.voip.call"
        private const val WA_VIDEO = "vnd.android.cursor.item/vnd.com.whatsapp.video.call"
        private const val PREFS = "firch"
        private const val KEY_NICKNAMES = "nicknames"

        fun normalize(s: String): String =
            s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val hasPermission: Boolean
        get() = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    // ---- Nama panggilan ----

    /** Nama panggilan menempel ke ID kontak, jadi tetap jalan walau nama kontaknya diganti. */
    private data class Link(val id: Long, val name: String)

    private fun links(): Map<String, Link> {
        val json = JSONObject(prefs.getString(KEY_NICKNAMES, "{}") ?: "{}")
        return json.keys().asSequence().associateWith { key ->
            val v = json.get(key)
            if (v is JSONObject) Link(v.optLong("id", -1), v.optString("name")) else Link(-1, v.toString())
        }
    }

    private fun resolve(link: Link, contacts: List<Contact>): Contact? =
        contacts.firstOrNull { it.id == link.id } ?: contacts.firstOrNull { it.name == link.name }

    /** Satu nama panggilan: [contactName] adalah nama kontak saat ini (atau nama lama jika kontaknya hilang). */
    data class NicknameEntry(val nickname: String, val contactName: String, val found: Boolean)

    fun nicknameEntries(): List<NicknameEntry> {
        val contacts = all()
        return links().map { (nick, link) ->
            val contact = resolve(link, contacts)
            NicknameEntry(nick, contact?.name ?: link.name, contact != null)
        }.sortedBy { it.nickname }
    }

    fun setNickname(nickname: String, contact: Contact) =
        saveNicknames(links() + (normalize(nickname) to Link(contact.id, contact.name)))

    fun removeNickname(nickname: String) = saveNicknames(links() - nickname)

    private fun saveNicknames(map: Map<String, Link>) {
        val json = JSONObject()
        map.forEach { (nick, link) -> json.put(nick, JSONObject().put("id", link.id).put("name", link.name)) }
        prefs.edit().putString(KEY_NICKNAMES, json.toString()).apply()
    }

    // ---- Pencarian ----

    /** Kontak yang paling cocok dengan [spoken]; nama panggilan diperiksa lebih dulu. */
    fun find(spoken: String): Contact? = findScored(spoken, all())?.first

    /** Seperti [find], ditambah skor kecocokan (0 = persis); dipakai untuk memisahkan nama dari isi pesan. */
    fun findScored(spoken: String, contacts: List<Contact>): Pair<Contact, Int>? {
        val target = normalize(spoken)
        if (target.isEmpty()) return null

        val nick = links().entries
            .map { it to score(it.key, target) }
            .filter { (_, s) -> s <= tolerance(target) }
            .minByOrNull { (_, s) -> s }
        if (nick != null) {
            resolve(nick.first.value, contacts)?.let { return it to nick.second }
            FirchBus.log("Nama panggilan \"${nick.first.key}\": kontaknya tidak ditemukan, atur ulang di Firch")
        }
        return contacts.map { it to score(normalize(it.name), target) }
            .filter { (_, s) -> s <= tolerance(target) }
            .minByOrNull { (_, s) -> s }
    }

    /** Keterangan saat kontak tidak ditemukan: berapa kontak yang terbaca dan nama yang paling mirip. */
    fun diagnose(name: String): String {
        val contacts = all()
        val target = normalize(name)
        val similar = contacts.sortedBy { score(normalize(it.name), target) }.take(3).joinToString(", ") { it.name }
        return "Firch membaca ${contacts.size} kontak" + (if (similar.isNotEmpty()) ". Paling mirip: $similar" else "")
    }

    /** Mencari kontak dari nama yang diketik (dipakai saat membuat nama panggilan). */
    fun findByName(name: String): Contact? = bestMatch(all(), normalize(name))

    private fun bestMatch(contacts: List<Contact>, target: String): Contact? =
        contacts.map { it to score(normalize(it.name), target) }
            .filter { (_, s) -> s <= tolerance(target) }
            .minByOrNull { (_, s) -> s }?.first

    /** 0 = sama, 1 = awalan/kata pertama sama, selebihnya jarak edit + 1 (pakai yang terkecil). */
    private fun score(name: String, target: String): Int {
        val full = name.replace(" ", "")
        val t = target.replace(" ", "")
        if (full.isEmpty()) return Int.MAX_VALUE
        if (full == t) return 0
        val first = name.substringBefore(" ")
        if (first == t || (t.length >= 3 && full.startsWith(t))) return 1
        return minOf(levenshtein(full, t), levenshtein(first, t)) + 1
    }

    /** Berapa salah eja yang masih diterima: "ayang" boleh untuk "Ayng". */
    private fun tolerance(target: String): Int = 1 + maxOf(1, target.replace(" ", "").length / 4)

    /**
     * Semua kontak berdasarkan nama, termasuk yang tidak punya nomor telepon biasa
     * (mis. kontak yang hanya berisi data WhatsApp). Nomor ditambahkan jika ada.
     */
    fun all(): List<Contact> {
        if (!hasPermission) return emptyList()
        val names = LinkedHashMap<Long, String>()
        context.contentResolver.query(
            ContactsContract.Contacts.CONTENT_URI,
            arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                names[c.getLong(0)] = name
            }
        }
        val numbers = HashMap<Long, MutableList<String>>()
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        )?.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(1) ?: continue
                numbers.getOrPut(c.getLong(0)) { mutableListOf() } += number
            }
        }
        return names.map { (id, name) -> Contact(id, name, numbers[id].orEmpty()) }
    }

    /** Nomor WhatsApp kontak ini (dari data WhatsApp-nya), untuk kontak yang tidak punya nomor biasa. */
    fun whatsappNumber(contact: Contact): String? =
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.DATA1),
            "${ContactsContract.Data.CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE} LIKE ?",
            arrayOf(contact.id.toString(), "vnd.android.cursor.item/vnd.com.whatsapp%"),
            null
        )?.use { c ->
            var found: String? = null
            while (found == null && c.moveToNext()) {
                val jid = c.getString(0) ?: continue
                if (jid.contains("@s.whatsapp.net")) found = jid.substringBefore("@")
            }
            found
        }

    // ---- WhatsApp ----

    /** Intent yang langsung memulai panggilan WhatsApp, atau null jika kontak ini tidak terhubung ke WhatsApp. */
    fun whatsappCallIntent(contact: Contact, video: Boolean): Intent? {
        val mime = if (video) WA_VIDEO else WA_VOICE
        val byContact = context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID),
            "${ContactsContract.Data.CONTACT_ID}=? AND ${ContactsContract.Data.MIMETYPE}=?",
            arrayOf(contact.id.toString(), mime),
            null
        )?.use { if (it.moveToFirst()) it.getLong(0) else null }
        // Kontak WhatsApp kadang tidak tergabung dengan kontak HP: cari lewat nomornya.
        val dataId = byContact ?: findWhatsappDataByNumber(contact, mime)
        if (dataId == null) {
            FirchBus.log("WA: ${contact.spokenName} tidak ditemukan di kontak WhatsApp")
            return null
        }
        FirchBus.log("WA: panggilan langsung (" + (if (byContact != null) "kontak" else "nomor") + ")")
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse("content://com.android.contacts/data/$dataId"), mime)
            .setPackage("com.whatsapp")
    }

    /** Baris data WhatsApp (DATA1 = "62831…@s.whatsapp.net") yang nomornya sama dengan salah satu nomor kontak. */
    private fun findWhatsappDataByNumber(contact: Contact, mime: String): Long? {
        val wanted = contact.numbers.map { internationalNumber(it) }.filter { it.length >= 8 }.toSet()
        if (wanted.isEmpty()) return null
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DATA1),
            "${ContactsContract.Data.MIMETYPE}=?",
            arrayOf(mime),
            null
        )?.use { c ->
            while (c.moveToNext()) {
                val waNumber = (c.getString(1) ?: continue).substringBefore("@").filter { it.isDigit() }
                if (waNumber in wanted) return c.getLong(0)
            }
        }
        return null
    }

    /** Membuka chat WhatsApp dengan nomor ini (cadangan jika panggilan langsung tidak bisa). */
    fun whatsappChatIntent(number: String, message: String? = null): Intent {
        val text = if (message.isNullOrEmpty()) "" else "?text=" + Uri.encode(message)
        return Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + internationalNumber(number) + text))
            .setPackage("com.whatsapp")
    }

    /** Nama kontak untuk nomor telepon masuk, atau null jika tidak tersimpan. */
    fun nameForNumber(number: String): String? {
        if (!hasPermission || number.isBlank()) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
    }

    /** 0831… → 62831… (nomor lokal dianggap nomor Indonesia). */
    private fun internationalNumber(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.startsWith("0")) "62" + digits.drop(1) else digits
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }
}
