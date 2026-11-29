package com.sally.sallycam

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import com.sally.blur.BlurStyle
import com.sally.sallycam.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private lateinit var camera: CameraController

    private val requestPerms =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            camera.bind()
            if (res[Manifest.permission.CAMERA] != true)
                SallyToast.show(b.root, b.glPreview, getString(R.string.perm_needed))
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        camera = CameraController(this).apply {
            onSourceSize = { w, h -> b.glPreview.setSourceSize(w, h) }
        }

        // Preview GPU: kamera + crop rasio + blur kaca (library sallyblur)
        b.glPreview.setStyle(BlurStyle(radius = 1.5f, passes = 4, tint = 0.08f))
        b.glPreview.setRatio(camera.ratio.w, camera.ratio.h)
        b.glPreview.onTextureReady = { st -> camera.attachTexture(st) }

        // Toolbar atas dan bawah otomatis di-blur dari preview
        b.topBar.surface = b.glPreview
        b.bottomBar.surface = b.glPreview

        b.tvTitle.setOnLongClickListener {
            SallyDialog.show(this, b.glPreview, getString(R.string.about_title), getString(R.string.about_msg))
            true
        }

        b.btnRatio.setOnClickListener { v ->
            GlassPopup.showRatio(b.glPreview, v, camera.ratio) { r -> setRatio(r) }
        }

        b.btnFlip.setOnClickListener {
            if (camera.isRecording) busy() else camera.flip()
        }

        b.btnMode.setOnClickListener {
            if (camera.isRecording) { busy(); return@setOnClickListener }
            camera.videoMode = !camera.videoMode
            b.shutter.videoMode = camera.videoMode
            b.btnMode.setImageResource(
                if (camera.videoMode) R.drawable.ic_videocam else R.drawable.ic_photo
            )
            camera.bind()
        }

        b.shutter.setOnClickListener {
            if (camera.videoMode) toggleVideo() else takePhoto()
        }

        if (!hasAllPermissions()) {
            requestPerms.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    /** Ganti rasio: preview langsung berubah lewat GPU, capture di-rebind. */
    private fun setRatio(r: Ratio) {
        if (camera.isRecording) { busy(); return }
        camera.ratio = r
        b.glPreview.setRatio(r.w, r.h)
        camera.bind()
    }

    private fun takePhoto() {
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
                is VideoRecordEvent.Start -> b.shutter.recording = true
                is VideoRecordEvent.Finalize -> {
                    b.shutter.recording = false
                    val msg = if (event.hasError()) R.string.capture_failed else R.string.video_saved
                    SallyToast.show(b.root, b.glPreview, getString(msg))
                }
                else -> Unit
            }
        }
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
