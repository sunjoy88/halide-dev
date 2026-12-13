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
    fun clampTransformToSafeCrop_keepsAllFourRotatedCornersInsideUnitSquare() {
        val extremeCases = listOf(
            Triple(0.35f, -0.40f, 0.25f),
            Triple(-0.50f, 0.50f, -0.30f),
            Triple(0.08f, 0.08f, 0.09f),
            Triple(0.0f, 0.0f, 0.12f),
        )
        for (crop in listOf(1.10f, 1.14f)) {
            for ((sx, sy, roll) in extremeCases) {
                val tf = GyroStabilizerPolicy.clampTransformToSafeCrop(
                    shiftX = sx,
                    shiftY = sy,
                    rollRad = roll,
                    cropScale = crop,
                )
                val corners = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)
                val c = cos(tf.rollRad)
                val s = sin(tf.rollRad)
                for ((ux, uy) in corners) {
                    val cx = ux - 0.5f
                    val cy = uy - 0.5f
                    val rx = (cx * c - cy * s) / tf.cropScale + 0.5f + tf.shiftX
                    val ry = (cx * s + cy * c) / tf.cropScale + 0.5f + tf.shiftY
                    assertTrue("Corner X out of bounds: $rx for crop=$crop", rx in 0f..1f)
                    assertTrue("Corner Y out of bounds: $ry for crop=$crop", ry in 0f..1f)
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
