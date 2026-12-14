package com.cinemacamera.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.SensorInfo
import com.cinemacamera.domain.StabilizationMode
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Pure lifecycle error classification, live-ID fallback sensor ordering, safe FPS range
 * selection (variable lower bound in Photo AE vs strict CFR in Video), resume decision
 * policy (including runtime permission & surface readiness), and retry backoff helper
 * for Camera2 opening/resuming on Android 13–17 and vivo/BBK HALs.
 */
object CameraLifecyclePolicy {

    val OPEN_RETRY_DELAYS_MS = longArrayOf(250L, 600L, 1_200L)

    const val OPEN_CAMERA_TIMEOUT_MS = 4_000L
    const val CONFIGURE_SESSION_TIMEOUT_MS = 4_000L
    const val AVAILABILITY_WAIT_TIMEOUT_MS = 1_500L
    const val CLOSE_DEVICE_WAIT_MS = 350L
    const val RUNTIME_RECOVERY_DELAY_MS = 450L
    const val MAX_CONSECUTIVE_RUNTIME_RECOVERIES = 2

    /**
     * Decide whether the foreground reconciler should (re)start the camera stream.
     * Refuses to start whenever runtime CAMERA permission has been revoked (e.g.
     * Android "Only this time" temporary permissions expiring in background).
     */
    fun shouldStartOnForeground(
        phase: EnginePhase,
        autoRecoveryAttempted: Boolean,
        hasPendingStop: Boolean = false,
        hasCameraPermission: Boolean = true,
        hasPreviewSurface: Boolean = true,
    ): Boolean {
        if (!hasCameraPermission || !hasPreviewSurface) return false
        return when (phase) {
            EnginePhase.IDLE -> true
            EnginePhase.INITIALIZING -> true
            EnginePhase.ERROR -> !autoRecoveryAttempted
            EnginePhase.STREAMING, EnginePhase.RECORDING -> hasPendingStop
        }
    }

    /**
     * Whether an open/configure failure is transient and worth retrying with backoff
     * (including HAL reset error 4/5 and transient "unknown device" errors thrown while
     * cameraserver re-enumerates after a HAL crash or permission grant).
     */
    fun isRetryableOpenFailure(error: Throwable): Boolean {
        if (error is TimeoutCancellationException) return true
        if (error is CameraAccessException) {
            return when (error.reason) {
                CameraAccessException.CAMERA_IN_USE,
                CameraAccessException.MAX_CAMERAS_IN_USE,
                CameraAccessException.CAMERA_DISABLED,
                CameraAccessException.CAMERA_DISCONNECTED,
                CameraAccessException.CAMERA_ERROR -> true
                else -> false
            }
        }
        val msg = error.message?.lowercase().orEmpty()
        return msg.contains("open error 1") ||
            msg.contains("open error 2") ||
            msg.contains("open error 3") ||
            msg.contains("open error 4") ||
            msg.contains("open error 5") ||
            msg.contains("unknown device") ||
            msg.contains("unable to retrieve camera characteristics") ||
            msg.contains("no live camera") ||
            msg.contains("disconnected") ||
            msg.contains("session configure failed") ||
            msg.contains("timed out") ||
            msg.contains("timeout") ||
            msg.contains("closed while")
    }

    /**
     * True when opening a hidden physical camera ID failed in a way that indicates
     * the OEM HAL / Android CameraService refuses direct opens on that hidden ID
     * (e.g. `getCameraCharacteristics: Unable to retrieve camera characteristics
     * for unknown device` or `ERROR_CAMERA_DEVICE = 4`).
     */
    fun isHiddenPhysicalIdRejection(error: Throwable): Boolean {
        if (error is SecurityException) return true
        val msg = error.message?.lowercase().orEmpty()
        if (error is IllegalArgumentException && (
                msg.contains("unknown device") ||
                    msg.contains("unable to retrieve camera characteristics") ||
                    msg.contains("invalid camera")
                )
        ) {
            return true
        }
        if (error is CameraAccessException && error.reason == CameraAccessException.CAMERA_ERROR) {
            return true
        }
        return msg.contains("unknown device") ||
            msg.contains("unable to retrieve camera characteristics") ||
            msg.contains("open error 4") ||
            msg.contains("session configure failed")
    }

