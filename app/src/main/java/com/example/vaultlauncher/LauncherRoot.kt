package com.example.vaultlauncher

import android.animation.ValueAnimator
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs

/**
 * Root launcher. Swipe ke atas dari beranda membuka drawer semua aplikasi
 * dan drawer mengikuti jari. Swipe ke bawah (saat list di paling atas) menutupnya.
 */
class LauncherRoot @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var home: View? = null
    var drawer: View? = null
    var drawerList: RecyclerView? = null

    var isOpen = false
        private set

    private var progress = 0f // 0 = beranda, 1 = drawer terbuka
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var downX = 0f
    private var startProgress = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null
    private var animator: ValueAnimator? = null

    fun open() = animateTo(1f)

    fun close() = animateTo(0f)

    private fun animateTo(target: Float) {
        animator?.cancel()
        isOpen = target > 0.5f
        val distance = abs(target - progress)
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = (180 + 220 * distance).toLong()
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { setProgress(it.animatedValue as Float) }
            start()
        }
    }

    private fun setProgress(p: Float) {
        progress = p.coerceIn(0f, 1f)
        val h = height.toFloat()
        drawer?.translationY = (1f - progress) * h
        home?.apply {
            alpha = 1f - 0.3f * progress
            scaleX = 1f - 0.04f * progress
            scaleY = 1f - 0.04f * progress
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        setProgress(progress)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                startProgress = progress
                dragging = false
                animator?.cancel()
                tracker?.recycle()
                tracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = downY - ev.y // positif = geser ke atas
                val dx = abs(ev.x - downX)
                if (abs(dy) > slop && dx < abs(dy) && canStartDrag(dy)) {
                    dragging = true
                    // Mulai dari posisi jari sekarang supaya tidak ada lompatan sebesar slop.
                    downY = ev.y
                    startProgress = progress
                    return true
                }
            }
        }
        return false
    }

    private fun canStartDrag(dy: Float): Boolean =
        if (progress < 0.5f) dy > 0f
        else dy < 0f && drawerList?.canScrollVertically(-1) != true

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(ev)
        tracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dy = downY - ev.y
                setProgress(startProgress + dy / height)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                tracker?.computeCurrentVelocity(1000)
                val vy = tracker?.yVelocity ?: 0f
                tracker?.recycle()
                tracker = null
                val open = when {
                    vy < -800f -> true
                    vy > 800f -> false
                    else -> progress > 0.5f
                }
                if (open) open() else close()
            }
        }
        return true
    }
}
