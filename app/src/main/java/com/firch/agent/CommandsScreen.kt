package com.firch.agent

import android.content.Intent
import com.firch.agent.Lang.t

// Mengoperasikan aplikasi yang terbuka ("klik subscribe", "scroll ke bawah", "ketik halo", "baca layar")
// dan perintah berantai ("buka youtube lalu cari kucing").

internal val clickVerbs = setOf("klik", "click", "tekan", "pencet", "ketuk", "tap", "press", "sentuh", "pilih", "select")
internal val typeVerbs = setOf("ketik", "ketikkan", "type", "input")
internal val scrollWords = setOf("scroll", "gulir", "gulirkan", "swipe", "geser")
internal val readScreenKeys = arrayOf(
    "baca layar", "bacakan layar", "read the screen", "read screen", "read my screen", "isi layar", "bacain layar"
)

/** "apa yang terjadi di layar?", "aku harus ngapain?", "what should I do?" */
internal val screenGuideKeys = arrayOf(
    "apa yang terjadi", "apa yang ada di layar", "ada apa di layar", "layar ini apa", "ini layar apa", "jelaskan layar",
    "jelasin layar", "aku harus ngapain", "harus ngapain", "aku harus apa", "harus apa sekarang", "terus gimana",
    "ini gimana", "gimana ini", "ini maksudnya apa", "maksudnya apa ini", "ini apa sih", "bantu aku di sini",
    "what should i do", "what do i do", "what s happening", "what is happening", "what s on the screen",
    "what s on my screen", "what is this screen", "explain the screen", "explain this", "help me with this",
    "what does this mean", "ini kenapa", "kenapa ini"
)

/** Menjelaskan layar dan saran langkah berikutnya; jika otak AI aktif, AI menambahkan sarannya. */
internal fun CommandHandler.screenGuide(question: String): Reply {
    if (!ScreenControl.available) return needAccessibility()
    val snap = ScreenControl.snapshot() ?: return Reply(t("I can't see the screen right now, sir.", "Layarnya gak kelihatan."))
    val appName = runCatching {
        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(snap.pkg, 0)).toString()
    }.getOrDefault("this app")
    val text = ScreenGuide.describe(snap, appName)
    FirchBus.log("Layar: ${ScreenGuide.forBrain(snap, appName).replace("\n", " · ")}")
    val wantsAdvice = Regex("\\b(ngapain|harus|should|do i|gimana|help|bantu|maksud|mean|kenapa)\\b").containsMatchIn(question)
    if (wantsAdvice && Brain.enabled(context)) {
        Brain.advise(context, ScreenGuide.forBrain(snap, appName), question) { tip -> tip?.let { sayLater(it) } }
    }
    return Reply(text)
}
private val targetFillers = setOf(
    "tombol", "button", "the", "on", "yang", "di", "pada", "ikon", "icon", "menu", "tulisan", "kata", "a", "tab", "nya",
    "dong", "ya", "tolong", "please", "itu", "ini"
)

/** Tulisan tombol yang dimaksud: "klik tombol subscribe dong" → "subscribe". */
internal fun clickTarget(words: List<String>) =
    words.drop(1).dropWhile { it in targetFillers }.dropLastWhile { it in targetFillers }.joinToString(" ")

/** Arah scroll/geser dari kalimat; null jika tidak jelas. */
internal fun scrollDirection(words: List<String>): ScreenControl.Direction? = when {
    words.any { it in setOf("bawah", "down", "turun") } -> ScreenControl.Direction.DOWN
    words.any { it in setOf("atas", "up", "naik") } -> ScreenControl.Direction.UP
    words.any { it in setOf("kiri", "left") } -> ScreenControl.Direction.LEFT
    words.any { it in setOf("kanan", "right") } -> ScreenControl.Direction.RIGHT
    words.first() in setOf("scroll", "gulir", "gulirkan") -> ScreenControl.Direction.DOWN
    else -> null
}

internal fun CommandHandler.needAccessibility() = Reply(
    t(
        "To control apps, please turn on the Firch accessibility service in the Firch app, sir.",
        "Aktifkan dulu layanan aksesibilitas Firch di aplikasi Firch."
    )
)

internal fun CommandHandler.screenClick(words: List<String>): Reply {
    val target = clickTarget(words)
    if (target.isEmpty()) return followUp(t("What should I tap, sir?", "Mau klik apa?")) { ans -> screenClick(listOf("klik") + ans.split(" ")) }
    if (!ScreenControl.available) return needAccessibility()
    remember { s -> screenClick(listOf("klik") + s.split(" ")) }
    val name = ScreenControl.click(target) ?: return Reply(t("I can't find $target on the screen, sir.", "$target gak ada di layar."), missed = target)
    return Reply(t("Tapped ${name.take(30)}.", "Sudah klik ${name.take(30)}."))
}

internal fun CommandHandler.screenType(words: List<String>): Reply {
    val text = words.drop(1).joinToString(" ").replaceFirstChar { it.uppercase() }
    if (text.isEmpty()) return followUp(t("What should I type, sir?", "Mau ketik apa?")) { ans -> screenType(listOf("ketik") + ans.split(" ")) }
    if (!ScreenControl.available) return needAccessibility()
    return if (ScreenControl.type(text)) Reply(t("Typed.", "Sudah diketik."))
    else Reply(t("I can't find a text box on the screen, sir.", "Kolom teksnya gak ketemu."))
}

