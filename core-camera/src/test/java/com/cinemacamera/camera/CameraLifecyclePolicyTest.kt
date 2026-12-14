package com.cinemacamera.camera

import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.OutputMode
import com.cinemacamera.domain.RawSize
import com.cinemacamera.domain.SensorInfo
import com.cinemacamera.domain.StabilizationMode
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

    @Test
    fun `resolveLiveCandidateIds drops stale persisted IDs and handles empty live cameraIdList`() {
        val sensors = listOf(
            sensor(id = "0", facing = "BACK", hidden = false, supportsRaw = true),
            sensor(id = "2", facing = "BACK", hidden = false, supportsRaw = true),
            sensor(id = "1", facing = "FRONT", hidden = false, supportsRaw = false),
        )

        // When live cameraIdList no longer contains stale persisted "0", "0" must never be attempted.
        val resolved = CameraLifecyclePolicy.resolveLiveCandidateIds(
            wantedId = "0",
            liveCameraIds = listOf("2", "1"),
            physicalIdsByLogical = emptyMap(),
            rawSensors = sensors,
        )
        assertEquals(listOf("2", "1"), resolved)
        assertFalse("0" in resolved)

        // Empty live cameraIdList returns empty candidates so engine waits for AvailabilityCallback.
        assertEquals(
            emptyList<String>(),
            CameraLifecyclePolicy.resolveLiveCandidateIds(
                wantedId = "0",
                liveCameraIds = emptyList(),
                physicalIdsByLogical = emptyMap(),
                rawSensors = sensors,
            ),
        )

        // Blocked hidden physical ID is excluded even if advertised by a live logical camera.
        val withPhysical = CameraLifecyclePolicy.resolveLiveCandidateIds(
            wantedId = "5",
            liveCameraIds = listOf("2", "1"),
            physicalIdsByLogical = mapOf("2" to listOf("5")),
            rawSensors = sensors + sensor(id = "5", facing = "BACK", hidden = true, supportsRaw = true),
            blockedHiddenIds = setOf("5"),
        )
        assertEquals(listOf("2", "1"), withPhysical)
    }

    @Test
    fun `pickBestFpsRange prefers variable lower bound in Photo AE and fixed CFR in Video`() {
        val ranges = listOf(5 to 30, 10 to 30, 15 to 30, 24 to 30, 30 to 30, 60 to 60)

        // Photo AE prefers variable shutter floor inside 8..20 fps for lower indoor ISO noise.
        assertEquals(
            10 to 30,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 30,
                availableRanges = ranges,
                allowVariableLowerBound = true,
            ),
        )

        // Video CFR still locks to [30, 30].
        assertEquals(
            30 to 30,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 30,
                availableRanges = ranges,
                allowVariableLowerBound = false,
            ),
        )
    }

    @Test
    fun `foreground resume refuses to start without live camera permission or preview surface`() {
        assertFalse(
            CameraLifecyclePolicy.shouldStartOnForeground(
                phase = EnginePhase.IDLE,
                autoRecoveryAttempted = false,
                hasCameraPermission = false,
                hasPreviewSurface = true,
            ),
        )
        assertFalse(
            CameraLifecyclePolicy.shouldStartOnForeground(
                phase = EnginePhase.IDLE,
                autoRecoveryAttempted = false,
                hasCameraPermission = true,
                hasPreviewSurface = false,
            ),
        )
        assertTrue(
            CameraLifecyclePolicy.shouldStartOnForeground(
                phase = EnginePhase.IDLE,
                autoRecoveryAttempted = false,
                hasCameraPermission = true,
                hasPreviewSurface = true,
            ),
        )
    }

    @Test
    fun `classifies no live camera and HAL disconnect errors for reprobe and retry`() {
        val noLive = IllegalStateException("No live camera IDs reported by CameraManager")
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(noLive))
        assertTrue(CameraLifecyclePolicy.shouldReprobeOnError(noLive))

        val err4 = IllegalStateException("open error 4")
        assertTrue(CameraLifecyclePolicy.shouldReprobeOnError(err4))
    }

    @Test
    fun `resolveZoomSplit prevents Camera2 and GPU double-zoom across RAW, YUV, and physical-bound streams`() {
        // RAW16 stream: Camera2 CONTROL_ZOOM_RATIO stays at 1.0x; GPU handles 2.0x bicubic crop.
        val raw2x = CameraLifecyclePolicy.resolveZoomSplit(
            requestedZoom = 2.0f,
            isRawStream = true,
            hardwareZoomMin = 0.6f,
            hardwareZoomMax = 10.0f,
        )
        assertEquals(1.0f, raw2x.hardwareZoom, 1e-4f)
        assertEquals(2.0f, raw2x.gpuDigitalZoom, 1e-4f)

        // Standard YUV stream within HAL range: hardware handles 2.0x; GPU stays at 1.0x (zero double-zoom).
        val yuv2x = CameraLifecyclePolicy.resolveZoomSplit(
            requestedZoom = 2.0f,
            isRawStream = false,
            hardwareZoomMin = 0.6f,
            hardwareZoomMax = 10.0f,
        )
        assertEquals(2.0f, yuv2x.hardwareZoom, 1e-4f)
        assertEquals(1.0f, yuv2x.gpuDigitalZoom, 1e-4f)

        // Standard YUV logical ultrawide (0.6x): hardware handles 0.6x; GPU stays 1.0x.
        val yuvUw = CameraLifecyclePolicy.resolveZoomSplit(
            requestedZoom = 0.6f,
            isRawStream = false,
            hardwareZoomMin = 0.6f,
            hardwareZoomMax = 10.0f,
        )
        assertEquals(0.6f, yuvUw.hardwareZoom, 1e-4f)
        assertEquals(1.0f, yuvUw.gpuDigitalZoom, 1e-4f)

        // Standard YUV past HAL upper bound: hardware saturates at max, GPU takes only residual ratio.
        val yuvPastMax = CameraLifecyclePolicy.resolveZoomSplit(
            requestedZoom = 12.0f,
            isRawStream = false,
            hardwareZoomMin = 0.6f,
            hardwareZoomMax = 10.0f,
        )
        assertEquals(10.0f, yuvPastMax.hardwareZoom, 1e-4f)
        assertEquals(1.2f, yuvPastMax.gpuDigitalZoom, 1e-4f)

        // Physical sub-camera bound through logical parent: keep parent CONTROL_ZOOM_RATIO at 1.0x.
        val physBound = CameraLifecyclePolicy.resolveZoomSplit(
            requestedZoom = 1.5f,
            isRawStream = false,
            isPhysicalBoundOnLogicalParent = true,
            hardwareZoomMin = 0.6f,
            hardwareZoomMax = 10.0f,
        )
        assertEquals(1.0f, physBound.hardwareZoom, 1e-4f)
        assertEquals(1.5f, physBound.gpuDigitalZoom, 1e-4f)
    }

    @Test
    fun `resolveStabilizationRequest routes OIS, Preview EIS, and RAW GPU EIS without HAL conflict`() {
        val oisAvail = intArrayOf(
            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF,
            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON,
        )
        val eisAvail = intArrayOf(
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON,
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION,
        )

        // OFF disables both OIS and EIS and GPU EIS.
        val off = CameraLifecyclePolicy.resolveStabilizationRequest(
            mode = StabilizationMode.OFF,
            isVideoMode = true,
            isRawStream = true,
            availableOisModes = oisAvail,
            availableVideoStabModes = eisAvail,
        )
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF, off.oisMode)
        assertEquals(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF, off.videoStabMode)
        assertFalse(off.useGpuGyroEis)
        assertEquals(1.0f, off.gpuCropScale, 1e-4f)

        // OIS mode enables hardware OIS only with zero crop.
        val oisOnly = CameraLifecyclePolicy.resolveStabilizationRequest(
            mode = StabilizationMode.OIS,
            isVideoMode = true,
            isRawStream = false,
            availableOisModes = oisAvail,
            availableVideoStabModes = eisAvail,
        )
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON, oisOnly.oisMode)
        assertEquals(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF, oisOnly.videoStabMode)
        assertFalse(oisOnly.useGpuGyroEis)

        // PHOTO AUTO enables hardware OIS and keeps video EIS OFF (no crop on stills).
        val photoAuto = CameraLifecyclePolicy.resolveStabilizationRequest(
            mode = StabilizationMode.AUTO,
            isVideoMode = false,
            isRawStream = true,
            availableOisModes = oisAvail,
            availableVideoStabModes = eisAvail,
        )
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON, photoAuto.oisMode)
        assertEquals(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF, photoAuto.videoStabMode)
        assertFalse(photoAuto.useGpuGyroEis)

        // YUV VIDEO AUTO prefers Android 13+ PREVIEW_STABILIZATION and sets explicit OIS OFF to avoid HAL conflict.
        val yuvVideo = CameraLifecyclePolicy.resolveStabilizationRequest(
            mode = StabilizationMode.AUTO,
            isVideoMode = true,
            isRawStream = false,
            availableOisModes = oisAvail,
            availableVideoStabModes = eisAvail,
        )
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF, yuvVideo.oisMode)
        assertEquals(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION, yuvVideo.videoStabMode)
        assertFalse(yuvVideo.useGpuGyroEis)

        val oisDataAvail = intArrayOf(
            CameraMetadata.STATISTICS_OIS_DATA_MODE_OFF,
            CameraMetadata.STATISTICS_OIS_DATA_MODE_ON,
        )

        // RAW16 VIDEO AUTO keeps OIS ON, requests OIS telemetry, HAL EIS OFF, and activates 1.10x GPU gyro EIS.
        val rawVideoAuto = CameraLifecyclePolicy.resolveStabilizationRequest(
            mode = StabilizationMode.AUTO,
            isVideoMode = true,
            isRawStream = true,
            availableOisModes = oisAvail,
            availableVideoStabModes = eisAvail,
            availableOisDataModes = oisDataAvail,
        )
        assertEquals(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON, rawVideoAuto.oisMode)
        assertEquals(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF, rawVideoAuto.videoStabMode)
        assertTrue(rawVideoAuto.useGpuGyroEis)
        assertTrue(rawVideoAuto.oisActive)
        assertTrue(rawVideoAuto.enableOisDataTelemetry)
        assertEquals(1.10f, rawVideoAuto.gpuCropScale, 1e-4f)

        // RAW16 VIDEO ACTIVE uses deeper 1.16x GPU gyro EIS margin.
        val rawVideoActive = CameraLifecyclePolicy.resolveStabilizationRequest(
            mode = StabilizationMode.ACTIVE,
            isVideoMode = true,
            isRawStream = true,
            availableOisModes = oisAvail,
            availableVideoStabModes = eisAvail,
            availableOisDataModes = IntArray(0),
        )
        assertTrue(rawVideoActive.useGpuGyroEis)
        assertTrue(rawVideoActive.oisActive)
        assertFalse(rawVideoActive.enableOisDataTelemetry)
        assertEquals(1.16f, rawVideoActive.gpuCropScale, 1e-4f)
    }

    @Test
    fun `pickBestFpsRange adapts Photo Auto-AE shutter floor from STEADY to HANDHELD to VEHICLE`() {
        val ranges = listOf(10 to 30, 15 to 30, 24 to 30, 30 to 30, 30 to 60)

        assertEquals(
            10 to 30,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 30,
                availableRanges = ranges,
                allowVariableLowerBound = true,
                motionState = MotionState.STEADY,
            ),
        )
        assertEquals(
            24 to 30,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 30,
                availableRanges = ranges,
                allowVariableLowerBound = true,
                motionState = MotionState.HANDHELD,
            ),
        )
        assertEquals(
            30 to 60,
            CameraLifecyclePolicy.pickBestFpsRange(
                targetFps = 30,
                availableRanges = ranges,
                allowVariableLowerBound = true,
                motionState = MotionState.VEHICLE,
            ),
        )
    }
}
