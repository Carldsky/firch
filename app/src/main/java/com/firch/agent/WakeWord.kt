package com.firch.agent

/**
 * Mengenali panggilan "Hello Firch" dari teks hasil pengenalan suara.
 * Pengenal suara sering salah menulis "Firch", jadi beberapa ejaan yang mirip ikut diterima.
 */
object WakeWord {
    /** Ejaan yang cukup dekat dengan "Firch" sehingga diterima tanpa sapaan. */
    private val strongNames = setOf(
        "firch", "ferch", "firc", "furch", "fierch", "virch", "pirch", "firsh", "fersh", "fyrch", "firchh", "phirch", "fhirch"
    )

    /** Kata biasa yang mirip "Firch": hanya diterima kalau didahului sapaan. */
    private val weakNames = setOf(
        "first", "fierce", "birch", "perch", "fitch", "fish", "fir", "fis", "fees", "furious",
        "firs", "virus", "firts", "fist", "pir", "fresh", "fork", "porch", "church", "pers", "fers", "vers", "perc",
        "ferc", "pirc", "virc", "firc", "fiers", "feerch", "furch", "fitch", "pitch", "peach", "fich", "pich"
    )

    private val greetings = setOf("hello", "halo", "hallo", "helo", "hai", "hi", "hey", "hei", "ok", "oke", "okay")

    /** Hanya nama saja ("firch", atau kata mirip seperti "first"): dipakai deteksi offline. */
    fun isNameOnly(text: String): Boolean {
        val words = normalize(text).split(" ").filter { it.isNotEmpty() }
        return words.size == 1 && (words[0] in strongNames || words[0] in weakNames)
    }

    /** Panggilan biasa saat Firch sudah mendengarkan: "halo", "are you there", "yo", "masih di sana?" (seluruh kalimat). */
    private val callouts = setOf(
        "halo", "hallo", "hello", "helo", "hai", "hi", "hey", "hei", "yo", "yoo", "oi", "oy", "woi", "woy", "bro", "bos", "boss",
        "sir", "ping", "tes", "test", "testing", "permisi", "excuse me", "are you there", "you there", "r u there",
        "are you still there", "still there", "are you listening", "you listening", "can you hear me", "do you hear me",
        "hello are you there", "hey are you there", "kamu di sana", "kamu disana", "masih di sana", "masih disana",
        "kamu masih di sana", "kamu masih disana", "masih dengar", "masih denger", "kamu dengar", "kamu denger",
        "dengar gak", "denger gak", "denger nggak", "dengar nggak", "kamu dengar aku", "kamu denger aku", "halo halo",
        "hello hello", "hey hey", "yo yo", "p", "pe", "woi firch", "oke", "ok", "okay",
        "you up", "sup", "wassup", "what s up", "whats up", "hey you", "yo firch", "oy firch", "halo firch", "hello firch", "hey firch", "you still with me", "still with me", "are you with me", "kamu masih dengerin", "masih nyala", "masih hidup", "ada orang", "ada orang gak", "knock knock", "anybody there", "anyone there", "tes tes", "mic check", "hello there", "hi there", "psst", "hey buddy", "oi bro"
    )

    private val wakeUps = listOf(
        "wake up", "wakeup", "wake", "woke up", "awake", "waking", "rise and shine", "rise", "get up", "come back",
        "come online", "online", "back online", "system on", "systems on", "turn on system", "turn on the system",
        "turn on systems", "power up", "power on", "boot up", "start up", "startup", "activate", "time to work",
        "back to work", "i need you", "are you awake", "you awake", "good morning", "morning",
        "bangun", "bangunlah", "ayo bangun", "bangun dong", "melek", "nyala", "nyalakan sistem", "hidupkan sistem",
        "sistem nyala", "aktifkan", "aktif", "kerja lagi", "ayo kerja", "pagi"
    )

    /** "wake up Firch", "Firch wake up", "bangun Firch": satu-satunya panggilan saat standby. */
    fun isWakeUp(text: String): Boolean {
        val t = normalize(text)
        val words = t.split(" ").filter { it.isNotEmpty() }
        val hasWake = wakeUps.any { w -> if (w.contains(" ")) t.contains(w) else w in words }
        return hasWake && words.any { it in strongNames || it in weakNames }
    }

    fun isCallout(text: String): Boolean = normalize(text).removeSuffix(" sir").trim() in callouts

    fun normalize(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{N}:. ]"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * Mengembalikan sisa kalimat setelah nama Firch (bisa kosong) jika panggilan terdeteksi,
     * atau null jika tidak ada panggilan.
     */
    fun detect(text: String, final: Boolean = true): String? {
        val words = normalize(text).split(" ").filter { it.isNotEmpty() }
        for (i in words.indices) {
            val w = words[i]
            val greeted = i > 0 && words[i - 1] in greetings
            // "Firch" saja juga boleh: kata mirip ("first", "fish") diterima di awal kalimat,
            // tapi hanya dari hasil akhir supaya obrolan biasa tidak langsung memicu Firch.
            val atStart = final && i == 0
            if (w in strongNames || ((greeted || atStart) && w in weakNames)) {
                return words.drop(i + 1).joinToString(" ")
            }
        }
        return null
    }
}
