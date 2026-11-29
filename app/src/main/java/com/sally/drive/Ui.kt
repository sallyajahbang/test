package com.sally.drive

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.sally.blur.BlurSurface
import com.sally.blur.BlurView
import com.sally.blur.BlurWindows

/** Dialog dengan blur. Tombol di dalamnya dibuat dari daftar Action. */
object GlassDialog {
    class Action(val label: String, val destructive: Boolean = false, val onClick: () -> Unit)

    fun show(
        activity: Activity,
        surface: BlurSurface,
        title: String,
        message: String?,
        actions: List<Action>,
    ) {
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(activity).apply {
                text = title
                textSize = 18f
                setTextColor(Color.WHITE)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            })
            if (message != null) {
                addView(TextView(activity).apply {
                    text = message
                    textSize = 14f
                    setTextColor(Color.argb(204, 255, 255, 255))
                    setPadding(0, activity.dp(6), 0, activity.dp(8))
                })
            }
        }

        val box = BlurView(activity).apply {
            cornerRadiusDp = 28f
            setPadding(activity.dp(24), activity.dp(22), activity.dp(24), activity.dp(12))
            addView(column)
        }

        val dialog = AlertDialog.Builder(activity).setView(box).create()
        actions.forEach { a ->
            column.addView(TextView(activity).apply {
                text = a.label
                textSize = 16f
                gravity = Gravity.START
                setTextColor(if (a.destructive) Color.parseColor("#FF6B6B") else Color.WHITE)
                setPadding(0, activity.dp(14), 0, activity.dp(14))
                setOnClickListener {
                    dialog.dismiss()
                    a.onClick()
                }
            })
        }
        dialog.show()
        BlurWindows.attachDialog(surface, dialog, box, 28f)
    }
}
