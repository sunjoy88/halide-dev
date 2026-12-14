package com.cinemacamera.camera

import com.cinemacamera.domain.StabilizationMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** Live device motion classification derived from hardware gyroscope telemetry. */
enum class MotionState {
    /** Held steady or braced; safe for OIS-backed slower shutters and low ISO. */
    STEADY,
    /** Walking / gentle panning; prefer brisker handheld shutter cadence. */
    HANDHELD,
    /** Moving vehicle / high vibration / sharp bumps; prioritize anti-blur shutter. */
    VEHICLE,
}

/** Clamped GPU vertex-stage stabilization transform guaranteed to stay inside [0..1] UV bounds. */
data class StabilizationTransform(
    val shiftX: Float = 0f,
    val shiftY: Float = 0f,
    val rollRad: Float = 0f,
    val cropScale: Float = 1f,
) {
    companion object {
        val IDENTITY = StabilizationTransform(0f, 0f, 0f, 1f)
    }
}

/**
 * Hardware OIS lens displacement sample reported by Camera2 `STATISTICS_OIS_SAMPLES`
 * (converted into normalized sensor UV offsets `du, dv` relative to the active array).
 */
data class OisUvSample(
    val timestampNs: Long,
    val shiftU: Float,
    val shiftV: Float,
)

/**
 * Frame-locked 17-row rolling-shutter stabilization mesh evaluated in native sensor UV space.
 * Attached atomically to each RingBuffer frame slot so viewfinder and MP4 encoder render
 * with zero timestamp lag, exact axis orientation, and zero rolling-shutter skew.
 */
data class StabilizationMesh(
    /** Packed 17 * 4 floats: [shiftU, shiftV, rollRad, cropScale] per sensor row slice (v = 0..1). */
    val rowParams: FloatArray,
    val cropScale: Float,
    val sensorAspect: Float,
    val enabled: Boolean,
    val oisActive: Boolean,
    val hasOisTelemetry: Boolean,
    /** Sensor-space gyro UV delta since previous frame (for online OIS residual estimation & MCTF). */
    val frameGyroDu: Float,
    val frameGyroDv: Float,
) {
    companion object {
        const val ROW_COUNT = 17
        val IDENTITY = StabilizationMesh(
            rowParams = FloatArray(ROW_COUNT * 4) { idx -> if (idx % 4 == 3) 1f else 0f },
            cropScale = 1f,
            sensorAspect = 4f / 3f,
            enabled = false,
            oisActive = false,
            hasOisTelemetry = false,
            frameGyroDu = 0f,
            frameGyroDv = 0f,
        )
    }
}

/**
 * Pure, deterministic gyroscope sensor-frame mapper, critically damped trajectory smoother,
 * rolling-shutter 17-row mesh solver, aspect-aware zero-black-border UV clamper,
 * online OIS residual gain estimator, and lucky-frame anchor scorer.
 */
object GyroStabilizerPolicy {

    const val MESH_ROWS = StabilizationMesh.ROW_COUNT
    const val DEFAULT_ROLLING_SHUTTER_SKEW_NS = 12_000_000L

    private const val RMS_WINDOW_NS = 250_000_000L
    private const val ATTACK_HOLD_NS = 120_000_000L
    private const val RELEASE_HOLD_NS = 1_200_000_000L
    private const val POSE_HISTORY_WINDOW_NS = 650_000_000L

    /** Compute horizontal and vertical sensor FOV (radians) from lens focal length & sensor size. */
    fun computeFovRadians(
        focalLengthMm: Float,
        sensorWidthMm: Float,
        sensorHeightMm: Float,
    ): Pair<Float, Float> {
        if (focalLengthMm > 0.5f && sensorWidthMm > 0.5f && sensorHeightMm > 0.5f) {
            val hFov = (2.0 * atan((sensorWidthMm / (2.0 * focalLengthMm)))).toFloat().coerceIn(0.15f, 2.2f)
            val vFov = (2.0 * atan((sensorHeightMm / (2.0 * focalLengthMm)))).toFloat().coerceIn(0.12f, 1.9f)
            return hFov to vFov
        }
        return 1.15f to 0.86f
    }

