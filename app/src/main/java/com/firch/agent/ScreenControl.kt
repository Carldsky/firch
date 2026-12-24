package com.firch.agent

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Mengoperasikan aplikasi yang sedang terbuka lewat layanan aksesibilitas Firch:
 * menekan tombol berdasarkan tulisannya, scroll, geser, mengetik, mencari, dan membaca isi layar.
 * Isi layar hanya dibaca saat perintah dijalankan, tidak disimpan.
 */
object ScreenControl {
    private val main = Handler(Looper.getMainLooper())

    val available get() = FirchAccessibility.instance != null

    private fun service() = FirchAccessibility.instance

    private fun root(): AccessibilityNodeInfo? = service()?.rootInActiveWindow

    /** Nama aplikasi (package) yang sedang di depan. */
    fun foregroundPackage(): String? = root()?.packageName?.toString()

    private fun label(n: AccessibilityNodeInfo): String =
        (n.text?.toString() ?: n.contentDescription?.toString() ?: n.hintText()).trim()

    private fun AccessibilityNodeInfo.hintText(): String =
        if (Build.VERSION.SDK_INT >= 26) hintText?.toString() ?: "" else ""

    private fun walk(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, depth: Int = 0) {
        if (node == null || depth > 40 || out.size > 600) return
        out += node
        for (i in 0 until node.childCount) walk(node.getChild(i), out, depth + 1)
    }

    private fun nodes(): List<AccessibilityNodeInfo> = mutableListOf<AccessibilityNodeInfo>().also { walk(root(), it) }

    private fun norm(s: String) = Contacts.normalize(s)

    /** Tombol/teks yang paling cocok dengan [wanted]: persis > diawali > memuat. */
    private fun find(wanted: String): AccessibilityNodeInfo? {
        val w = norm(wanted)
        if (w.isEmpty()) return null
        return nodes().filter { it.isVisibleToUser }
            .mapNotNull { n ->
                val l = norm(label(n))
                val s = when {
                    l.isEmpty() -> null
                    l == w -> 0
                    l.startsWith(w) -> 1
                    l.contains(w) -> 2
                    w.length >= 4 && l.length >= 4 && levenshtein(l, w) <= 1 -> 3
                    else -> null
                }
                s?.let { n to it }
            }
            .minWithOrNull(compareBy({ it.second }, { label(it.first).length }))?.first
    }

    /**
     * Hasil pencarian teratas yang cocok dengan [query] (bukan kolom cari / bar atas), lalu ditekan.
     * Dipakai saat aplikasi musik/video hanya menampilkan hasil tanpa memutar.
     */
    fun clickResult(query: String): String? {
        val best = bestResult(query) ?: return null
        val name = label(best)
        var c: AccessibilityNodeInfo? = best
        while (c != null && !c.isClickable) c = c.parent
        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return name
        val r = Rect().also { best.getBoundsInScreen(it) }
        return if (tap(r.exactCenterX(), r.exactCenterY())) name else null
    }

    private val moreLabels = Regex("(more|lainnya|menu|opsi|options|tindakan|action)", RegexOption.IGNORE_CASE)
    private val queueLabels = listOf(
        "Play next", "Putar berikutnya", "Putar selanjutnya", "Putar setelahnya", "Add to queue", "Tambahkan ke antrean",
        "Tambahkan ke antrian", "Tambah ke antrean", "Tambah ke antrian", "Antrekan", "Enqueue", "Queue"
    )

    /**
     * Hasil pencarian yang cocok dengan [query] dimasukkan ke antrean: tombol "⋮" di barisnya (atau tekan lama),
     * lalu "Play next" / "Add to queue". [done] menerima teks menu yang ditekan, atau null jika gagal.
     */
    fun queueResult(query: String, done: (String?) -> Unit) {
        val best = bestResult(query) ?: return done(null)
        var row: AccessibilityNodeInfo? = best
        while (row != null && !row.isClickable) row = row.parent
        val rowBounds = Rect().also { (row ?: best).getBoundsInScreen(it) }
        val more = nodes().firstOrNull { n ->
            n.isVisibleToUser && (n.isClickable || n.parent?.isClickable == true) &&
                moreLabels.containsMatchIn(n.contentDescription?.toString() ?: "") &&
                Rect().also { n.getBoundsInScreen(it) }.let { it.centerY() in rowBounds.top..rowBounds.bottom }
        }
        val opened = when {
            more != null -> (if (more.isClickable) more else more.parent).performAction(AccessibilityNodeInfo.ACTION_CLICK)
            row != null -> row.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
            else -> false
        }
        if (!opened) return done(null)
        main.postDelayed({
            val hit = queueLabels.firstOrNull { l -> nodes().any { it.isVisibleToUser && norm(label(it)) == norm(l) } }
            done(hit?.let { click(it) })
        }, 1000)
    }

