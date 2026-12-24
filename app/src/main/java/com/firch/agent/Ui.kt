package com.firch.agent

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Gaya tampilan Firch: warna, kartu membulat, baris pengaturan, sakelar. Tanpa library tambahan. */
object Ui {
    val BG_TOP = Color.parseColor("#060A13")
    val BG_MID = Color.parseColor("#0A1222")
    val BG_BOTTOM = Color.parseColor("#0E1830")
    val CARD = Color.parseColor("#121B2D")
    val CARD_HI = Color.parseColor("#172338")
    val CARD_STROKE = Color.parseColor("#22314B")
    val ACCENT = Color.parseColor("#3BD8FF")
    val ACCENT2 = Color.parseColor("#7C6CFF")
    val ACCENT3 = Color.parseColor("#FF5FA8")
    val TEXT = Color.parseColor("#EEF3FA")
    val MUTED = Color.parseColor("#8A9BB4")
    val GOOD = Color.parseColor("#34E0A1")
    val WARN = Color.parseColor("#FFB547")
    val DANGER = Color.parseColor("#FF6B7A")
    val FIRCH_BUBBLE = Color.parseColor("#1A2740")

    fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    fun Context.dpf(v: Int) = v * resources.displayMetrics.density

    fun withAlpha(color: Int, alpha: Int) = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    fun round(color: Int, radius: Float, stroke: Int = 0, strokeWidth: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius
        if (strokeWidth > 0) setStroke(strokeWidth, stroke)
    }

    fun gradient(radius: Float, vararg colors: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { cornerRadius = radius }

    fun oval(color: Int, stroke: Int = 0, strokeWidth: Int = 0) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        if (strokeWidth > 0) setStroke(strokeWidth, stroke)
    }

    fun ovalGradient(vararg colors: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
        shape = GradientDrawable.OVAL
    }

