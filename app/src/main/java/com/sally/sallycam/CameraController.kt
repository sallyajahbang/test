package com.sally.sallycam

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import android.util.Rational
import android.view.Surface
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Ratio(val label: String, val w: Int, val h: Int) {
    R3_4("3:4", 3, 4),
    R9_16("9:16", 9, 16),
    R1_1("1:1", 1, 1),
    R4_3("4:3", 4, 3),
    R16_9("16:9", 16, 9),
}

class CameraController(private val activity: AppCompatActivity) {

    var ratio = Ratio.R3_4
    var videoMode = false
    var lens = CameraSelector.LENS_FACING_BACK
    var onSourceSize: ((Int, Int) -> Unit)? = null
    val isRecording: Boolean get() = recording != null

    private val main = ContextCompat.getMainExecutor(activity)
    private val providerFuture by lazy { ProcessCameraProvider.getInstance(activity) }
    private var texture: SurfaceTexture? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    fun attachTexture(st: SurfaceTexture) {
        texture = st
        bind()
    }

    fun bind() {
        if (!hasPermission(Manifest.permission.CAMERA)) return
        providerFuture.addListener({ bindUseCases(providerFuture.get()) }, main)
    }

    private fun bindUseCases(provider: ProcessCameraProvider) {
        val st = texture ?: return

        val preview = Preview.Builder().build().apply {
            setSurfaceProvider { request ->
                val size = request.resolution
                onSourceSize?.invoke(size.width, size.height)
                st.setDefaultBufferSize(size.width, size.height)
                val surface = Surface(st)
                request.provideSurface(surface, main) { surface.release() }
            }
        }

        val useCase: UseCase = if (videoMode) {
            val recorder = Recorder.Builder()
                .setQualitySelector(
                    QualitySelector.from(
                        Quality.HD,
                        FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                    )
                ).build()
            VideoCapture.withOutput(recorder).also { videoCapture = it }
        } else {
            ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .build()
                .also { imageCapture = it }
        }

        // ViewPort = crop rasio untuk hasil foto/video
        val viewPort = ViewPort.Builder(Rational(ratio.w, ratio.h), Surface.ROTATION_0)
            .setScaleType(ViewPort.FILL_CENTER)
            .build()

        val group = UseCaseGroup.Builder()
            .addUseCase(preview)
            .addUseCase(useCase)
            .setViewPort(viewPort)
            .build()

        try {
            provider.unbindAll()
            provider.bindToLifecycle(
                activity,
                CameraSelector.Builder().requireLensFacing(lens).build(),
                group
            )
        } catch (e: Exception) {
            Log.e(TAG, "Gagal bind kamera", e)
        }
    }

    fun flip() {
        lens = if (lens == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        bind()
    }

    fun takePhoto(onResult: (Uri?) -> Unit) {
        val ic = imageCapture ?: run { onResult(null); return }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "SALLY_${stamp()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SallyCam")
        }
        val options = ImageCapture.OutputFileOptions.Builder(
            activity.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
        ).build()

        ic.takePicture(options, main, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) =
                onResult(output.savedUri)

            override fun onError(exception: ImageCaptureException) =
                onResult(null)
        })
    }

    @SuppressLint("MissingPermission")
    fun toggleRecording(onEvent: (VideoRecordEvent) -> Unit) {
        recording?.let { it.stop(); recording = null; return }
        val vc = videoCapture ?: return

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "SALLY_${stamp()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/SallyCam")
        }
        val options = MediaStoreOutputOptions
            .Builder(activity.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values)
            .build()

        var pending = vc.output.prepareRecording(activity, options)
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()

        recording = pending.start(main) { event ->
            onEvent(event)
            if (event is VideoRecordEvent.Finalize) recording = null
        }
    }

    private fun hasPermission(p: String) =
        ContextCompat.checkSelfPermission(activity, p) == PackageManager.PERMISSION_GRANTED

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    companion object {
        private const val TAG = "SallyCam"
    }
}
