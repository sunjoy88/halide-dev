package com.cinemacamera.camera

import android.hardware.camera2.CameraDevice
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.OutputMode
import com.cinemacamera.domain.RawSize
import com.cinemacamera.domain.SensorInfo
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraLifecyclePolicyTest {

    private fun sensor(
        id: String,
        facing: String = "BACK",
        hidden: Boolean = false,
        supportsRaw: Boolean = true,
    ) = SensorInfo(
        id = id,
        facing = facing,
        hidden = hidden,
        supportsRaw = supportsRaw,
        rawSizes = listOf(RawSize(4096, 3072)),
        fpsOptions = listOf(24, 30),
        cfaPattern = 0,
        isoMin = 50,
        isoMax = 3200,
        exposureMinNs = 100_000L,
        exposureMaxNs = 1_000_000_000L,
        minFocusDiopters = 10f,
        hasManualSensor = true,
        whiteLevel = 1023,
        blackLevel = 64,
    )

    @Test
    fun `classifies Android HAL errors and transient disconnects as retryable`() {
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 3")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 1")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 4")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 5")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("disconnected")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("session configure failed")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("camera timed out")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("camera closed while opening")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("session closed while configuring")))
        assertTrue(
            CameraLifecyclePolicy.isRetryableOpenFailure(
                IllegalArgumentException(
                    "getCameraCharacteristics:1624: Unable to retrieve camera characteristics for unknown device 2: No such file or directory (-2)",
                ),
            ),
        )
        assertFalse(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalArgumentException("unsupported size")))
    }

    @Test
    fun `detects hidden physical ID rejections and reprobe triggers`() {
        val unknownDev = IllegalArgumentException(
            "getCameraCharacteristics:1624: Unable to retrieve camera characteristics for unknown device %s: %s (%d)",
        )
        assertTrue(CameraLifecyclePolicy.isHiddenPhysicalIdRejection(unknownDev))
        assertTrue(CameraLifecyclePolicy.shouldReprobeOnError(unknownDev))

        assertTrue(CameraLifecyclePolicy.isHiddenPhysicalIdRejection(SecurityException("denied")))
        assertTrue(CameraLifecyclePolicy.isHiddenPhysicalIdRejection(IllegalStateException("open error 4")))
        assertTrue(CameraLifecyclePolicy.isHiddenPhysicalIdRejection(IllegalStateException("session configure failed")))
        assertFalse(CameraLifecyclePolicy.isHiddenPhysicalIdRejection(IllegalStateException("open error 1")))

        assertTrue(CameraLifecyclePolicy.shouldReprobeOnError(IllegalStateException("open error 5")))
        assertFalse(CameraLifecyclePolicy.shouldReprobeOnError(IllegalStateException("open error 1")))
    }

    @Test
    fun `classifies recoverable runtime CameraDevice error codes`() {
        assertTrue(CameraLifecyclePolicy.isRecoverableRuntimeError(CameraDevice.StateCallback.ERROR_CAMERA_DEVICE))
        assertTrue(CameraLifecyclePolicy.isRecoverableRuntimeError(CameraDevice.StateCallback.ERROR_CAMERA_SERVICE))
        assertTrue(CameraLifecyclePolicy.isRecoverableRuntimeError(CameraDevice.StateCallback.ERROR_CAMERA_IN_USE))
        assertTrue(CameraLifecyclePolicy.isRecoverableRuntimeError(CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE))
        assertTrue(CameraLifecyclePolicy.isRecoverableRuntimeError(CameraDevice.StateCallback.ERROR_CAMERA_DISABLED))
        assertFalse(CameraLifecyclePolicy.isRecoverableRuntimeError(0))
        assertFalse(CameraLifecyclePolicy.isRecoverableRuntimeError(99))
    }

    @Test
    fun `selectFallbackIds skips blocked hidden IDs and falls back to logical parent then same-facing public sensors`() {
        val sensors = listOf(
            sensor(id = "0", facing = "BACK", hidden = false),
            sensor(id = "1", facing = "FRONT", hidden = false),
            sensor(id = "2", facing = "BACK", hidden = true),
            sensor(id = "3", facing = "BACK", hidden = false),
            sensor(id = "4", facing = "FRONT", hidden = true),
        )
        val logicalIds = listOf("0", "1", "3")
        val physByLogical = mapOf("0" to listOf("2", "3"), "1" to listOf("4"))

        // Unblocked hidden back camera tries itself, then logical parent "0", then public back "3", then front "1".
        assertEquals(
            listOf("2", "0", "3", "1"),
            CameraLifecyclePolicy.selectFallbackIds(
                wantedId = "2",
                logicalIds = logicalIds,
                physicalIdsByLogical = physByLogical,
                rawSensors = sensors,
            ),
        )

        // Blocked hidden back camera "2" is skipped immediately in favor of logical parent "0".
        assertEquals(
            listOf("0", "3", "1"),
            CameraLifecyclePolicy.selectFallbackIds(
                wantedId = "2",
                logicalIds = logicalIds,
                physicalIdsByLogical = physByLogical,
                rawSensors = sensors,
                blockedHiddenIds = setOf("2"),
            ),
        )

        // Blocked hidden front camera "4" prefers its public front logical parent "1" before back cameras.
        assertEquals(
            listOf("1", "0", "3"),
            CameraLifecyclePolicy.selectFallbackIds(
                wantedId = "4",
                logicalIds = logicalIds,
                physicalIdsByLogical = physByLogical,
                rawSensors = sensors,
                blockedHiddenIds = setOf("4"),
            ),
        )
    }

    @Test
    fun `pickBestFpsRange chooses exact fixed range or tightest HAL-advertised fallback`() {
        assertNull(CameraLifecyclePolicy.pickBestFpsRange(30, emptyList()))

        assertEquals(
            30 to 30,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 30,
                availableRanges = listOf(15 to 30, 24 to 30, 30 to 30, 60 to 60),
            ),
        )

        // When fixed [30, 30] is not advertised, pick tightest variable range with upper=30.
        assertEquals(
            24 to 30,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 30,
                availableRanges = listOf(10 to 30, 15 to 30, 24 to 30, 15 to 60),
            ),
        )

        // When neither fixed nor variable upper=24 exists, pick closest fixed range.
        assertEquals(
            30 to 30,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 24,
                availableRanges = listOf(15 to 30, 30 to 30, 60 to 60),
            ),
        )
    }

    @Test
    fun `classifies coroutine TimeoutCancellationException as retryable`() {
        val timeoutErr = runBlocking {
            try {
                withTimeout(1L) {
                    kotlinx.coroutines.delay(50L)
                }
                null
            } catch (e: TimeoutCancellationException) {
                e
            }
        }
        assertTrue(timeoutErr != null && CameraLifecyclePolicy.isRetryableOpenFailure(timeoutErr))
    }

    @Test
    fun `foreground resume restarts IDLE, stuck INITIALIZING, first ERROR, and pending-stop STREAMING`() {
        assertTrue(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.IDLE, autoRecoveryAttempted = true))
        assertTrue(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.INITIALIZING, autoRecoveryAttempted = true))
        assertTrue(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.ERROR, autoRecoveryAttempted = false))
        assertFalse(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.ERROR, autoRecoveryAttempted = true))
        assertFalse(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.STREAMING, autoRecoveryAttempted = false, hasPendingStop = false))
        assertTrue(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.STREAMING, autoRecoveryAttempted = false, hasPendingStop = true))
        assertFalse(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.RECORDING, autoRecoveryAttempted = false, hasPendingStop = false))
        assertTrue(CameraLifecyclePolicy.shouldStartOnForeground(EnginePhase.RECORDING, autoRecoveryAttempted = false, hasPendingStop = true))
    }

    @Test
    fun `formats user-facing error 3 and error 4 guidance with retry hint`() {
        val msg3 = CameraLifecyclePolicy.formatCameraError(CameraDevice.StateCallback.ERROR_CAMERA_DISABLED)
        assertTrue(msg3.contains("error 3", ignoreCase = true))
        assertTrue(msg3.contains("RETRY"))

        val msg4 = CameraLifecyclePolicy.formatCameraError(CameraDevice.StateCallback.ERROR_CAMERA_DEVICE)
        assertTrue(msg4.contains("error 4", ignoreCase = true))
        assertTrue(msg4.contains("RETRY"))
    }

    @Test
    fun `pickDefaultYuvSize prefers 4-to-3 open-gate up to 12MP and ignores odd dimensions`() {
        assertEquals(RawSize(1920, 1080), CameraLifecyclePolicy.pickDefaultYuvSize(emptyList()))

        val sizes = listOf(
            RawSize(8000, 6000), // 48MP oversized for real-time YUV ring
            RawSize(4033, 3025), // odd dimensions invalid for 4:2:0 chroma planes
            RawSize(4032, 3024), // 12.2MP 4:3 open gate — ideal
            RawSize(3840, 2160), // 8.3MP 16:9
            RawSize(1920, 1080), // 2.1MP 16:9
        )
        assertEquals(RawSize(4032, 3024), CameraLifecyclePolicy.pickDefaultYuvSize(sizes))

        // Falls back cleanly to non-4:3 even size when no 4:3 size is within budget
        val widescreenOnly = listOf(
            RawSize(3840, 2160),
            RawSize(1920, 1080),
        )
        assertEquals(RawSize(3840, 2160), CameraLifecyclePolicy.pickDefaultYuvSize(widescreenOnly))

        // Falls back to smallest even size when all candidates exceed 12.6MP
        val hugeOnly = listOf(
            RawSize(8000, 6000),
            RawSize(4608, 3456),
        )
        assertEquals(RawSize(4608, 3456), CameraLifecyclePolicy.pickDefaultYuvSize(hugeOnly))
    }

    @Test
    fun `effectiveSaveDng and effectiveOutputMode coerce DNG options off for non-RAW sensors`() {
        assertTrue(CameraLifecyclePolicy.effectiveSaveDng(requested = true, supportsRaw = true))
        assertFalse(CameraLifecyclePolicy.effectiveSaveDng(requested = false, supportsRaw = true))
        assertFalse(CameraLifecyclePolicy.effectiveSaveDng(requested = true, supportsRaw = false))

        assertEquals(
            OutputMode.CINEMA_DNG,
            CameraLifecyclePolicy.effectiveOutputMode(OutputMode.CINEMA_DNG, supportsRaw = true),
        )
        assertEquals(
            OutputMode.VIDEO,
            CameraLifecyclePolicy.effectiveOutputMode(OutputMode.CINEMA_DNG, supportsRaw = false),
        )
        assertEquals(
            OutputMode.VIDEO,
            CameraLifecyclePolicy.effectiveOutputMode(OutputMode.VIDEO, supportsRaw = false),
        )
    }

    @Test
    fun `selectFallbackIds ranks public RAW sensors ahead of public YUV sensors and falls back to YUV`() {
        val mixed = listOf(
            sensor(id = "0", facing = "BACK", hidden = false, supportsRaw = false),
            sensor(id = "3", facing = "BACK", hidden = false, supportsRaw = true),
            sensor(id = "1", facing = "FRONT", hidden = false, supportsRaw = false),
            sensor(id = "2", facing = "BACK", hidden = true, supportsRaw = true),
        )
        // Hidden back RAW "2" rejected -> public back RAW "3" comes before public back YUV "0", then front YUV "1".
        assertEquals(
            listOf("3", "0", "1"),
            CameraLifecyclePolicy.selectFallbackIds(
                wantedId = "2",
                logicalIds = listOf("0", "3", "1"),
                physicalIdsByLogical = emptyMap(),
                rawSensors = mixed,
                blockedHiddenIds = setOf("2"),
            ),
        )

        // Device with zero RAW sensors falls back cleanly across public YUV sensors.
        val yuvOnly = listOf(
            sensor(id = "0", facing = "BACK", hidden = false, supportsRaw = false),
            sensor(id = "1", facing = "FRONT", hidden = false, supportsRaw = false),
        )
        assertEquals(
            listOf("0", "1"),
            CameraLifecyclePolicy.selectFallbackIds(
                wantedId = "0",
                logicalIds = listOf("0", "1"),
                physicalIdsByLogical = emptyMap(),
                rawSensors = yuvOnly,
            ),
        )
    }
}
