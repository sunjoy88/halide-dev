package com.cinemacamera.app.diagnostics

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import org.json.JSONObject

data class CrashRecord(
    val timestampMs: Long,
    val exceptionClass: String,
    val message: String,
    val stackTrace: String,
)

/**
 * Records the latest uncaught JVM exception into `filesDir/last_crash.json`
 * (redacted via [DiagnosticsSanitizer]) so Halide can offer one-tap GitHub Issue
 * reporting on the next launch.
 */
object CrashRecorder {

    private const val FILE_NAME = "last_crash.json"

    fun install(context: Context) {
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { recordCrash(appContext, thread.name, throwable) }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            }
        }
    }

    private fun recordCrash(context: Context, threadName: String, throwable: Throwable) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val cleanTrace = DiagnosticsSanitizer.sanitizeText(sw.toString()).take(2400)
        val cleanMsg = DiagnosticsSanitizer.sanitizeText(throwable.message).take(300)
        val obj = JSONObject().apply {
            put("timestampMs", System.currentTimeMillis())
            put("threadName", threadName)
            put("exceptionClass", throwable::class.java.simpleName.ifBlank { "Exception" })
            put("message", cleanMsg)
            put("stackTrace", cleanTrace)
        }
        File(context.filesDir, FILE_NAME).writeText(obj.toString())
    }

    fun readPendingCrash(context: Context): CrashRecord? {
        val f = File(context.filesDir, FILE_NAME)
        if (!f.exists()) return null
        return runCatching {
            val o = JSONObject(f.readText())
            CrashRecord(
                timestampMs = o.optLong("timestampMs", 0L),
                exceptionClass = o.optString("exceptionClass", "Crash"),
                message = o.optString("message", ""),
                stackTrace = o.optString("stackTrace", ""),
            )
        }.getOrNull()
    }

    fun clearPendingCrash(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }
}
