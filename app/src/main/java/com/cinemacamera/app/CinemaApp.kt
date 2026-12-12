package com.cinemacamera.app

import android.app.Application
import com.cinemacamera.app.diagnostics.CrashRecorder
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class CinemaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashRecorder.install(this)
    }
}
