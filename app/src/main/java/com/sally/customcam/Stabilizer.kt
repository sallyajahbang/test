package com.sally.customcam

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Stabilizer berbasis giroskop, dipakai di preview maupun video.
 *
 * Kecepatan sudut diintegrasi menjadi orientasi perangkat (tanpa peluruhan).
 * Lintasan halus (low-pass, berbasis waktu) mengikuti orientasi itu.
 * Selisih lintasan halus dan orientasi asli adalah getaran yang dikoreksi.
 * Drift bias gyro yang lambat ikut terbawa lintasan halus, jadi tidak
 * menghasilkan pergeseran gambar yang terus menumpuk.
 */
class Stabilizer(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyro: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    val available: Boolean get() = gyro != null

    private val lock = Any()
    private var lastNs = 0L
    private var running = false

    // Orientasi hasil integrasi gyro (rad) terhadap sumbu perangkat
    private var pitch = 0f // sumbu X perangkat
    private var yaw = 0f   // sumbu Y perangkat
    private var roll = 0f  // sumbu Z perangkat (normal layar)

    // Lintasan halus dari orientasi di atas (rad)
    private var sPitch = 0f
    private var sYaw = 0f
    private var sRoll = 0f

    fun start() {
        if (running || gyro == null) return
        running = true
        sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME)
    }

    /** Hentikan dan reset semua state, supaya sesi berikutnya mulai dari nol. */
    fun stop() {
        if (!running) return
        running = false
        sensorManager.unregisterListener(this)
        synchronized(lock) {
            lastNs = 0L
            pitch = 0f; yaw = 0f; roll = 0f
            sPitch = 0f; sYaw = 0f; sRoll = 0f
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        synchronized(lock) {
            if (lastNs == 0L) {
                lastNs = event.timestamp
                return
            }
            val dt = (event.timestamp - lastNs) * 1e-9f
            lastNs = event.timestamp
            if (dt <= 0f || dt > 0.1f) return
            pitch += event.values[0] * dt
            yaw += event.values[1] * dt
            roll += event.values[2] * dt
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    /**
     * Koreksi untuk frame ini dalam radian, sudah di ruang konten layar:
     * [geser horizontal, geser vertikal, roll].
     *
     * @param dt jeda sejak pemanggilan sebelumnya (detik), dipakai agar kehalusan
     *           tidak bergantung pada frame rate.
     * @param displayDeg rotasi tampilan (0, 90, 180, 270) agar sumbu perangkat
     *           dipetakan ke sumbu layar yang benar, termasuk saat landscape.
     * @param mirror true untuk kamera depan (gambar dicerminkan).
     */
    fun correction(dt: Float, displayDeg: Int, mirror: Boolean): FloatArray = synchronized(lock) {
        val step = dt.coerceIn(0.001f, 0.1f)
        val alpha = 1f - exp(-step / SMOOTH_TAU)
        sPitch += (pitch - sPitch) * alpha
        sYaw += (yaw - sYaw) * alpha
        sRoll += (roll - sRoll) * alpha

        // Jaga agar nilai tidak membesar tanpa batas. Kedua nilai digeser bersama,
        // jadi selisihnya (koreksi) tidak berubah.
        if (abs(pitch) > RECENTER_LIMIT) { sPitch -= pitch; pitch = 0f }
        if (abs(yaw) > RECENTER_LIMIT) { sYaw -= yaw; yaw = 0f }
        if (abs(roll) > RECENTER_LIMIT) { sRoll -= roll; roll = 0f }

        // Selisih dalam sumbu perangkat: yaw -> horizontal, pitch -> vertikal (saat potret)
        val dYaw = sYaw - yaw
        val dPitch = sPitch - pitch
        val dRoll = sRoll - roll

        // Putar ke ruang layar sesuai rotasi tampilan
        val rad = Math.toRadians(displayDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        var x = (dYaw * c - dPitch * s) * STAB_SIGN
        val y = (dYaw * s + dPitch * c) * STAB_SIGN
        var r = dRoll * STAB_SIGN
        if (mirror) {
            x = -x
            r = -r
        }
        floatArrayOf(x, y, r)
    }

    companion object {
        /** Konstanta waktu lintasan halus (detik). Makin kecil, makin responsif tapi makin goyang. */
        private const val SMOOTH_TAU = 0.35f

        /** Batas nilai integrasi sebelum digeser kembali ke nol. */
        private const val RECENTER_LIMIT = 100f

        /** Ubah ke -1f jika arah stabilisasi terbalik di perangkat. */
        const val STAB_SIGN = 1f
    }
}