    /**
     * True when `getCameraCharacteristics` / `openCamera` failed because CameraService
     * lost track of a camera ID (e.g., mid-HAL restart on Android 17), so waiting on
     * `AvailabilityCallback` and re-probing `cameraIdList` before the next retry is warranted.
     */
    fun shouldReprobeOnError(error: Throwable): Boolean {
        if (error is CameraAccessException &&
            (error.reason == CameraAccessException.CAMERA_DISCONNECTED ||
                error.reason == CameraAccessException.CAMERA_ERROR)
        ) {
            return true
        }
        val msg = error.message?.lowercase().orEmpty()
        return msg.contains("unknown device") ||
            msg.contains("unable to retrieve camera characteristics") ||
            msg.contains("no live camera") ||
            msg.contains("open error 4") ||
            msg.contains("open error 5") ||
            msg.contains("disconnected")
    }

    /**
     * Whether a runtime `CameraDevice.StateCallback.onError` code should trigger
     * bounded automatic stream recovery before surfacing ERROR to the user.
     */
    fun isRecoverableRuntimeError(errorCode: Int): Boolean = when (errorCode) {
        CameraDevice.StateCallback.ERROR_CAMERA_DEVICE,
        CameraDevice.StateCallback.ERROR_CAMERA_SERVICE,
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE,
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE,
        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED -> true
        else -> false
    }

    /**
     * Builds the ordered fallback camera ID list when opening [wantedId]:
     * 1. [wantedId] itself (unless it is a hidden physical ID already known to fail).
     * 2. Its logical parent camera (if [wantedId] is a physical sub-camera).
     * 3. Public (non-hidden) RAW-capable sensors matching [wantedId]'s facing.
     * 4. Any other public RAW-capable sensor, then public YUV sensors.
     * 5. Public logical IDs from `cameraIdList` as a last resort.
     */
    fun selectFallbackIds(
        wantedId: String,
        logicalIds: List<String>,
        physicalIdsByLogical: Map<String, List<String>>,
        rawSensors: List<SensorInfo>,
        blockedHiddenIds: Set<String> = emptySet(),
    ): List<String> {
        val wantedSensor = rawSensors.firstOrNull { it.id == wantedId }
        val wantedFacing = wantedSensor?.facing
        val isWantedBlockedHidden = wantedId in blockedHiddenIds && (wantedSensor?.hidden == true || wantedId !in logicalIds)

        return buildList {
            if (wantedId.isNotBlank() && !isWantedBlockedHidden) {
                add(wantedId)
            }
            // Logical parent advertising this physical sub-camera
            physicalIdsByLogical.entries
                .firstOrNull { wantedId in it.value }
                ?.let { add(it.key) }

            // Public RAW-capable sensors with the same facing first (e.g., public BACK "0" for hidden BACK "2")
            if (wantedFacing != null) {
                rawSensors.filter { !it.hidden && it.supportsRaw && it.facing == wantedFacing }.forEach { add(it.id) }
                rawSensors.filter { !it.hidden && !it.supportsRaw && it.facing == wantedFacing }.forEach { add(it.id) }
            }
            // Any other public RAW-capable sensor, then other public YUV sensors
            rawSensors.filter { !it.hidden && it.supportsRaw }.forEach { add(it.id) }
            rawSensors.filter { !it.hidden && !it.supportsRaw }.forEach { add(it.id) }

            // Public logical IDs as final fallback
            logicalIds.forEach { add(it) }

            // If every public option was empty, still try wantedId once
            if (isEmpty() && wantedId.isNotBlank()) {
                add(wantedId)
            }
        }.filter { it.isNotBlank() }.distinct()
    }

