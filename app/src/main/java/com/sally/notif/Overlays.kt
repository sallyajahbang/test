package com.sally.notif

import android.app.PendingIntent
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton

/** Popup notifikasi Sally. Satu popup aktif, hilang sendiri setelah beberapa detik. */
object Overlays {

    private const val AUTO_HIDE_MS = 8000L

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var popup: View? = null
    private val autoHide = Runnable { hide() }

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun canDraw(): Boolean = ::app.isInitialized && Settings.canDrawOverlays(app)

    private val wm: WindowManager
        get() = app.getSystemService(WindowManager::class.java)

    fun showPopup(e: NotifEntry) {
        if (!canDraw()) return
        hide()
        val ctx = app

        val card = GlassView(ctx).apply {
            liquid = true
            cornerRadius = ctx.dp(28).toFloat()
            edgeWidth = ctx.dp(20).toFloat()
            refraction = ctx.dp(6).toFloat()
            tintColor = Md3.CARD_TINT
            isClickable = true
            setOnClickListener {
                send(e.contentIntent)
                hide()
            }
        }

        card.addView(
            NotifViews.content(ctx, e, compact = true) { action ->
                send(action.intent)
                hide()
            },
            FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        )

        card.addView(
            ImageButton(ctx).apply {
                setImageResource(R.drawable.ic_close)
                setBackgroundColor(Color.TRANSPARENT)
                contentDescription = "Tutup"
                setOnClickListener { hide() }
            },
            FrameLayout.LayoutParams(ctx.dp(40), ctx.dp(40), Gravity.TOP or Gravity.END).apply {
                topMargin = ctx.dp(6)
                marginEnd = ctx.dp(6)
            }
        )

        val root = FrameLayout(ctx).apply {
            setPadding(ctx.dp(12), statusBarHeight(ctx) + ctx.dp(8), ctx.dp(12), 0)
            addView(card, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        val params = WindowManager.LayoutParams(
            MATCH_PARENT,
            WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }

        try {
            wm.addView(root, params)
            popup = root
            handler.postDelayed(autoHide, AUTO_HIDE_MS)
        } catch (ex: Exception) {
            // Overlay tidak bisa ditampilkan; notifikasi tetap ada di bar sistem.
        }
    }

    fun hide() {
        handler.removeCallbacks(autoHide)
        val v = popup ?: return
        popup = null
        try {
            wm.removeView(v)
        } catch (e: IllegalArgumentException) {
            // View sudah dilepas.
        }
    }

    private fun send(pi: PendingIntent?) {
        try {
            pi?.send()
        } catch (e: PendingIntent.CanceledException) {
            // Intent sudah tidak valid.
        }
    }

    private fun statusBarHeight(ctx: Context): Int {
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) ctx.resources.getDimensionPixelSize(id) else ctx.dp(24)
    }
}
