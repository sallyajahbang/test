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

object SallyToast {
    fun show(root: FrameLayout, surface: BlurSurface, message: CharSequence) {
        BlurToast.show(root, surface, message)
    }
}

/** Menu pemilih rasio dengan liquid glass, muncul di bawah pil rasio. */
object GlassPopup {
    fun showRatio(surface: BlurSurface, anchor: View, current: Ratio, onPick: (Ratio) -> Unit) {
        val ctx = anchor.context
        val popup = PopupWindow(ctx)

        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        Ratio.entries.forEach { r ->
            list.addView(TextView(ctx).apply {
                text = r.label
                textSize = 16f
                setTextColor(if (r == current) Color.parseColor("#FFD60A") else Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(ctx.dp(28), ctx.dp(12), ctx.dp(28), ctx.dp(12))
                setOnClickListener { onPick(r); popup.dismiss() }
            })
        }

        val box = BlurView(ctx).apply {
            cornerRadiusDp = 22f
            setPadding(ctx.dp(6), ctx.dp(6), ctx.dp(6), ctx.dp(6))
            addView(list)
        }

        popup.contentView = box
        popup.width = ViewGroup.LayoutParams.WRAP_CONTENT
        popup.height = ViewGroup.LayoutParams.WRAP_CONTENT
        popup.isFocusable = true
        popup.isOutsideTouchable = true
        BlurWindows.attachPopup(surface, popup, box, 22f)
        popup.showAsDropDown(anchor, 0, ctx.dp(8), Gravity.CENTER_HORIZONTAL)
    }
}

/** Dialog liquid glass. */
object SallyDialog {
    fun show(context: Context, surface: BlurSurface, title: String, message: String) {
        val ok = TextView(context).apply {
            text = context.getString(android.R.string.ok)
            textSize = 16f
            setTextColor(Color.parseColor("#FFD60A"))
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
            cornerRadiusDp = 28f
            setPadding(context.dp(24), context.dp(22), context.dp(24), context.dp(16))
            addView(column)
        }

        val dialog = AlertDialog.Builder(context).setView(box).create()
        ok.setOnClickListener { dialog.dismiss() }
        dialog.show()
        BlurWindows.attachDialog(surface, dialog, box, 28f)
    }
}
