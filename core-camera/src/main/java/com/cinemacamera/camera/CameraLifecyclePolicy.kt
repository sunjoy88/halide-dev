package com.cinemacamera.camera

import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraDevice

/**
 * Pure lifecycle error classification and retry backoff helper for Camera2
 * opening/resuming after OS backgrounding or transient HAL revocation
 * (e.g. Android ERROR_CAMERA_DISABLED = 3 on app switch).
 */
object CameraLifecyclePolicy {

    val OPEN_RETRY_DELAYS_MS = longArrayOf(220L, 500L, 900L)

    fun isRetryableOpenFailure(error: Throwable): Boolean {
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
            msg.contains("session configure failed")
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
