package com.firch.agent

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import com.firch.agent.Lang.t

// ---- Kalkulator & hitungan tanggal ----

internal fun CommandHandler.calculate(value: Double): Reply = Reply(t("That's ${Calc.format(value)}.", "Hasilnya ${Calc.format(value)}."))

internal fun CommandHandler.dateMath(a: DateMath.Answer): Reply = Reply(DateMath.reply(a))

// ---- Wikipedia ----

internal fun CommandHandler.wiki(topic: String): Reply {
    FirchBus.log("Wikipedia: $topic")
    Thread {
        val s = Wiki.lookup(topic)
        if (s == null) sayLater(t("Sorry sir, I couldn't find anything about $topic.", "Maaf, aku gak nemu info soal $topic."))
        else sayLater(s.text, indo = s.indo)
    }.start()
    return Reply(t("Let me check.", "Sebentar, aku cari."))
}

// ---- Ulangi / yang tadi ----

internal val repeatCommandPhrases = setOf(
    "ulangi", "ulang", "ulangi lagi", "sekali lagi", "lagi", "lagi dong", "lagi lagi", "again", "do it again",
    "one more time", "once more", "repeat that", "repeat", "ulangi perintahnya", "ulangi yang tadi", "kayak tadi",
    "seperti tadi", "same again", "the same",
        "again please", "do that again", "same thing", "the same thing", "repeat it", "once again", "sekali lagi dong", "ulang lagi", "kaya tadi", "kayak yang tadi", "itu lagi", "lakukan lagi", "one more", "encore"
)
internal val repeatSpeechPhrases = setOf(
    "apa tadi", "kamu bilang apa", "tadi bilang apa", "what did you say", "say that again", "come again", "pardon",
    "hah", "ha", "apa katamu", "ulangi kata katamu", "ulangi omonganmu", "what was that",
        "what", "sorry", "sorry what", "huh", "eh", "can you repeat", "repeat what you said", "i didn t hear you", "i didn t catch that", "didn t catch that", "gak denger", "ga denger", "nggak kedengeran", "gak kedengeran", "apa", "apaan", "hah apa", "ngomong apa tadi", "say again", "come again sir", "what did you just say", "you said what"
)
internal val reopenPhrases = setOf(
    "buka lagi", "buka yang tadi", "buka aplikasi tadi", "buka aplikasi yang tadi", "open it again", "open that again",
    "open the last app", "aplikasi tadi", "yang tadi",
        "open it back", "reopen", "reopen it", "bring it back", "balikin aplikasinya", "buka balik", "open that app again", "back to that app"
)

internal fun CommandHandler.repeatLast(): Reply {
    val last = lastCommand ?: return Reply(t("There's nothing to repeat yet, sir.", "Belum ada yang bisa diulang."))
    FirchBus.log("Mengulang: $last")
    return handle(last) ?: Reply(Talk.dontKnow(), understood = false)
}

internal fun CommandHandler.repeatSpeech(): Reply =
    Reply(lastSpoken.ifBlank { t("I haven't said anything yet, sir.", "Aku belum ngomong apa-apa.") })

internal fun CommandHandler.reopen(): Reply {
    val pkg = lastAppPkg ?: return Reply(t("I haven't opened any app yet, sir.", "Belum ada aplikasi yang kubuka."))
    return launch(lastAppName to pkg)
}

// ---- "Lebih keras lagi" / "terlalu pelan" ----

/** 1 = keraskan, -1 = pelankan, 0 = bukan soal volume. Kalimat pendek saja, supaya pesan tidak tertangkap. */
internal fun relativeVolume(text: String): Int {
    if (text.split(" ").size > 6) return 0
    val down = listOf(
        "terlalu keras", "terlalu kencang", "terlalu berisik", "kekencengan", "kekerasan", "lebih pelan", "lebih kecil",
        "pelankan", "kecilkan", "kecilin", "quieter", "too loud", "turn it down", "lower it", "softer", "kurangi suara"
    )
    val up = listOf(
        "terlalu pelan", "terlalu kecil", "kurang keras", "kurang kencang", "gak kedengeran", "nggak kedengeran",
        "tidak kedengaran", "lebih keras", "lebih kencang", "lebih besar", "keraskan", "besarkan", "louder",
        "too quiet", "turn it up", "can t hear", "cant hear", "kerasin", "gedein", "naikkan suara"
    )
    return when {
        down.any { text.contains(it) } -> -1
        up.any { text.contains(it) } -> 1
        else -> 0
    }
}

