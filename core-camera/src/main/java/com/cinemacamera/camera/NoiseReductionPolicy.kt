package com.cinemacamera.camera

import com.cinemacamera.domain.NoiseReductionLevel
import com.cinemacamera.domain.StabilizationMode
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Physically calibrated per-frame linear noise parameters sent to the native GLES3
 * multi-scale chroma, temporal (MCTF), and linear HDR burst pipelines.
 */
data class CalibratedNoiseParams(
    /** Normalized linear shot-noise variance slope S in sigma^2(Y) = S * Y + O. */
    val shotNoise: Float = 0f,
    /** Normalized linear read-noise variance floor O in sigma^2(Y) = S * Y + O. */
    val readNoise: Float = 0f,
    /** Filmic fine-scale luminance denoise strength [0..1] (conservative to protect texture). */
    val lumaStrength: Float = 0f,
    /** Multi-scale quarter-res + fine chroma blotch removal strength [0..1]. */
    val chromaStrength: Float = 0f,
    /** Max temporal history blend weight [0..0.82] for real-time video/viewfinder MCTF. */
    val temporalMaxAlpha: Float = 0f,
    /** Pre-debayer CFA-safe impulse cleanup [0..1] (RAW16 only). */
    val rawPreDenoise: Float = 0f,
) {
    companion object {
        val OFF = CalibratedNoiseParams()
    }
}

/**
 * Pure, deterministic noise calibration and unified still burst planning policy.
 *
 * Uses Camera2's per-frame `SENSOR_NOISE_PROFILE` (Poisson shot-noise slope S and
 * Gaussian read-noise variance O) when reported by the HAL, falling back to an
 * empirically calibrated CMOS ISO curve otherwise. Decouples chroma blotch cleanup
 * from luminance edge preservation so images retain a crisp filmic look at every ISO.
 */
object NoiseReductionPolicy {

    /**
     * Extract averaged `(shotS, readO)` from Camera2 `SENSOR_NOISE_PROFILE` channel pairs.
     * Returns null if the HAL omitted the tag or reported invalid/non-finite entries.
     */
    fun parseSensorNoiseProfile(pairs: List<Pair<Double, Double>>?): Pair<Float, Float>? {
        if (pairs.isNullOrEmpty()) return null
        var sumS = 0.0
        var sumO = 0.0
        var count = 0
        for ((s, o) in pairs) {
            if (s.isFinite() && o.isFinite() && s >= 0.0 && o >= 0.0 && (s > 0.0 || o > 0.0)) {
                sumS += s
                sumO += o
                count++
            }
        }
        if (count == 0) return null
        val avgS = (sumS / count).toFloat().coerceIn(1e-7f, 0.25f)
        val avgO = (sumO / count).toFloat().coerceIn(1e-9f, 0.05f)
        return avgS to avgO
    }

    /**
     * Empirically calibrated fallback linear noise `(shotS, readO)` from live ISO when
     * `SENSOR_NOISE_PROFILE` is unavailable (e.g., Standard YUV or stripped OEM HALs).
     */
    fun fallbackNoiseForIso(iso: Int): Pair<Float, Float> {
        val safeIso = iso.coerceIn(25, 25600).toFloat()
        val gainRatio = safeIso / 100f
        // Typical 1/1.56"-1/2" mobile CMOS normalized to [0..1] linear signal
        val shotS = (0.00018f * gainRatio).coerceIn(4e-5f, 0.12f)
        val readO = (0.0000018f * gainRatio * gainRatio).coerceIn(1e-7f, 0.025f)
        return shotS to readO
    }