    /**
     * Filters and orders candidate camera IDs against the LIVE [liveCameraIds] returned
     * by `cameraManager.cameraIdList` right before `openCamera`, guaranteeing we never
     * attempt to open a hardcoded or stale persisted ID (such as `"0"`) that Android's
     * `cameraserver` does not currently advertise.
     */
    fun resolveLiveCandidateIds(
        wantedId: String?,
        liveCameraIds: List<String>,
        physicalIdsByLogical: Map<String, List<String>>,
        rawSensors: List<SensorInfo>,
        blockedHiddenIds: Set<String> = emptySet(),
    ): List<String> {
        if (liveCameraIds.isEmpty()) return emptyList()
        val liveSet = liveCameraIds.toSet()
        val advertisedPhysical = physicalIdsByLogical.values.flatten().toSet()
        val effectiveWanted = when {
            !wantedId.isNullOrBlank() && wantedId in liveSet -> wantedId
            !wantedId.isNullOrBlank() && wantedId in advertisedPhysical && wantedId !in blockedHiddenIds -> wantedId
            else -> rawSensors.firstOrNull { it.id in liveSet }?.id ?: liveCameraIds.first()
        }
        val ordered = selectFallbackIds(
            wantedId = effectiveWanted,
            logicalIds = liveCameraIds,
            physicalIdsByLogical = physicalIdsByLogical,
            rawSensors = rawSensors,
            blockedHiddenIds = blockedHiddenIds,
        )
        return ordered.filter { id ->
            id in liveSet || (id in advertisedPhysical && id !in blockedHiddenIds)
        }.ifEmpty { liveCameraIds }.distinct()
    }

    /**
     * Picks the best Standard YUV (`YUV_420_888`) stream size: prefers open-gate
     * even dimensions up to ~12.6 MP (`4096x3072`) so GPU film rendering, scopes,
     * and video encoding run smoothly at 30 fps without overwhelming midrange SoCs.
     */
    fun pickDefaultYuvSize(sizes: List<com.cinemacamera.domain.RawSize>): com.cinemacamera.domain.RawSize {
        val even = sizes.filter { it.width >= 640 && it.height >= 480 && (it.width and 1) == 0 && (it.height and 1) == 0 }
        val pool = even.ifEmpty { sizes }
        if (pool.isEmpty()) return com.cinemacamera.domain.RawSize(1920, 1080)
        val maxArea = 4096L * 3072L
        val fitting = pool.filter { it.width.toLong() * it.height <= maxArea }
        // Prefer 4:3 open-gate sizes within the cap when available (e.g., 4032x3024, 2560x1920, 1920x1440)
        val openGate = fitting.filter {
            val ratio = it.width.toFloat() / it.height.toFloat()
            ratio in 1.25f..1.42f && it.width >= 1280
        }
        return openGate.maxByOrNull { it.width.toLong() * it.height }
            ?: fitting.maxByOrNull { it.width.toLong() * it.height }
            ?: pool.minByOrNull { it.width.toLong() * it.height }
            ?: com.cinemacamera.domain.RawSize(1920, 1080)
    }

    /** Effective RAW DNG still export flag (false whenever active sensor is Standard YUV). */
    fun effectiveSaveDng(requested: Boolean, supportsRaw: Boolean): Boolean = requested && supportsRaw

    /** Effective video output mode (forces MP4 VIDEO whenever active sensor is Standard YUV). */
    fun effectiveOutputMode(
        requested: com.cinemacamera.domain.OutputMode,
        supportsRaw: Boolean,
    ): com.cinemacamera.domain.OutputMode =
        if (supportsRaw) requested else com.cinemacamera.domain.OutputMode.VIDEO

    /**
     * Single-source zoom split between Camera2 `CONTROL_ZOOM_RATIO` and the GPU
     * composite digital crop so the two never multiply together (preventing 4x-at-2x
     * and 25x-at-5x double-zoom pixelation).
     */
    data class ZoomSplit(
        val hardwareZoom: Float,
        val gpuDigitalZoom: Float,
    )

    fun resolveZoomSplit(
        requestedZoom: Float,
        isRawStream: Boolean,
        isPhysicalBoundOnLogicalParent: Boolean = false,
        hardwareZoomMin: Float = 1f,
        hardwareZoomMax: Float = 1f,
    ): ZoomSplit {
        val req = requestedZoom.coerceIn(0.4f, 16f)
        // RAW16 sensor buffers are not cropped by CONTROL_ZOOM_RATIO (and setting it can
        // trigger unwanted logical lens swaps or glitch exposure), while physical streams
        // bound through a logical parent must leave parent CONTROL_ZOOM_RATIO at 1.0x.
        if (isRawStream || isPhysicalBoundOnLogicalParent) {
            return ZoomSplit(
                hardwareZoom = 1f,
                gpuDigitalZoom = req.coerceAtLeast(1f),
            )
        }
        val minH = hardwareZoomMin.coerceAtLeast(0.4f)
        val maxH = hardwareZoomMax.coerceAtLeast(minH)
        val hw = req.coerceIn(minH, maxH)
        val residualGpu = if (req > maxH + 0.001f) (req / maxH).coerceAtLeast(1f) else 1f
        return ZoomSplit(
            hardwareZoom = hw,
            gpuDigitalZoom = residualGpu,
        )
    }

