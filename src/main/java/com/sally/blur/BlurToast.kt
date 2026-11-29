package com.sally.blur

import android.graphics.Color
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/** Toast berlatar kaca yang tampil di dalam layout, bukan Toast sistem. */
object BlurToast {
    fun show(
        root: FrameLayout,
        surface: BlurSurface,
        message: CharSequence,
        durationMs: Long = 1800L,
    ) {
        val ctx = root.context
        val box = BlurView(ctx).apply {
            cornerRadiusDp = 20f
            setPadding(ctx.dp(20), ctx.dp(12), ctx.dp(20), ctx.dp(12))
            alpha = 0f
            addView(TextView(ctx).apply {
                text = message
                setTextColor(Color.WHITE)
                textSize = 14f
            })
        }
        root.addView(
            box,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply { bottomMargin = ctx.dp(180) }
        )
        box.surface = surface

        box.animate().alpha(1f).setDuration(200).withEndAction {
            box.postDelayed({
                box.animate().alpha(0f).setDuration(200).withEndAction {
                    root.removeView(box)
                }.start()
            }, durationMs)
        }.start()
    }
}
