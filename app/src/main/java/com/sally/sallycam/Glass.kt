package com.sally.sallycam

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.sally.blur.BlurSurface
import com.sally.blur.BlurToast
import com.sally.blur.BlurView
import com.sally.blur.BlurWindows

/** Toast berlatar kaca, dengan blur GPU dari library sallyblur. */
object SallyToast {
    fun show(root: FrameLayout, surface: BlurSurface, message: CharSequence) {
        BlurToast.show(root, surface, message)
    }
}

/** Popup pemilih rasio dengan latar kaca. */
object GlassPopup {
    fun showRatio(surface: BlurSurface, anchor: View, current: Ratio, onPick: (Ratio) -> Unit) {
        val ctx = anchor.context
        val popup = PopupWindow(ctx)

        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        Ratio.entries.forEach { r ->
            list.addView(TextView(ctx).apply {
                text = r.label
                textSize = 16f
                setTextColor(if (r == current) Color.parseColor("#FFC107") else Color.WHITE)
                setPadding(ctx.dp(18), ctx.dp(10), ctx.dp(18), ctx.dp(10))
                setOnClickListener { onPick(r); popup.dismiss() }
            })
        }

        val box = BlurView(ctx).apply {
            cornerRadiusDp = 16f
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            addView(list)
        }

        popup.contentView = box
        popup.width = ViewGroup.LayoutParams.WRAP_CONTENT
        popup.height = ViewGroup.LayoutParams.WRAP_CONTENT
        popup.isFocusable = true
        popup.isOutsideTouchable = true
        BlurWindows.attachPopup(surface, popup, box, 16f)
        popup.showAsDropDown(anchor, 0, ctx.dp(8), Gravity.END)
    }
}

/** Dialog dengan blur GPU (Android 10+ tidak punya window blur bawaan). */
object SallyDialog {
    fun show(context: Context, surface: BlurSurface, title: String, message: String) {
        val ok = TextView(context).apply {
            text = context.getString(android.R.string.ok)
            textSize = 16f
            setTextColor(Color.parseColor("#FFC107"))
            gravity = Gravity.END
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = title
                textSize = 18f
                setTextColor(Color.WHITE)
            })
            addView(TextView(context).apply {
                text = message
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(0, context.dp(8), 0, context.dp(16))
            })
            addView(ok)
        }

        val box = BlurView(context).apply {
            cornerRadiusDp = 20f
            setPadding(context.dp(24), context.dp(20), context.dp(24), context.dp(16))
            addView(column)
        }

        val dialog = AlertDialog.Builder(context).setView(box).create()
        ok.setOnClickListener { dialog.dismiss() }
        dialog.show()
        BlurWindows.attachDialog(surface, dialog, box, 20f)
    }
}
