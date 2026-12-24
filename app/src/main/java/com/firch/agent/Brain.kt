package com.firch.agent

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.google.mediapipe.tasks.genai.llminference.PromptTemplates
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Otak AI Firch: model bahasa kecil (Qwen2.5, lisensi Apache 2.0) yang berjalan langsung di HP.
 * Gratis, tanpa internet setelah diunduh, tanpa layanan AI mana pun.
 *
 * Dipakai hanya jika aturan biasa tidak paham: AI memilih perintah ("DO: senter nyala")
 * atau menjawab sendiri ("SAY: …").
 */
object Brain {
    enum class Size(val label: String, val file: String, val repo: String, val approxMb: Int) {
        FAST("Cepat (0,5B · ±550 MB)", "Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task", "litert-community/Qwen2.5-0.5B-Instruct", 550),
        SMART("Pintar (1,5B · ±1,6 GB)", "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task", "litert-community/Qwen2.5-1.5B-Instruct", 1600);

        val url get() = "https://huggingface.co/$repo/resolve/main/$file"
    }

    private const val KEY_ON = "brain_on"
    private const val KEY_SIZE = "brain_size"
    private const val MAX_TOKENS = 1280
    /** Model dilepas dari memori jika lama tidak dipakai (hemat RAM & baterai). */
    private const val IDLE_MS = 5 * 60_000L

    private fun prefs(c: Context) = c.getSharedPreferences("firch", Context.MODE_PRIVATE)
    private fun dir(c: Context) = File(c.filesDir, "brain").apply { mkdirs() }
    private fun fileOf(c: Context, s: Size) = File(dir(c), s.file)

    fun size(c: Context): Size = runCatching { Size.valueOf(prefs(c).getString(KEY_SIZE, Size.FAST.name)!!) }.getOrDefault(Size.FAST)
    fun installed(c: Context): Size? =
        size(c).takeIf { fileOf(c, it).isFile } ?: Size.values().firstOrNull { fileOf(c, it).isFile }
    fun isOn(c: Context) = prefs(c).getBoolean(KEY_ON, false)
    fun setOn(c: Context, on: Boolean) = prefs(c).edit().putBoolean(KEY_ON, on).apply()
    fun enabled(c: Context) = isOn(c) && installed(c) != null

    /** Mengunduh model (bisa dilanjutkan jika terputus). [progress]: 0–100, -1 jika ukurannya tidak diketahui. */
    fun download(c: Context, s: Size, progress: (Int) -> Unit) {
        val part = File(dir(c), s.file + ".part")
        var have = if (part.isFile) part.length() else 0L
        val conn = URL(s.url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("User-Agent", "FirchAssistant/1.0")
        if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
        try {
            val code = conn.responseCode
            if (code == 200) have = 0L else if (code != 206) error("Server membalas $code")
            val total = if (conn.contentLengthLong > 0) have + conn.contentLengthLong else -1L
            RandomAccessFile(part, "rw").use { out ->
                out.setLength(have)
                out.seek(have)
                conn.inputStream.use { input ->
                    val buf = ByteArray(256 * 1024)
                    var done = have
                    var last = -2
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else -1
                        if (pct != last) progress(pct).also { last = pct }
                    }
                    if (total > 0 && done < total) error("Unduhan terputus, coba lagi untuk melanjutkan")
                }
            }
        } finally {
            conn.disconnect()
        }
        // Hanya satu model yang disimpan.
        Size.values().filter { it != s }.forEach { fileOf(c, it).delete(); File(dir(c), it.file + ".part").delete() }
        if (!part.renameTo(fileOf(c, s))) error("Gagal menyimpan model")
        prefs(c).edit().putString(KEY_SIZE, s.name).putBoolean(KEY_ON, true).apply()
        unload()
    }

    fun remove(c: Context) {
        unload()
        dir(c).deleteRecursively()
        setOn(c, false)
    }

    // ---- Menjalankan model ----

    private var engine: LlmInference? = null
    private var enginePath: String? = null
    private var lastUsed = 0L
    private val lock = Any()
    private val unloader = android.os.Handler(android.os.Looper.getMainLooper())