    /**
     * Resolved Camera2 OIS/EIS keys and GPU gyro EIS parameters for a capture request.
     * Enforces mutual exclusion between HAL video EIS and explicit OIS on YUV video streams
     * (per Android Camera2 contract so OEM HALs do not fight over OIS actuators), while
     * keeping OIS explicitly ON and pairing it with GPU gyro EIS on RAW16 video streams.
     */
    data class StabilizationRequestConfig(
        val oisMode: Int?,
        val videoStabMode: Int?,
        val useGpuGyroEis: Boolean,
        val gpuCropScale: Float,
        val oisActive: Boolean = false,
        val enableOisDataTelemetry: Boolean = false,
    )

    fun resolveStabilizationRequest(
        mode: StabilizationMode,
        isVideoMode: Boolean,
        isRawStream: Boolean,
        availableOisModes: IntArray,
        availableVideoStabModes: IntArray,
        availableOisDataModes: IntArray = IntArray(0),
    ): StabilizationRequestConfig {
        val hasOisOn = availableOisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        val hasOisOff = availableOisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF)
        val hasOisDataOn = availableOisDataModes.contains(CameraMetadata.STATISTICS_OIS_DATA_MODE_ON)
        val hasPreviewStab = availableVideoStabModes.contains(
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION,
        )
        val hasVideoStabOn = availableVideoStabModes.contains(
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON,
        )
        val hasVideoStabOff = availableVideoStabModes.contains(
            CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF,
        )
        val oisOn = if (hasOisOn) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON else null
        val oisOff = if (hasOisOff) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF else null
        val eisOff = if (hasVideoStabOff) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF else null