    /**
     * Maps Android device-body gyroscope angular velocity `(wx, wy, wz)` (rad/s in natural
     * portrait device coordinates: +X right, +Y up, +Z out of screen) into native camera
     * sensor coordinates `(wU, wV, wZ)` matching the sensor texture axes `(u, v)` for any
     * physical `SENSOR_ORIENTATION` (`0, 90, 180, 270`) and [isFrontFacing].
     *
     * For a camera rotation error `(errU, errV, errZ)`:
     * - `shiftU = -errV / hFov`
     * - `shiftV = (+errU / vFov)` for back cameras, `(-errU / vFov)` for front cameras
     * - `rollRad = -errZ` for back cameras (`+errZ` for front cameras)
     */
    fun deviceGyroToSensorRates(
        wx: Float,
        wy: Float,
        wz: Float,
        sensorOrientationDeg: Int,
        isFrontFacing: Boolean,
    ): Triple<Float, Float, Float> {
        val orient = CaptureGeometry.normalizeQuarterTurn(sensorOrientationDeg)
        // Project device gyro onto the right-handed native sensor frame (e_u, e_v, e_cam)
        // where e_u x e_v = e_cam (-Z_dev for back cameras, +Z_dev for front cameras).
        val wu: Float
        val wv: Float
        if (!isFrontFacing) {
            when (orient) {
                0 -> {
                    wu = wx
                    wv = -wy
                }
                90 -> {
                    wu = -wy
                    wv = -wx
                }
                180 -> {
                    wu = -wx
                    wv = wy
                }
                else -> { // 270
                    wu = wy
                    wv = wx
                }
            }
        } else {
            when (orient) {
                0 -> {
                    wu = -wx
                    wv = -wy
                }
                90 -> {
                    wu = -wy
                    wv = wx
                }
                180 -> {
                    wu = wx
                    wv = wy
                }
                else -> { // 270
                    wu = wy
                    wv = -wx
                }
            }
        }
        val wzCam = if (isFrontFacing) wz else -wz
        return Triple(wu, wv, wzCam)
    }

    /**
     * Converts sensor-frame rotation error `(errU, errV, errZ)` (rad) into native sensor UV
     * stabilization shift `(shiftU, shiftV)` and aspect-corrected rigid rotation `rollRad`.
     * Valid universally for any right-handed sensor frame `(e_u, e_v, e_cam)`.
     */
    fun sensorErrorToUvWarp(
        errU: Float,
        errV: Float,
        errZ: Float,
        hFovRad: Float,
        vFovRad: Float,
        isFrontFacing: Boolean = false,
    ): Triple<Float, Float, Float> {
        @Suppress("UNUSED_VARIABLE")
        val unused = isFrontFacing
        val safeH = hFovRad.coerceAtLeast(0.15f)
        val safeV = vFovRad.coerceAtLeast(0.12f)
        val shiftU = -errV / safeH
        val shiftV = errU / safeV
        val rollRad = -errZ
        return Triple(shiftU, shiftV, rollRad)
    }

