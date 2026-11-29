package com.sally.customcam

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import android.media.Image
import android.media.ImageReader
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.Surface
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sally.blurkit.BlurRegion
import com.sally.customcam.databinding.ActivityMainBinding
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

class MainActivity : AppCompatActivity() {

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
    private var maxZoom = 1f
    private var zoomRatio = 1f
    private var isFrontCamera = false
    private var torchOn = false

    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler

    private val filterNames = arrayOf("None", "Grayscale", "Warm", "Contrast")

    private val scaleDetector by lazy {
        ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                setZoom(zoomRatio * detector.scaleFactor)
                return true
            }
        })
    }

    private val doubleTapDetector by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                setZoom(1f)
                return true
            }
        })
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startIfReady() else {
                toast("Izin kamera ditolak")
                finish()
            }
        }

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
            doubleTapDetector.onTouchEvent(event)
            true
        }

        binding.btnShutter.setOnClickListener { takePicture() }
        binding.btnSwitch.setOnClickListener { switchCamera() }
        binding.btnTorch.setOnClickListener { toggleTorch() }
        binding.btnFilter.setOnClickListener { cycleFilter() }
        binding.zoomLabel.text = "1.0x"
        updateDisplayRotation()

        val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBlurRegions() }
        binding.topBar.addOnLayoutChangeListener(relayout)
        binding.bottomBar.addOnLayoutChangeListener(relayout)
        binding.glPreview.addOnLayoutChangeListener(relayout)
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        binding.glPreview.onResume()
        if (!hasCameraPermission()) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            startIfReady()
        }
    }

    override fun onPause() {
        closeCamera()
        previewSurface = null
        binding.glPreview.onPause()
        stopBackgroundThread()
        super.onPause()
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
        val captureSize = map.getOutputSizes(ImageFormat.JPEG)
            .maxByOrNull { it.width.toLong() * it.height } ?: return

        // Preview dipilih dengan aspect ratio yang sama dengan foto
        val aspect = captureSize.width.toFloat() / captureSize.height
        val previewChoices: Array<Size> = map.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
        val previewSize = previewChoices
            .filter { abs(it.width.toFloat() / it.height - aspect) < 0.05f && it.width <= 1920 }
            .maxByOrNull { it.width.toLong() * it.height }
            ?: previewChoices.firstOrNull()
            ?: Size(1280, 720)

        renderer.configure(previewSize.width, previewSize.height, sensorOrientation, isFrontCamera)

        imageReader?.close()
        imageReader = ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ reader ->
                reader.acquireLatestImage()?.let { processImage(it) }
            }, bgHandler)
        }

        // Reset zoom setiap kamera dibuka ulang
        zoomRatio = 1f
        cropRect = activeArray
        binding.zoomLabel.text = "1.0x"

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

    // ---------- Controls ----------

    private fun switchCamera() {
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

    /** Zoom dengan SCALER_CROP_REGION (crop sensor), bukan scale gambar. */
    private fun setZoom(target: Float) {
        val area = activeArray ?: return
        zoomRatio = target.coerceIn(1f, maxZoom)
        val w = area.width() / zoomRatio
        val h = area.height() / zoomRatio
        val cx = area.centerX().toFloat()
        val cy = area.centerY().toFloat()
        cropRect = Rect(
            (cx - w / 2).toInt(),
            (cy - h / 2).toInt(),
            (cx + w / 2).toInt(),
            (cy + h / 2).toInt()
        )
        binding.zoomLabel.text = String.format(Locale.US, "%.1fx", zoomRatio)
        applyCropRegion()
    }

    private fun applyCropRegion() {
        val builder = previewBuilder ?: return
        val session = captureSession ?: return
        cropRect?.let { builder.set(CaptureRequest.SCALER_CROP_REGION, it) }
        try {
            session.setRepeatingRequest(builder.build(), null, bgHandler)
        } catch (e: Exception) {
            // sesi sedang ditutup, abaikan
        }
    }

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

    /** Hitung posisi toolbar dalam koordinat GL view, lalu kirim ke renderer untuk di-blur. */
    private fun updateBlurRegions() {
        val glLoc = IntArray(2)
        binding.glPreview.getLocationInWindow(glLoc)
        val glHeight = binding.glPreview.height.toFloat()

        renderer.regions = listOf(binding.topBar, binding.bottomBar).map { v ->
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
                cornerRadius = min(v.width, v.height) / 2f // sudut membulat penuh (pill)
            )
        }
        binding.glPreview.requestRender()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDisplayRotation()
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

    // ---------- Image processing ----------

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
}
