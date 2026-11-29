package com.sally.notif

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.TextView

/** Token warna Material 3 (skema gelap baseline). */
internal object Md3 {
    val BACKGROUND = 0xFF141218.toInt()
    val SURFACE_CONTAINER_HIGH = 0xFF2B2930.toInt()
    val ON_SURFACE = 0xFFE6E1E5.toInt()
    val ON_SURFACE_VARIANT = 0xFFCAC4D0.toInt()
    val PRIMARY = 0xFFD0BCFF.toInt()
    val OUTLINE = 0xFF938F99.toInt()

    /** surfaceContainerHigh dengan opacity 72%, tint di atas blur. */
    val CARD_TINT = Color.argb(0xB8, 0x2B, 0x29, 0x30)
}

/** Skala tipografi Material 3 (font Roboto bawaan sistem). */
internal enum class MdType(val sizeSp: Float, val medium: Boolean, val trackingSp: Float) {
    HEADLINE_SMALL(24f, false, 0f),
    TITLE_MEDIUM(16f, true, 0.15f),
    BODY_MEDIUM(14f, false, 0.25f),
    BODY_SMALL(12f, false, 0.4f),
    LABEL_LARGE(14f, true, 0.1f),
    LABEL_MEDIUM(12f, true, 0.5f),
    LABEL_SMALL(11f, true, 0.5f)
}

private val mediumTypeface: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }
private val regularTypeface: Typeface by lazy { Typeface.create("sans-serif", Typeface.NORMAL) }

internal fun TextView.md3(type: MdType, color: Int, maxLines: Int = 1) {
    setTextSize(TypedValue.COMPLEX_UNIT_SP, type.sizeSp)
    typeface = if (type.medium) mediumTypeface else regularTypeface
    letterSpacing = type.trackingSp / type.sizeSp
    setTextColor(color)
    this.maxLines = maxLines
    ellipsize = TextUtils.TruncateAt.END
    includeFontPadding = false
}

/** Memotong view ke kotak membulat (untuk ikon app dan gambar). */
internal fun View.roundClip(radiusPx: Float) {
    clipToOutline = true
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
}

internal fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