    /** Hasil yang paling cocok dengan [query] di isi layar (di bawah kolom cari), atau null. */
    private fun bestResult(query: String): AccessibilityNodeInfo? {
        val svc = service() ?: return null
        val words = norm(query).split(" ").filter { it.length > 1 }
        if (words.isEmpty()) return null
        val topLimit = svc.resources.displayMetrics.heightPixels * 0.18
        return nodes().filter { it.isVisibleToUser && !it.isEditable }
            .mapNotNull { n ->
                val l = norm(label(n))
                if (l.isEmpty()) return@mapNotNull null
                val r = Rect().also { n.getBoundsInScreen(it) }
                if (r.top < topLimit) return@mapNotNull null
                val hits = words.count { l.contains(it) }
                if (hits * 2 < words.size) null else Triple(n, hits, r.top)
            }
            .sortedWith(compareByDescending<Triple<AccessibilityNodeInfo, Int, Int>> { it.second }.thenBy { it.third })
            .firstOrNull()?.first
    }

    /**
     * "tekan yang kedua": item daftar ke-[n] (1 = paling atas) di isi layar: hasil pencarian, chat, lagu, video.
     * Item = elemen yang bisa diklik, cukup lebar (≥ 40% layar), di bawah bilah atas dan di atas bilah navigasi.
     */
    fun clickNth(n: Int): String? {
        val svc = service() ?: return null
        val m = svc.resources.displayMetrics
        val top = m.heightPixels * 0.15
        val bottom = m.heightPixels * 0.92
        val items = nodes().filter { it.isVisibleToUser && it.isClickable && !it.isEditable }
            .map { it to Rect().also { r -> it.getBoundsInScreen(r) } }
            .filter { (_, r) -> r.top >= top && r.bottom <= bottom && r.width() >= m.widthPixels * 0.4 && r.height() >= 48 }
            // Item yang berisi item lain (wadah daftar) dibuang; ambil yang paling dalam.
            .let { list -> list.filter { (_, r) -> list.none { (_, o) -> o != r && r.contains(o) && o.height() < r.height() } } }
            .distinctBy { it.second.top / 24 }
            .sortedBy { it.second.top }
        val (node, r) = items.getOrNull(n - 1) ?: return null
        val name = allText(node).ifEmpty { "item $n" }
        if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return name
        return if (tap(r.exactCenterX(), r.exactCenterY())) name else null
    }

    /** Tulisan pertama di dalam [n] atau anaknya. */
    private fun allText(n: AccessibilityNodeInfo): String {
        val all = mutableListOf<AccessibilityNodeInfo>().also { walk(n, it) }
        return all.map { label(it).trim() }.firstOrNull { it.length > 1 }?.take(40) ?: ""
    }

    /** Scroll berkali-kali sampai mentok (paling atas / paling bawah). */
    fun scrollToEnd(dir: Direction, done: (Boolean) -> Unit) {
        var count = 0
        fun step() {
            val moved = scroll(dir)
            count++
            if (moved && count < 15) main.postDelayed({ step() }, 450) else done(count > 1 || moved)
        }
        step()
    }

    /** "klik subscribe": tekan tombolnya; jika tidak bisa diklik, ketuk tengahnya. Mengembalikan tulisan yang ditekan. */
    fun click(wanted: String): String? {
        val node = find(wanted) ?: return null
        val name = label(node)
        var c: AccessibilityNodeInfo? = node
        while (c != null && !c.isClickable) c = c.parent
        if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return name
        val r = Rect().also { node.getBoundsInScreen(it) }
        return if (tap(r.exactCenterX(), r.exactCenterY())) name else null
    }