    /**
     * Compute calibrated filmic denoising parameters for the current frame.
     *
     * - `OFF`: Process Zero — every stage strictly bypassed.
     * - Daylight ISO 50–160: backs off luma filtering to near-zero to preserve crisp micro-detail,
     *   keeping light chroma hygiene only.
     * - High-ISO / Low-light (ISO 640–6400+): ramps quarter-res chroma blotch removal and
     *   gyro-compensated temporal NR aggressively while keeping luma edge-protected (filmic).
     * - Standard YUV streams: gently attenuated so we clean residual ISP color mottle without
     *   double-smoothing Android's built-in YUV noise reduction.
     */
    fun resolveParams(
        level: NoiseReductionLevel,
        iso: Int,
        sensorNoiseProfile: Pair<Float, Float>?,
        isRawStream: Boolean,
        motionState: MotionState = MotionState.STEADY,
        digitalZoom: Float = 1f,
    ): CalibratedNoiseParams {
        if (level == NoiseReductionLevel.OFF) return CalibratedNoiseParams.OFF

        val (rawS, rawO) = sensorNoiseProfile ?: fallbackNoiseForIso(iso)
        // Smooth log-ISO activity curve: 0.0 at ISO 50, ~0.18 at ISO 100, ~0.55 at ISO 400,
        // ~0.82 at ISO 1600, ~1.0 at ISO 3200+.
        val safeIso = iso.coerceIn(50, 12800).toFloat()
        val isoNorm = ((ln(safeIso / 50f) / ln(64f))).coerceIn(0f, 1f) // ln(3200/50) = ln(64)

        // Incorporate actual measured shadow noise floor so smaller ultrawide/tele sensors
        // automatically receive proportionally stronger chroma cleanup at the same ISO.
        val shadowSigma = sqrt(max(rawS * 0.05f + rawO, 1e-8f))
        val sensorBoost = (shadowSigma / 0.018f).coerceIn(0.70f, 1.45f)
        val effectiveNoiseFactor = (isoNorm * 0.72f + (isoNorm * sensorBoost) * 0.28f).coerceIn(0f, 1.15f)

        val levelBias = when (level) {
            NoiseReductionLevel.OFF -> 0f
            NoiseReductionLevel.LOW -> 0.58f
            NoiseReductionLevel.MEDIUM -> 0.88f
            NoiseReductionLevel.HIGH -> 1.15f
        }

        // Standard YUV already passes through HAL ISP NR; attenuate luma/temporal while keeping
        // multi-scale chroma cleanup available for high-ISO shadow mottle.
        val yuvLumaScale = if (isRawStream) 1.0f else 0.42f
        val yuvChromaScale = if (isRawStream) 1.0f else 0.72f
        val yuvTemporalScale = if (isRawStream) 1.0f else 0.65f

        // Filmic luma discipline: nearly zero in daylight (ISO <= 125), conservative even at ISO 3200
        // so fine luminance texture and organic film grain never turn waxy/watercolor.
        val daylightLumaGate = ((effectiveNoiseFactor - 0.14f) / 0.86f).coerceIn(0f, 1f)
        val zoomGuard = if (digitalZoom > 1.2f) (1f / sqrt(digitalZoom.coerceAtMost(4f))).coerceIn(0.65f, 1f) else 1f
        val lumaStrength = (daylightLumaGate * 0.56f * levelBias * yuvLumaScale * zoomGuard)
            .coerceIn(0f, 0.72f)

        // Multi-scale chroma blotch removal scales confidently with ISO so purple/green
        // shadow mottle is cleanly eliminated while luma edges stay crisp.
        val chromaBase = (0.12f + effectiveNoiseFactor * 0.88f) * levelBias * yuvChromaScale
        val chromaStrength = chromaBase.coerceIn(0f, 1.0f)

        // Pre-debayer RAW16 CFA-safe impulse cleanup: light in daylight, stronger in high ISO.
        val rawPreDenoise = if (isRawStream) {
            (daylightLumaGate * 0.52f * levelBias).coerceIn(0f, 0.68f)
        } else {
            0f
        }

        // Real-time gyro-compensated temporal NR (MCTF) cap:
        // stays very subtle in daylight, ramps smoothly indoors/night, and tightens slightly
        // in bumpy vehicle conditions to eliminate any chance of ghost trails.
        val motionTemporalCap = when (motionState) {
            MotionState.STEADY -> 1.0f
            MotionState.HANDHELD -> 0.88f
            MotionState.VEHICLE -> 0.72f
        }
        val baseTemporal = when (level) {
            NoiseReductionLevel.OFF -> 0f
            NoiseReductionLevel.LOW -> 0.36f
            NoiseReductionLevel.MEDIUM -> 0.62f
            NoiseReductionLevel.HIGH -> 0.78f
        }
        val temporalRamp = (0.18f + effectiveNoiseFactor * 0.82f).coerceIn(0f, 1f)
        val temporalMaxAlpha = (baseTemporal * temporalRamp * motionTemporalCap * yuvTemporalScale)
            .coerceIn(0f, 0.80f)

        // Scale calibrated shot/read variance gently by levelBias so ghost rejection thresholds
        // stay anchored to physical sensor noise rather than arbitrary constants.
        val threshScale = when (level) {
            NoiseReductionLevel.OFF -> 1.0f
            NoiseReductionLevel.LOW -> 0.85f
            NoiseReductionLevel.MEDIUM -> 1.05f
            NoiseReductionLevel.HIGH -> 1.30f
        }

        return CalibratedNoiseParams(
            shotNoise = (rawS * threshScale).coerceIn(1e-6f, 0.25f),
            readNoise = (rawO * threshScale).coerceIn(1e-8f, 0.05f),
            lumaStrength = lumaStrength,
            chromaStrength = chromaStrength,
            temporalMaxAlpha = temporalMaxAlpha,
            rawPreDenoise = rawPreDenoise,
        )
    }

