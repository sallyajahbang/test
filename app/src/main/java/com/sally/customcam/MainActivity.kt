package com.sally.customcam

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.sally.customcam.databinding.ActivityMainBinding
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var cameraManager: CameraManager

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var imageReader: ImageReader? = null
    private var previewSize: Size? = null
    private var sensorOrientation = 0

    @Volatile private var isFrontCamera = false
    @Volatile private var torchOn = false
    @Volatile private var filterMode = NativeFilter.MODE_NONE

    private val filterNames = arrayOf("None", "Grayscale", "Warm", "Contrast")

    private lateinit var bgThread: HandlerThread
    private lateinit var bgHandler: Handler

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

        binding.textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = startIfReady()
            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
        }

        binding.btnShutter.setOnClickListener { takePicture() }
        binding.btnSwitch.setOnClickListener { switchCamera() }
        binding.btnTorch.setOnClickListener { toggleTorch() }
        binding.btnFilter.setOnClickListener { cycleFilter() }
    }

    override fun onResume() {
        super.onResume()
        startBackgroundThread()
        if (!hasCameraPermission()) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            startIfReady()
        }
    }

    override fun onPause() {
        closeCamera()
        stopBackgroundThread()
        super.onPause()
    }

    // ---------- Lifecycle helpers ----------

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun startIfReady() {
        if (binding.textureView.isAvailable && cameraDevice == null && hasCameraPermission()) {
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
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return

        val captureSize = map.getOutputSizes(ImageFormat.JPEG)
            .maxByOrNull { it.width.toLong() * it.height } ?: return

        val aspect = captureSize.width.toFloat() / captureSize.height
        val previewChoices = map.getOutputSizes(SurfaceTexture::class.java).orEmpty()
        previewSize = previewChoices
            .filter { abs(it.width.toFloat() / it.height - aspect) < 0.05f && it.width <= 1920 }
            .maxByOrNull { it.width.toLong() * it.height }
            ?: previewChoices.firstOrNull()
                    ?: Size(1280, 720)

        imageReader?.close()
        imageReader = ImageReader.newInstance(captureSize.width, captureSize.height, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ reader ->
                reader.acquireLatestImage()?.let { processImage(it) }
            }, bgHandler)
        }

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
            runOnUiThread { toast("Error kamera: $error") }
        }
    }

    private fun createPreviewSession() {
        val camera = cameraDevice ?: return
        val texture = binding.textureView.surfaceTexture ?: return
        val ps = previewSize ?: return
        val reader = imageReader ?: return

        texture.setDefaultBufferSize(ps.width, ps.height)
        val previewSurface = Surface(texture)

        try {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(
                    CaptureRequest.FLASH_MODE,
                    if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
                )
            }
            previewRequestBuilder = builder

            camera.createCaptureSession(
                listOf(previewSurface, reader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        try {
                            session.setRepeatingRequest(builder.build(), null, bgHandler)
                        } catch (e: Exception) {
                            runOnUiThread { toast("Gagal memulai preview") }
                        }
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        runOnUiThread { toast("Gagal konfigurasi kamera") }
                    }
                },
                bgHandler
            )
        } catch (e: CameraAccessException) {
            runOnUiThread { toast("Akses kamera gagal") }
        }
    }

    private fun closeCamera() {
        captureSession?.close()
        captureSession = null
        cameraDevice?.close()
        cameraDevice = null
        imageReader?.close()
        imageReader = null
        previewRequestBuilder = null
    }

    // ---------- Controls ----------

    private fun switchCamera() {
        isFrontCamera = !isFrontCamera
        torchOn = false
        binding.btnTorch.text = "Flash: OFF"
        closeCamera()
        binding.textureView.postDelayed({
            if (binding.textureView.isAvailable) openCamera()
        }, 300)
    }

    private fun toggleTorch() {
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        torchOn = !torchOn
        builder.set(
            CaptureRequest.FLASH_MODE,
            if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
        )
        try {
            session.setRepeatingRequest(builder.build(), null, bgHandler)
        } catch (e: Exception) {
            torchOn = !torchOn
            toast("Flash tidak didukung")
            return
        }
        binding.btnTorch.text = if (torchOn) "Flash: ON" else "Flash: OFF"
    }

    private fun cycleFilter() {
        filterMode = (filterMode + 1) % filterNames.size
        binding.btnFilter.text = "Filter: ${filterNames[filterMode]}"
    }

    private fun takePicture() {
        val camera = cameraDevice ?: return
        val session = captureSession ?: return
        val reader = imageReader ?: return
        try {
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(reader.surface)
                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }
            session.capture(request.build(), null, bgHandler)
        } catch (e: Exception) {
            toast("Gagal mengambil foto")
        }
    }

    // ---------- Image processing ----------

    private fun processImage(image: Image) {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
        image.close()

        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return

        // Rotasi sesuai orientasi sensor (+ mirror untuk kamera depan)
        val oriented = applyOrientation(decoded)
        decoded.recycle()

        val mutable = oriented.copy(Bitmap.Config.ARGB_8888, true)
        oriented.recycle()

        // Filter diproses di C++ (native)
        NativeFilter.applyFilter(mutable, filterMode, 1.0f)

        saveBitmap(mutable)
        mutable.recycle()
    }

    private fun applyOrientation(src: Bitmap): Bitmap {
        val matrix = Matrix().apply {
            postRotate(sensorOrientation.toFloat())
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
            runOnUiThread { toast("Tersimpan di Pictures/SallyCam") }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            runOnUiThread { toast("Gagal menyimpan foto") }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