    /**
     * Strictly clamps `(shiftX, shiftY, rollRad)` with soft-knee `tanh` boundary compression
     * and exact aspect-ratio corner geometry so all four corners of the cropped, rotated quad
     * stay strictly inside `[0.002, 0.998]^2` with zero black borders and zero hard wall hits.
     */
    fun clampTransformToSafeCrop(
        shiftX: Float,
        shiftY: Float,
        rollRad: Float,
        cropScale: Float,
        maxRollRad: Float = 0.08f,
        sensorAspect: Float = 4f / 3f,
    ): StabilizationTransform {
        if (cropScale <= 1.001f) return StabilizationTransform.IDENTITY
        val aspect = sensorAspect.coerceIn(0.5f, 3.0f)
        val safeBound = 0.497f

        var r = rollRad.coerceIn(-maxRollRad, maxRollRad)
        // Ensure the aspect-corrected rotated quad fits inside the unit square before shifting.
        while (abs(r) > 1e-4f) {
            val c = abs(cos(r))
            val s = abs(sin(r))
            val halfU = (0.5f * c + (0.5f / aspect) * s) / cropScale
            val halfV = (0.5f * aspect * s + 0.5f * c) / cropScale
            if (halfU <= safeBound && halfV <= safeBound) break
            r *= 0.82f
        }
        val c = abs(cos(r))
        val s = abs(sin(r))
        val halfU = (0.5f * c + (0.5f / aspect) * s) / cropScale
        val halfV = (0.5f * aspect * s + 0.5f * c) / cropScale
        val maxShiftX = (safeBound - halfU).coerceAtLeast(0f)
        val maxShiftY = (safeBound - halfV).coerceAtLeast(0f)

        // Soft-knee tanh boundary compression glides gently near the crop margin without slamming.
        fun softClamp(v: Float, limit: Float): Float {
            if (limit <= 1e-5f) return 0f
            return (limit * tanh((v / limit).toDouble()).toFloat()).coerceIn(-limit, limit)
        }

        return StabilizationTransform(
            shiftX = softClamp(shiftX, maxShiftX),
            shiftY = softClamp(shiftY, maxShiftY),
            rollRad = r,
            cropScale = cropScale,
        )
    }

    /**
     * Online visual-inertial OIS residual gain updater.
     *
     * When hardware OIS is active without HAL `STATISTICS_OIS_SAMPLES` telemetry, compares
     * the actual observed optical frame translation `(obsDu, obsDv)` against the body-gyro
     * predicted translation `(gyroDu, gyroDv)` to estimate the exact uncancelled optical
     * residual fraction (`0.0` = OIS cancelled 100%, `1.0` = OIS saturated/inactive).
     */
    fun updateOisResidualGain(
        currentGain: Float,
        obsDu: Float,
        obsDv: Float,
        gyroDu: Float,
        gyroDv: Float,
    ): Float {
        val gyroMag = sqrt(gyroDu * gyroDu + gyroDv * gyroDv)
        // Ignore near-stationary frames where pixel quantization/noise dominates the ratio.
        if (gyroMag < 0.0025f || gyroMag > 0.08f) return currentGain.coerceIn(0.12f, 1.0f)
        // Project observed optical motion along the gyro-predicted direction.
        val projected = (obsDu * gyroDu + obsDv * gyroDv) / (gyroMag * gyroMag)
        val measured = projected.coerceIn(0.08f, 1.0f)
        // Fast attack when OIS saturates on a big bump, smooth release during steady jitter.
        val alpha = if (measured > currentGain) 0.25f else 0.12f
        return (currentGain + (measured - currentGain) * alpha).coerceIn(0.12f, 1.0f)
    }