    private fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build()
        return service()?.dispatchGesture(g, null, null) ?: false
    }

    enum class Direction { UP, DOWN, LEFT, RIGHT }

    /** Scroll daftar terbesar di layar; kalau tidak ada, geser layar dengan jari virtual. */
    fun scroll(dir: Direction): Boolean {
        if (dir == Direction.UP || dir == Direction.DOWN) {
            val list = nodes().filter { it.isScrollable && it.isVisibleToUser }
                .maxByOrNull { Rect().also { r -> it.getBoundsInScreen(r) }.let { r -> r.width() * r.height() } }
            val action = if (dir == Direction.DOWN) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (list != null && list.performAction(action)) return true
        }
        return swipe(dir)
    }

    private fun swipe(dir: Direction): Boolean {
        val s = service() ?: return false
        val m = s.resources.displayMetrics
        val w = m.widthPixels.toFloat()
        val h = m.heightPixels.toFloat()
        // Jari bergerak berlawanan arah isi: untuk melihat ke bawah, jari digeser ke atas.
        val (from, to) = when (dir) {
            Direction.DOWN -> (w / 2 to h * 0.75f) to (w / 2 to h * 0.25f)
            Direction.UP -> (w / 2 to h * 0.25f) to (w / 2 to h * 0.75f)
            Direction.LEFT -> (w * 0.85f to h / 2) to (w * 0.15f to h / 2)
            Direction.RIGHT -> (w * 0.15f to h / 2) to (w * 0.85f to h / 2)
        }
        val path = Path().apply {
            moveTo(from.first, from.second)
            lineTo(to.first, to.second)
        }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 300)).build()
        return s.dispatchGesture(g, null, null)
    }

    private fun input(): AccessibilityNodeInfo? =
        root()?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: nodes().firstOrNull { it.isEditable && it.isVisibleToUser }

    /** "ketik halo": isi kolom teks yang sedang aktif (atau kolom pertama di layar). */
    fun type(text: String): Boolean {
        val field = input() ?: return false
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    /** Tekan Enter/Cari di keyboard (Android 11+). */
    fun enter(): Boolean {
        if (Build.VERSION.SDK_INT < 30) return false
        val field = input() ?: return false
        return field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    private val searchLabels = listOf("search", "cari", "telusuri", "pencarian", "search youtube", "search spotify")

    /**
     * Mencari di aplikasi yang sedang terbuka: tekan ikon/kolom cari, ketik, lalu Enter.
     * [done] dipanggil di thread utama dengan hasilnya.
     */
    fun searchInApp(query: String, done: (Boolean) -> Unit) {
        val already = input()
        if (already == null) {
            val icon = searchLabels.firstNotNullOfOrNull { l ->
                nodes().firstOrNull { it.isVisibleToUser && norm(label(it)).let { t -> t == l || t.startsWith("$l ") } }
            }
            if (icon == null) return done(false)
            var c: AccessibilityNodeInfo? = icon
            while (c != null && !c.isClickable) c = c.parent
            (c ?: icon).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        main.postDelayed({
            val typed = type(query)
            main.postDelayed({
                if (typed) enter()
                done(typed)
            }, 400)
        }, if (already == null) 900 else 100)
    }

    /** "baca layar": tulisan yang terlihat, dari atas ke bawah, tanpa pengulangan (maksimal ±60 kata). */
    /** Gambaran layar saat ini untuk [ScreenGuide]: tulisan, tombol, kolom isian, popup, loading. */
    fun snapshot(): ScreenGuide.Snapshot? {
        val svc = service() ?: return null
        val r = root() ?: return null
        val all = mutableListOf<AccessibilityNodeInfo>().also { walk(r, it) }.filter { it.isVisibleToUser }
        val byTop = all.sortedBy { Rect().also { b -> it.getBoundsInScreen(b) }.top }
        val buttons = LinkedHashSet<String>()
        val texts = LinkedHashSet<String>()
        val fields = mutableListOf<ScreenGuide.Field>()
        var loading = false
        for (n in byTop) {
            val cls = n.className?.toString() ?: ""
            if (cls.contains("ProgressBar")) loading = true
            if (n.isEditable) {
                fields += ScreenGuide.Field(n.hintText().ifEmpty { n.contentDescription?.toString() ?: "" }.trim(),
                    if (n.isShowingHintTextCompat()) "" else n.text?.toString()?.trim() ?: "", n.isFocused)
                continue
            }
            val l = label(n).replace(Regex("\\s+"), " ").take(60)
            if (l.length < 2) continue
            var c: AccessibilityNodeInfo? = n
            var depth = 0
            while (c != null && !c.isClickable && depth < 3) { c = c.parent; depth++ }
            if (c != null && c.isClickable && l.length <= 30) buttons += l else texts += l
        }
        val screen = Rect(0, 0, svc.resources.displayMetrics.widthPixels, svc.resources.displayMetrics.heightPixels)
        val bounds = Rect().also { r.getBoundsInScreen(it) }
        val popup = bounds.height() in 1 until (screen.height() * 0.75).toInt() && bounds.width() < screen.width()
        return ScreenGuide.Snapshot(r.packageName?.toString() ?: "", texts.toList(), (buttons - texts).toList(), fields, loading, popup)
    }

    private fun AccessibilityNodeInfo.isShowingHintTextCompat(): Boolean =
        if (Build.VERSION.SDK_INT >= 26) isShowingHintText else false

    fun readScreen(): String? {
        val seen = LinkedHashSet<String>()
        nodes().filter { it.isVisibleToUser }
            .sortedBy { Rect().also { r -> it.getBoundsInScreen(r) }.top }
            .forEach { n -> label(n).replace(Regex("\\s+"), " ").takeIf { it.length > 1 }?.let { seen += it } }
        if (seen.isEmpty()) return null
        val words = seen.joinToString(". ").split(" ")
        return words.take(60).joinToString(" ") + if (words.size > 60) " …" else ""
    }
}
