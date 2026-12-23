package com.firch.agent

import android.app.Activity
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
import android.widget.LinearLayout
import android.widget.TextView

/** Gaya tampilan Firch: warna, kartu membulat, baris pengaturan. Tanpa library tambahan. */
object Ui {
    val BG_TOP = Color.parseColor("#050E18")
    val BG_BOTTOM = Color.parseColor("#0B1B2B")
    val CARD = Color.parseColor("#0F2131")
    val CARD_STROKE = Color.parseColor("#1B3247")
    val ACCENT = Color.parseColor("#38C6F4")
    val ACCENT2 = Color.parseColor("#6A7CFF")
    val TEXT = Color.parseColor("#EAF2F8")
    val MUTED = Color.parseColor("#8197AD")
    val GOOD = Color.parseColor("#3DDC97")
    val WARN = Color.parseColor("#FFB547")
    val DANGER = Color.parseColor("#FF6B7A")
    val FIRCH_BUBBLE = Color.parseColor("#17304A")

    fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    fun Context.dpf(v: Int) = v * resources.displayMetrics.density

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

    /** Efek sentuh (riak) di atas latar. */
    fun ripple(content: Drawable?, mask: Drawable) =
        RippleDrawable(ColorStateList.valueOf(Color.argb(50, 255, 255, 255)), content, mask)

    fun Activity.styleWindow() {
        window.statusBarColor = BG_TOP
        window.navigationBarColor = BG_BOTTOM
    }

    fun Context.background() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(BG_TOP, BG_BOTTOM))

    fun Context.label(text: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(0f, 1.15f)
    }

    /** Kartu dengan judul kecil di atasnya. */
    fun Context.card(title: String? = null): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = round(CARD, dpf(22), CARD_STROKE, dp(1))
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) }
        if (title != null) addView(label(title.uppercase(), 11f, MUTED, bold = true).apply {
            letterSpacing = 0.12f
            setPadding(0, 0, 0, dp(6))
        })
    }

    class Row(val view: LinearLayout, val title: TextView, val subtitle: TextView, val trailing: TextView)

    /** Baris yang bisa diketuk: ikon, judul, keterangan, dan tanda di kanan. */
    fun Context.row(icon: String, title: String, subtitle: String = "", trailing: String = "›", onClick: () -> Unit): Row {
        val iconView = label(icon, 18f).apply {
            gravity = Gravity.CENTER
            background = round(Color.argb(28, 56, 198, 244), dpf(12))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(12) }
        }
        val titleView = label(title, 15f, TEXT, bold = true)
        val subView = label(subtitle, 12.5f, MUTED).apply { visibility = if (subtitle.isEmpty()) View.GONE else View.VISIBLE }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView)
            addView(subView)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        val trail = label(trailing, if (trailing == "›") 22f else 13f, if (trailing == "›") MUTED else ACCENT, bold = true).apply {
            setPadding(dp(8), 0, 0, 0)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(10), dp(4), dp(10))
            background = ripple(null, round(Color.WHITE, dpf(14)))
            isClickable = true
            setOnClickListener { onClick() }
            addView(iconView)
            addView(texts)
            addView(trail)
        }
        return Row(row, titleView, subView, trail)
    }

    /** Label kecil membulat ("● Mendengarkan"). */
    fun Context.pill(text: String, fg: Int, bg: Int) = label(text, 13f, fg, bold = true).apply {
        setPadding(dp(14), dp(7), dp(14), dp(7))
        background = round(bg, dpf(50))
        gravity = Gravity.CENTER
    }

    fun Context.divider() = View(this).apply {
        setBackgroundColor(CARD_STROKE)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
            topMargin = dp(2)
            bottomMargin = dp(2)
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