    /**
     * Unified still capture burst planner combining both [StabilizationMode] and
     * [NoiseReductionLevel] with live exposure/motion telemetry.
     *
     * - When both NR and Stabilization are OFF: instant 1-frame capture (Process Zero).
     * - In low light with NR `MEDIUM` or `HIGH`: enables linear HDR burst stacking (4–6 frames)
     *   even when Stabilization is `OIS`, giving deep shadow SNR gains without forced video crop.
     */
    fun resolveStillBurstPlan(
        stabilizationMode: StabilizationMode,
        nrLevel: NoiseReductionLevel,
        iso: Int,
        exposureNs: Long,
        motionState: MotionState,
    ): GyroStabilizerPolicy.StillBurstPlan {
        val stabPlan = GyroStabilizerPolicy.resolveStillBurstPlan(
            mode = stabilizationMode,
            iso = iso,
            exposureNs = exposureNs,
            motionState = motionState,
        )
        if (nrLevel == NoiseReductionLevel.OFF) {
            // Respect Process Zero NR when stabilization itself isn't requesting an HDR night stack.
            return if (stabilizationMode == StabilizationMode.OFF) {
                GyroStabilizerPolicy.StillBurstPlan(burstFrames = 1, enableHdrStack = false)
            } else {
                stabPlan
            }
        }

        val dimLight = iso >= 400 || exposureNs >= 22_000_000L
        val darkNight = iso >= 800 || exposureNs >= 33_000_000L

        val nrBurst = when (nrLevel) {
            NoiseReductionLevel.OFF -> GyroStabilizerPolicy.StillBurstPlan(1, false)
            NoiseReductionLevel.LOW -> if (darkNight) {
                GyroStabilizerPolicy.StillBurstPlan(burstFrames = 3, enableHdrStack = true)
            } else {
                GyroStabilizerPolicy.StillBurstPlan(burstFrames = 1, enableHdrStack = false)
            }
            NoiseReductionLevel.MEDIUM -> if (dimLight) {
                GyroStabilizerPolicy.StillBurstPlan(burstFrames = 4, enableHdrStack = true)
            } else {
                GyroStabilizerPolicy.StillBurstPlan(burstFrames = 1, enableHdrStack = false)
            }
            NoiseReductionLevel.HIGH -> when {
                darkNight -> GyroStabilizerPolicy.StillBurstPlan(burstFrames = 6, enableHdrStack = true)
                dimLight -> GyroStabilizerPolicy.StillBurstPlan(burstFrames = 4, enableHdrStack = true)
                else -> GyroStabilizerPolicy.StillBurstPlan(burstFrames = 2, enableHdrStack = false)
            }
        }

        val combinedFrames = maxOf(stabPlan.burstFrames, nrBurst.burstFrames).coerceIn(1, 6)
        val combinedHdr = stabPlan.enableHdrStack || nrBurst.enableHdrStack
        return GyroStabilizerPolicy.StillBurstPlan(
            burstFrames = combinedFrames,
            enableHdrStack = combinedHdr && combinedFrames >= 2,
        )
    }
}
