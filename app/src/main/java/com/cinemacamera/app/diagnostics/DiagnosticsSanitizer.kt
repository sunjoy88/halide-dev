package com.cinemacamera.app.diagnostics

import android.content.Context
import android.os.Build
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.EngineState
import com.cinemacamera.domain.ProbeReport
import com.cinemacamera.domain.SensorInfo

enum class IssueKind(val label: String, val templateFile: String, val titlePrefix: String) {
    BUG_REPORT("Bug Report", "bug_report.yml", "[Bug]: "),
    FEEDBACK("Feedback", "feedback.yml", "[Feedback]: "),
}

enum class FeedbackCategory(val label: String) {
    FILM_STOCK("Film Stock Request"),
    LENS_HARDWARE("Lens / Hardware Support"),
    UX_CONTROLS("UX / Controls"),
    OTHER("Other"),
}

data class DiagnosticsSnapshot(
    val appVersion: String,
    val appVersionCode: Long,
    val androidRelease: String,
    val apiLevel: Int,
    val manufacturer: String,
    val model: String,
    val abis: String,
    val cameraId: String,
    val selectedIsPhysical: Boolean,
    val hardwareLevel: String,
    val rawSize: String,
    val captureMode: String,
    val pipelineMode: String,
    val filmStockKey: String,
    val logProfile: String,
    val fps: Int,
    val codec: String,
    val enginePhase: String,
    val errorSummary: String?,
    val crashTrace: String?,
    val isRawActive: Boolean = true,
)

data class FeedbackDraft(
    val kind: IssueKind = IssueKind.FEEDBACK,
    val category: FeedbackCategory = FeedbackCategory.UX_CONTROLS,
    val title: String = "",
    val summaryOrNotes: String = "",
    val stepsToReproduce: String = "",
    val includeDiagnostics: Boolean = true,
    val diagnosticsMarkdown: String = "",
    val fromCrashReport: Boolean = false,
)

/**
 * Collects read-only technical diagnostics for GitHub Issue submission while
 * stripping sensitive tokens, local IP addresses, and file paths containing
 * device-user directory names.
 */
object DiagnosticsSanitizer {

    const val MAX_DIAGNOSTICS_CHARS = 2800

    private val IPV4_REGEX = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?\b""")
    private val PIN_REGEX = Regex("""(?i)\b(pin|pairing\s*pin|token)\s*[:=]\s*[^\s,;]+""")
    private val USER_STORAGE_REGEX = Regex("""/(?:storage/emulated/\d+|data/user/\d+|mnt/user/\d+)[^\s"']*""")
    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    fun sanitizeText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var clean = raw
            .replace(IPV4_REGEX, "<ip-redacted>")
            .replace(PIN_REGEX, "$1=<redacted>")
            .replace(USER_STORAGE_REGEX, "<storage-path>")
            .replace(EMAIL_REGEX, "<email-redacted>")
        // Strip excessive whitespace/blank lines
        clean = clean.lines().joinToString("\n") { it.trimEnd() }.trim()
        return clean
    }

    fun formatMarkdown(snapshot: DiagnosticsSnapshot, maxChars: Int = MAX_DIAGNOSTICS_CHARS): String {
        val raw = buildString {
            appendLine("- **App:** Halide ${snapshot.appVersion} (${snapshot.appVersionCode})")
            appendLine("- **OS:** Android ${snapshot.androidRelease} (API ${snapshot.apiLevel})")
            appendLine("- **Device:** ${snapshot.manufacturer} ${snapshot.model} (${snapshot.abis})")
            val formatLabel = if (snapshot.isRawActive) "RAW16" else "STD_YUV"
            appendLine("- **Camera:** id=${snapshot.cameraId} physical=${snapshot.selectedIsPhysical} format=$formatLabel level=${snapshot.hardwareLevel} raw=${snapshot.rawSize}")
            appendLine("- **Pipeline:** mode=${snapshot.captureMode} color=${snapshot.pipelineMode} stock=${snapshot.filmStockKey} log=${snapshot.logProfile} fps=${snapshot.fps} codec=${snapshot.codec}")
            appendLine("- **Engine Phase:** ${snapshot.enginePhase}")
            val err = sanitizeText(snapshot.errorSummary)
            if (err.isNotEmpty()) {
                appendLine("- **Error:** ${err.take(400)}")
            }
            val trace = sanitizeText(snapshot.crashTrace)
            if (trace.isNotEmpty()) {
                appendLine()
                appendLine("```text")
                appendLine(trace.take(1400))
                appendLine("```")
            }
        }.trim()

        return if (raw.length <= maxChars) {
            raw
        } else {
            raw.take((maxChars - 32).coerceAtLeast(120)).trimEnd() + "\n... (diagnostics truncated)"
        }
    }

    fun captureSnapshot(
        context: Context,
        settings: CaptureSettings,
        engineState: EngineState,
        probe: ProbeReport?,
        activeSensor: SensorInfo?,
        errorSummary: String?,
        crashTrace: String?,
    ): DiagnosticsSnapshot {
        val pkgInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val versionName = pkgInfo?.versionName ?: "unknown"
        val versionCode = pkgInfo?.longVersionCode ?: 0L
        val rawStr = if (engineState.rawWidth > 0 && engineState.rawHeight > 0) {
            "${engineState.rawWidth}x${engineState.rawHeight}"
        } else {
            probe?.rawSizes?.firstOrNull() ?: "unknown"
        }
        return DiagnosticsSnapshot(
            appVersion = versionName,
            appVersionCode = versionCode,
            androidRelease = Build.VERSION.RELEASE ?: "unknown",
            apiLevel = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER ?: "unknown",
            model = Build.MODEL ?: "unknown",
            abis = Build.SUPPORTED_ABIS.joinToString(",").ifBlank { "arm64-v8a" },
            cameraId = engineState.cameraId ?: activeSensor?.id ?: probe?.selectedCameraId ?: "none",
            selectedIsPhysical = activeSensor?.hidden ?: probe?.selectedIsPhysical ?: false,
            hardwareLevel = probe?.hardwareLevel?.ifBlank { "unknown" } ?: "unknown",
            rawSize = rawStr,
            captureMode = settings.captureMode.label,
            pipelineMode = settings.colorPipelineMode.label,
            filmStockKey = settings.filmStockKey,
            logProfile = settings.logProfile.name,
            fps = settings.fps,
            codec = settings.codec.name,
            enginePhase = engineState.phase.name,
            errorSummary = errorSummary ?: engineState.message,
            crashTrace = crashTrace,
            isRawActive = engineState.isRawActive && (activeSensor?.supportsRaw != false),
        )
    }
}
