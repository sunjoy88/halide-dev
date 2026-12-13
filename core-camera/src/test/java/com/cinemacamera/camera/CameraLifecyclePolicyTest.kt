package com.cinemacamera.camera

import android.hardware.camera2.CameraDevice
import com.cinemacamera.domain.EnginePhase
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("camera timed out")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("camera closed while opening")))
        assertTrue(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("session closed while configuring")))
        assertFalse(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalStateException("open error 4")))
        assertFalse(CameraLifecyclePolicy.isRetryableOpenFailure(IllegalArgumentException("unsupported size")))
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
    fun `formats user-facing error 3 guidance with retry hint`() {
        val msg = CameraLifecyclePolicy.formatCameraError(CameraDevice.StateCallback.ERROR_CAMERA_DISABLED)
        assertTrue(msg.contains("error 3", ignoreCase = true))
        assertTrue(msg.contains("RETRY"))
    }
}
