package com.firch.agent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * Deteksi panggilan "Firch" tanpa internet (Vosk, gratis & open-source), sebagai pengganti
 * pengenal suara Google saat menunggu panggilan: tidak ada bunyi bip berulang dan tidak memakai data.
 * Perintah sesudahnya tetap dikenali Google (lebih akurat untuk kalimat bebas).
 */
object OfflineWake {
    private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    private const val KEY = "offline_wake"

    /** Hanya kata-kata ini yang dikenali: sapaan dan kata yang bunyinya mirip "Firch". */
    private val grammar = JSONArray(
        listOf(
            "hello", "hey", "hi", "okay", "firch", "first", "fierce", "birch", "perch", "fish", "fresh", "church",
            "porch", "fitch", "fir", "fist", "wake", "up", "rise", "and", "shine", "get",
            "come", "back", "online", "system", "systems", "on", "turn", "power", "boot", "start", "activate", "awake",
            "morning", "good", "[unk]"
        )
    ).toString()

    private fun modelDir(context: Context) = File(context.filesDir, "vosk-model")

    fun isInstalled(context: Context) = File(modelDir(context), "am").isDirectory

    fun isOn(context: Context) = context.getSharedPreferences("firch", Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun setOn(context: Context, on: Boolean) =
        context.getSharedPreferences("firch", Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()

    fun enabled(context: Context) = isOn(context) && isInstalled(context)

    /** Mengunduh model bahasa (±40 MB) sekali saja. Berjalan lama: panggil dari thread latar. */
    fun download(context: Context, progress: (Int) -> Unit) {
        val zip = File(context.cacheDir, "vosk-model.zip")
        val conn = URL(MODEL_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        try {
            if (conn.responseCode != 200) error("Server membalas ${conn.responseCode}")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                zip.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val pct = if (total > 0) (done * 100 / total).toInt() else -1
                        if (pct != last) progress(pct).also { last = pct }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        // Isi zip ada di dalam satu folder; folder itu dibuang supaya modelnya langsung di vosk-model/.
        val tmp = File(context.filesDir, "vosk-model.tmp").apply { deleteRecursively(); mkdirs() }
        ZipInputStream(zip.inputStream().buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val path = entry.name.substringAfter('/', "")
                if (path.isEmpty()) continue
                val out = File(tmp, path)
                if (!out.canonicalPath.startsWith(tmp.canonicalPath + File.separator)) continue
                if (entry.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zin.copyTo(it) }
                }
            }
        }
        zip.delete()
        if (!File(tmp, "am").isDirectory) {
            tmp.deleteRecursively()
            error("Isi model tidak lengkap")
        }
        modelDir(context).deleteRecursively()
        tmp.renameTo(modelDir(context))
    }

    fun remove(context: Context) {
        setOn(context, false)
        modelDir(context).deleteRecursively()
    }

    /** Pendengar "Firch" offline yang dipakai FirchService. Semua panggilan dari thread utama. */
    class Listener(private val context: Context, private val onHeard: (String) -> Unit) {
        @Volatile
        private var model: Model? = null
        private var service: SpeechService? = null
        private var loading = false

        val ready get() = model != null

        /** Memuat model di latar (±1 detik). [done] dipanggil di thread latar. */
        fun load(done: (Boolean) -> Unit) {
            if (model != null || loading) return
            loading = true
            Thread {
                val m = runCatching {
                    LibVosk.setLogLevel(LogLevel.WARNINGS)
                    Model(modelDir(context).absolutePath)
                }
                model = m.getOrNull()
                loading = false
                m.exceptionOrNull()?.let { FirchBus.log("Deteksi offline gagal dimuat: ${it.message}") }
                done(model != null)
            }.start()
        }

        fun start(): Boolean {
            if (service != null) return true
            val m = model ?: return false
            return runCatching {
                val rec = Recognizer(m, 16000f, grammar)
                SpeechService(rec, 16000f).also {
                    it.startListening(listener)
                    service = it
                }
                true
            }.getOrElse {
                FirchBus.log("Mikrofon offline gagal: ${it.message}")
                false
            }
        }

        fun stop() {
            service?.let {
                runCatching { it.stop() }
                runCatching { it.shutdown() }
            }
            service = null
        }

        fun close() {
            stop()
            runCatching { model?.close() }
            model = null
        }

        private val listener = object : RecognitionListener {
            override fun onPartialResult(hypothesis: String?) {}
            override fun onResult(hypothesis: String?) = handle(hypothesis)
            override fun onFinalResult(hypothesis: String?) = handle(hypothesis)
            override fun onError(exception: Exception?) {
                FirchBus.log("Deteksi offline error: ${exception?.message}")
                stop()
            }
            override fun onTimeout() {}
        }

        private fun handle(json: String?) {
            val text = runCatching { JSONObject(json ?: "").optString("text") }.getOrDefault("").replace("[unk]", "").trim()
            // "Firch" saja sudah cukup (atau "Hello Firch").
            if (text.isNotEmpty() && (WakeWord.detect(text, final = false) != null || WakeWord.isNameOnly(text) || WakeWord.isWakeUp(text))) onHeard(text)
        }
    }
}
