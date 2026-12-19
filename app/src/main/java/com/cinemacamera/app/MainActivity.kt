package com.cinemacamera.app

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.cinemacamera.app.ui.CameraScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var orientationListener: OrientationEventListener? = null
    private var lastSnappedDeg = -1
    private var permissionPromptInFlight = false
    private var permissionPromptDismissedOnce = false

    private fun currentDisplayRotationDegrees(): Int = when (display?.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    private fun syncDisplayRotation() {
        val rot = currentDisplayRotationDegrees()
        viewModel.setDisplayRotationDegrees(rot)
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun syncPermissionsAndForeground(requestIfMissing: Boolean) {
        if (hasCameraPermission()) {
            permissionPromptDismissedOnce = false
            viewModel.onPermissionsGranted(micGranted = hasMicPermission())
            viewModel.onAppForegrounded()
        } else {
            viewModel.onCameraPermissionRevoked()
            if (requestIfMissing && !permissionPromptInFlight && !permissionPromptDismissedOnce) {
                permissionPromptInFlight = true
                requestPermissions.launch(
                    arrayOf(
                        Manifest.permission.CAMERA,
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.BLUETOOTH_CONNECT,
                    ),
                )
            }
        }
    }

    private val requestPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        permissionPromptInFlight = false
        if (grants[Manifest.permission.CAMERA] == true || hasCameraPermission()) {
            permissionPromptDismissedOnce = false
            viewModel.onPermissionsGranted(
                micGranted = grants[Manifest.permission.RECORD_AUDIO] == true || hasMicPermission(),
            )
            viewModel.onAppForegrounded()
        } else {
            permissionPromptDismissedOnce = true
            viewModel.onCameraPermissionRevoked()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Lock UI strictly to portrait; OrientationEventListener drives EXIF/video rotation and the telemetry bar tilt.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        syncDisplayRotation()

        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                syncDisplayRotation()
                if (orientation == ORIENTATION_UNKNOWN) return
                val snapped = when {
                    orientation >= 320 || orientation < 40 -> 0
                    orientation in 50..130 -> 90
                    orientation in 140..220 -> 180
                    orientation in 230..310 -> 270
                    else -> return
                }
                if (snapped != lastSnappedDeg) {
                    lastSnappedDeg = snapped
                    viewModel.setDeviceOrientationDegrees(snapped)
                }
            }
        }

        syncPermissionsAndForeground(requestIfMissing = true)

        setContent {
            CameraScreen(viewModel)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncDisplayRotation()
    }

    override fun onStart() {
        super.onStart()
        syncDisplayRotation()
        // Re-verify runtime permission on every foreground entry to handle Android
        // "Only this time" one-time permissions expiring in the background.
        syncPermissionsAndForeground(requestIfMissing = true)
    }

    override fun onResume() {
        super.onResume()
        syncDisplayRotation()
        orientationListener?.enable()
        syncPermissionsAndForeground(requestIfMissing = false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            syncDisplayRotation()
            syncPermissionsAndForeground(requestIfMissing = false)
        }
    }

    override fun onPause() {
        orientationListener?.disable()
        lastSnappedDeg = -1
        super.onPause()
    }

    override fun onStop() {
        viewModel.onAppBackgrounded()
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isDown = event.action == KeyEvent.ACTION_DOWN
        if (viewModel.onKeyEvent(event.keyCode, isDown)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
