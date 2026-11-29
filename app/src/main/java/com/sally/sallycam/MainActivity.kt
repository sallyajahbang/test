package com.sally.sallycam

import android.Manifest
import android.animation.ObjectAnimator
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import com.sally.blur.BlurStyle
import com.sally.sallycam.databinding.ActivityMainBinding
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var camera: CameraController

    private val ui = Handler(Looper.getMainLooper())
    private var recordStartMs = 0L
    private var flipping = false
    private var blink: ObjectAnimator? = null
    private val tick = object : Runnable {
        override fun run() {
            updateTimer()
            ui.postDelayed(this, 250)
        }
    }

    private val requestPerms =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            if (res[Manifest.permission.CAMERA] == true) {
                camera.bind()
            } else {
                b.cover.visibility = View.GONE
                SallyToast.show(b.root, b.glPreview, getString(R.string.perm_needed))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        camera = CameraController(this).apply {
            onSourceSize = { w, h -> b.glPreview.setSourceSize(w, h) }
        }

        // Preview GPU: kamera, rasio, dan liquid glass
        b.glPreview.setStyle(BlurStyle())
        b.glPreview.setRatio(camera.ratio.w, camera.ratio.h)
        b.glPreview.onTextureReady = { st -> camera.attachTexture(st) }
        b.glPreview.onFirstFrame = { openAnimation() }

        // Semua pil kaca memakai surface yang sama
        b.ratioPill.surface = b.glPreview
        b.recordPill.surface = b.glPreview
        b.modeSwitch.surface = b.glPreview
        b.btnFlip.surface = b.glPreview

        b.tvRatio.text = camera.ratio.label
        b.ratioPill.setOnClickListener { v ->
            GlassPopup.showRatio(b.glPreview, v, camera.ratio) { r -> setRatio(r) }
        }
        b.glPreview.setOnLongClickListener {
            SallyDialog.show(this, b.glPreview, getString(R.string.about_title), getString(R.string.about_msg))
            true
        }

        b.btnFlip.setOnClickListener { flipLens() }
        b.modeSwitch.onChange = { video -> setMode(video) }
        b.modeSwitch.setVideo(false, animated = false)
        b.shutter.setOnClickListener {
            if (camera.videoMode) toggleVideo() else takePhoto()
        }

        // Padding mengikuti status bar dan navigation bar
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            b.topArea.updateLayoutParams<FrameLayout.LayoutParams> { topMargin = sys.top + dp(10) }
            b.bottomArea.setPadding(dp(24), 0, dp(24), sys.bottom + dp(20))
            insets
        }

        enterAnimation()

        if (!hasAllPermissions()) {
            requestPerms.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    // ---------- Animasi ----------

    /** UI masuk dari atas dan bawah. */
    private fun enterAnimation() {
        b.topArea.alpha = 0f
        b.topArea.translationY = -dp(60).toFloat()
        b.bottomArea.alpha = 0f
        b.bottomArea.translationY = dp(120).toFloat()
        b.topArea.animate().alpha(1f).translationY(0f).setStartDelay(150)
            .setDuration(520).setInterpolator(DecelerateInterpolator()).start()
        b.bottomArea.animate().alpha(1f).translationY(0f).setStartDelay(230)
            .setDuration(560).setInterpolator(DecelerateInterpolator()).start()
    }

    /** Dipanggil saat frame kamera pertama tampil: tirai hitam hilang, preview membesar pelan. */
    private fun openAnimation() {
        b.cover.animate().alpha(0f).setDuration(480)
            .withEndAction { b.cover.visibility = View.GONE }.start()
        b.glPreview.scaleX = 1.08f
        b.glPreview.scaleY = 1.08f
        b.glPreview.animate().scaleX(1f).scaleY(1f).setDuration(700)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    /** Ganti lensa: tirai hitam berputar menutup, kamera ganti, lalu terbuka lagi. */
    private fun flipLens() {
        if (camera.isRecording) { busy(); return }
        if (flipping) return
        flipping = true

        b.flipIcon.animate().rotationBy(180f).setDuration(420).start()
        b.cover.visibility = View.VISIBLE
        b.cover.alpha = 1f
        b.cover.rotationY = 0f
        b.cover.cameraDistance = 16000f * resources.displayMetrics.density
        b.cover.animate().rotationY(90f).setDuration(170)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                camera.flip()
                b.cover.rotationY = -90f
                b.cover.animate().rotationY(0f).setDuration(280)
                    .setInterpolator(DecelerateInterpolator())
                    .withEndAction {
                        b.cover.visibility = View.GONE
                        flipping = false
                    }.start()
            }.start()
    }

    /** Ganti rasio dengan transisi halus di GPU, lalu bind ulang kamera. */
    private fun setRatio(r: Ratio) {
        if (camera.isRecording) { busy(); return }
        camera.ratio = r
        b.tvRatio.animate().alpha(0f).setDuration(110).withEndAction {
            b.tvRatio.text = r.label
            b.tvRatio.animate().alpha(1f).setDuration(170).start()
        }.start()
        b.glPreview.animateRatio(r.w, r.h, 380) { camera.bind() }
    }

    private fun setMode(video: Boolean) {
        if (camera.isRecording) {
            busy()
            b.modeSwitch.setVideo(!video, animated = true)
            return
        }
        camera.videoMode = video
        b.shutter.setVideoMode(video)
        camera.bind()
    }

    private fun flash() {
        b.flash.animate().cancel()
        b.flash.alpha = 0.85f
        b.flash.animate().alpha(0f).setDuration(280).start()
    }

    private fun showRecordPill(show: Boolean) {
        if (show) {
            b.recordPill.visibility = View.VISIBLE
            b.recordPill.alpha = 0f
            b.recordPill.translationY = -dp(14).toFloat()
            b.recordPill.animate().alpha(1f).translationY(0f).setDuration(260).start()
            blink = ObjectAnimator.ofFloat(b.recDot, View.ALPHA, 1f, 0.15f).apply {
                duration = 700
                repeatCount = ObjectAnimator.INFINITE
                repeatMode = ObjectAnimator.REVERSE
                start()
            }
        } else {
            blink?.cancel()
            b.recDot.alpha = 1f
            b.recordPill.animate().alpha(0f).translationY(-dp(14).toFloat()).setDuration(200)
                .withEndAction { b.recordPill.visibility = View.GONE }.start()
        }
    }

    // ---------- Aksi ----------

    private fun takePhoto() {
        b.shutter.pulse()
        flash()
        camera.takePhoto { uri ->
            SallyToast.show(
                b.root, b.glPreview,
                getString(if (uri != null) R.string.photo_saved else R.string.capture_failed)
            )
        }
    }

    private fun toggleVideo() {
        camera.toggleRecording { event ->
            when (event) {
                is VideoRecordEvent.Start -> {
                    b.shutter.setRecording(true)
                    recordStartMs = SystemClock.elapsedRealtime()
                    b.tvTimer.text = "00:00"
                    showRecordPill(true)
                    ui.post(tick)
                }
                is VideoRecordEvent.Finalize -> {
                    b.shutter.setRecording(false)
                    ui.removeCallbacks(tick)
                    showRecordPill(false)
                    val msg = if (event.hasError()) R.string.capture_failed else R.string.video_saved
                    SallyToast.show(b.root, b.glPreview, getString(msg))
                }
                else -> Unit
            }
        }
    }

    private fun updateTimer() {
        val sec = ((SystemClock.elapsedRealtime() - recordStartMs) / 1000).toInt()
        b.tvTimer.text = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
    }

    private fun busy() = SallyToast.show(b.root, b.glPreview, getString(R.string.busy))

    private fun hasAllPermissions() =
        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO).all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }

    override fun onResume() {
        super.onResume()
        b.glPreview.onResume()
    }

    override fun onPause() {
        b.glPreview.onPause()
        super.onPause()
    }
}
