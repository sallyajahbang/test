package com.sally.customcam

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.media.Image
import android.media.ImageReader
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import android.view.Choreographer
import android.view.GestureDetector
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.VideoView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.sally.blurkit.BlurRegion
import com.sally.customcam.databinding.ActivityMainBinding
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** Rasio sensor dasar untuk stream kamera. Rasio pilihan pengguna dibuat dengan crop, jadi kamera tidak dibuka ulang. */
private const val BASE_SENSOR_RATIO = 4f / 3f

private const val LOG_TAG = "SallyCam"

class MainActivity : AppCompatActivity() {

    private enum class Mode { PHOTO, VIDEO }

    /** Rasio lebar/tinggi (landscape) dengan labelnya. */
    private data class AspectOption(val label: String, val ratio: Float)

    /** Satu hasil (foto/video) di folder SallyCam. */
    private data class MediaItem(val uri: Uri, val isVideo: Boolean, val dateAdded: Long)

    private lateinit var binding: ActivityMainBinding
    private lateinit var renderer: CameraRenderer
    private lateinit var cameraManager: CameraManager

    private var previewSurface: Surface? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    @Volatile private var previewBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null

    private var sensorOrientation = 90
    private var activeArray: Rect? = null
    @Volatile private var cropRect: Rect? = null
    private var previewAspect = BASE_SENSOR_RATIO
    /** Lebar maksimum stream preview. Turun ke 1920 jika perangkat menolak. */
    private var previewMaxWidth = 3840
    private var maxZoom = 1f
    /** Zoom minimum (0.5 jika ada lensa ultra-wide di kamera logis). */
    private var minZoom = 1f
    private var useZoomRatio = false

    // Zoom: nilai target dari UI, nilai saat ini dihaluskan per frame
    @Volatile private var zoomRatio = 1f
    private var zoomCurrent = 1f
    private var zoomTarget = 1f
    private var zoomFrameScheduled = false
    @Volatile private var zoomSubmitQueued = false
    private val zoomFrame = Choreographer.FrameCallback { stepZoom() }

    private var fadeAnimator: ValueAnimator? = null
    private var isFrontCamera = false
    @Volatile private var torchOn = false
    private var aspectOption = AspectOption("4:3", 4f / 3f)
    private var mode = Mode.PHOTO
    private var recording = false
    private var videoRecorder: VideoRecorder? = null
    private var recordStartMs = 0L

    // Hasil di folder SallyCam (terbaru di depan) dan halaman viewer yang sedang dibuka
    private var mediaItems: List<MediaItem> = emptyList()
    private var viewerPos = 0
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val viewerAdapter = MediaAdapter()

    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler

    private val presetAspects = listOf(
        AspectOption("4:3", 4f / 3f),
        AspectOption("16:9", 16f / 9f),
        AspectOption("1:1", 1f),
        AspectOption("3:2", 3f / 2f),
        AspectOption("18:9", 2f)
    )
    private val zoomPresets = listOf(0.5f, 1f, 2f, 3f, 5f, 10f)
    private val filterNames = arrayOf("None", "Grayscale", "Warm", "Contrast")
    private val optionRows = mutableListOf<TextView>()

    // Tint kaca untuk setiap elemen (RGB + alpha)
    private val tintBar = floatArrayOf(0.06f, 0.06f, 0.08f, 0.45f)
    private val tintDialog = floatArrayOf(0.10f, 0.10f, 0.12f, 0.66f)
    private val tintOption = floatArrayOf(1f, 1f, 1f, 0.07f)
    private val tintSelected = floatArrayOf(1f, 0.84f, 0.04f, 0.24f)
    private val tintField = floatArrayOf(1f, 1f, 1f, 0.09f)
    private val tintAccent = floatArrayOf(1f, 0.84f, 0.04f, 0.30f)

