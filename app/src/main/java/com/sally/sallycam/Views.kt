package com.sally.sallycam

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.sally.blur.BlurView
import kotlin.math.min

/** Pil kaca (liquid glass). Ukuran persegi menghasilkan lingkaran. */
open class GlassPill @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : BlurView(context, attrs) {
    init {
        capsule = true
        isClickable = true
        pressScale(0.94f)
    }
}

/** Pemilih mode FOTO / VIDEO dengan highlight yang meluncur. */
class ModeSwitcher @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : GlassPill(context, attrs) {

    /** Dipanggil hanya saat pengguna menekan label. */
    var onChange: ((Boolean) -> Unit)? = null

    var isVideo = false
        private set

    private val itemW = context.dp(84)
    private val itemH = context.dp(34)
    private val highlight = View(context).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = itemH / 2f
            setColor(Color.argb(60, 255, 255, 255))
        }
    }
    private val photoLabel = label(context, "FOTO")
    private val videoLabel = label(context, "VIDEO")

    init {
        val pad = context.dp(3)
        setPadding(pad, pad, pad, pad)
        addView(highlight, FrameLayout.LayoutParams(itemW, itemH, Gravity.TOP or Gravity.START))
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(photoLabel, LinearLayout.LayoutParams(itemW, itemH))
            addView(videoLabel, LinearLayout.LayoutParams(itemW, itemH))
        }
        addView(row, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START,
        ))
        photoLabel.setOnClickListener { select(false, true, notify = true) }
        videoLabel.setOnClickListener { select(true, true, notify = true) }
        select(false, false, notify = false)
    }

    fun setVideo(video: Boolean, animated: Boolean) = select(video, animated, notify = false)

    private fun select(video: Boolean, animated: Boolean, notify: Boolean) {
        if (video == isVideo && animated) return
        isVideo = video
        val tx = if (video) itemW.toFloat() else 0f
        highlight.animate().cancel()
        if (animated) {
            highlight.animate().translationX(tx).setDuration(320)
                .setInterpolator(OvershootInterpolator(0.7f)).start()
        } else {
            highlight.translationX = tx
        }
        val dim = Color.argb(179, 255, 255, 255)
        photoLabel.setTextColor(if (video) dim else Color.WHITE)
        videoLabel.setTextColor(if (video) Color.WHITE else dim)
        if (notify) onChange?.invoke(video)
    }

    private fun label(ctx: Context, text: String) = TextView(ctx).apply {
        this.text = text
        gravity = Gravity.CENTER
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
    }
}

/**
 * Tombol shutter. Putih untuk foto, merah untuk video. Saat merekam berubah
 * menjadi kotak membulat. Perubahan bentuk dan warna dianimasikan.
 */
class ShutterButton @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private var videoT = 0f   // 0 = foto (putih), 1 = video (merah)
    private var recT = 0f     // 0 = lingkaran, 1 = kotak (merekam)
    private var animVideo: ValueAnimator? = null
    private var animRec: ValueAnimator? = null

    var isVideo = false
        private set
    var recording = false
        private set

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4 * density
        color = Color.WHITE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val box = RectF()

    init { pressScale(0.9f) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = (84 * density).toInt()
        setMeasuredDimension(resolveSize(size, widthMeasureSpec), resolveSize(size, heightMeasureSpec))
    }

    fun setVideoMode(video: Boolean, animated: Boolean = true) {
        isVideo = video
        animVideo?.cancel()
        val target = if (video) 1f else 0f
        if (!animated) { videoT = target; invalidate(); return }
        animVideo = ValueAnimator.ofFloat(videoT, target).apply {
            duration = 280
            addUpdateListener { videoT = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    fun setRecording(rec: Boolean, animated: Boolean = true) {
        recording = rec
        animRec?.cancel()
        val target = if (rec) 1f else 0f
        if (!animated) { recT = target; invalidate(); return }
        animRec = ValueAnimator.ofFloat(recT, target).apply {
            duration = 240
            addUpdateListener { recT = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** Denyut kecil saat foto diambil. */
    fun pulse() {
        animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).withEndAction {
            animate().scaleX(1f).scaleY(1f).setDuration(200).start()
        }.start()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val outer = min(width, height) / 2f - 4 * density

        canvas.drawCircle(cx, cy, outer, ring)

        fill.color = ArgbEvaluator().evaluate(videoT, Color.WHITE, RED) as Int
        val s = outer * lerp(0.78f, 0.5f, recT)
        val corner = lerp(s, 6 * density, recT)
        box.set(cx - s, cy - s, cx + s, cy + s)
        canvas.drawRoundRect(box, corner, corner, fill)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    companion object {
        private val RED = Color.parseColor("#FF3B30")
    }
}
