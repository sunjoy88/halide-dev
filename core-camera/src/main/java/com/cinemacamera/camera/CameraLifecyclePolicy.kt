package com.cinemacamera.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice
import com.cinemacamera.domain.EnginePhase
import kotlinx.coroutines.TimeoutCancellationException

/**
 * Pure lifecycle error classification, resume decision policy, and retry backoff
 * helper for Camera2 opening/resuming after OS backgrounding or transient HAL
 * revocation (e.g. Android ERROR_CAMERA_DISABLED = 3 on app switch).
 */
object CameraLifecyclePolicy {

    val OPEN_RETRY_DELAYS_MS = longArrayOf(220L, 500L, 900L)

    const val OPEN_CAMERA_TIMEOUT_MS = 4_000L
    const val CONFIGURE_SESSION_TIMEOUT_MS = 4_000L
    const val CLOSE_DEVICE_WAIT_MS = 350L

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

    fun isRetryableOpenFailure(error: Throwable): Boolean {
        if (error is TimeoutCancellationException) return true
        if (error is CameraAccessException) {
            return when (error.reason) {
                CameraAccessException.CAMERA_IN_USE,
                CameraAccessException.MAX_CAMERAS_IN_USE,
                CameraAccessException.CAMERA_DISABLED,
                CameraAccessException.CAMERA_DISCONNECTED -> true
                else -> false
            }
        }
        val msg = error.message?.lowercase().orEmpty()
        return msg.contains("open error 1") ||
            msg.contains("open error 2") ||
            msg.contains("open error 3") ||
            msg.contains("disconnected") ||
            msg.contains("session configure failed") ||
            msg.contains("timed out") ||
            msg.contains("timeout") ||
            msg.contains("closed while")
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