    private val scaleDetector by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                setZoomTarget(zoomTarget * detector.scaleFactor)
                showZoomSlider()
                return true
            }
        })
    }

    private val gestureDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                setZoomTarget(1f)
                showZoomSlider()
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                focusAt(e.x, e.y)
                return true
            }
        })
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result[Manifest.permission.CAMERA] == true) {
                startIfReady()
            } else {
                showMessage("Izin kamera diperlukan", "Aplikasi ini butuh akses kamera untuk berjalan.") {
                    finish()
                }
            }
        }

    private val timerTick = object : Runnable {
        override fun run() {
            val sec = (SystemClock.elapsedRealtime() - recordStartMs) / 1000
            binding.recordTimer.text = String.format(Locale.US, "● %02d:%02d", sec / 60, sec % 60)
            binding.recordTimer.postDelayed(this, 500)
        }
    }

    private val focusHide = Runnable {
        binding.focusRing.animate().alpha(0f).setDuration(200).withEndAction {
            binding.focusRing.visibility = View.GONE
            binding.focusRing.alpha = 1f
        }.start()
    }

    private val toastHide = Runnable {
        binding.toastView.animate().alpha(0f).setDuration(220).withEndAction {
            binding.toastView.visibility = View.GONE
            updateBlurRegions()
        }.start()
    }

    /** Slider zoom hilang sendiri setelah beberapa detik tanpa disentuh. */
    private val zoomSliderHide = Runnable {
        binding.zoomSlider.animate().alpha(0f).setDuration(200).withEndAction {
            binding.zoomSlider.visibility = View.GONE
        }.start()
    }

    // ---------- Siklus hidup ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        cameraManager = getSystemService(CAMERA_SERVICE) as CameraManager

        renderer = CameraRenderer(binding.glPreview) { surface ->
            runOnUiThread {
                previewSurface = surface
                startIfReady()
            }
        }
        binding.glPreview.setEGLContextClientVersion(2)
        binding.glPreview.setEGLConfigChooser(RecordableConfigChooser())
        binding.glPreview.setRenderer(renderer)
        binding.glPreview.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY

        binding.glPreview.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            gestureDetector.onTouchEvent(event)
            true
        }

        binding.btnShutter.setOnClickListener {
            if (mode == Mode.VIDEO) toggleRecording() else takePicture()
        }
        binding.btnSwitch.setOnClickListener { switchCamera() }
        binding.btnTorch.setOnClickListener { toggleTorch() }
        binding.btnFilter.setOnClickListener { cycleFilter() }
        binding.btnAspect.setOnClickListener { showAspectDialog() }
        binding.modePhoto.setOnClickListener { setMode(Mode.PHOTO) }
        binding.modeVideo.setOnClickListener { setMode(Mode.VIDEO) }

        // Pill pemilih mode
        binding.modeIndicator.background = GradientDrawable().apply {
            cornerRadius = dp(17).toFloat()
            setColor(Color.argb(60, 255, 255, 255))
        }

        // Thumbnail: bentuk lingkaran dengan outline putih
        binding.btnThumb.clipToOutline = true
        binding.btnThumb.outlineProvider = ViewOutlineProvider.BACKGROUND
        binding.btnThumb.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#33FFFFFF"))
            setStroke(dp(2), Color.WHITE)
        }
        binding.btnThumb.setOnClickListener { openViewer(0) }

        // Slider zoom: geser langsung mengubah zoom
        binding.zoomSlider.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                setZoomTarget(value)
                showZoomSlider()
            }
        }

        // Viewer: ViewPager2 untuk geser kiri/kanan antar hasil
        binding.viewerPager.adapter = viewerAdapter
        binding.viewerPager.offscreenPageLimit = 1
        binding.viewerPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                viewerPos = position
                viewerAdapter.live.forEach { it.select(it.position == position) }
            }
        })
        binding.viewerClose.setOnClickListener { closeViewer() }

        binding.overlay.setOnClickListener { hideOverlay() }
        binding.dialogButton.setOnClickListener { hideOverlay() }
        binding.customApply.setOnClickListener { applyCustomAspect() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    binding.viewer.visibility == View.VISIBLE -> closeViewer()
                    binding.overlay.visibility == View.VISIBLE -> hideOverlay()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        updateModeUi(animate = false)
        updateDisplayRotation()
        loadMedia()

        val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBlurRegions() }
        binding.topBar.addOnLayoutChangeListener(relayout)
        binding.modeRow.addOnLayoutChangeListener(relayout)
        binding.zoomList.addOnLayoutChangeListener(relayout)
        binding.bottomBar.addOnLayoutChangeListener(relayout)
        binding.toastView.addOnLayoutChangeListener(relayout)
        binding.dialogCard.addOnLayoutChangeListener(relayout)
        binding.dialogOptions.addOnLayoutChangeListener(relayout)
        binding.customPanel.addOnLayoutChangeListener(relayout)
        binding.glPreview.addOnLayoutChangeListener(relayout)
    }

    override fun onDestroy() {
        ioExecutor.shutdown()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        binding.glPreview.onResume()
        if (!hasCameraPermission()) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        } else {
            startIfReady()
        }
    }

    override fun onPause() {
        if (recording) stopVideo()
        closeCamera()
        previewSurface = null
        binding.glPreview.onPause()
        stopBackgroundThread()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDisplayRotation()
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startIfReady() {
        if (previewSurface != null && cameraDevice == null && hasCameraPermission()) {
            openCamera()
        }
    }

    private fun startBackgroundThread() {
        bgThread = HandlerThread("CameraBackground").also { it.start() }
        bgHandler = Handler(bgThread.looper)
    }

    private fun stopBackgroundThread() {
        bgThread.quitSafely()
        try {
            bgThread.join()
        } catch (_: InterruptedException) {
        }
    }

    @Suppress("DEPRECATION")
    private fun updateDisplayRotation() {
        renderer.displayDegrees = when (windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        binding.glPreview.requestRender()
    }

    // ---------- Setup kamera ----------

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        val id = pickCameraId(isFrontCamera) ?: run {
            showMessage("Kamera tidak ditemukan", "Perangkat ini tidak memiliki kamera yang bisa dipakai.")
            return
        }
        val chars = cameraManager.getCameraCharacteristics(id)
        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)

        // Zoom hardware (CONTROL_ZOOM_RATIO) lebih halus, tersedia mulai Android 11
        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else null
        useZoomRatio = zoomRange != null
        maxZoom = if (zoomRange != null) min(zoomRange.upper, 8f)
        else min(chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f, 8f)
        // Di kamera logis (multi-lensa), zoom di bawah 1x berpindah ke lensa ultra-wide secara otomatis
        minZoom = zoomRange?.lower ?: 1f

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
        // Stream kamera memakai rasio sensor dasar. Rasio pilihan diterapkan lewat crop di renderer.
        renderer.targetAspect = aspectOption.ratio
        val previewSize = pickSize(
            map.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray(), BASE_SENSOR_RATIO, previewMaxWidth
        ) ?: Size(1280, 720)
        val captureSize = pickSize(
            map.getOutputSizes(ImageFormat.JPEG) ?: emptyArray(), BASE_SENSOR_RATIO, null
        ) ?: return

        previewAspect = previewSize.width.toFloat() / previewSize.height
        renderer.configure(previewSize.width, previewSize.height, sensorOrientation, isFrontCamera)

        imageReader?.close()
        imageReader = ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ reader ->
                reader.acquireLatestImage()?.let { processImage(it) }
            }, bgHandler)
        }

        zoomCurrent = 1f
        zoomTarget = 1f
        zoomRatio = 1f
        renderer.zoom = 1f
        cropRect = computeCrop(1f)
        buildZoomChips()
        configureZoomSlider()

        try {
            cameraManager.openCamera(id, stateCallback, bgHandler)
        } catch (e: Exception) {
            toast("Gagal membuka kamera")
        }
    }

    private fun pickCameraId(front: Boolean): String? =
        cameraManager.cameraIdList.firstOrNull { id ->
            val facing = cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            facing == if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        }

    /** Pilih ukuran dengan rasio terdekat; ambil yang terbesar di antara yang rasionya cocok. */
    private fun pickSize(sizes: Array<Size>, ratio: Float, maxWidth: Int?): Size? {
        val candidates = sizes.filter { maxWidth == null || it.width <= maxWidth }
        if (candidates.isEmpty()) return null
        val exact = candidates.filter { abs(it.width.toFloat() / it.height - ratio) < 0.02f }
        if (exact.isNotEmpty()) return exact.maxByOrNull { it.width.toLong() * it.height }
        return candidates.minByOrNull { abs(it.width.toFloat() / it.height - ratio) }
    }

    private val stateCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            cameraDevice = camera
            createPreviewSession()
        }

        override fun onDisconnected(camera: CameraDevice) {
            camera.close()
            cameraDevice = null
        }

        override fun onError(camera: CameraDevice, error: Int) {
            camera.close()
            cameraDevice = null
            toast("Error kamera: $error")
        }
    }

    private fun createPreviewSession() {
        val camera = cameraDevice ?: return
        val surface = previewSurface ?: return
        val reader = imageReader ?: return

        try {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.FLASH_MODE, flashMode())
                applyZoomTo(this, zoomRatio)
            }
            previewBuilder = builder

            camera.createCaptureSession(
                listOf(surface, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        try {
                            session.setRepeatingRequest(builder.build(), null, bgHandler)
                        } catch (e: Exception) {
                            toast("Gagal memulai preview")
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        if (previewMaxWidth > 1920) {
                            // Perangkat menolak resolusi tinggi: ulangi dengan 1920
                            previewMaxWidth = 1920
                            runOnUiThread {
                                closeCamera()
                                startIfReady()
                            }
                        } else {
                            toast("Gagal konfigurasi kamera")
                        }
                    }
                },
                bgHandler
            )
        } catch (e: CameraAccessException) {
            toast("Akses kamera gagal")
        }
    }

    private fun closeCamera() {
        captureSession?.close()
        captureSession = null
        cameraDevice?.close()
        cameraDevice = null
        imageReader?.close()
        imageReader = null
        previewBuilder = null
    }

    private fun flashMode() =
        if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF

    // ---------- Transisi (fade) & ganti lensa ----------

    private fun fadeTo(target: Float, durationMs: Long, end: (() -> Unit)? = null) {
        fadeAnimator?.cancel()
        fadeAnimator = ValueAnimator.ofFloat(renderer.fade, target).apply {
            this.duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                renderer.fade = it.animatedValue as Float
                binding.glPreview.requestRender()
            }
            if (end != null) {
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) = end()
                })
            }
            start()
        }
    }

    /** Ganti kamera dengan transisi: layar memudar ke hitam, kamera dibuka ulang, lalu memudar kembali. */
    private fun reopenWithFade(change: () -> Unit) {
        fadeTo(0f, 160L) {
            closeCamera()
            change()
            renderer.onFirstFrame = { runOnUiThread { fadeTo(1f, 280L) } }
            renderer.awaitFrame()
            binding.glPreview.postDelayed({ startIfReady() }, 120)
            // Jaga-jaga bila frame tidak pernah datang
            binding.glPreview.postDelayed({
                if (renderer.fade < 0.99f) fadeTo(1f, 280L)
            }, 2500)
        }
    }

    private fun switchCamera() {
        if (recording) return
        reopenWithFade {
            isFrontCamera = !isFrontCamera
            torchOn = false
            binding.btnTorch.setImageResource(R.drawable.ic_flash_off)
        }
    }

    // ---------- Zoom (chip + slider) ----------

    /** Crop sensor dengan rasio sama dengan preview, dipakai bila zoom lewat crop. */
    private fun computeCrop(zoom: Float): Rect? {
        val area = activeArray ?: return null
        val zz = if (zoom < 1f) 1f else zoom
        val maxW = area.width() / zz
        val maxH = area.height() / zz
        val w: Float
        val h: Float
        if (maxW / maxH > previewAspect) {
            h = maxH
            w = h * previewAspect
        } else {
            w = maxW
            h = w / previewAspect
        }
        val cx = area.centerX().toFloat()
        val cy = area.centerY().toFloat()
        return Rect(
            (cx - w / 2).roundToInt(),
            (cy - h / 2).roundToInt(),
            (cx + w / 2).roundToInt(),
            (cy + h / 2).roundToInt()
        )
    }

    /** Isi builder dengan nilai zoom (CONTROL_ZOOM_RATIO atau crop). Dipanggil di bgHandler. */
    private fun applyZoomTo(builder: CaptureRequest.Builder, z: Float) {
        if (useZoomRatio) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, z)
        } else {
            computeCrop(z)?.let { builder.set(CaptureRequest.SCALER_CROP_REGION, it) }
        }
    }

    private fun setZoomTarget(z: Float) {
        zoomTarget = z.coerceIn(minZoom, maxZoom)
        updateZoomChips()
        scheduleZoomFrame()
    }

    private fun scheduleZoomFrame() {
        if (zoomFrameScheduled) return
        zoomFrameScheduled = true
        Choreographer.getInstance().postFrameCallback(zoomFrame)
    }

    /** Setiap frame, nilai zoom bergerak mendekati target. */
    private fun stepZoom() {
        zoomFrameScheduled = false
        val diff = zoomTarget - zoomCurrent
        zoomCurrent = if (abs(diff) < 0.003f) zoomTarget else zoomCurrent + diff * 0.2f
        zoomRatio = zoomCurrent
        renderer.zoom = zoomCurrent
        cropRect = computeCrop(zoomCurrent) ?: cropRect
        if (binding.zoomSlider.visibility == View.VISIBLE) {
            binding.zoomSlider.value = zoomCurrent.coerceIn(binding.zoomSlider.valueFrom, binding.zoomSlider.valueTo)
        }
        updateZoomChips()
        submitZoomRequest()
        if (zoomCurrent != zoomTarget) scheduleZoomFrame()
    }

    /** Kirim perubahan zoom ke kamera, digabung agar tidak menumpuk. */
    private fun submitZoomRequest() {
        if (zoomSubmitQueued) return
        zoomSubmitQueued = true
        bgHandler.post {
            zoomSubmitQueued = false
            val builder = previewBuilder ?: return@post
            val session = captureSession ?: return@post
            applyZoomTo(builder, zoomRatio)
            try {
                session.setRepeatingRequest(builder.build(), null, bgHandler)
            } catch (e: Exception) {
                // sesi sedang ditutup, abaikan
            }
        }
    }

    /** Rentang slider mengikuti kemampuan zoom kamera. Urutan pengisian menjaga nilai tetap valid. */
    private fun configureZoomSlider() {
        val s = binding.zoomSlider
        s.valueFrom = 0f
        s.valueTo = 10f
        s.value = 1f
        s.valueFrom = minZoom
        s.valueTo = maxOf(maxZoom, minZoom + 0.1f)
        s.value = zoomCurrent.coerceIn(s.valueFrom, s.valueTo)
    }

    /** Tampilkan slider zoom dan reset timer hilangnya. */
    private fun showZoomSlider() {
        val s = binding.zoomSlider
        s.removeCallbacks(zoomSliderHide)
        s.animate().cancel()
        if (s.visibility != View.VISIBLE) {
            s.alpha = 0f
            s.visibility = View.VISIBLE
        }
        s.animate().alpha(1f).setDuration(160).start()
        s.postDelayed(zoomSliderHide, 2500)
    }

    private fun buildZoomChips() {
        binding.zoomList.removeAllViews()
        zoomPresets.filter { it >= minZoom - 0.01f && it <= maxZoom + 0.01f }.forEach { preset ->
            val chip = TextView(this).apply {
                text = if (preset < 1f) "0.5x" else "${preset.toInt()}x"
                textSize = 14f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                tag = preset
                setOnClickListener {
                    setZoomTarget(preset)
                    showZoomSlider()
                }
            }
            binding.zoomList.addView(chip)
        }
        updateZoomChips()
    }

    private fun updateZoomChips() {
        val list = binding.zoomList
        for (i in 0 until list.childCount) {
            val chip = list.getChildAt(i) as TextView
            val preset = chip.tag as Float
            val selected = abs(zoomTarget - preset) < 0.1f
            chip.setTextColor(if (selected) Color.parseColor("#FFD60A") else Color.argb(190, 255, 255, 255))
            chip.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
        }
    }

    // ---------- Kontrol ----------

    private fun toggleTorch() {
        torchOn = !torchOn
        binding.btnTorch.setImageResource(if (torchOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off)
        bgHandler.post {
            val builder = previewBuilder ?: return@post
            val session = captureSession ?: return@post
            builder.set(CaptureRequest.FLASH_MODE, flashMode())
            try {
                session.setRepeatingRequest(builder.build(), null, bgHandler)
            } catch (e: Exception) {
                runOnUiThread {
                    torchOn = false
                    binding.btnTorch.setImageResource(R.drawable.ic_flash_off)
                    toast("Flash tidak didukung")
                }
            }
        }
    }

    private fun cycleFilter() {
        renderer.filterMode = (renderer.filterMode + 1) % filterNames.size
        toast("Filter: ${filterNames[renderer.filterMode]}")
    }

    private fun setMode(m: Mode) {
        if (recording || mode == m) return
        mode = m
        updateModeUi(animate = true)
        // Preview sedikit meredup lalu kembali, sebagai transisi antar mode
        fadeTo(0.6f, 120L) { fadeTo(1f, 220L) }
    }

    private fun updateModeUi(animate: Boolean) {
        val yellow = Color.parseColor("#FFD60A")
        val dim = Color.argb(179, 255, 255, 255)
        binding.modePhoto.setTextColor(if (mode == Mode.PHOTO) yellow else dim)
        binding.modeVideo.setTextColor(if (mode == Mode.VIDEO) yellow else dim)

        // Indikator meluncur ke label yang dipilih
        val target = if (mode == Mode.VIDEO) dp(96).toFloat() else 0f
        if (animate) {
            binding.modeIndicator.animate().translationX(target)
                .setDuration(260).setInterpolator(DecelerateInterpolator()).start()
        } else {
            binding.modeIndicator.animate().cancel()
            binding.modeIndicator.translationX = target
        }

        // Tombol shutter mengecil, berganti ikon, lalu membesar lagi
        val shutterRes = when {
            recording -> R.drawable.ic_stop
            mode == Mode.VIDEO -> R.drawable.ic_record
            else -> R.drawable.ic_shutter
        }
        if (animate) {
            binding.btnShutter.animate().cancel()
            binding.btnShutter.animate().scaleX(0.6f).scaleY(0.6f).alpha(0.4f).setDuration(120)
                .withEndAction {
                    binding.btnShutter.setImageResource(shutterRes)
                    binding.btnShutter.animate().scaleX(1f).scaleY(1f).alpha(1f)
                        .setDuration(200).setInterpolator(DecelerateInterpolator()).start()
                }.start()
        } else {
            binding.btnShutter.setImageResource(shutterRes)
        }

        binding.btnSwitch.isEnabled = !recording
        binding.btnAspect.isEnabled = !recording
        binding.modePhoto.isEnabled = !recording
        binding.modeVideo.isEnabled = !recording
    }

    // ---------- Dialog & toast custom ----------

    /** Toast custom: pill blur yang memudar sendiri. */
    private fun toast(msg: String) = runOnUiThread {
        binding.toastView.animate().cancel()
        binding.toastView.removeCallbacks(toastHide)
        binding.toastView.text = msg
        binding.toastView.alpha = 0f
        binding.toastView.visibility = View.VISIBLE
        binding.toastView.animate().alpha(1f).setDuration(180).start()
        binding.toastView.postDelayed(toastHide, 1800)
        updateBlurRegions()
    }

    /** Dialog pesan custom (judul, pesan, tombol OK). */
    private fun showMessage(title: String, message: String, onDismiss: (() -> Unit)? = null) = runOnUiThread {
        binding.dialogTitle.text = title
        binding.dialogMessage.text = message
        binding.dialogMessage.visibility = View.VISIBLE
        binding.dialogOptions.visibility = View.GONE
        binding.customPanel.visibility = View.GONE
        binding.dialogButton.text = "OK"
        binding.dialogButton.visibility = View.VISIBLE
        binding.dialogButton.setOnClickListener {
            hideOverlay()
            onDismiss?.invoke()
        }
        showOverlay()
    }

    /** Popup pemilih rasio: daftar preset + opsi kustom. */
    private fun showAspectDialog() {
        if (recording) {
            toast("Tidak bisa mengubah rasio saat merekam")
            return
        }
        binding.dialogTitle.text = "Pilih rasio"
        binding.dialogMessage.visibility = View.GONE
        binding.dialogButton.visibility = View.GONE
        binding.customPanel.visibility = View.GONE
        binding.dialogOptions.removeAllViews()
        optionRows.clear()
        binding.dialogOptions.visibility = View.VISIBLE

        presetAspects.forEach { option ->
            addOptionRow(option.label, option == aspectOption) { applyAspect(option) }
        }
        val isCustom = presetAspects.none { it == aspectOption }
        addOptionRow("Kustom", isCustom) {
            binding.dialogOptions.visibility = View.GONE
            binding.customPanel.visibility = View.VISIBLE
            binding.dialogTitle.text = "Rasio kustom"
            updateBlurRegions()
        }
        showOverlay()
    }

    private fun addOptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
        val row = TextView(this).apply {
            text = if (selected) "✓   $label" else label
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(if (selected) Color.parseColor("#FFD60A") else Color.WHITE)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            tag = selected
            setOnClickListener { onClick() }
        }
        optionRows.add(row)
        binding.dialogOptions.addView(
            row,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        )
    }

    private fun applyCustomAspect() {
        val w = binding.customW.text.toString().toFloatOrNull()
        val h = binding.customH.text.toString().toFloatOrNull()
        if (w == null || h == null || w <= 0f || h <= 0f) {
            toast("Masukkan angka lebar dan tinggi")
            return
        }
        val ratio = w / h
        if (ratio !in 0.4f..2.5f) {
            toast("Rasio harus di antara 0.4 dan 2.5")
            return
        }
        applyAspect(AspectOption("${binding.customW.text}:${binding.customH.text}", ratio))
    }

    private fun applyAspect(option: AspectOption) {
        hideOverlay()
        if (option.ratio == aspectOption.ratio) return
        aspectOption = option
        // Tanpa membuka ulang kamera: renderer menganimasikan rasio dan crop
        renderer.targetAspect = option.ratio
    }

    private fun showOverlay() {
        binding.overlay.animate().cancel()
        binding.overlay.alpha = 0f
        binding.overlay.visibility = View.VISIBLE
        binding.overlay.animate().alpha(1f).setDuration(180).start()
        updateBlurRegions()
    }

    private fun hideOverlay() {
        if (binding.overlay.visibility != View.VISIBLE) return
        binding.overlay.animate().cancel()
        binding.overlay.animate().alpha(0f).setDuration(150).withEndAction {
            binding.overlay.visibility = View.GONE
            binding.customPanel.visibility = View.GONE
            updateBlurRegions()
        }.start()
    }

    // ---------- Autofokus ----------

    /** Sentuh layar: fokus dan exposure di titik itu. */
    private fun focusAt(x: Float, y: Float) {
        val fit = renderer.lastFit
        val glHeight = binding.glPreview.height
        val top = glHeight - (fit[1] + fit[3])
        val u = (x - fit[0]) / fit[2]
        val v = (y - top) / fit[3]
        if (u !in 0f..1f || v !in 0f..1f) return

        binding.glPreview.requestRender()
        showFocusRing(x, y)
        val (sx, sy) = contentToSensor(u, v)
        triggerFocus(sx, sy)
    }

    /** Ubah koordinat konten (kiri-atas, 0..1) ke koordinat active array sensor. */
    private fun contentToSensor(u0: Float, v: Float): Pair<Int, Int> {
        val area = activeArray ?: return 0 to 0
        val crop = cropRect ?: area
        val u = if (isFrontCamera) 1f - u0 else u0
        val (bx, by) = when (CameraRenderer.totalRotation(sensorOrientation, renderer.displayDegrees, isFrontCamera)) {
            90 -> v to 1f - u
            180 -> 1f - u to 1f - v
            270 -> 1f - v to u
            else -> u to v
        }
        val x = crop.left + bx * crop.width()
        val y = crop.top + by * crop.height()
        return x.roundToInt() to y.roundToInt()
    }

    private fun triggerFocus(sx: Int, sy: Int) {
        bgHandler.post {
            val builder = previewBuilder ?: return@post
            val session = captureSession ?: return@post
            val area = activeArray ?: return@post
            val half = min(area.width(), area.height()) / 14
            val left = (sx - half).coerceIn(area.left, area.right - 2 * half)
            val top = (sy - half).coerceIn(area.top, area.bottom - 2 * half)
            val region = arrayOf(
                MeteringRectangle(left, top, 2 * half, 2 * half, MeteringRectangle.METERING_WEIGHT_MAX)
            )
            try {
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, region)
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, region)
                session.setRepeatingRequest(builder.build(), null, bgHandler)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                session.capture(builder.build(), null, bgHandler)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
            } catch (e: Exception) {
                return@post
            }
        }
        binding.glPreview.postDelayed({ bgHandler.post { resetContinuousFocus() } }, 3000)
    }

    private fun resetContinuousFocus() {
        val builder = previewBuilder ?: return
        val session = captureSession ?: return
        val none = arrayOf(MeteringRectangle(0, 0, 0, 0, 0))
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        builder.set(CaptureRequest.CONTROL_AF_REGIONS, none)
        builder.set(CaptureRequest.CONTROL_AE_REGIONS, none)
        try {
            session.setRepeatingRequest(builder.build(), null, bgHandler)
        } catch (e: Exception) {
            // abaikan
        }
    }

    private fun showFocusRing(x: Float, y: Float) {
        val ring = binding.focusRing
        ring.animate().cancel()
        ring.removeCallbacks(focusHide)
        ring.visibility = View.VISIBLE
        ring.alpha = 1f
        ring.x = x - dp(36)
        ring.y = y - dp(36)
        ring.scaleX = 1.35f
        ring.scaleY = 1.35f
        ring.animate().scaleX(1f).scaleY(1f).setDuration(220).start()
        ring.postDelayed(focusHide, 900)
    }

    // ---------- Foto ----------

    private fun takePicture() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val reader = imageReader ?: return
        try {
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.FLASH_MODE, flashMode())
                applyZoomTo(this, zoomRatio)
            }
            session.capture(request.build(), null, bgHandler)
        } catch (e: Exception) {
            toast("Gagal mengambil foto")
        }
    }

    private fun processImage(image: Image) {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        image.close()

        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        val oriented = applyOrientation(decoded)
        decoded.recycle()

        // Crop ke rasio pilihan (tengah), karena stream kamera memakai rasio sensor dasar
        val cropped = cropToAspect(oriented, renderer.photoAspect())
        val mutable = cropped.copy(Bitmap.Config.ARGB_8888, true)
        if (cropped !== oriented) cropped.recycle()
        oriented.recycle()

        // Filter warna dan penajaman zoom diproses di C++ (native), urutannya sama dengan preview & video
        NativeFilter.processStill(
            mutable,
            renderer.filterMode,
            1.0f,
            // Penajaman foto dibuat lebih ringan agar noise tidak ikut menonjol
            CameraRenderer.zoomSharpen(renderer.zoom) * 0.5f
        )

        val uri = saveBitmap(mutable)
        mutable.recycle()
        if (uri != null) runOnUiThread { loadMedia() }
    }

    private fun applyOrientation(src: Bitmap): Bitmap {
        val matrix = Matrix().apply {
            postRotate(
                CameraRenderer.totalRotation(sensorOrientation, renderer.displayDegrees, isFrontCamera).toFloat()
            )
            if (isFrontCamera) postScale(-1f, 1f)
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    }

    /** Crop tengah ke rasio tujuan. Mengembalikan sumber bila rasionya sudah sama. */
    private fun cropToAspect(src: Bitmap, aspect: Float): Bitmap {
        val w = src.width
        val h = src.height
        val srcAspect = w.toFloat() / h
        if (abs(srcAspect - aspect) < 0.002f) return src
        return if (srcAspect > aspect) {
            val nw = (h * aspect).roundToInt().coerceIn(1, w)
            Bitmap.createBitmap(src, (w - nw) / 2, 0, nw, h)
        } else {
            val nh = (w / aspect).roundToInt().coerceIn(1, h)
            Bitmap.createBitmap(src, 0, (h - nh) / 2, w, nh)
        }
    }

    private fun saveBitmap(bitmap: Bitmap): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "SallyCam_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SallyCam")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null

        return try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            toast("Tersimpan di Pictures/SallyCam")
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            toast("Gagal menyimpan foto")
            null
        }
    }

    // ---------- Video ----------

    private fun toggleRecording() {
        if (recording) stopVideo() else startVideo()
    }

    /** Ukuran video: sisi pendek 1080, arah mengikuti orientasi konten. */
    private fun videoSize(): Pair<Int, Int> {
        val ratio = aspectOption.ratio
        var long = (1080 * ratio).roundToInt()
        if (long % 2 != 0) long += 1
        return if (renderer.isContentPortrait()) 1080 to long else long to 1080
    }

    private fun startVideo() {
        if (cameraDevice == null || captureSession == null) {
            showMessage("Kamera belum siap", "Tunggu sebentar sampai preview muncul, lalu coba lagi.")
            return
        }
        val withAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        val (vw, vh) = videoSize()
        val rec = VideoRecorder(this)
        val recSurface = rec.prepare(vw, vh, withAudio, 12_000_000)
        if (recSurface == null) {
            showMessage("Gagal menyiapkan perekam", "Periksa ruang penyimpanan dan coba lagi.")
            return
        }
        try {
            rec.start()
        } catch (e: Exception) {
            rec.cancel()
            showMessage("Gagal mulai merekam", e.message ?: "Perekam tidak bisa dijalankan.")
            return
        }
        videoRecorder = rec
        recording = true
        recordStartMs = SystemClock.elapsedRealtime()
        binding.recordTimer.visibility = View.VISIBLE
        binding.recordTimer.post(timerTick)
        updateModeUi(animate = false)

        // Encoder dipasang setelah MediaRecorder berjalan. Jika gagal, rekaman dihentikan dan error ditampilkan.
        binding.glPreview.queueEvent {
            val err = renderer.startEncoder(recSurface, vw, vh)
            if (err != null) {
                runOnUiThread { if (recording) stopVideo() }
            }
        }
    }

    private fun stopVideo() {
        val latch = CountDownLatch(1)
        binding.glPreview.queueEvent {
            renderer.stopEncoder()
            latch.countDown()
        }
        latch.await(1, TimeUnit.SECONDS)

        val encErr = renderer.encoderError
        val rec = videoRecorder
        val recErr = if (rec == null) "Perekam tidak aktif" else rec.stop()
        videoRecorder = null
        recording = false
        binding.recordTimer.removeCallbacks(timerTick)
        binding.recordTimer.visibility = View.GONE
        updateModeUi(animate = false)

        val reason = encErr ?: recErr
        if (reason == null) {
            toast("Video tersimpan di Movies/SallyCam")
            loadMedia()
        } else {
            showMessage("Video gagal disimpan", reason)
        }
    }

    // ---------- Hasil di folder SallyCam & viewer ----------

    private fun loadThumb(uri: Uri, size: Int): Bitmap? =
        try {
            contentResolver.loadThumbnail(uri, Size(size, size), null)
        } catch (e: Exception) {
            null
        }

    /** Ambil semua foto & video SallyCam, terbaru di depan. */
    private fun loadMedia() {
        ioExecutor.execute {
            val items = mutableListOf<MediaItem>()
            val sources = listOf(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI to false,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI to true
            )
            for ((collection, isVideo) in sources) {
                try {
                    contentResolver.query(
                        collection,
                        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED),
                        "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
                        arrayOf("%SallyCam%"),
                        null
                    )?.use { c ->
                        while (c.moveToNext()) {
                            items.add(
                                MediaItem(ContentUris.withAppendedId(collection, c.getLong(0)), isVideo, c.getLong(1))
                            )
                        }
                    }
                } catch (e: Exception) {
                    Log.w(LOG_TAG, "Query media gagal", e)
                }
            }
            items.sortByDescending { it.dateAdded }
            runOnUiThread {
                mediaItems = items
                viewerAdapter.notifyDataSetChanged()
                refreshThumb()
            }
        }
    }

    /** Thumbnail di kanan bawah menampilkan hasil terbaru. */
    private fun refreshThumb() {
        val first = mediaItems.firstOrNull()
        if (first == null) {
            binding.btnThumb.setImageDrawable(null)
            return
        }
        ioExecutor.execute {
            val bmp = loadThumb(first.uri, 256)
            runOnUiThread {
                if (bmp != null && mediaItems.firstOrNull()?.uri == first.uri) {
                    binding.btnThumb.setImageBitmap(bmp)
                }
            }
        }
    }

    private fun openViewer(index: Int) {
        if (mediaItems.isEmpty()) {
            toast("Belum ada hasil")
            return
        }
        viewerPos = index
        binding.viewerPager.setCurrentItem(index, false)
        binding.viewer.alpha = 0f
        binding.viewer.visibility = View.VISIBLE
        binding.viewer.animate().alpha(1f).setDuration(220).start()
        binding.viewerPager.post {
            viewerAdapter.live.forEach { it.select(it.position == index) }
        }
    }

    private fun closeViewer() {
        if (binding.viewer.visibility != View.VISIBLE) return
        viewerAdapter.live.forEach { it.select(false) }
        binding.viewer.animate().alpha(0f).setDuration(200).withEndAction {
            binding.viewer.visibility = View.GONE
        }.start()
    }

    /** Adapter halaman viewer: satu halaman per hasil. */
    private inner class MediaAdapter : RecyclerView.Adapter<MediaHolder>() {
        val live = HashSet<MediaHolder>()

        override fun getItemCount(): Int = mediaItems.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MediaHolder =
            MediaHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_media, parent, false))

        override fun onBindViewHolder(holder: MediaHolder, position: Int) {
            holder.bind(mediaItems[position], position)
            live.add(holder)
        }

        override fun onViewRecycled(holder: MediaHolder) {
            holder.release()
            live.remove(holder)
        }
    }

    /** Satu halaman: foto (gambar) atau video dengan tombol putar di tengah dan slider durasi. */
    private inner class MediaHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val img: ImageView = view.findViewById(R.id.imgPhoto)
        private val video: VideoView = view.findViewById(R.id.videoView)
        private val play: ImageButton = view.findViewById(R.id.btnPlayPause)
        private val controls: View = view.findViewById(R.id.videoControls)
        private val seek: SeekBar = view.findViewById(R.id.seekBar)
        private val time: TextView = view.findViewById(R.id.timeText)
        private val ui = Handler(Looper.getMainLooper())

        private var boundUri: Uri? = null
        private var isVideo = false
        private var prepared = false
        private var wantPlay = false

        var position = -1
            private set

        private val tick = object : Runnable {
            override fun run() {
                if (video.isPlaying) {
                    seek.progress = video.currentPosition
                    updateTime()
                    ui.postDelayed(this, 200)
                }
            }
        }

        init {
            video.setOnPreparedListener { mp ->
                prepared = true
                seek.max = mp.duration.coerceAtLeast(1)
                updateTime()
                if (wantPlay) startPlayback()
            }
            video.setOnCompletionListener {
                ui.removeCallbacks(tick)
                seek.progress = seek.max
                wantPlay = false
                play.setImageResource(R.drawable.ic_play)
                updateTime()
            }
            play.setOnClickListener {
                if (video.isPlaying) {
                    pauseVideo()
                } else {
                    wantPlay = true
                    if (prepared) startPlayback()
                }
            }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser && prepared) {
                        video.seekTo(progress)
                        updateTime()
                    }
                }

                override fun onStartTrackingTouch(sb: SeekBar) {
                    ui.removeCallbacks(tick)
                }

                override fun onStopTrackingTouch(sb: SeekBar) {
                    if (video.isPlaying) ui.post(tick)
                }
            })
        }

        fun bind(item: MediaItem, pos: Int) {
            release()
            position = pos
            boundUri = item.uri
            isVideo = item.isVideo
            // Video di halaman yang sedang dibuka langsung diputar begitu siap
            wantPlay = isVideo && pos == viewerPos && binding.viewer.visibility == View.VISIBLE

            if (isVideo) {
                img.visibility = View.GONE
                video.visibility = View.VISIBLE
                play.visibility = View.VISIBLE
                controls.visibility = View.VISIBLE
                play.setImageResource(R.drawable.ic_play)
                video.setVideoURI(item.uri)
                updateTime()
            } else {
                video.visibility = View.GONE
                play.visibility = View.GONE
                controls.visibility = View.GONE
                img.visibility = View.VISIBLE
                val uri = item.uri
                ioExecutor.execute {
                    val bmp = loadThumb(uri, 1440)
                    runOnUiThread {
                        if (boundUri == uri && bmp != null) img.setImageBitmap(bmp)
                    }
                }
            }
        }

        /** Dipanggil saat halaman ini jadi halaman aktif (putar) atau tidak (jeda). */
        fun select(selected: Boolean) {
            if (selected && isVideo) {
                wantPlay = true
                if (prepared) startPlayback()
            } else {
                pauseVideo()
            }
        }

        fun release() {
            ui.removeCallbacks(tick)
            if (isVideo) video.stopPlayback()
            prepared = false
            wantPlay = false
            isVideo = false
            seek.progress = 0
            boundUri = null
            img.setImageDrawable(null)
        }

        private fun startPlayback() {
            video.start()
            play.setImageResource(R.drawable.ic_pause)
            ui.removeCallbacks(tick)
            ui.post(tick)
        }

        private fun pauseVideo() {
            wantPlay = false
            if (video.isPlaying) video.pause()
            ui.removeCallbacks(tick)
            play.setImageResource(R.drawable.ic_play)
        }

        private fun updateTime() {
            time.text = "${fmtMs(video.currentPosition)} / ${fmtMs(video.duration.coerceAtLeast(0))}"
        }
    }

    // ---------- Util ----------

    private fun fmtMs(ms: Int): String {
        val s = ms / 1000
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    /** Hitung ulang area blur toolbar & dialog untuk renderer. */
    private fun updateBlurRegions() {
        val glLoc = IntArray(2)
        binding.glPreview.getLocationInWindow(glLoc)
        val glHeight = binding.glPreview.height.toFloat()
        val out = mutableListOf<BlurRegion>()

        // radius null = pill (setengah tinggi/lebar terkecil); radius 0 = persegi
        fun add(v: View, radius: Float? = null, tint: FloatArray = tintBar) {
            if (!v.isShown || v.width <= 0 || v.height <= 0) return
            val loc = IntArray(2)
            v.getLocationInWindow(loc)
            val left = (loc[0] - glLoc[0]).toFloat()
            val top = (loc[1] - glLoc[1]).toFloat()
            val right = left + v.width
            val bottom = top + v.height
            out.add(
                BlurRegion(
                    left = left,
                    bottom = glHeight - bottom,
                    right = right,
                    top = glHeight - top,
                    cornerRadius = radius ?: (min(v.width, v.height) / 2f),
                    tint = tint
                )
            )
        }

        // Toolbar atas & mode/zoom (pill), toolbar bawah full width (persegi)
        add(binding.topBar)
        add(binding.modeRow)
        add(binding.zoomList)
        add(binding.bottomBar, 0f, tintBar)
        add(binding.toastView)

        // Dialog: kartu persegi membulat
        add(binding.dialogCard, dp(26).toFloat(), tintDialog)
        for (row in optionRows) {
            val selected = row.tag == true
            add(row, dp(14).toFloat(), if (selected) tintSelected else tintOption)
        }
        add(binding.customW, dp(12).toFloat(), tintField)
        add(binding.customH, dp(12).toFloat(), tintField)
        add(binding.customApply, null, tintAccent)
        add(binding.dialogButton, null, tintAccent)

        renderer.regions = out
        binding.glPreview.requestRender()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
}