        return when (mode) {
            StabilizationMode.OFF -> StabilizationRequestConfig(
                oisMode = oisOff,
                videoStabMode = eisOff,
                useGpuGyroEis = false,
                gpuCropScale = 1f,
                oisActive = false,
                enableOisDataTelemetry = false,
            )

            StabilizationMode.OIS -> StabilizationRequestConfig(
                oisMode = oisOn,
                videoStabMode = eisOff,
                useGpuGyroEis = false,
                gpuCropScale = 1f,
                oisActive = hasOisOn,
                enableOisDataTelemetry = false,
            )

            StabilizationMode.AUTO, StabilizationMode.ACTIVE -> {
                val gpuCrop = if (mode == StabilizationMode.ACTIVE) 1.16f else 1.10f
                when {
                    !isVideoMode -> StabilizationRequestConfig(
                        oisMode = oisOn,
                        videoStabMode = eisOff,
                        useGpuGyroEis = false,
                        gpuCropScale = 1f,
                        oisActive = hasOisOn,
                        enableOisDataTelemetry = false,
                    )

                    !isRawStream && hasPreviewStab -> StabilizationRequestConfig(
                        // Android 13+ PREVIEW_STABILIZATION coordinates OIS+EIS internally across preview & encode.
                        oisMode = oisOff,
                        videoStabMode = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_PREVIEW_STABILIZATION,
                        useGpuGyroEis = false,
                        gpuCropScale = 1f,
                        oisActive = false,
                        enableOisDataTelemetry = false,
                    )

                    !isRawStream && hasVideoStabOn -> StabilizationRequestConfig(
                        oisMode = oisOff,
                        videoStabMode = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON,
                        useGpuGyroEis = false,
                        gpuCropScale = 1f,
                        oisActive = false,
                        enableOisDataTelemetry = false,
                    )

                    else -> StabilizationRequestConfig(
                        // RAW16 video (or YUV HAL lacking EIS): hardware OIS + frame-locked rolling-shutter GPU EIS.
                        oisMode = oisOn,
                        videoStabMode = eisOff,
                        useGpuGyroEis = true,
                        gpuCropScale = gpuCrop,
                        oisActive = hasOisOn,
                        enableOisDataTelemetry = hasOisOn && hasOisDataOn,
                    )
                }
            }
        }
    }

    /**
     * Chooses a HAL-supported AE target FPS range for [targetFps] without forcing an
     * unadvertised fixed `[fps, fps]` range (which causes `ERROR_CAMERA_DEVICE = 4`
     * on several vivo/MediaTek LEVEL_3 cameras).
     *
     * When [allowVariableLowerBound] is true (Auto-Exposure PHOTO mode), adapts dynamically
     * to live gyroscope [motionState]:
     * - [MotionState.STEADY]: prefers variable `[8..20, targetFps]` so OIS enables slower,
     *   low-ISO shutters indoors.
     * - [MotionState.HANDHELD]: prefers brisker `[20..24, targetFps]` or `[targetFps, targetFps]`
     *   to prevent handheld blur while walking.
     * - [MotionState.VEHICLE]: prefers the highest anti-blur FPS floor (`[30, 60]`, `[30, 30]`,
     *   or highest lower bound `>= 24`) to freeze vehicle bumps and road vibration.
     */
    fun pickBestFpsRange(
        targetFps: Int,
        availableRanges: List<Pair<Int, Int>>,
        allowVariableLowerBound: Boolean = false,
        motionState: MotionState = MotionState.STEADY,
    ): Pair<Int, Int>? {
        if (availableRanges.isEmpty()) return null
        if (allowVariableLowerBound) {
            when (motionState) {
                MotionState.STEADY -> {
                    val photoFriendly = availableRanges.filter { it.second == targetFps && it.first < it.second }
                    photoFriendly
                        .filter { it.first in 8..20 }
                        .minByOrNull { it.first }
                        ?.let { return it }
                    photoFriendly.minByOrNull { it.first }?.let { return it }
                }

                MotionState.HANDHELD -> {
                    val brisk = availableRanges.filter { it.second == targetFps && it.first in 20..targetFps }
                    brisk.filter { it.first < it.second }
                        .maxByOrNull { it.first }
                        ?.let { return it }
                    brisk.firstOrNull { it.first == targetFps && it.second == targetFps }
                        ?.let { return it }
                }

                MotionState.VEHICLE -> {
                    // Prioritize high lower-bound FPS ranges (e.g. [30, 60] or [30, 30]) to force faster shutters.
                    val antiBlur = availableRanges.filter { it.first >= 24 && it.second >= targetFps }
                    antiBlur
                        .maxWithOrNull(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
                        ?.let { return it }
                    availableRanges
                        .maxWithOrNull(compareBy<Pair<Int, Int>>({ it.first }, { it.second }))
                        ?.let { return it }
                }
            }
        }
        // 1. Exact fixed CFR match [targetFps, targetFps]
        availableRanges.firstOrNull { it.first == targetFps && it.second == targetFps }?.let { return it }
        // 2. Variable range whose ceiling matches targetFps, preferring the tightest lower bound
        availableRanges.filter { it.second == targetFps }
            .maxByOrNull { it.first }
            ?.let { return it }
        // 3. Fixed range closest to targetFps (without exceeding if possible)
        availableRanges.filter { it.first == it.second }
            .minByOrNull { kotlin.math.abs(it.second - targetFps) }
            ?.let { return it }
        // 4. Closest available ceiling
        return availableRanges.minByOrNull { kotlin.math.abs(it.second - targetFps) }
    }

    fun formatCameraError(errorCode: Int): String = when (errorCode) {
        CameraDevice.StateCallback.ERROR_CAMERA_DISABLED ->
            "Camera paused by Android (error 3) — tap RETRY to resume"
        CameraDevice.StateCallback.ERROR_CAMERA_IN_USE ->
            "Camera in use by another app (error 1) — tap RETRY"
        CameraDevice.StateCallback.ERROR_MAX_CAMERAS_IN_USE ->
            "Maximum cameras active (error 2) — tap RETRY"
        CameraDevice.StateCallback.ERROR_CAMERA_DEVICE ->
            "Camera device reset (error 4) — tap RETRY"
        CameraDevice.StateCallback.ERROR_CAMERA_SERVICE ->
            "Camera service disconnected (error 5) — tap RETRY"
        else -> "Camera error $errorCode — tap RETRY"
    }
}
