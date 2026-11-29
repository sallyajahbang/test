package com.sally.notif

import android.content.Context
import android.text.format.DateFormat
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton

/** Isi satu notifikasi dengan gaya Material 3: header app, judul, teks, gambar, dan aksi. */
internal object NotifViews {

    fun content(
        ctx: Context,
        e: NotifEntry,
        compact: Boolean,
        onAction: (ActionItem) -> Unit
    ): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(16), ctx.dp(12))

        // Header: ikon app, nama app, jam. Padding kanan memberi ruang untuk tombol tutup.
        addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, if (compact) ctx.dp(36) else 0, 0)
            addView(
                ImageView(ctx).apply {
                    setImageDrawable(e.icon)
                    roundClip(ctx.dp(10).toFloat())
                },
                LinearLayout.LayoutParams(ctx.dp(32), ctx.dp(32))
            )
            addView(
                text(ctx, e.appLabel, MdType.LABEL_MEDIUM, Md3.ON_SURFACE_VARIANT, 1),
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = ctx.dp(12) }
            )
            addView(text(ctx, DateFormat.format("HH:mm", e.time).toString(), MdType.LABEL_SMALL, Md3.ON_SURFACE_VARIANT, 1))
        })

        val title = e.bigTitle.ifEmpty { e.title }
        if (title.isNotEmpty()) {
            addView(text(ctx, title, MdType.TITLE_MEDIUM, Md3.ON_SURFACE, if (compact) 1 else 3), gap(ctx, 12))
        }
        if (e.text.isNotEmpty() && e.text != title) {
            addView(text(ctx, e.text, MdType.BODY_MEDIUM, Md3.ON_SURFACE_VARIANT, if (compact) 2 else 6), gap(ctx, 4))
        }
        if (e.bigText.isNotEmpty() && e.bigText != e.text) {
            addView(text(ctx, e.bigText, MdType.BODY_MEDIUM, Md3.ON_SURFACE_VARIANT, if (compact) 4 else 30), gap(ctx, 4))
        }
        for (line in e.lines) {
            addView(text(ctx, line, MdType.BODY_SMALL, Md3.ON_SURFACE_VARIANT, if (compact) 1 else 4), gap(ctx, 2))
        }
        if (e.subText.isNotEmpty()) addView(text(ctx, e.subText, MdType.LABEL_MEDIUM, Md3.ON_SURFACE_VARIANT, 2), gap(ctx, 8))
        if (e.infoText.isNotEmpty()) addView(text(ctx, e.infoText, MdType.LABEL_MEDIUM, Md3.ON_SURFACE_VARIANT, 2), gap(ctx, 2))
        if (e.summaryText.isNotEmpty()) addView(text(ctx, e.summaryText, MdType.LABEL_MEDIUM, Md3.ON_SURFACE_VARIANT, 2), gap(ctx, 2))

        e.picture?.let { pic ->
            addView(
                ImageView(ctx).apply {
                    setImageBitmap(pic)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    roundClip(ctx.dp(16).toFloat())
                },
                LinearLayout.LayoutParams(MATCH_PARENT, ctx.dp(if (compact) 140 else 200)).apply { topMargin = ctx.dp(12) }
            )
        }

        if (e.actions.isNotEmpty()) {
            addView(
                LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    for (action in e.actions) {
                        addView(
                            MaterialButton(ctx, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                                text = action.label
                                setTextColor(Md3.PRIMARY)
                                setOnClickListener { onAction(action) }
                            },
                            LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = ctx.dp(4) }
                        )
                    }
                },
                gap(ctx, 8)
            )
        }
    }

    private fun text(ctx: Context, s: String, type: MdType, color: Int, lines: Int): TextView =
        TextView(ctx).apply {
            text = s
            md3(type, color, lines)
        }

    private fun gap(ctx: Context, dpValue: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(dpValue) }
}