    /**
     * Picks the calmest, sharpest anchor frame from a short shutter burst:
     * weights low angular shake (70%) and high Laplacian edge sharpness (30%).
     */
    fun selectLuckyFrameIndex(
        shakeRadPerSec: FloatArray,
        sharpnessScores: FloatArray,
    ): Int {
        val n = minOf(shakeRadPerSec.size, sharpnessScores.size)
        if (n <= 1) return 0
        val maxShake = shakeRadPerSec.maxOrNull()?.coerceAtLeast(0.05f) ?: 0.05f
        val maxSharp = sharpnessScores.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1e-4f
        var bestIdx = 0
        var bestScore = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            val calmNorm = 1f - (shakeRadPerSec[i].coerceAtLeast(0f) / maxShake).coerceIn(0f, 1f)
            val sharpNorm = (sharpnessScores[i].coerceAtLeast(0f) / maxSharp).coerceIn(0f, 1f)
            val combined = calmNorm * 0.70f + sharpNorm * 0.30f
            if (combined > bestScore) {
                bestScore = combined
                bestIdx = i
            }
        }
        return bestIdx
    }

    /**
     * Decides whether a still capture should run lucky-frame picking and/or
     * multi-frame linear HDR burst stacking based on stabilization mode and live exposure.
     */
    data class StillBurstPlan(
        val burstFrames: Int,
        val enableHdrStack: Boolean,
    )

    fun resolveStillBurstPlan(
        mode: StabilizationMode,
        iso: Int,
        exposureNs: Long,
        motionState: MotionState,
    ): StillBurstPlan {
        if (mode == StabilizationMode.OFF) {
            return StillBurstPlan(burstFrames = 1, enableHdrStack = false)
        }
        if (mode == StabilizationMode.OIS) {
            return StillBurstPlan(burstFrames = 3, enableHdrStack = false)
        }
        val isLowLight = iso >= 640 || exposureNs >= 28_000_000L
        if (!isLowLight) {
            // Bright daylight: quick 3-frame lucky-frame picker (~95ms) defeats button-tap & car bumps.
            return StillBurstPlan(
                burstFrames = if (motionState == MotionState.STEADY) 2 else 3,
                enableHdrStack = false,
            )
        }
        // Low light (AUTO or ACTIVE): 4-frame lucky-anchor + ghost-rejecting linear HDR stack (~130ms).
        return StillBurstPlan(
            burstFrames = 4,
            enableHdrStack = true,
        )
    }

    /**
     * Stateful high-rate tracker fed by live gyroscope events `(tsNs, wx, wy, wz)`.
     * Maintains a 650 ms sensor-frame pose timeline with critically damped 2nd-order smoothing
     * so every video frame can evaluate an exact 17-row rolling-shutter stabilization mesh
     * at its physical row readout timestamps with zero phase lag.
     */
    class Tracker {
        private data class PoseSample(
            val tsNs: Long,
            val wu: Float,
            val wv: Float,
            val wz: Float,
            val mag: Float,
            val errU: Float,
            val errV: Float,
            val errZ: Float,
        )

        private val lock = Any()
        private val ring = ArrayDeque<PoseSample>(320)
        private val oisRing = ArrayDeque<OisUvSample>(96)
        private var lastTsNs: Long = 0L

        // Integrated raw sensor-frame angles (rad)
        private var rawU = 0f
        private var rawV = 0f
        private var rawZ = 0f

        // Critically damped 2nd-order virtual camera trajectory (pos + vel, zero overshoot)
        private var smoothU = 0f
        private var smoothV = 0f
        private var smoothZ = 0f
        private var velU = 0f
        private var velV = 0f
        private var velZ = 0f

        private var currentMotion = MotionState.STEADY
        private var candidateMotion = MotionState.STEADY
        private var candidateSinceNs = 0L

        private var hFovRad = 1.15f
        private var vFovRad = 0.86f
        private var sensorAspect = 4f / 3f
        private var sensorOrientationDeg = 90
        private var isFrontFacing = false
        private var mode: StabilizationMode = StabilizationMode.AUTO

        fun configure(
            stabilizationMode: StabilizationMode,
            focalLengthMm: Float = 0f,
            sensorWidthMm: Float = 0f,
            sensorHeightMm: Float = 0f,
            sensorOrientationDeg: Int = 90,
            isFrontFacing: Boolean = false,
            sensorAspect: Float = 4f / 3f,
        ) = synchronized(lock) {
            val orientationChanged = this.sensorOrientationDeg != CaptureGeometry.normalizeQuarterTurn(sensorOrientationDeg) ||
                this.isFrontFacing != isFrontFacing
            mode = stabilizationMode
            val (h, v) = computeFovRadians(focalLengthMm, sensorWidthMm, sensorHeightMm)
            hFovRad = h
            vFovRad = v
            this.sensorOrientationDeg = CaptureGeometry.normalizeQuarterTurn(sensorOrientationDeg)
            this.isFrontFacing = isFrontFacing
            this.sensorAspect = if (sensorAspect > 0.2f) sensorAspect else {
                if (sensorWidthMm > 0.5f && sensorHeightMm > 0.5f) sensorWidthMm / sensorHeightMm else 4f / 3f
            }
            if (orientationChanged) {
                resetLocked()
            }
        }

        fun reset() = synchronized(lock) {
            resetLocked()
        }

        private fun resetLocked() {
            ring.clear()
            oisRing.clear()
            lastTsNs = 0L
            rawU = 0f; rawV = 0f; rawZ = 0f
            smoothU = 0f; smoothV = 0f; smoothZ = 0f
            velU = 0f; velV = 0f; velZ = 0f
            currentMotion = MotionState.STEADY
            candidateMotion = MotionState.STEADY
            candidateSinceNs = 0L
        }

        /** Ingest live Camera2 `STATISTICS_OIS_SAMPLES` converted to sensor UV offsets. */
        fun addOisSamples(samples: List<OisUvSample>) = synchronized(lock) {
            if (samples.isEmpty()) return
            for (s in samples) {
                if (!s.shiftU.isFinite() || !s.shiftV.isFinite()) continue
                if (oisRing.isNotEmpty() && s.timestampNs <= oisRing.last().timestampNs) continue
                oisRing.addLast(s)
            }
            val latest = oisRing.lastOrNull()?.timestampNs ?: return
            val cutoff = latest - POSE_HISTORY_WINDOW_NS
            while (oisRing.size > 2 && oisRing.first().timestampNs < cutoff) {
                oisRing.removeFirst()
            }
        }

        /**
         * Ingest one gyroscope sample (rad/s, monotonic CLOCK_BOOTTIME timestamp in ns).
         * Returns the new [MotionState] if a hysteresis-debounced transition occurred, else null.
         */
        fun onGyroSample(tsNs: Long, wx: Float, wy: Float, wz: Float): MotionState? = synchronized(lock) {
            val mag = sqrt(wx * wx + wy * wy + wz * wz)
            val (wu, wv, wzCam) = deviceGyroToSensorRates(
                wx = wx,
                wy = wy,
                wz = wz,
                sensorOrientationDeg = sensorOrientationDeg,
                isFrontFacing = isFrontFacing,
            )
            if (lastTsNs > 0L && tsNs > lastTsNs) {
                val dt = ((tsNs - lastTsNs) * 1e-9).toFloat().coerceIn(0f, 0.05f)
                rawU += wu * dt
                rawV += wv * dt
                rawZ += wzCam * dt

                // Critically damped 2nd-order low-pass filter (zeta = 1.0 -> zero overshoot/bounce).
                val cutoffHz = if (mode == StabilizationMode.ACTIVE) 0.30f else 0.48f
                val omega = (2.0 * PI * cutoffHz).toFloat()
                val omega2 = omega * omega
                val damp = 2.0f * omega

                val accU = omega2 * (rawU - smoothU) - damp * velU
                velU += accU * dt
                smoothU += velU * dt

                val accV = omega2 * (rawV - smoothV) - damp * velV
                velV += accV * dt
                smoothV += velV * dt

                val accZ = omega2 * (rawZ - smoothZ) - damp * velZ
                velZ += accZ * dt
                smoothZ += velZ * dt

                // Prevent unbounded float growth on multi-hour recordings without disturbing error.
                if (abs(smoothU) > 100f) {
                    val shift = smoothU
                    rawU -= shift; smoothU -= shift
                }
                if (abs(smoothV) > 100f) {
                    val shift = smoothV
                    rawV -= shift; smoothV -= shift
                }
                if (abs(smoothZ) > 100f) {
                    val shift = smoothZ
                    rawZ -= shift; smoothZ -= shift
                }
            }
            lastTsNs = tsNs

            ring.addLast(
                PoseSample(
                    tsNs = tsNs,
                    wu = wu,
                    wv = wv,
                    wz = wzCam,
                    mag = mag,
                    errU = rawU - smoothU,
                    errV = rawV - smoothV,
                    errZ = rawZ - smoothZ,
                ),
            )
            val cutoff = tsNs - POSE_HISTORY_WINDOW_NS
            while (ring.size > 2 && ring.first().tsNs < cutoff) {
                ring.removeFirst()
            }

            // Rolling 250ms RMS and peak magnitude for motion classification
            val rmsCutoff = tsNs - RMS_WINDOW_NS
            var sumSq = 0.0
            var peak = 0f
            var count = 0
            for (s in ring) {
                if (s.tsNs >= rmsCutoff) {
                    sumSq += (s.mag * s.mag).toDouble()
                    if (s.mag > peak) peak = s.mag
                    count++
                }
            }
            val rms = if (count > 0) sqrt(sumSq / count).toFloat() else mag

            val activeBoost = mode == StabilizationMode.ACTIVE
            val vehicleRms = if (activeBoost) 0.28f else 0.42f
            val vehiclePeak = if (activeBoost) 0.65f else 0.90f
            val handheldRms = if (activeBoost) 0.09f else 0.12f
            val handheldPeak = if (activeBoost) 0.20f else 0.28f

            val instantaneous = when {
                rms >= vehicleRms || peak >= vehiclePeak -> MotionState.VEHICLE
                rms >= handheldRms || peak >= handheldPeak -> MotionState.HANDHELD
                else -> MotionState.STEADY
            }

            if (instantaneous == currentMotion) {
                candidateMotion = currentMotion
                candidateSinceNs = tsNs
                return null
            }

            val escalating = instantaneous.ordinal > currentMotion.ordinal
            if (instantaneous != candidateMotion) {
                candidateMotion = instantaneous
                candidateSinceNs = tsNs
            }
            val elapsed = tsNs - candidateSinceNs
            val hardJolt = instantaneous == MotionState.VEHICLE && peak >= vehiclePeak * 1.25f
            val thresholdNs = if (escalating) ATTACK_HOLD_NS else RELEASE_HOLD_NS
            if (hardJolt || elapsed >= thresholdNs) {
                currentMotion = instantaneous
                return currentMotion
            }
            return null
        }

        fun motionState(): MotionState = synchronized(lock) { currentMotion }

        /** Linearly interpolate sensor-frame pose error `(errU, errV, errZ)` at an arbitrary timestamp. */
        private fun interpolateErrorAtLocked(tsNs: Long): Triple<Float, Float, Float> {
            if (ring.isEmpty()) return Triple(0f, 0f, 0f)
            if (ring.size == 1 || tsNs <= ring.first().tsNs) {
                val f = ring.first()
                return Triple(f.errU, f.errV, f.errZ)
            }
            if (tsNs >= ring.last().tsNs) {
                val l = ring.last()
                return Triple(l.errU, l.errV, l.errZ)
            }
            // Binary search on ring (Deque supports random access in O(1))
            var lo = 0
            var hi = ring.size - 1
            while (lo + 1 < hi) {
                val mid = (lo + hi) ushr 1
                if (ring[mid].tsNs <= tsNs) lo = mid else hi = mid
            }
            val a = ring[lo]
            val b = ring[hi]
            val span = (b.tsNs - a.tsNs).coerceAtLeast(1L)
            val t = ((tsNs - a.tsNs).toDouble() / span.toDouble()).toFloat().coerceIn(0f, 1f)
            return Triple(
                a.errU + (b.errU - a.errU) * t,
                a.errV + (b.errV - a.errV) * t,
                a.errZ + (b.errZ - a.errZ) * t,
            )
        }

        /** Interpolate live hardware OIS UV offset at [tsNs] if fresh telemetry covers this window. */
        private fun interpolateOisAtLocked(tsNs: Long): Pair<Float, Float>? {
            if (oisRing.isEmpty()) return null
            val first = oisRing.first()
            val last = oisRing.last()
            // Reject stale OIS samples > 40ms outside the frame readout window.
            if (tsNs < first.timestampNs - 40_000_000L || tsNs > last.timestampNs + 40_000_000L) {
                return null
            }
            if (oisRing.size == 1 || tsNs <= first.timestampNs) return first.shiftU to first.shiftV
            if (tsNs >= last.timestampNs) return last.shiftU to last.shiftV
            var lo = 0
            var hi = oisRing.size - 1
            while (lo + 1 < hi) {
                val mid = (lo + hi) ushr 1
                if (oisRing[mid].timestampNs <= tsNs) lo = mid else hi = mid
            }
            val a = oisRing[lo]
            val b = oisRing[hi]
            val span = (b.timestampNs - a.timestampNs).coerceAtLeast(1L)
            val t = ((tsNs - a.timestampNs).toDouble() / span.toDouble()).toFloat().coerceIn(0f, 1f)
            return (a.shiftU + (b.shiftU - a.shiftU) * t) to (a.shiftV + (b.shiftV - a.shiftV) * t)
        }

        /**
         * Evaluates the frame-locked 17-row rolling-shutter stabilization mesh in native sensor
         * UV coordinates for a frame whose sensor start-of-exposure is [frameStartTsNs]
         * (already aligned to the gyroscope clock domain).
         */
        fun buildMeshForFrame(
            frameStartTsNs: Long,
            prevFrameStartTsNs: Long,
            exposureNs: Long,
            rollingShutterSkewNs: Long,
            cropScale: Float,
            activeBoost: Boolean,
            oisActive: Boolean,
        ): StabilizationMesh = synchronized(lock) {
            if (cropScale <= 1.001f || ring.isEmpty()) {
                return StabilizationMesh.IDENTITY.copy(
                    sensorAspect = sensorAspect,
                    oisActive = oisActive,
                )
            }
            val safeExp = exposureNs.coerceIn(500_000L, 66_000_000L)
            val safeSkew = rollingShutterSkewNs.coerceIn(2_000_000L, 30_000_000L)
            val midTs = frameStartTsNs + safeExp / 2L + safeSkew / 2L
            val prevMidTs = if (prevFrameStartTsNs > 0L && frameStartTsNs > prevFrameStartTsNs &&
                (frameStartTsNs - prevFrameStartTsNs) < 250_000_000L
            ) {
                prevFrameStartTsNs + safeExp / 2L + safeSkew / 2L
            } else {
                0L
            }
            val (frameGyroDu, frameGyroDv) = if (prevMidTs > 0L) {
                relativeUvShiftLocked(prevMidTs, midTs)
            } else {
                0f to 0f
            }

            // Verify whether live non-zero OIS telemetry covers this frame's readout window.
            val midOis = if (oisActive) interpolateOisAtLocked(midTs) else null
            val hasLiveOis = midOis != null && (abs(midOis.first) > 1e-6f || abs(midOis.second) > 1e-6f)

            val maxRoll = if (activeBoost) 0.095f else 0.065f
            val packed = FloatArray(MESH_ROWS * 4)
            for (row in 0 until MESH_ROWS) {
                val rowTs = frameStartTsNs + safeExp / 2L + (safeSkew * row) / (MESH_ROWS - 1)
                val (errU, errV, errZ) = interpolateErrorAtLocked(rowTs)
                var (shiftU, shiftV, rollRad) = sensorErrorToUvWarp(
                    errU = errU,
                    errV = errV,
                    errZ = errZ,
                    hFovRad = hFovRad,
                    vFovRad = vFovRad,
                    isFrontFacing = isFrontFacing,
                )
                if (hasLiveOis) {
                    val ois = interpolateOisAtLocked(rowTs)
                    if (ois != null) {
                        // Subtract actual physical OIS lens displacement so GPU EIS cancels strictly residual.
                        shiftU -= ois.first
                        shiftV -= ois.second
                    }
                }
                val clamped = clampTransformToSafeCrop(
                    shiftX = shiftU,
                    shiftY = shiftV,
                    rollRad = rollRad,
                    cropScale = cropScale,
                    maxRollRad = maxRoll,
                    sensorAspect = sensorAspect,
                )
                val base = row * 4
                packed[base] = clamped.shiftX
                packed[base + 1] = clamped.shiftY
                packed[base + 2] = clamped.rollRad
                packed[base + 3] = clamped.cropScale
            }

            StabilizationMesh(
                rowParams = packed,
                cropScale = cropScale,
                sensorAspect = sensorAspect,
                enabled = true,
                oisActive = oisActive,
                hasOisTelemetry = hasLiveOis,
                frameGyroDu = frameGyroDu,
                frameGyroDv = frameGyroDv,
            )
        }

        /** Current center-row clamped transform (legacy convenience accessor & unit-test helper). */
        fun currentTransform(cropScale: Float, activeBoost: Boolean): StabilizationTransform = synchronized(lock) {
            if (cropScale <= 1.001f || ring.isEmpty()) return StabilizationTransform.IDENTITY
            val latest = ring.last()
            val (shiftU, shiftV, rollRad) = sensorErrorToUvWarp(
                errU = latest.errU,
                errV = latest.errV,
                errZ = latest.errZ,
                hFovRad = hFovRad,
                vFovRad = vFovRad,
                isFrontFacing = isFrontFacing,
            )
            val maxRoll = if (activeBoost) 0.095f else 0.065f
            clampTransformToSafeCrop(
                shiftX = shiftU,
                shiftY = shiftV,
                rollRad = rollRad,
                cropScale = cropScale,
                maxRollRad = maxRoll,
                sensorAspect = sensorAspect,
            )
        }

        /** Average angular shake magnitude (rad/s) during a camera frame's exposure window. */
        fun shakeScoreForWindow(frameTsNs: Long, exposureNs: Long): Float = synchronized(lock) {
            if (ring.isEmpty()) return 0f
            val start = frameTsNs - 8_000_000L
            val end = frameTsNs + exposureNs.coerceIn(16_000_000L, 120_000_000L)
            var sum = 0f
            var count = 0
            for (s in ring) {
                if (s.tsNs in start..end) {
                    sum += s.mag
                    count++
                }
            }
            if (count > 0) sum / count else ring.last().mag
        }

        /** Integrated native sensor-space UV shift `(du, dv)` between two frame timestamps. */
        fun relativeUvShift(fromTsNs: Long, toTsNs: Long): Pair<Float, Float> = synchronized(lock) {
            relativeUvShiftLocked(fromTsNs, toTsNs)
        }

        private fun relativeUvShiftLocked(fromTsNs: Long, toTsNs: Long): Pair<Float, Float> {
            if (ring.size < 2 || fromTsNs == toTsNs) return 0f to 0f
            val sign = if (toTsNs >= fromTsNs) 1f else -1f
            val lo = minOf(fromTsNs, toTsNs)
            val hi = maxOf(fromTsNs, toTsNs)
            var dU = 0f
            var dV = 0f
            var prev: PoseSample? = null
            for (s in ring) {
                val p = prev
                if (p != null && s.tsNs >= lo && p.tsNs <= hi) {
                    val segLo = maxOf(p.tsNs, lo)
                    val segHi = minOf(s.tsNs, hi)
                    if (segHi > segLo) {
                        val dt = ((segHi - segLo) * 1e-9).toFloat().coerceIn(0f, 0.1f)
                        dU += 0.5f * (p.wu + s.wu) * dt
                        dV += 0.5f * (p.wv + s.wv) * dt
                    }
                }
                prev = s
            }
            val (shiftU, shiftV, _) = sensorErrorToUvWarp(
                errU = sign * dU,
                errV = sign * dV,
                errZ = 0f,
                hFovRad = hFovRad,
                vFovRad = vFovRad,
                isFrontFacing = isFrontFacing,
            )
            return shiftU.coerceIn(-0.10f, 0.10f) to shiftV.coerceIn(-0.10f, 0.10f)
        }
    }
}
