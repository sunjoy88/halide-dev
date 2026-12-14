package com.cinemacamera.camera

import com.cinemacamera.domain.NoiseReductionLevel
import com.cinemacamera.domain.StabilizationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoiseReductionPolicyTest {

    @Test
    fun parseSensorNoiseProfile_averagesValidChannelsAndIgnoresInvalidEntries() {
        assertNull(NoiseReductionPolicy.parseSensorNoiseProfile(null))
        assertNull(NoiseReductionPolicy.parseSensorNoiseProfile(emptyList()))
        assertNull(
            NoiseReductionPolicy.parseSensorNoiseProfile(
                listOf(Double.NaN to 0.001, -0.1 to 0.002, 0.0 to 0.0),
            ),
        )

        val parsed = NoiseReductionPolicy.parseSensorNoiseProfile(
            listOf(
                0.0010 to 0.00002,
                0.0014 to 0.00004,
                Double.POSITIVE_INFINITY to 0.5,
                0.0012 to 0.00003,
            ),
        )
        assertNotNull(parsed)
        assertEquals(0.0012f, parsed!!.first, 1e-5f)
        assertEquals(0.00003f, parsed.second, 1e-6f)
    }

    @Test
    fun resolveParams_offLevelBypassesAllStages() {
        val params = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.OFF,
            iso = 3200,
            sensorNoiseProfile = 0.004f to 0.0002f,
            isRawStream = true,
            motionState = MotionState.STEADY,
        )
        assertEquals(CalibratedNoiseParams.OFF, params)
    }

    @Test
    fun resolveParams_filmicIsoScalingProtectsDaylightDetailAndBoostsNightChroma() {
        val daylight = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.MEDIUM,
            iso = 50,
            sensorNoiseProfile = null,
            isRawStream = true,
            motionState = MotionState.STEADY,
        )
        val indoor = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.MEDIUM,
            iso = 640,
            sensorNoiseProfile = null,
            isRawStream = true,
            motionState = MotionState.STEADY,
        )
        val night = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.MEDIUM,
            iso = 3200,
            sensorNoiseProfile = null,
            isRawStream = true,
            motionState = MotionState.STEADY,
        )

        // Daylight ISO 50 keeps luma filtering completely off (filmic texture preservation)
        assertEquals(0f, daylight.lumaStrength, 1e-4f)
        assertTrue(daylight.chromaStrength < indoor.chromaStrength)
        assertTrue(indoor.chromaStrength < night.chromaStrength)
        assertTrue(daylight.temporalMaxAlpha < indoor.temporalMaxAlpha)
        assertTrue(indoor.temporalMaxAlpha < night.temporalMaxAlpha)

        // Even at ISO 3200, chroma cleanup dominates while luma stays bounded to avoid waxy output
        assertTrue(night.chromaStrength > night.lumaStrength)
        assertTrue(night.lumaStrength <= 0.72f)
        assertTrue(night.temporalMaxAlpha <= 0.80f)
    }

    @Test
    fun resolveParams_noisierMeasuredSensorProfileBoostsDenoisingAtSameIso() {
        val cleanSensor = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.MEDIUM,
            iso = 800,
            sensorNoiseProfile = 0.0004f to 0.00001f,
            isRawStream = true,
            motionState = MotionState.STEADY,
        )
        val noisyTeleSensor = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.MEDIUM,
            iso = 800,
            sensorNoiseProfile = 0.0065f to 0.00035f,
            isRawStream = true,
            motionState = MotionState.STEADY,
        )

        assertTrue(noisyTeleSensor.chromaStrength > cleanSensor.chromaStrength)
        assertTrue(noisyTeleSensor.temporalMaxAlpha > cleanSensor.temporalMaxAlpha)
        assertTrue(noisyTeleSensor.shotNoise > cleanSensor.shotNoise)
    }

    @Test
    fun resolveParams_standardYuvAttenuatesLumaAndDisablesRawPreDenoise() {
        val rawParams = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.HIGH,
            iso = 1600,
            sensorNoiseProfile = null,
            isRawStream = true,
            motionState = MotionState.HANDHELD,
        )
        val yuvParams = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.HIGH,
            iso = 1600,
            sensorNoiseProfile = null,
            isRawStream = false,
            motionState = MotionState.HANDHELD,
        )

        assertEquals(0f, yuvParams.rawPreDenoise, 1e-6f)
        assertTrue(rawParams.rawPreDenoise > 0.1f)
        assertTrue(yuvParams.lumaStrength < rawParams.lumaStrength * 0.55f)
        assertTrue(yuvParams.temporalMaxAlpha < rawParams.temporalMaxAlpha)
    }

    @Test
    fun resolveParams_vehicleMotionTightensTemporalAlphaToPreventGhosting() {
        val steady = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.HIGH,
            iso = 1600,
            sensorNoiseProfile = null,
            isRawStream = true,
            motionState = MotionState.STEADY,
        )
        val vehicle = NoiseReductionPolicy.resolveParams(
            level = NoiseReductionLevel.HIGH,
            iso = 1600,
            sensorNoiseProfile = null,
            isRawStream = true,
            motionState = MotionState.VEHICLE,
        )
        assertTrue(vehicle.temporalMaxAlpha < steady.temporalMaxAlpha)
    }

    @Test
    fun resolveStillBurstPlan_combinesNrLevelAndStabilizationForLowLightStacking() {
        val processZero = NoiseReductionPolicy.resolveStillBurstPlan(
            stabilizationMode = StabilizationMode.OFF,
            nrLevel = NoiseReductionLevel.OFF,
            iso = 3200,
            exposureNs = 40_000_000L,
            motionState = MotionState.HANDHELD,
        )
        assertEquals(1, processZero.burstFrames)
        assertFalse(processZero.enableHdrStack)

        val oisDimMedium = NoiseReductionPolicy.resolveStillBurstPlan(
            stabilizationMode = StabilizationMode.OIS,
            nrLevel = NoiseReductionLevel.MEDIUM,
            iso = 500,
            exposureNs = 16_000_000L,
            motionState = MotionState.STEADY,
        )
        assertEquals(4, oisDimMedium.burstFrames)
        assertTrue(oisDimMedium.enableHdrStack)

        val oisDarkHigh = NoiseReductionPolicy.resolveStillBurstPlan(
            stabilizationMode = StabilizationMode.OIS,
            nrLevel = NoiseReductionLevel.HIGH,
            iso = 1600,
            exposureNs = 40_000_000L,
            motionState = MotionState.HANDHELD,
        )
        assertEquals(6, oisDarkHigh.burstFrames)
        assertTrue(oisDarkHigh.enableHdrStack)

        val offDaylightMedium = NoiseReductionPolicy.resolveStillBurstPlan(
            stabilizationMode = StabilizationMode.OFF,
            nrLevel = NoiseReductionLevel.MEDIUM,
            iso = 100,
            exposureNs = 2_000_000L,
            motionState = MotionState.STEADY,
        )
        assertEquals(1, offDaylightMedium.burstFrames)
        assertFalse(offDaylightMedium.enableHdrStack)

        val oisDaylightMedium = NoiseReductionPolicy.resolveStillBurstPlan(
            stabilizationMode = StabilizationMode.OIS,
            nrLevel = NoiseReductionLevel.MEDIUM,
            iso = 100,
            exposureNs = 2_000_000L,
            motionState = MotionState.STEADY,
        )
        assertEquals(3, oisDaylightMedium.burstFrames)
        assertFalse(oisDaylightMedium.enableHdrStack)
    }
}
