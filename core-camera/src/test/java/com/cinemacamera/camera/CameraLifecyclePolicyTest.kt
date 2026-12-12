package com.cinemacamera.camera

import android.hardware.camera2.CameraDevice
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraLifecyclePolicyTest {

    @Test
    fun `classifies Android ERROR_CAMERA_DISABLED and transient disconnects as retryable`() {
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 3")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 1")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("disconnected")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("session configure failed")))
        assertFalse(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 4")))
        assertFalse(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalArgumentException("unsupported size")))
    }

    @Test
    fun `formats user-facing error 3 guidance with retry hint`() {
        val msg = CameraLifecyclePolicy.formatCameraError(CameraDevice.StateCallback.ERROR_CAMERA_DISABLED)
        assertTrue(msg.contains("error 3", ignoreCase = true))
        assertTrue(msg.contains("RETRY"))
    }
}
