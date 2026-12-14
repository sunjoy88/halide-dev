package com.cinemacamera.camera

import com.cinemacamera.domain.StabilizationMode
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GyroStabilizerPolicyTest {

    @Test
    fun clampTransformToSafeCrop_keepsAllFourAspectCorrectedRotatedCornersInsideUnitSquare() {
        val extremeCases = listOf(
            Triple(0.35f, -0.40f, 0.25f),
            Triple(-0.50f, 0.50f, -0.30f),
            Triple(0.08f, 0.08f, 0.09f),
            Triple(0.0f, 0.0f, 0.12f),
        )
        for (aspect in listOf(4f / 3f, 16f / 9f)) {
            for (crop in listOf(1.10f, 1.16f)) {
                for ((sx, sy, roll) in extremeCases) {
                    val tf = GyroStabilizerPolicy.clampTransformToSafeCrop(
                        shiftX = sx,
                        shiftY = sy,
                        rollRad = roll,
                        cropScale = crop,
                        sensorAspect = aspect,
                    )
                    val corners = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)
                    val c = cos(tf.rollRad)
                    val s = sin(tf.rollRad)
                    for ((ux, uy) in corners) {
                        val cx = (ux - 0.5f) * aspect
                        val cy = uy - 0.5f
                        val rx = ((cx * c - cy * s) / aspect) / tf.cropScale + 0.5f + tf.shiftX
                        val ry = (cx * s + cy * c) / tf.cropScale + 0.5f + tf.shiftY
                        assertTrue("Corner X out of bounds: $rx for crop=$crop aspect=$aspect", rx in 0f..1f)
                        assertTrue("Corner Y out of bounds: $ry for crop=$crop aspect=$aspect", ry in 0f..1f)
                    }
                }
            }
        }
    }

    @Test
    fun clampTransformToSafeCrop_returnsIdentityWhenCropDisabled() {
        val tf = GyroStabilizerPolicy.clampTransformToSafeCrop(0.2f, -0.2f, 0.1f, 1.0f)
        assertEquals(StabilizationTransform.IDENTITY, tf)
    }

    @Test
    fun deviceGyroToSensorRates_andSensorErrorToUvWarp_matchPhysicalStabilizationDirections() {
        val hFov = 1.0f
        val vFov = 1.0f

        // Standard back camera (SENSOR_ORIENTATION = 90): +u points DOWN (-Y_dev), +v points LEFT (-X_dev).
        // 1. Pan phone RIGHT (wy = -1): scene moves LEFT (+v) -> shiftV must be positive (+).
        val panRight90 = GyroStabilizerPolicy.deviceGyroToSensorRates(0f, -1f, 0f, 90, isFrontFacing = false)
        val warpPan90 = GyroStabilizerPolicy.sensorErrorToUvWarp(panRight90.first, panRight90.second, panRight90.third, hFov, vFov)
        assertEquals(0f, warpPan90.first, 1e-5f)
        assertTrue("Expected +shiftV on pan right (orient=90)", warpPan90.second > 0.5f)

        // 2. Tilt phone UP (wx = +1): scene moves DOWN (+u) -> shiftU must be positive (+).
        val tiltUp90 = GyroStabilizerPolicy.deviceGyroToSensorRates(1f, 0f, 0f, 90, isFrontFacing = false)
        val warpTilt90 = GyroStabilizerPolicy.sensorErrorToUvWarp(tiltUp90.first, tiltUp90.second, tiltUp90.third, hFov, vFov)
        assertTrue("Expected +shiftU on tilt up (orient=90)", warpTilt90.first > 0.5f)
        assertEquals(0f, warpTilt90.second, 1e-5f)

        // 3. Roll phone CCW looking at screen (wz = +1): horizon rotates CW -> rollRad must be positive (+).
        val rollCcw90 = GyroStabilizerPolicy.deviceGyroToSensorRates(0f, 0f, 1f, 90, isFrontFacing = false)
        val warpRoll90 = GyroStabilizerPolicy.sensorErrorToUvWarp(rollCcw90.first, rollCcw90.second, rollCcw90.third, hFov, vFov)
        assertTrue("Expected +rollRad on back camera CCW roll", warpRoll90.third > 0.5f)

        // 4. Back camera SENSOR_ORIENTATION = 0: +u points RIGHT (+X_dev), +v points DOWN (-Y_dev).
        val panRight0 = GyroStabilizerPolicy.deviceGyroToSensorRates(0f, -1f, 0f, 0, isFrontFacing = false)
        val warpPan0 = GyroStabilizerPolicy.sensorErrorToUvWarp(panRight0.first, panRight0.second, panRight0.third, hFov, vFov)
        assertTrue("Expected -shiftU on pan right (orient=0)", warpPan0.first < -0.5f)
        assertEquals(0f, warpPan0.second, 1e-5f)

        // 5. Front camera SENSOR_ORIENTATION = 270: +u points UP (+Y_dev), +v points LEFT (-X_dev), facing +Z_dev.
        val tiltUpFront270 = GyroStabilizerPolicy.deviceGyroToSensorRates(1f, 0f, 0f, 270, isFrontFacing = true)
        val warpFrontTilt = GyroStabilizerPolicy.sensorErrorToUvWarp(
            tiltUpFront270.first, tiltUpFront270.second, tiltUpFront270.third, hFov, vFov, isFrontFacing = true,
        )
        assertTrue("Expected +shiftU on front camera tilt up (orient=270)", warpFrontTilt.first > 0.5f)

        val rollCcwFront = GyroStabilizerPolicy.deviceGyroToSensorRates(0f, 0f, 1f, 270, isFrontFacing = true)
        val warpFrontRoll = GyroStabilizerPolicy.sensorErrorToUvWarp(
            rollCcwFront.first, rollCcwFront.second, rollCcwFront.third, hFov, vFov, isFrontFacing = true,
        )
        assertTrue("Expected -rollRad on front camera CCW roll", warpFrontRoll.third < -0.5f)
    }

    @Test
    fun criticallyDampedTrajectory_convergesMonotonicallyWithZeroOvershoot() {
        val tracker = GyroStabilizerPolicy.Tracker()
        tracker.configure(
            stabilizationMode = StabilizationMode.AUTO,
            focalLengthMm = 6.0f,
            sensorWidthMm = 8.0f,
            sensorHeightMm = 6.0f,
            sensorOrientationDeg = 90,
            isFrontFacing = false,
            sensorAspect = 4f / 3f,
        )
        var t = 1_000_000_000L
        val dt = 5_000_000L // 200 Hz

        // Apply a brief step impulse (tilt up) then hold completely still for 2.5 seconds.
        repeat(10) {
            tracker.onGyroSample(t, 0.8f, 0f, 0f)
            t += dt
        }
        val peakErr = tracker.currentTransform(1.10f, activeBoost = false).shiftX
        assertTrue("Expected positive stabilizing shift after tilt-up impulse", peakErr > 0.005f)

        // Verify error decays smoothly toward 0 without ever flipping sign (zero springy overshoot).
        var prevAbs = kotlin.math.abs(peakErr)
        repeat(500) {
            tracker.onGyroSample(t, 0f, 0f, 0f)
            t += dt
            val cur = tracker.currentTransform(1.10f, activeBoost = false).shiftX
            assertTrue("Critically damped trajectory must never overshoot past zero (got $cur)", cur >= -1e-4f)
            prevAbs = kotlin.math.abs(cur)
        }
        assertTrue("Expected trajectory to settle near zero after 2.5s (got $prevAbs)", prevAbs < 0.003f)
    }

    @Test
    fun buildMeshForFrame_computesRollingShutterRowSkewAndSubtractsLiveOisTelemetry() {
        val tracker = GyroStabilizerPolicy.Tracker()
        tracker.configure(
            stabilizationMode = StabilizationMode.ACTIVE,
            focalLengthMm = 6.0f,
            sensorWidthMm = 8.0f,
            sensorHeightMm = 6.0f,
            sensorOrientationDeg = 90,
            isFrontFacing = false,
            sensorAspect = 4f / 3f,
        )
        var t = 1_000_000_000L
        val dt = 2_500_000L // 400 Hz
        // Feed a steady tilt-up angular rate for 80ms so top and bottom rows see distinct angles.
        repeat(32) {
            tracker.onGyroSample(t, 1.2f, 0f, 0f)
            t += dt
        }
        val frameStart = 1_040_000_000L
        val prevFrameStart = 1_006_666_667L
        val meshNoOis = tracker.buildMeshForFrame(
            frameStartTsNs = frameStart,
            prevFrameStartTsNs = prevFrameStart,
            exposureNs = 8_000_000L,
            rollingShutterSkewNs = 16_000_000L,
            cropScale = 1.16f,
            activeBoost = true,
            oisActive = false,
        )
        assertTrue(meshNoOis.enabled)
        assertFalse(meshNoOis.hasOisTelemetry)
        val topShiftU = meshNoOis.rowParams[0]
        val botShiftU = meshNoOis.rowParams[(StabilizationMesh.ROW_COUNT - 1) * 4]
        assertTrue(
            "Bottom row ($botShiftU) must have larger shift than top row ($topShiftU) under rolling shutter",
            botShiftU > topShiftU + 0.005f,
        )
        assertTrue("Expected positive frameGyroDu during tilt-up", meshNoOis.frameGyroDu > 0.01f)

        // Now feed matching live OIS telemetry samples covering the same frame window;
        // GPU EIS shift must shrink sharply because OIS already shifted the lens.
        val oisSamples = (0..16).map { i ->
            val rowTs = frameStart + 4_000_000L + i * 1_000_000L
            OisUvSample(timestampNs = rowTs, shiftU = topShiftU * 0.85f, shiftV = 0f)
        }
        tracker.addOisSamples(oisSamples)
        val meshWithOis = tracker.buildMeshForFrame(
            frameStartTsNs = frameStart,
            prevFrameStartTsNs = prevFrameStart,
            exposureNs = 8_000_000L,
            rollingShutterSkewNs = 16_000_000L,
            cropScale = 1.16f,
            activeBoost = true,
            oisActive = true,
        )
        assertTrue(meshWithOis.hasOisTelemetry)
        assertTrue(
            "Live OIS telemetry must reduce GPU EIS shift (without=${topShiftU}, with=${meshWithOis.rowParams[0]})",
            meshWithOis.rowParams[0] < topShiftU * 0.35f,
        )
    }

    @Test
    fun updateOisResidualGain_convergesToObservedAttenuationAndRecoversFastOnSaturation() {
        var gain = 0.50f
        // OIS cancels 80% of shake (observed optical motion = 20% of gyro delta).
        repeat(25) {
            gain = GyroStabilizerPolicy.updateOisResidualGain(
                currentGain = gain,
                obsDu = 0.004f,
                obsDv = 0.0f,
                gyroDu = 0.020f,
                gyroDv = 0.0f,
            )
        }
        assertEquals(0.20f, gain, 0.04f)

        // Sudden hard bump saturates OIS (observed = 95% of gyro delta): gain rises rapidly.
        repeat(12) {
            gain = GyroStabilizerPolicy.updateOisResidualGain(
                currentGain = gain,
                obsDu = 0.019f,
                obsDv = 0.0f,
                gyroDu = 0.020f,
                gyroDv = 0.0f,
            )
        }
        assertTrue("Expected fast upward recovery on OIS saturation (got $gain)", gain > 0.85f)
    }

    @Test
    fun tracker_asymmetricHysteresis_fastAttackAndSlowRelease() {
        val tracker = GyroStabilizerPolicy.Tracker()
        tracker.configure(StabilizationMode.AUTO, 6.0f, 8.0f, 6.0f)
        var t = 1_000_000_000L
        val step = 20_000_000L // 50 Hz

        // Start steady
        repeat(5) {
            tracker.onGyroSample(t, 0.01f, 0.01f, 0.0f)
            t += step
        }
        assertEquals(MotionState.STEADY, tracker.motionState())

        // Sudden vehicle jolt triggers immediate or fast attack (~120ms) into VEHICLE
        var transitionedToVehicle = false
        repeat(8) {
            val changed = tracker.onGyroSample(t, 0.7f, 0.6f, 0.4f)
            if (changed == MotionState.VEHICLE) transitionedToVehicle = true
            t += step
        }
        assertTrue("Expected fast attack into VEHICLE", transitionedToVehicle)
        assertEquals(MotionState.VEHICLE, tracker.motionState())

        // Brief 400ms calm should NOT prematurely drop back to STEADY (hysteresis release = 1200ms)
        repeat(20) {
            tracker.onGyroSample(t, 0.005f, 0.005f, 0.0f)
            t += step
        }
        assertEquals(MotionState.VEHICLE, tracker.motionState())

        // Sustained calm (~1.6s total) releases smoothly back to STEADY
        repeat(70) {
            tracker.onGyroSample(t, 0.005f, 0.005f, 0.0f)
            t += step
        }
        assertEquals(MotionState.STEADY, tracker.motionState())
    }

    @Test
    fun selectLuckyFrameIndex_prefersCalmestAndSharpestFrame() {
        val shakes = floatArrayOf(0.85f, 0.08f, 0.40f, 0.10f)
        val sharp = floatArrayOf(0.40f, 0.92f, 0.95f, 0.55f)
        assertEquals(1, GyroStabilizerPolicy.selectLuckyFrameIndex(shakes, sharp))
    }

    @Test
    fun resolveStillBurstPlan_adaptsToModeAndLowLight() {
        val off = GyroStabilizerPolicy.resolveStillBurstPlan(
            mode = StabilizationMode.OFF,
            iso = 1600,
            exposureNs = 50_000_000L,
            motionState = MotionState.VEHICLE,
        )
        assertEquals(1, off.burstFrames)
        assertFalse(off.enableHdrStack)

        val oisOnly = GyroStabilizerPolicy.resolveStillBurstPlan(
            mode = StabilizationMode.OIS,
            iso = 1600,
            exposureNs = 50_000_000L,
            motionState = MotionState.STEADY,
        )
        assertEquals(3, oisOnly.burstFrames)
        assertFalse(oisOnly.enableHdrStack)

        val brightAuto = GyroStabilizerPolicy.resolveStillBurstPlan(
            mode = StabilizationMode.AUTO,
            iso = 100,
            exposureNs = 2_000_000L,
            motionState = MotionState.VEHICLE,
        )
        assertEquals(3, brightAuto.burstFrames)
        assertFalse(brightAuto.enableHdrStack)

        val lowLightAuto = GyroStabilizerPolicy.resolveStillBurstPlan(
            mode = StabilizationMode.AUTO,
            iso = 800,
            exposureNs = 33_000_000L,
            motionState = MotionState.HANDHELD,
        )
        assertEquals(4, lowLightAuto.burstFrames)
        assertTrue(lowLightAuto.enableHdrStack)
    }
}
