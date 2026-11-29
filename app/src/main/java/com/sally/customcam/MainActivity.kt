package com.sally.customcam

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.media.Image
import android.media.ImageReader
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sally.blurkit.BlurRegion
import com.sally.customcam.databinding.ActivityMainBinding
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private enum class Mode { PHOTO, VIDEO }

    private lateinit var binding: ActivityMainBinding
    private lateinit var renderer: CameraRenderer
    private lateinit var cameraManager: CameraManager

    private var previewSurface: Surface? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null

    private var sensorOrientation = 90
    private var activeArray: Rect? = null
    private var cropRect: Rect? = null
    private var previewAspect = 4f / 3f
    private var maxZoom = 1f
    private var zoomRatio = 1f
    private var zoomAnimator: ValueAnimator? = null

    private var isFrontCamera = false
    private var torchOn = false
    private var aspectIndex = 0
    private var mode = Mode.PHOTO
    private var recording = false
    private var videoRecorder: VideoRecorder? = null
    private var recordStartMs = 0L

    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler

    /** Rasio lebar/tinggi (landscape) dan labelnya. */
    private val aspects = listOf(4f / 3f to "4:3", 16f / 9f to "16:9", 1f to "1:1")
    private val zoomPresets = listOf(1f, 2f, 3f, 5f, 10f)
    private val filterNames = arrayOf("None", "Grayscale", "Warm", "Contrast")

    private val scaleDetector by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                zoomAnimator?.cancel()
                applyZoom(zoomRatio * detector.scaleFactor)
                return true
            }
        })
    }

    private val gestureDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                setZoomAnimated(1f)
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
                toast("Izin kamera ditolak")
                finish()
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

    private val resetFocusRunnable = Runnable { resetContinuousFocus() }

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
        binding.btnBokeh.setOnClickListener { toggleBokeh() }
        binding.btnAspect.setOnClickListener { showAspectMenu(it) }
        binding.modePhoto.setOnClickListener { setMode(Mode.PHOTO) }
        binding.modeVideo.setOnClickListener { setMode(Mode.VIDEO) }

        updateModeUi()
        updateDisplayRotation()

        val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBlurRegions() }
        binding.topBar.addOnLayoutChangeListener(relayout)
        binding.modeRow.addOnLayoutChangeListener(relayout)
        binding.zoomList.addOnLayoutChangeListener(relayout)
        binding.bottomBar.addOnLayoutChangeListener(relayout)
        binding.glPreview.addOnLayoutChangeListener(relayout)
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

    // ---------- Lifecycle helpers ----------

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

    // ---------- Camera setup ----------

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        val id = pickCameraId(isFrontCamera) ?: run {
            toast("Kamera tidak ditemukan")
            return
        }
        val chars = cameraManager.getCameraCharacteristics(id)
        sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        activeArray = chars.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        maxZoom = min(chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f, 8f)

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
        val ratio = aspects[aspectIndex].first
        val previewSize = pickSize(
            map.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray(), ratio, 1920
        ) ?: Size(1280, 720)
        val captureSize = pickSize(
            map.getOutputSizes(ImageFormat.JPEG) ?: emptyArray(), ratio, null
        ) ?: return

        previewAspect = previewSize.width.toFloat() / previewSize.height
        renderer.configure(previewSize.width, previewSize.height, sensorOrientation, isFrontCamera)

        imageReader?.close()
        imageReader = ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ reader ->
                reader.acquireLatestImage()?.let { processImage(it) }
            }, bgHandler)
        }

        zoomRatio = 1f
        cropRect = computeCrop(1f)
        buildZoomChips()

        try {
            cameraManager.openCamera(id, stateCallback, bgHandler)
        } catch (e: Exception) {
            toast("Gagal membuka kamera")
        }
    }

    private fun restartCamera() {
        closeCamera()
        binding.glPreview.postDelayed({ startIfReady() }, 150)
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
                // Autofokus kontinu sebagai default
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.FLASH_MODE, flashMode())
                cropRect?.let { set(CaptureRequest.SCALER_CROP_REGION, it) }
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
                        toast("Gagal konfigurasi kamera")
                    }
                },
                bgHandler
            )
        } catch (e: CameraAccessException) {
            toast("Akses kamera gagal")
        }
    }

    private fun closeCamera() {
        zoomAnimator?.cancel()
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

    // ---------- Zoom ----------

    /** Crop sensor dengan rasio sama dengan preview, sehingga tidak gepeng. */
    private fun computeCrop(zoom: Float): Rect? {
        val area = activeArray ?: return null
        val maxW = area.width() / zoom
        val maxH = area.height() / zoom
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

    private fun applyZoom(z: Float) {
        zoomRatio = z.coerceIn(1f, maxZoom)
        cropRect = computeCrop(zoomRatio) ?: cropRect
        val builder = previewBuilder
        val session = captureSession
        if (builder != null && session != null) {
            cropRect?.let { builder.set(CaptureRequest.SCALER_CROP_REGION, it) }
            try {
                session.setRepeatingRequest(builder.build(), null, bgHandler)
            } catch (e: Exception) {
                // sesi sedang ditutup, abaikan
            }
        }
        updateZoomChips()
    }

    /** Zoom halus ke target dengan animasi (dipakai untuk chip dan double-tap). */
    private fun setZoomAnimated(target: Float, durationMs: Long = 260L) {
        zoomAnimator?.cancel()
        zoomAnimator = ValueAnimator.ofFloat(zoomRatio, target.coerceIn(1f, maxZoom)).apply {
            this.duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { applyZoom(it.animatedValue as Float) }
            start()
        }
    }

    private fun buildZoomChips() {
        binding.zoomList.removeAllViews()
        zoomPresets.filter { it <= maxZoom + 0.01f }.forEach { preset ->
            val chip = TextView(this).apply {
                text = "${preset.toInt()}x"
                textSize = 14f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                tag = preset
                setOnClickListener { setZoomAnimated(preset) }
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
            val selected = abs(zoomRatio - preset) < 0.1f
            chip.setTextColor(if (selected) Color.parseColor("#FFD60A") else Color.argb(190, 255, 255, 255))
            chip.setTypeface(chip.typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    // ---------- Kontrol ----------

    private fun switchCamera() {
        if (recording) return
        isFrontCamera = !isFrontCamera
        torchOn = false
        binding.btnTorch.setImageResource(R.drawable.ic_flash_off)
        closeCamera()
        binding.glPreview.postDelayed({ startIfReady() }, 300)
    }

    private fun toggleTorch() {
        torchOn = !torchOn
        binding.btnTorch.setImageResource(if (torchOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off)
        val builder = previewBuilder ?: return
        val session = captureSession ?: return
        builder.set(CaptureRequest.FLASH_MODE, flashMode())
        try {
            session.setRepeatingRequest(builder.build(), null, bgHandler)
        } catch (e: Exception) {
            torchOn = false
            binding.btnTorch.setImageResource(R.drawable.ic_flash_off)
            toast("Flash tidak didukung")
        }
    }

    private fun cycleFilter() {
        renderer.filterMode = (renderer.filterMode + 1) % filterNames.size
        toast("Filter: ${filterNames[renderer.filterMode]}")
    }

    private fun toggleBokeh() {
        renderer.bokehEnabled = !renderer.bokehEnabled
        binding.btnBokeh.alpha = if (renderer.bokehEnabled) 1f else 0.5f
        toast(if (renderer.bokehEnabled) "Bokeh aktif" else "Bokeh nonaktif")
        binding.glPreview.requestRender()
    }

    private fun showAspectMenu(anchor: View) {
        if (recording) {
            toast("Tidak bisa mengubah rasio saat merekam")
            return
        }
        PopupMenu(this, anchor).apply {
            aspects.forEachIndexed { i, pair -> menu.add(0, i, i, pair.second) }
            menu.setGroupCheckable(0, true, true)
            menu.findItem(aspectIndex)?.isChecked = true
            setOnMenuItemClickListener { item ->
                if (item.itemId != aspectIndex) {
                    aspectIndex = item.itemId
                    restartCamera()
                }
                true
            }
            show()
        }
    }

    private fun setMode(m: Mode) {
        if (recording || mode == m) return
        mode = m
        updateModeUi()
    }

    private fun updateModeUi() {
        val yellow = Color.parseColor("#FFD60A")
        val dim = Color.argb(179, 255, 255, 255)
        binding.modePhoto.setTextColor(if (mode == Mode.PHOTO) yellow else dim)
        binding.modeVideo.setTextColor(if (mode == Mode.VIDEO) yellow else dim)
        binding.btnShutter.setImageResource(
            when {
                recording -> R.drawable.ic_stop
                mode == Mode.VIDEO -> R.drawable.ic_record
                else -> R.drawable.ic_shutter
            }
        )
        binding.btnSwitch.isEnabled = !recording
        binding.btnAspect.isEnabled = !recording
        binding.modePhoto.isEnabled = !recording
        binding.modeVideo.isEnabled = !recording
    }

    // ---------- Autofokus ----------

    /** Sentuh layar: fokus dan exposure di titik itu, plus titik fokus untuk bokeh. */
    private fun focusAt(x: Float, y: Float) {
        val fit = renderer.lastFit
        val glHeight = binding.glPreview.height
        val top = glHeight - (fit[1] + fit[3])
        val u = (x - fit[0]) / fit[2]
        val v = (y - top) / fit[3]
        if (u !in 0f..1f || v !in 0f..1f) return

        renderer.setFocus(u, v)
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
        val builder = previewBuilder ?: return
        val session = captureSession ?: return
        val area = activeArray ?: return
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
            return
        }
        binding.glPreview.removeCallbacks(resetFocusRunnable)
        binding.glPreview.postDelayed(resetFocusRunnable, 3000)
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
                cropRect?.let { set(CaptureRequest.SCALER_CROP_REGION, it) }
            }
            session.capture(request.build(), null, bgHandler)
        } catch (e: Exception) {
            toast("Gagal mengambil foto")
        }
    }

    // ---------- Video ----------

    private fun toggleRecording() {
        if (recording) stopVideo() else startVideo()
    }

    /** Ukuran video: sisi pendek 1080, arah mengikuti orientasi konten. */
    private fun videoSize(): Pair<Int, Int> {
        val ratio = aspects[aspectIndex].first
        val short = 1080
        var long = (short * ratio).roundToInt()
        if (long % 2 != 0) long += 1
        return if (renderer.isContentPortrait()) short to long else long to short
    }

    private fun startVideo() {
        if (cameraDevice == null || captureSession == null) {
            toast("Kamera belum siap")
            return
        }
        val (vw, vh) = videoSize()
        val withAudio = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

        val rec = VideoRecorder(this)
        val surface = rec.prepare(vw, vh, withAudio)
        if (surface == null) {
            toast("Gagal menyiapkan perekam")
            return
        }
        try {
            rec.start()
        } catch (e: Exception) {
            rec.cancel()
            toast("Gagal mulai merekam")
            return
        }
        videoRecorder = rec
        // Encoder baru dipasang setelah MediaRecorder berjalan, agar buffer tidak macet
        binding.glPreview.queueEvent { renderer.startEncoder(surface, vw, vh) }

        recording = true
        recordStartMs = SystemClock.elapsedRealtime()
        binding.recordTimer.visibility = View.VISIBLE
        binding.recordTimer.post(timerTick)
        updateModeUi()
    }

    private fun stopVideo() {
        val latch = CountDownLatch(1)
        binding.glPreview.queueEvent {
            renderer.stopEncoder()
            latch.countDown()
        }
        latch.await(1, TimeUnit.SECONDS)

        val saved = videoRecorder?.stop() ?: false
        videoRecorder = null
        recording = false
        binding.recordTimer.removeCallbacks(timerTick)
        binding.recordTimer.visibility = View.GONE
        updateModeUi()
        toast(if (saved) "Video tersimpan di Movies/SallyCam" else "Video gagal disimpan")
    }

    // ---------- Blur toolbar ----------

    private fun updateBlurRegions() {
        val glLoc = IntArray(2)
        binding.glPreview.getLocationInWindow(glLoc)
        val glHeight = binding.glPreview.height.toFloat()

        renderer.regions = listOf(binding.topBar, binding.modeRow, binding.zoomList, binding.bottomBar)
            .filter { it.width > 0 && it.height > 0 }
            .map { v ->
                val loc = IntArray(2)
                v.getLocationInWindow(loc)
                val left = (loc[0] - glLoc[0]).toFloat()
                val top = (loc[1] - glLoc[1]).toFloat()
                val right = left + v.width
                val bottom = top + v.height
                BlurRegion(
                    left = left,
                    bottom = glHeight - bottom,
                    right = right,
                    top = glHeight - top,
                    cornerRadius = min(v.width, v.height) / 2f
                )
            }
        binding.glPreview.requestRender()
    }

    // ---------- Pemrosesan foto ----------

    private fun processImage(image: Image) {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        image.close()

        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        val oriented = applyOrientation(decoded)
        decoded.recycle()

        val mutable = oriented.copy(Bitmap.Config.ARGB_8888, true)
        oriented.recycle()

        // Filter foto diproses di C++ (native)
        NativeFilter.applyFilter(mutable, renderer.filterMode, 1.0f)

        saveBitmap(mutable)
        mutable.recycle()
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

    private fun saveBitmap(bitmap: Bitmap) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "SallyCam_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SallyCam")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return

        try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            toast("Tersimpan di Pictures/SallyCam")
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            toast("Gagal menyimpan foto")
        }
    }

    private fun toast(msg: String) = runOnUiThread {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()
}