    private fun load(c: Context): LlmInference {
        val path = fileOf(c, installed(c) ?: error("Model belum diunduh")).absolutePath
        engine?.let { if (enginePath == path) return it }
        unloadNow()
        FirchBus.log("Otak AI: memuat model…")
        val options = LlmInference.LlmInferenceOptions.builder()
            .setModelPath(path)
            .setMaxTokens(MAX_TOKENS)
            .setMaxTopK(40)
            .setPreferredBackend(LlmInference.Backend.CPU)
            .build()
        return LlmInference.createFromOptions(c.applicationContext, options).also {
            engine = it
            enginePath = path
            FirchBus.log("Otak AI siap")
        }
    }

    private fun unloadNow() {
        runCatching { engine?.close() }
        engine = null
        enginePath = null
    }

    fun unload() = synchronized(lock) { unloadNow() }

    /** Percakapan singkat terakhir dengan AI (untuk "terus kenapa?" dan sejenisnya). */
    private val history = ArrayDeque<Pair<String, String>>()
    private var historyAt = 0L

    /** Hasil berpikir: perintah yang harus dijalankan, atau jawaban yang diucapkan. */
    data class Thought(val command: String?, val answer: String?)

    /** Menjalankan model dengan [prompt] lengkap (format chat Qwen). Harus di thread latar. */
    private fun generate(c: Context, prompt: String): String? = runCatching {
                synchronized(lock) {
                    val llm = load(c)
                    lastUsed = System.currentTimeMillis()
                    val session = LlmInferenceSession.createFromOptions(
                        llm,
                        LlmInferenceSession.LlmInferenceSessionOptions.builder()
                            .setTopK(20)
                            .setTopP(0.9f)
                            .setTemperature(0.4f)
                            .setPromptTemplates(
                                PromptTemplates.builder().setUserPrefix("").setUserSuffix("").setModelPrefix("")
                                    .setModelSuffix("").setSystemPrefix("").setSystemSuffix("").build()
                            )
                            .build()
                    )
                    try {
                        session.addQueryChunk(prompt)
                        session.generateResponse()
                    } finally {
                        session.close()
                    }
                }
            }.onFailure { FirchBus.log("Otak AI gagal: ${it.message}") }.getOrNull().also {
                unloader.removeCallbacksAndMessages(null)
                unloader.postDelayed({
                    if (System.currentTimeMillis() - lastUsed >= IDLE_MS) Thread { unload() }.start()
                }, IDLE_MS)
            }

    /** Berjalan di thread latar; [done] dipanggil dengan null jika gagal. */
    fun think(c: Context, said: String, done: (Thought?) -> Unit) {
        Thread {
            if (System.currentTimeMillis() - historyAt > 3 * 60_000L) history.clear()
            val out = generate(c, prompt(said, history.toList(), Date()))
            val t = out?.let { parse(it) }
            if (t?.answer != null) {
                history.addLast(said to t.answer)
                while (history.size > 2) history.removeFirst()
                historyAt = System.currentTimeMillis()
            }
            done(t)
        }.start()
    }

    /** Saran dari AI tentang layar: "apa yang harus kulakukan?". [done] dengan null jika gagal. */
    fun advise(c: Context, screen: String, question: String, done: (String?) -> Unit) {
        Thread {
            val p = "<|im_start|>system\n" + ADVISE + "<|im_end|>\n<|im_start|>user\nScreen:\n" + screen.take(1500) +
                "\n\nQuestion: " + question + "<|im_end|>\n<|im_start|>assistant\n"
            val out = generate(c, p)?.let { parse(it)?.answer ?: it }
            done(out?.let { Wiki.shorten(it.replace(Regex("[*#_`]"), "").trim()) }?.takeIf { it.isNotBlank() })
        }.start()
    }

    private const val ADVISE = """You help the user use their Android phone. You get the text and buttons currently on the screen. In English, in at most two short spoken sentences, say what is happening and what the user should do next. Name buttons exactly as written so the user can say "klik <button>". No lists, no markdown."""

