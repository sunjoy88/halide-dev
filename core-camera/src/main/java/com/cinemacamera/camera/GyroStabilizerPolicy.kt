package com.cinemacamera.camera

import com.cinemacamera.domain.StabilizationMode
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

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
 * Pure, deterministic gyroscope motion classifier, high-pass 3-axis EIS pose filter,
 * zero-black-border UV clamper, and lucky-frame anchor scorer.
 */
object GyroStabilizerPolicy {

    private const val RMS_WINDOW_NS = 250_000_000L
    private const val ATTACK_HOLD_NS = 120_000_000L
    private const val RELEASE_HOLD_NS = 1_200_000_000L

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
     * Strictly clamps `(shiftX, shiftY, rollRad)` so all four corners of the cropped,
     * rotated output quad stay inside `[0, 1] x [0, 1]` with zero black border artifacts.
     */
    fun clampTransformToSafeCrop(
        shiftX: Float,
        shiftY: Float,
        rollRad: Float,
        cropScale: Float,
        maxRollRad: Float = 0.08f,
    ): StabilizationTransform {
        if (cropScale <= 1.001f) return StabilizationTransform.IDENTITY
        val hw = 0.5f / cropScale
        val hh = 0.5f / cropScale
        val safeBound = 0.498f

        var r = rollRad.coerceIn(-maxRollRad, maxRollRad)
        // Ensure the rotated quad itself fits within the unit square before shifting.
        while (abs(r) > 1e-4f) {
            val c = abs(cos(r))
            val s = abs(sin(r))
            val rx = hw * c + hh * s
            val ry = hw * s + hh * c
            if (rx <= safeBound && ry <= safeBound) break
            r *= 0.8f
        }
        val c = abs(cos(r))
        val s = abs(sin(r))
        val rx = hw * c + hh * s
        val ry = hw * s + hh * c
        val maxShiftX = (safeBound - rx).coerceAtLeast(0f)
        val maxShiftY = (safeBound - ry).coerceAtLeast(0f)

        return StabilizationTransform(
            shiftX = shiftX.coerceIn(-maxShiftX, maxShiftX),
            shiftY = shiftY.coerceIn(-maxShiftY, maxShiftY),
            rollRad = r,
            cropScale = cropScale,
        )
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
     * Stateful tracker fed by live gyroscope events `(tsNs, wx, wy, wz)`.
     * Thread-safe via synchronized lock so sensor thread writes and camera/GL reads stay consistent.
     */
    class Tracker {
        private data class Sample(val tsNs: Long, val wx: Float, val wy: Float, val wz: Float, val mag: Float)

        private val lock = Any()
        private val ring = ArrayDeque<Sample>(128)
        private var lastTsNs: Long = 0L

        private var rawPitch = 0f
        private var rawYaw = 0f
        private var rawRoll = 0f
        private var smoothPitch = 0f
        private var smoothYaw = 0f
        private var smoothRoll = 0f

        private var currentMotion = MotionState.STEADY
        private var candidateMotion = MotionState.STEADY
        private var candidateSinceNs = 0L

        private var hFovRad = 1.15f
        private var vFovRad = 0.86f
        private var mode: StabilizationMode = StabilizationMode.AUTO

        fun configure(
            stabilizationMode: StabilizationMode,
            focalLengthMm: Float = 0f,
            sensorWidthMm: Float = 0f,
            sensorHeightMm: Float = 0f,
        ) = synchronized(lock) {
            mode = stabilizationMode
            val (h, v) = computeFovRadians(focalLengthMm, sensorWidthMm, sensorHeightMm)
            hFovRad = h
            vFovRad = v
        }

        fun reset() = synchronized(lock) {
            ring.clear()
            lastTsNs = 0L
            rawPitch = 0f; rawYaw = 0f; rawRoll = 0f
            smoothPitch = 0f; smoothYaw = 0f; smoothRoll = 0f
            currentMotion = MotionState.STEADY
            candidateMotion = MotionState.STEADY
            candidateSinceNs = 0L
        }

        /**
         * Ingest one gyroscope sample (rad/s, monotonic CLOCK_BOOTTIME timestamp in ns).
         * Returns the new [MotionState] if a hysteresis-debounced transition occurred, else null.
         */
        fun onGyroSample(tsNs: Long, wx: Float, wy: Float, wz: Float): MotionState? = synchronized(lock) {
            val mag = sqrt(wx * wx + wy * wy + wz * wz)
            if (lastTsNs > 0L && tsNs > lastTsNs) {
                val dt = ((tsNs - lastTsNs) * 1e-9).toFloat().coerceIn(0f, 0.1f)
                rawPitch += wx * dt
                rawYaw += wy * dt
                rawRoll += wz * dt

                val tau = if (mode == StabilizationMode.ACTIVE) 0.58f else 0.38f
                val alpha = 1f - exp((-dt / tau).toDouble()).toFloat()
                smoothPitch += alpha * (rawPitch - smoothPitch)
                smoothYaw += alpha * (rawYaw - smoothYaw)
                smoothRoll += alpha * (rawRoll - smoothRoll)
            }
            lastTsNs = tsNs

            ring.addLast(Sample(tsNs, wx, wy, wz, mag))
            val cutoff = tsNs - 500_000_000L
            while (ring.size > 1 && ring.first().tsNs < cutoff) {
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

        /** Current clamped GPU gyro EIS transform for RAW16 video stabilization. */
        fun currentTransform(cropScale: Float, activeBoost: Boolean): StabilizationTransform = synchronized(lock) {
            if (cropScale <= 1.001f) return StabilizationTransform.IDENTITY
            val errPitch = rawPitch - smoothPitch
            val errYaw = rawYaw - smoothYaw
            val errRoll = rawRoll - smoothRoll
            // Convert sensor-axis radians to normalized texture UV shifts.
            val shiftX = -errYaw / hFovRad.coerceAtLeast(0.15f)
            val shiftY = errPitch / vFovRad.coerceAtLeast(0.12f)
            val maxRoll = if (activeBoost) 0.09f else 0.06f
            clampTransformToSafeCrop(
                shiftX = shiftX,
                shiftY = shiftY,
                rollRad = -errRoll,
                cropScale = cropScale,
                maxRollRad = maxRoll,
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

        /** Integrated angular shift `(dxNorm, dyNorm)` between two frame timestamps for burst seeding. */
        fun relativeUvShift(fromTsNs: Long, toTsNs: Long): Pair<Float, Float> = synchronized(lock) {
            if (ring.size < 2 || fromTsNs == toTsNs) return 0f to 0f
            val sign = if (toTsNs >= fromTsNs) 1f else -1f
            val lo = minOf(fromTsNs, toTsNs)
            val hi = maxOf(fromTsNs, toTsNs)
            var dPitch = 0f
            var dYaw = 0f
            var prev: Sample? = null
            for (s in ring) {
                val p = prev
                if (p != null && s.tsNs >= lo && p.tsNs <= hi) {
                    val segLo = maxOf(p.tsNs, lo)
                    val segHi = minOf(s.tsNs, hi)
                    if (segHi > segLo) {
                        val dt = ((segHi - segLo) * 1e-9).toFloat().coerceIn(0f, 0.1f)
                        dPitch += 0.5f * (p.wx + s.wx) * dt
                        dYaw += 0.5f * (p.wy + s.wy) * dt
                    }
                }
                prev = s
            }
            val dx = (sign * dYaw / hFovRad.coerceAtLeast(0.15f)).coerceIn(-0.08f, 0.08f)
            val dy = (-sign * dPitch / vFovRad.coerceAtLeast(0.12f)).coerceIn(-0.08f, 0.08f)
            dx to dy
        }
    }
}