// ---- Kecerahan layar ----

enum class Bright { UP, DOWN, MAX, MIN, AUTO }

/** "terlalu terang", "redupkan layar", "kecerahan penuh", "brightness up", "kecerahan otomatis". */
internal fun brightnessAction(text: String): Bright? {
    val about = Regex("\\b(kecerahan|brightness|layar|screen|terang|redup|redupkan|gelap|silau|dim|dimmer|brighter|brighten)\\b")
    if (!about.containsMatchIn(text) || text.contains("screenshot") || text.contains("tangkap layar")) return null
    val has = { list: List<String> -> list.any { text.contains(it) } }
    return when {
        has(listOf("otomatis", "auto brightness", "automatic", "adaptive", "adaptif")) -> Bright.AUTO
        has(listOf("penuh", "paling terang", "maksimal", "full", "max", "maximum", "terang banget")) -> Bright.MAX
        has(listOf("paling redup", "paling gelap", "minimal", "minimum", "lowest")) -> Bright.MIN
        has(listOf("terlalu terang", "silau", "redup", "turunkan", "kurangi", "dimmer", "dim", "lower", "down", "gelapkan", "too bright")) -> Bright.DOWN
        has(listOf("terlalu gelap", "kurang terang", "terangkan", "naikkan", "lebih terang", "brighter", "brighten", "up", "too dark", "tambah")) -> Bright.UP
        else -> null
    }
}

internal fun CommandHandler.brightness(action: Bright): Reply {
    if (!Settings.System.canWrite(context)) {
        start(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")))
        return Reply(t(
            "I need permission to change the brightness, sir. Please allow Firch to modify system settings.",
            "Aku perlu izin mengubah kecerahan. Izinkan Firch mengubah setelan sistem, ya."
        ), endConversation = true)
    }
    val cr = context.contentResolver
    return try {
        if (action == Bright.AUTO) {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            return Reply(t("Auto brightness on.", "Kecerahan otomatis nyala."))
        }
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val now = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
        val next = when (action) {
            Bright.MAX -> 255
            Bright.MIN -> 10
            Bright.UP -> minOf(255, maxOf(now + 60, (now * 1.6).toInt()))
            else -> maxOf(10, minOf(now - 60, (now / 1.6).toInt()))
        }
        Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, next)
        Reply(when (action) {
            Bright.MAX -> t("Full brightness.", "Kecerahan penuh.")
            Bright.MIN -> t("Lowest brightness.", "Kecerahan paling redup.")
            Bright.UP -> t("Brighter.", "Layar lebih terang.")
            else -> t("Dimmed the screen.", "Layar diredupkan.")
        })
    } catch (e: Exception) {
        Reply(t("I couldn't change the brightness, sir.", "Maaf, kecerahannya gak bisa kuatur."))
    }
}

internal fun CommandHandler.relativeVolumeReply(dir: Int): Reply {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val stream = AudioManager.STREAM_MUSIC
    val adjust = if (dir > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
    repeat(2) { am.adjustStreamVolume(stream, adjust, 0) }
    return Reply(if (dir > 0) t("Louder.", "Lebih keras.") else t("Quieter.", "Lebih pelan."))
}

// ---- Otak AI (offline) ----

/** Hasil berpikir AI: jalankan perintah yang dipilihnya, atau ucapkan jawabannya. */
internal fun CommandHandler.fromBrain(said: String, thought: Brain.Thought?): Reply {
    if (thought == null) return Reply(Talk.dontKnow(), understood = false)
    thought.command?.let { cmd ->
        FirchBus.log("AI memilih perintah: $cmd")
        deferred = null
        val r = handle(Slang.apply(cmd))
        if (r != null && r.missed == null && r.understood) {
            // Lain kali kalimat ini dikenali tanpa AI (masih ditanyakan dulu sampai kamu benarkan).
            val key = Phrases.simplify(said)
            if (key.isNotBlank() && key != cmd) Learned.learn(context, key, cmd)
            Misses.remove(context, key)
            lastCommand = cmd
            return finish(r)
        }
        return r?.let { finish(it) } ?: Reply(Talk.dontKnow(), understood = false)
    }
    Misses.remove(context, Phrases.simplify(said))
    return Reply(thought.answer ?: Talk.dontKnow(), aiChat = true)
}
