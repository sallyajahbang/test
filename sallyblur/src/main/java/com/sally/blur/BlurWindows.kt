package com.sally.blur

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.PopupWindow

/**
 * Blur untuk dialog dan popup. Keduanya berjalan di window terpisah, tetapi
 * BlurSurface berada di window utama, jadi area konten dialog/popup dihitung
 * posisinya di layar dan di-blur dari bawahnya.
 */
object BlurWindows {

    /**
     * Konten dialog harus berada di dalam BlurView, atau memakai background
     * transparan dengan bentuk kaca sendiri.
     */
    fun attachDialog(
        surface: BlurSurface,
        dialog: Dialog,
        content: View,
        cornerRadiusDp: Float = 20f,
    ) {
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setDimAmount(0.2f)
        val radiusPx = cornerRadiusDp * content.resources.displayMetrics.density
        surface.track(content, radiusPx)
        dialog.setOnDismissListener { surface.untrack(content) }
    }

    fun attachPopup(
        surface: BlurSurface,
        popup: PopupWindow,
        content: View,
        cornerRadiusDp: Float = 16f,
    ) {
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        val radiusPx = cornerRadiusDp * content.resources.displayMetrics.density
        surface.track(content, radiusPx)
        popup.setOnDismissListener { surface.untrack(content) }
    }
}
