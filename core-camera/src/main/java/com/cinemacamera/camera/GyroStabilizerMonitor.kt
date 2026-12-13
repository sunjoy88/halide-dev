package com.cinemacamera.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import com.cinemacamera.domain.StabilizationMode

/**
 * Lightweight hardware gyroscope monitor active only while the camera stream is running.
 * Drives motion-adaptive Auto-AE, lucky-frame shake scoring, burst alignment seeding,
 * and real-time GPU gyro EIS for RAW16 video—automatically unregistered on background/stop.
 */
class GyroStabilizerMonitor(
    private val context: Context,
    private val onMotionStateChanged: (MotionState) -> Unit,
) : SensorEventListener {

    private val sensorManager: SensorManager by lazy {
        context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    }

    private val tracker = GyroStabilizerPolicy.Tracker()
    private val lifecycleLock = Any()
    private var thread: HandlerThread? = null
    @Volatile private var running = false

    fun configure(
        mode: StabilizationMode,
        focalLengthMm: Float,
        sensorWidthMm: Float,
        sensorHeightMm: Float,
    ) {
        tracker.configure(mode, focalLengthMm, sensorWidthMm, sensorHeightMm)
    }

    fun start() = synchronized(lifecycleLock) {
        if (running) return
        val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        tracker.reset()
        val ht = HandlerThread("gyro-stab").apply { start() }
        thread = ht
        val handler = Handler(ht.looper)
        val ok = runCatching {
            sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME, handler)
        }.getOrDefault(false)
        if (ok) {
            running = true
        } else {
            ht.quitSafely()
            thread = null
        }
    }

    fun stop() = synchronized(lifecycleLock) {
        if (!running) return
        running = false
        runCatching { sensorManager.unregisterListener(this) }
        val ht = thread
        thread = null
        ht?.quitSafely()
        tracker.reset()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_GYROSCOPE) return
        val changed = tracker.onGyroSample(
            tsNs = event.timestamp,
            wx = event.values[0],
            wy = event.values[1],
            wz = event.values[2],
        )
        if (changed != null) {
            onMotionStateChanged(changed)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    fun motionState(): MotionState = tracker.motionState()

    fun currentTransform(cropScale: Float, activeBoost: Boolean): StabilizationTransform =
        tracker.currentTransform(cropScale, activeBoost)

    fun shakeScoreForWindow(frameTsNs: Long, exposureNs: Long): Float =
        tracker.shakeScoreForWindow(frameTsNs, exposureNs)

    fun relativeUvShift(fromTsNs: Long, toTsNs: Long): Pair<Float, Float> =
        tracker.relativeUvShift(fromTsNs, toTsNs)
}