    // ---- Prompt (format chat Qwen) ----

    private const val SYSTEM = """You are Firch, the user's personal butler living inside their Android phone, like JARVIS from Iron Man: relaxed, loyal, calm, a little witty with dry humor. You call the user "sir" but keep it casual and friendly, never stiff. The user speaks Indonesian or English, often casual slang. Reply with exactly one line.
If the user wants the phone to do something, reply "DO: " followed by one command from this list:
buka <app> | tutup <app> | telpon <name> | telpon <name> di wa | video call <name> | kirim pesan ke <name> <message> | buka chat <name> | ada pesan | putar musik | putar lagu <song> | abis ini putar <song> | lagu apa ini | jeda musik | lanjutkan musik | lagu berikutnya | lagu sebelumnya | cari <query> | cari <query> di youtube | alarm jam <h:mm> | ingatkan aku <task> <n> menit lagi | timer <n> menit | mulai stopwatch | cuaca | cuaca besok | senter nyala | senter mati | volume naik | volume turun | kecerahan naik | kecerahan turun | jam berapa | tanggal berapa | baterai | screenshot | kunci hp | kembali | home | klik <button> | ketik <text> | scroll ke bawah | baca layar | apa yang harus kulakukan | jangan ganggu sejam | mode berkendara | cari hp
Otherwise reply "SAY: " followed by a short spoken answer in English (one or two casual sentences, no lists, no markdown, no emoji). A little wit is welcome. If you are not sure about a fact, say so honestly."""

    private val examples = listOf(
        "tolong nyalain lampu hp gue dong" to "DO: senter nyala",
        "hubungin mama lewat wa" to "DO: telpon mama di wa",
        "gelap banget layarnya" to "DO: kecerahan naik",
        "ntar 10 menit kasih tau ya" to "DO: timer 10 menit",
        "aku bosen nih" to "SAY: Boredom detected, sir. Shall I put on some music, or would you prefer one of my terrible jokes?",
        "kenapa langit warnanya biru" to "SAY: Sunlight scatters in the air and blue scatters the most, so the sky looks blue. Physics, sir."
    )

    fun prompt(said: String, past: List<Pair<String, String>>, now: Date): String {
        val time = SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.ENGLISH).format(now)
        val sb = StringBuilder()
        sb.append("<|im_start|>system\n").append(SYSTEM).append("\nNow: ").append(time).append("<|im_end|>\n")
        for ((u, a) in examples) turn(sb, u, a)
        for ((u, a) in past) turn(sb, u, "SAY: $a")
        sb.append("<|im_start|>user\n").append(said).append("<|im_end|>\n<|im_start|>assistant\n")
        return sb.toString()
    }

    private fun turn(sb: StringBuilder, user: String, assistant: String) {
        sb.append("<|im_start|>user\n").append(user).append("<|im_end|>\n")
        sb.append("<|im_start|>assistant\n").append(assistant).append("<|im_end|>\n")
    }

    /** "DO: buka youtube" → perintah; "SAY: …" atau teks lain → jawaban (dirapikan untuk diucapkan). */
    fun parse(raw: String): Thought? {
        val text = raw.substringBefore("<|im_end|>").substringBefore("<|im_start|>").trim()
        if (text.isEmpty()) return null
        val first = text.lines().first { it.isNotBlank() }.trim()
        Regex("^(?i)do\\s*:\\s*(.+)$").find(first)?.let { m ->
            val cmd = m.groupValues[1].trim().trim('"', '.', '`').lowercase(Locale.ROOT)
            if (cmd.isNotEmpty() && !cmd.contains('<')) return Thought(cmd, null)
        }
        val answer = Regex("^(?i)say\\s*:\\s*").replace(text, "")
            .replace(Regex("(?i)\\n\\s*say\\s*:\\s*"), " ")
            .replace(Regex("[*#_`>|~]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (answer.isEmpty()) return null
        return Thought(null, Wiki.shorten(answer).ifEmpty { answer.take(300) })
    }
}
