package com.sally.notif

import android.app.PendingIntent
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

private const val MATCH = -1
private const val WRAP = -2

/**
 * Semua window overlay Sally: strip pemicu, popup, dan panel.
 * Blur dari CaptureEngine digambar di dalam kartu lewat BackdropView.
 */
object Overlays {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var popup: View? = null
    private var panel: View? = null
    private var trigger: View? = null
    private var panelListener: (() -> Unit)? = null
    private val dismissPopup = Runnable { removePopup() }

    fun init(context: Context) {
        app = context.applicationContext
    }

    fun canDraw(): Boolean = ::app.isInitialized && Settings.canDrawOverlays(app)

    private val wm: WindowManager
        get() = app.getSystemService(WindowManager::class.java)

    /** Strip tipis di bawah status bar. Swipe ke bawah di atasnya membuka panel. */
    fun showTrigger() {
        if (trigger != null || !canDraw()) return
        val ctx = app
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downY = 0f
        var opened = false

        val strip = View(ctx)
        strip.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downY = ev.rawY
                    opened = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!opened && ev.rawY - downY > slop) {
                        opened = true
                        showPanel()
                    }
                }
            }
            true
        }

        val p = baseParams(MATCH, dp(ctx, 14), Gravity.TOP or Gravity.START)
        p.y = statusBarHeight(ctx)
        try {
            wm.addView(strip, p)
            trigger = strip
        } catch (e: Exception) {
            // Gagal menambah window; dicoba lagi saat service terhubung.
        }
    }

    /** Popup di atas dengan isi lengkap. Hilang sendiri setelah 8 detik. Tap untuk membuka app. */
    fun showPopup(e: NotifEntry) {
        if (!canDraw()) return
        removePopup()
        val ctx = app

        val card = buildCard(ctx, 26f)
        card.addView(
            NotifViews.content(ctx, e, compact = true) { action ->
                send(action.intent)
                removePopup()
            },
            FrameLayout.LayoutParams(MATCH, WRAP)
        )
        card.setOnClickListener {
            send(e.contentIntent)
            removePopup()
        }

        val root = FrameLayout(ctx).apply {
            setPadding(dp(ctx, 12), statusBarHeight(ctx) + dp(ctx, 6), dp(ctx, 12), 0)
            addView(card, FrameLayout.LayoutParams(MATCH, WRAP))
        }

        val p = baseParams(MATCH, WRAP, Gravity.TOP or Gravity.START)
        try {
            wm.addView(root, p)
            popup = root
            handler.postDelayed(dismissPopup, 8000L)
        } catch (ex: Exception) {
            // Tidak bisa tampil; isinya tetap ada di panel.
        }
    }

    /** Panel pusat: semua notifikasi. Tap di luar kartu untuk menutup. */
    fun showPanel() {
        if (panel != null || !canDraw()) return
        val ctx = app

        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(ctx).apply {
                    text = "Sally"
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    typeface = Typeface.DEFAULT_BOLD
                },
                LinearLayout.LayoutParams(0, WRAP, 1f)
            )
            addView(
                TextView(ctx).apply {
                    text = "Hapus semua"
                    textSize = 14f
                    setTextColor(Color.argb(255, 140, 200, 255))
                    setPadding(dp(ctx, 8), dp(ctx, 8), dp(ctx, 8), dp(ctx, 8))
                    setOnClickListener { NotifStore.clear() }
                }
            )
        }

        val scroll = ScrollView(ctx).apply { addView(list) }
        val inner = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
            addView(header)
            addView(
                scroll,
                LinearLayout.LayoutParams(MATCH, (ctx.resources.displayMetrics.heightPixels * 0.62f).toInt())
            )
        }

        val card = buildCard(ctx, 28f)
        card.isClickable = true // menyerap tap supaya tidak menutup panel
        card.addView(inner, FrameLayout.LayoutParams(MATCH, WRAP))

        val root = FrameLayout(ctx).apply {
            setOnClickListener { hidePanel() }
            addView(
                card,
                FrameLayout.LayoutParams(MATCH, WRAP).apply {
                    setMargins(dp(ctx, 12), statusBarHeight(ctx) + dp(ctx, 8), dp(ctx, 12), 0)
                }
            )
        }

        val listener: () -> Unit = { renderRows(list) }
        renderRows(list)

        val p = baseParams(MATCH, MATCH, Gravity.TOP or Gravity.START)
        p.flags = p.flags or WindowManager.LayoutParams.FLAG_DIM_BEHIND
        p.dimAmount = 0.1f

        try {
            wm.addView(root, p)
            panel = root
            panelListener = listener
            NotifStore.addListener(listener)
        } catch (e: Exception) {
            // Gagal menambah window; tidak ada listener yang didaftarkan.
        }
    }

    fun hidePanel() {
        panelListener?.let { NotifStore.removeListener(it) }
        panelListener = null
        safeRemove(panel)
        panel = null
    }

    private fun buildCard(ctx: Context, radiusDp: Float): FrameLayout {
        val live = CaptureEngine.isRunning
        val radiusPx = radiusDp * ctx.resources.displayMetrics.density
        return FrameLayout(ctx).apply {
            background = Glass.background(ctx, radiusDp, if (live) 110 else 235)
            addView(
                BackdropView(ctx, radiusPx, Color.argb(if (live) 60 else 0, 18, 18, 22)),
                FrameLayout.LayoutParams(MATCH, MATCH)
            )
        }
    }

    private fun renderRows(list: LinearLayout) {
        val ctx = app
        list.removeAllViews()
        val items = NotifStore.all()
        if (items.isEmpty()) {
            list.addView(
                TextView(ctx).apply {
                    text = "Tidak ada notifikasi"
                    textSize = 14f
                    setTextColor(Color.argb(170, 255, 255, 255))
                    setPadding(0, dp(ctx, 12), 0, dp(ctx, 12))
                }
            )
            return
        }
        for (e in items) {
            list.addView(
                row(ctx, e),
                LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(ctx, 8) }
            )
        }
    }

    private fun row(ctx: Context, e: NotifEntry): View = FrameLayout(ctx).apply {
        background = Glass.background(ctx, 18f, 90)
        addView(
            NotifViews.content(ctx, e, compact = false) { action ->
                send(action.intent)
                NotifStore.remove(e.key)
            }
        )
        setOnClickListener {
            send(e.contentIntent)
            NotifStore.remove(e.key)
        }
        setOnLongClickListener {
            NotifStore.remove(e.key)
            true
        }
    }

    private fun removePopup() {
        handler.removeCallbacks(dismissPopup)
        safeRemove(popup)
        popup = null
    }

    private fun safeRemove(v: View?) {
        if (v == null) return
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

    private fun baseParams(w: Int, h: Int, grav: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = grav }

    private fun statusBarHeight(ctx: Context): Int {
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) ctx.resources.getDimensionPixelSize(id) else dp(ctx, 24)
    }

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()
}

/** Latar kaca: warna gelap transparan, dengan garis tipis di tepi. */
internal object Glass {
    fun background(ctx: Context, radiusDp: Float, alpha: Int): GradientDrawable = GradientDrawable().apply {
        val density = ctx.resources.displayMetrics.density
        cornerRadius = radiusDp * density
        setColor(Color.argb(alpha, 28, 28, 32))
        setStroke(density.toInt().coerceAtLeast(1), Color.argb(70, 255, 255, 255))
    }
}
