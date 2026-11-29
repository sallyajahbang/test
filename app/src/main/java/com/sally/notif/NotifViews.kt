package com.sally.notif

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Susunan isi satu notifikasi: header app, judul, semua teks, gambar, dan tombol aksi. */
internal object NotifViews {

    fun content(
        ctx: Context,
        e: NotifEntry,
        compact: Boolean,
        onAction: (ActionItem) -> Unit
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))

        // Header: ikon aplikasi, nama app, dan jam.
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                ImageView(ctx).apply { setImageDrawable(e.icon) },
                LinearLayout.LayoutParams(dp(ctx, 28), dp(ctx, 28))
            )
            addView(
                label(ctx, e.appLabel, 12f, Color.argb(190, 255, 255, 255), lines = 1),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(ctx, 8)
                }
            )
            addView(label(ctx, DateFormat.format("HH:mm", e.time).toString(), 11f, Color.argb(160, 255, 255, 255), lines = 1))
        })

        val title = e.bigTitle.ifEmpty { e.title }
        if (title.isNotEmpty()) {
            addView(
                label(ctx, title, 15f, Color.WHITE, bold = true, lines = if (compact) 1 else 3),
                topMargin(ctx, 8)
            )
        }
        if (e.text.isNotEmpty() && e.text != title) {
            addView(label(ctx, e.text, 14f, Color.argb(230, 255, 255, 255), lines = if (compact) 2 else 6), topMargin(ctx, 4))
        }
        if (e.bigText.isNotEmpty() && e.bigText != e.text) {
            addView(label(ctx, e.bigText, 14f, Color.argb(230, 255, 255, 255), lines = if (compact) 4 else 30), topMargin(ctx, 4))
        }
        for (line in e.lines) {
            addView(label(ctx, line, 13f, Color.argb(215, 255, 255, 255), lines = if (compact) 1 else 4), topMargin(ctx, 2))
        }
        if (e.subText.isNotEmpty()) {
            addView(label(ctx, e.subText, 12f, Color.argb(180, 255, 255, 255), lines = 2), topMargin(ctx, 6))
        }
        if (e.infoText.isNotEmpty()) {
            addView(label(ctx, e.infoText, 12f, Color.argb(180, 255, 255, 255), lines = 2), topMargin(ctx, 2))
        }
        if (e.summaryText.isNotEmpty()) {
            addView(label(ctx, e.summaryText, 12f, Color.argb(180, 255, 255, 255), lines = 2), topMargin(ctx, 2))
        }

        e.picture?.let { pic ->
            addView(
                ImageView(ctx).apply {
                    setImageBitmap(pic)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    adjustViewBounds = true
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(ctx, 8) }
            )
        }

        if (e.actions.isNotEmpty()) {
            addView(
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    for (action in e.actions) {
                        addView(
                            TextView(ctx).apply {
                                text = action.label
                                textSize = 13f
                                setTextColor(Color.argb(255, 140, 200, 255))
                                setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 14), dp(ctx, 8))
                                setOnClickListener { onAction(action) }
                            }
                        )
                    }
                },
                topMargin(ctx, 6)
            )
        }
    }

    private fun label(
        ctx: Context,
        s: String,
        size: Float,
        color: Int,
        bold: Boolean = false,
        lines: Int
    ): TextView = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun topMargin(ctx: Context, dpValue: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(ctx, dpValue) }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
}