    /** Cahaya lembut di sekitar tombol utama. */
    fun glow(color: Int, radiusPx: Float) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        gradientType = GradientDrawable.RADIAL_GRADIENT
        gradientRadius = radiusPx
        colors = intArrayOf(withAlpha(color, 110), withAlpha(color, 40), Color.TRANSPARENT)
    }

    /** Efek sentuh (riak) di atas latar. */
    fun ripple(content: Drawable?, mask: Drawable) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(45, 255, 255, 255)), content, mask)

    fun Activity.styleWindow() {
        window.statusBarColor = BG_TOP
        window.navigationBarColor = BG_BOTTOM
    }

    fun Context.background() =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(BG_TOP, BG_MID, BG_BOTTOM))

    /** Dialog bertema gelap, senada dengan aplikasi. */
    fun Context.dialog(): AlertDialog.Builder = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    fun Context.label(text: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(0f, 1.15f)
    }

    /** Judul bagian: garis kecil berwarna + teks. */
    fun Context.sectionTitle(title: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, 0, 0, dp(8))
        addView(View(context).apply {
            background = gradient(dpf(2), ACCENT, ACCENT2)
            layoutParams = LinearLayout.LayoutParams(dp(14), dp(3)).apply { rightMargin = dp(8) }
        })
        addView(label(title.uppercase(), 11f, MUTED, bold = true).apply { letterSpacing = 0.14f })
    }

    /** Kartu dengan judul kecil di atasnya. */
    fun Context.card(title: String? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(12))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(CARD_HI, CARD)).apply {
            cornerRadius = dpf(24)
            setStroke(dp(1), CARD_STROKE)
        }
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) }
        if (title != null) addView(sectionTitle(title))
    }

    /** Sakelar ON/OFF kecil (hanya tampilan; baris yang menangani ketukan). */
    class Switch(context: Context) : FrameLayout(context) {
        private val knob = View(context)
        private var on = false
        private val w = (44 * context.resources.displayMetrics.density).toInt()
        private val h = (26 * context.resources.displayMetrics.density).toInt()
        private val k = (20 * context.resources.displayMetrics.density).toInt()
        private val pad = (3 * context.resources.displayMetrics.density).toInt()

        init {
            layoutParams = LinearLayout.LayoutParams(w, h).apply { leftMargin = pad * 3 }
            addView(knob, LayoutParams(k, k, Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = pad })
            knob.background = oval(Color.WHITE)
            knob.elevation = pad.toFloat()
            apply(false, animate = false)
        }

        fun set(value: Boolean) {
            if (value != on) apply(value, animate = true)
        }

        private fun apply(value: Boolean, animate: Boolean) {
            on = value
            background = if (value) gradient(h / 2f, ACCENT, ACCENT2) else round(CARD_STROKE, h / 2f)
            val x = if (value) (w - k - pad * 2).toFloat() else 0f
            if (animate) knob.animate().translationX(x).setDuration(160).start() else knob.translationX = x
            knob.alpha = if (value) 1f else 0.85f
        }
    }

    class Row(val view: LinearLayout, val title: TextView, val subtitle: TextView, val trailing: TextView, val toggle: Switch?) {
        fun setOn(on: Boolean) = toggle?.set(on)
    }

    /** Baris yang bisa diketuk: ikon, judul, keterangan, dan tanda/sakelar di kanan. */
    fun Context.row(
        icon: String, title: String, subtitle: String = "", trailing: String = "›", switch: Boolean = false,
        tint: Int = ACCENT, onClick: () -> Unit
    ): Row {
        val iconView = label(icon, 18f).apply {
            gravity = Gravity.CENTER
            background = round(withAlpha(tint, 34), dpf(14), withAlpha(tint, 60), dp(1))
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(13) }
        }
        val titleView = label(title, 15f, TEXT, bold = true)
        val subView = label(subtitle, 12.5f, MUTED).apply { visibility = if (subtitle.isEmpty()) View.GONE else View.VISIBLE }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView)
            addView(subView)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        val trail = label(if (switch) "" else trailing, if (trailing == "›") 22f else 13f, if (trailing == "›") MUTED else ACCENT, bold = true).apply {
            setPadding(dp(8), 0, 0, 0)
            if (switch) visibility = View.GONE
        }
        val toggle = if (switch) Switch(this) else null
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(10), dp(4), dp(10))
            background = ripple(null, round(Color.WHITE, dpf(16)))
            isClickable = true
            setOnClickListener { onClick() }
            addView(iconView)
            addView(texts)
            addView(trail)
            toggle?.let { addView(it) }
        }
        return Row(row, titleView, subView, trail, toggle)
    }

    /** Label kecil membulat ("● Mendengarkan"). */
    fun Context.pill(text: String, fg: Int, bg: Int) = label(text, 13f, fg, bold = true).apply {
        setPadding(dp(14), dp(7), dp(14), dp(7))
        background = round(bg, dpf(50), withAlpha(fg, 50), dp(1))
        gravity = Gravity.CENTER
    }

    /** Chip contoh perintah. */
    fun Context.chip(text: String, onClick: (() -> Unit)? = null) = label(text, 13f, TEXT).apply {
        setPadding(dp(13), dp(8), dp(13), dp(8))
        background = ripple(round(CARD_HI, dpf(50), CARD_STROKE, dp(1)), round(Color.WHITE, dpf(50)))
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(8) }
        if (onClick != null) {
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    /** Ubin pintasan: ikon besar + nama. */
    fun Context.tile(icon: String, title: String, tint: Int, onClick: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(14), dp(8), dp(12))
        background = ripple(
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(withAlpha(tint, 46), CARD)).apply {
                cornerRadius = dpf(22)
                setStroke(dp(1), withAlpha(tint, 70))
            },
            round(Color.WHITE, dpf(22))
        )
        isClickable = true
        setOnClickListener { onClick() }
        addView(label(icon, 24f).apply { gravity = Gravity.CENTER })
        addView(label(title, 12f, TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(0, dp(6), 0, 0)
        })
        layoutParams = LinearLayout.LayoutParams(dp(92), dp(96)).apply { rightMargin = dp(10) }
    }

    /** Angka ringkas: "12 · Dipelajari". */
    class Stat(val view: LinearLayout, val value: TextView)

    fun Context.stat(title: String, tint: Int, onClick: () -> Unit): Stat {
        val value = label("0", 22f, tint).apply { typeface = Typeface.create("sans-serif-black", Typeface.NORMAL) }
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(10), dp(12))
            background = ripple(round(CARD, dpf(20), CARD_STROKE, dp(1)), round(Color.WHITE, dpf(20)))
            isClickable = true
            setOnClickListener { onClick() }
            addView(value)
            addView(label(title, 11.5f, MUTED, bold = true))
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        return Stat(v, value)
    }

    fun Context.divider() = View(this).apply {
        setBackgroundColor(withAlpha(CARD_STROKE, 160))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
            topMargin = dp(2)
            bottomMargin = dp(2)
            leftMargin = dp(58)
        }
    }

    /** Tombol utama berwarna gradasi. */
    fun Context.primaryButton(text: String, onClick: () -> Unit) = label(text, 15f, Color.WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(13), dp(16), dp(13))
        background = ripple(gradient(dpf(16), ACCENT, ACCENT2), round(Color.WHITE, dpf(16)))
        isClickable = true
        setOnClickListener { onClick() }
    }

    fun Context.secondaryButton(text: String, onClick: () -> Unit) = label(text, 15f, TEXT, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(13), dp(16), dp(13))
        background = ripple(round(Color.TRANSPARENT, dpf(16), CARD_STROKE, dp(1)), round(Color.WHITE, dpf(16)))
        isClickable = true
        setOnClickListener { onClick() }
    }
}