internal fun CommandHandler.screenScroll(words: List<String>): Reply? {
    val dir = scrollDirection(words) ?: return null
    if (!ScreenControl.available) return needAccessibility()
    return if (ScreenControl.scroll(dir)) Reply(t("Done.", "Sudah."))
    else Reply(t("I couldn't scroll here, sir.", "Gak bisa di-scroll."))
}

internal fun CommandHandler.screenRead(): Reply {
    if (!ScreenControl.available) return needAccessibility()
    return Reply(ScreenControl.readScreen() ?: t("I don't see any text on the screen, sir.", "Gak ada tulisan di layar."))
}

/** Cari di dalam aplikasi yang baru dibuka (ikon cari → ketik → Enter). */
internal fun CommandHandler.searchInApp(query: String, appName: String): Reply =
    ask(t("Search $appName for $query?", "Cari $query di $appName?")) {
        ScreenControl.searchInApp(query) { ok ->
            if (!ok) sayLater(t("I couldn't find the search box in $appName, sir.", "Kolom cari di $appName gak ketemu."))
        }
        Reply(t("Searching $appName for $query.", "Mencari $query di $appName."))
    }

/** Diucapkan Firch nanti (setelah langkah yang berjalan di latar selesai). */
internal fun CommandHandler.sayLater(text: String, indo: Boolean = Lang.indo) {
    if (text.isBlank() || !FirchService.running) return
    runCatching {
        context.startService(
            Intent(context, FirchService::class.java).setAction(FirchService.ACTION_SAY)
                .putExtra(FirchService.EXTRA_TEXT, text).putExtra(FirchService.EXTRA_INDO, indo)
        )
    }
}

// ---- Perintah berantai ----

private val stepConnectors = Regex(
    "\\s+(?:lalu|terus|trus|kemudian|habis itu|abis itu|setelah itu|sesudah itu|and then|then|after that)\\s+"
)

/** "buka youtube lalu cari kucing" → ["buka youtube", "cari kucing"]. Isi pesan/pengingat tidak dipecah. */
internal fun splitSteps(text: String): List<String> {
    val parts = text.split(stepConnectors).map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.size < 2) return listOf(text)
    val first = parts.first().split(" ").first()
    if (first in messageStarts || first in remindWords || first in remindVerbs) return listOf(text)
    return parts
}

internal fun CommandHandler.sequence(steps: List<String>): Reply {
    if (needsUnlock()) return Reply(t("Please unlock your phone first, sir, then tell me again.", "Buka kunci HP dulu, lalu ulangi perintahnya."))
    return ask(t("${steps.size} things: ${steps.joinToString(", then ")}. Go ahead?", "${steps.size} langkah: ${steps.joinToString(", lalu ")}. Lanjut?")) {
        runSteps(steps, null)
    }
}

/** Satu langkah: dijalankan seperti perintah biasa, pertanyaan "ya/tidak" langsung disetujui. */
private fun CommandHandler.runStep(step: String, title: String?): String? {
    val text = Phrases.simplify(WakeWord.normalize(step))
    // Rutinitas di dalam rutinitas tidak dijalankan, supaya tidak berputar terus.
    if (text.isEmpty() || Routines.match(context, text) != null) return null
    val first = handle(text) ?: run {
        FirchBus.log((title?.let { "Rutinitas $it" } ?: "Langkah") + ": \"$step\" tidak dipahami")
        return null
    }
    var reply = first
    reply.pending?.let { reply = it() }
    if (reply.followUp != null) {
        FirchBus.log((title?.let { "Rutinitas $it" } ?: "Langkah") + ": \"$step\" butuh info tambahan, dilewati")
        return null
    }
    return reply.speech.trim().trimEnd('.').ifBlank { null }
}

private fun summary(title: String?, spoken: List<String>): String = when {
    spoken.isEmpty() && title != null -> t("I couldn't run any step of $title, sir.", "Tidak ada langkah $title yang berhasil.")
    spoken.isEmpty() -> t("Done.", "Selesai.")
    title != null -> t("${title.replaceFirstChar { it.uppercase() }} done. ", "$title selesai. ") + spoken.joinToString(". ") + "."
    else -> spoken.joinToString(". ") + "."
}

/**
 * Menjalankan langkah satu per satu. Setelah langkah yang membuka aplikasi, Firch menunggu sebentar
 * supaya aplikasinya siap ("buka spotify" → tunggu → "klik search").
 */
internal fun CommandHandler.runSteps(steps: List<String>, title: String?): Reply {
    val spoken = mutableListOf<String>()
    var i = 0
    while (i < steps.size) {
        launched = false
        runStep(steps[i], title)?.let { spoken += it }
        i++
        if (launched && i < steps.size) {
            val next = i
            main.postDelayed({ resumeSteps(steps, next, title) }, STEP_DELAY_MS)
            return Reply(if (spoken.isEmpty()) t("On it.", "Siap.") else spoken.joinToString(". ") + ".")
        }
    }
    return Reply(summary(title, spoken))
}

private const val STEP_DELAY_MS = 2500L

private fun CommandHandler.resumeSteps(steps: List<String>, from: Int, title: String?) {
    val spoken = mutableListOf<String>()
    var i = from
    while (i < steps.size) {
        launched = false
        runStep(steps[i], title)?.let { spoken += it }
        i++
        if (launched && i < steps.size) {
            val next = i
            main.postDelayed({ resumeSteps(steps, next, title) }, STEP_DELAY_MS)
            break
        }
    }
    if (spoken.isNotEmpty()) sayLater(spoken.joinToString(". ") + ".")
}
