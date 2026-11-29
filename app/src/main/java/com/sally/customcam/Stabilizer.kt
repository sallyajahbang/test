package com.sally.customcam

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Stabilizer video berbasis giroskop.
 * Kecepatan sudut diintegrasi menjadi orientasi HP. Selisih antara orientasi asli
 * dan lintasan halusnya adalah getaran yang dikompensasi di renderer.
 */
class Stabilizer(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyro: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    val available: Boolean get() = gyro != null

    private val lock = Any()
    private var lastNs = 0L
    private var running = false

    // Orientasi hasil integrasi (rad), dengan peluruhan kecil agar drift tidak menumpuk
    private var pitch = 0f
    private var yaw = 0f
    private var roll = 0f

    // Lintasan halus (low-pass) dari orientasi di atas
    private var sPitch = 0f
    private var sYaw = 0f
    private var sRoll = 0f

    fun start() {
        if (running || gyro == null) return
        running = true
        sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!running) return
        running = false
        sensorManager.unregisterListener(this)
        synchronized(lock) { lastNs = 0L }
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
            pitch = pitch * LEAK + event.values[0] * dt
            yaw = yaw * LEAK + event.values[1] * dt
            roll = roll * LEAK + event.values[2] * dt
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    /**
     * Koreksi untuk frame ini: [geser X, geser Y, roll] dalam radian.
     * Dipanggil sekali per frame video dari GL thread.
     */
    fun correction(): FloatArray = synchronized(lock) {
        sPitch += (pitch - sPitch) * SMOOTH
        sYaw += (yaw - sYaw) * SMOOTH
        sRoll += (roll - sRoll) * SMOOTH
        floatArrayOf(
            (sYaw - yaw) * STAB_SIGN,
            (sPitch - pitch) * STAB_SIGN,
            (sRoll - roll) * STAB_SIGN
        )
    }

    companion object {
        /** Peluruhan per sampel (sekitar 200 Hz), menjaga drift tetap kecil. */
        private const val LEAK = 0.9995f

        /** Seberapa cepat lintasan halus mengikuti gerakan (per frame video). */
        private const val SMOOTH = 0.08f

        /** Ubah ke -1f jika arah stabilisasi terbalik di perangkat. */
        const val STAB_SIGN = 1f
    }
}
