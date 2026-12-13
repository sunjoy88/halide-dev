package com.cinemacamera.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.SensorInfo
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Pure lifecycle error classification, fallback sensor ordering, safe FPS range
 * selection, resume decision policy, and retry backoff helper for Camera2
 * opening/resuming after OS backgrounding, hidden physical-ID rejections, or
 * transient HAL resets (e.g. Android ERROR_CAMERA_DEVICE = 4 on vivo/Android 17).
 */
object CameraLifecyclePolicy {

    val OPEN_RETRY_DELAYS_MS = longArrayOf(250L, 600L, 1_200L)

    const val OPEN_CAMERA_TIMEOUT_MS = 4_000L
    const val CONFIGURE_SESSION_TIMEOUT_MS = 4_000L
    const val CLOSE_DEVICE_WAIT_MS = 350L
    const val RUNTIME_RECOVERY_DELAY_MS = 450L
    const val MAX_CONSECUTIVE_RUNTIME_RECOVERIES = 2

    /**
     * Decide whether the foreground reconciler should (re)start the camera stream.
     * Covers IDLE, stuck INITIALIZING (e.g. backgrounded mid-init), first-attempt
     * ERROR recovery, and rapid app-switch races where a background stop was in flight.
     */
    fun shouldStartOnForeground(
        phase: EnginePhase,
        autoRecoveryAttempted: Boolean,
        hasPendingStop: Boolean = false,
    ): Boolean = when (phase) {
        EnginePhase.IDLE -> true
        EnginePhase.INITIALIZING -> true
        EnginePhase.ERROR -> !autoRecoveryAttempted
        EnginePhase.STREAMING, EnginePhase.RECORDING -> hasPendingStop
    }

    /**
     * Whether an open/configure failure is transient and worth retrying with backoff
     * (including HAL reset error 4/5 and transient "unknown device" errors thrown while
     * cameraserver re-enumerates after a HAL crash).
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
     * lost track of a camera ID (e.g., mid-HAL restart), so re-probing `cameraIdList`
     * before the next retry is warranted.
     */
    fun shouldReprobeOnError(error: Throwable): Boolean {
        val msg = error.message?.lowercase().orEmpty()
        return msg.contains("unknown device") ||
            msg.contains("unable to retrieve camera characteristics") ||
            msg.contains("open error 5")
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
     * 4. Any other public RAW-capable sensor.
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
     * Chooses a HAL-supported AE target FPS range for [targetFps] without forcing an
     * unadvertised fixed `[fps, fps]` range (which causes `ERROR_CAMERA_DEVICE = 4`
     * on several vivo/MediaTek LEVEL_3 cameras).
     */
    fun pickBestFpsRange(
        targetFps: Int,
        availableRanges: List<Pair<Int, Int>>,
    ): Pair<Int, Int>? {
        if (availableRanges.isEmpty()) return null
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
