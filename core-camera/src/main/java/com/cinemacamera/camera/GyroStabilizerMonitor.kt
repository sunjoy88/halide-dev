package com.cinemacamera.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.cinemacamera.domain.StabilizationMode

/**
 * High-rate hardware gyroscope monitor (`SENSOR_DELAY_FASTEST`, 200–400 Hz) active only while
 * the camera stream is running. Drives frame-locked 17-row rolling-shutter EIS meshes,
 * OIS telemetry fusion, motion-adaptive Auto-AE, lucky-frame shake scoring, and MCTF deltas.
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
    @Volatile private var cameraUsesRealtimeClock = true

    fun configure(
        mode: StabilizationMode,
        focalLengthMm: Float,
        sensorWidthMm: Float,
        sensorHeightMm: Float,
        sensorOrientationDeg: Int = 90,
        isFrontFacing: Boolean = false,
        sensorAspect: Float = 4f / 3f,
        cameraUsesRealtimeClock: Boolean = true,
    ) {
        this.cameraUsesRealtimeClock = cameraUsesRealtimeClock
        tracker.configure(
            stabilizationMode = mode,
            focalLengthMm = focalLengthMm,
            sensorWidthMm = sensorWidthMm,
            sensorHeightMm = sensorHeightMm,
            sensorOrientationDeg = sensorOrientationDeg,
            isFrontFacing = isFrontFacing,
            sensorAspect = sensorAspect,
        )
    }

    fun start() = synchronized(lifecycleLock) {
        if (running) return
        val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) ?: return
        tracker.reset()
        val ht = HandlerThread("gyro-stab").apply { start() }
        thread = ht
        val handler = Handler(ht.looper)
        val ok = runCatching {
            // Request maximum hardware gyro rate (200-400 Hz) for crisp rolling-shutter row interpolation.
            sensorManager.registerListener(this, gyro, SensorManager.SENSOR_DELAY_FASTEST, handler)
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

    /**
     * Aligns a Camera2 frame or OIS timestamp into Android SensorEvent's `CLOCK_BOOTTIME`
     * (`elapsedRealtimeNanos`) domain when the camera reports `TIMESTAMP_SOURCE_UNKNOWN`
     * (`CLOCK_MONOTONIC` / `System.nanoTime()`).
     */
    fun alignCameraTimestampToGyroNs(cameraTsNs: Long): Long {
        if (cameraUsesRealtimeClock || cameraTsNs <= 0L) return cameraTsNs
        val offsetNs = SystemClock.elapsedRealtimeNanos() - System.nanoTime()
        return cameraTsNs + offsetNs
    }

    fun addOisSamples(samples: List<OisUvSample>) {
        if (samples.isEmpty()) return
        val aligned = if (cameraUsesRealtimeClock) {
            samples
        } else {
            val offsetNs = SystemClock.elapsedRealtimeNanos() - System.nanoTime()
            samples.map { it.copy(timestampNs = it.timestampNs + offsetNs) }
        }
        tracker.addOisSamples(aligned)
    }

    fun motionState(): MotionState = tracker.motionState()

    fun buildMeshForFrame(
        frameStartTsNs: Long,
        prevFrameStartTsNs: Long,
        exposureNs: Long,
        rollingShutterSkewNs: Long,
        cropScale: Float,
        activeBoost: Boolean,
        oisActive: Boolean,
    ): StabilizationMesh = tracker.buildMeshForFrame(
        frameStartTsNs = alignCameraTimestampToGyroNs(frameStartTsNs),
        prevFrameStartTsNs = if (prevFrameStartTsNs > 0L) alignCameraTimestampToGyroNs(prevFrameStartTsNs) else 0L,
        exposureNs = exposureNs,
        rollingShutterSkewNs = rollingShutterSkewNs,
        cropScale = cropScale,
        activeBoost = activeBoost,
        oisActive = oisActive,
    )

    fun currentTransform(cropScale: Float, activeBoost: Boolean): StabilizationTransform =
        tracker.currentTransform(cropScale, activeBoost)

    fun shakeScoreForWindow(frameTsNs: Long, exposureNs: Long): Float =
        tracker.shakeScoreForWindow(alignCameraTimestampToGyroNs(frameTsNs), exposureNs)

    fun relativeUvShift(fromTsNs: Long, toTsNs: Long): Pair<Float, Float> =
        tracker.relativeUvShift(
            alignCameraTimestampToGyroNs(fromTsNs),
            alignCameraTimestampToGyroNs(toTsNs),
        )
}
