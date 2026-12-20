package com.cinemacamera.app

import com.cinemacamera.domain.AfPointStatus
import com.cinemacamera.domain.AspectGuide
import com.cinemacamera.domain.CaptureMode
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmLookParams
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.FocusPointState
import com.cinemacamera.domain.GalleryItem
import com.cinemacamera.domain.GrainLevel
import com.cinemacamera.domain.HalationLevel
import com.cinemacamera.domain.LiveExposureReadout

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.ContextCompat
import com.cinemacamera.app.diagnostics.AppUpdateChecker
import com.cinemacamera.app.diagnostics.CrashRecord
import com.cinemacamera.app.diagnostics.CrashRecorder
import com.cinemacamera.app.diagnostics.DiagnosticsSanitizer
import com.cinemacamera.app.diagnostics.FeedbackDraft
import com.cinemacamera.app.diagnostics.FeedbackEmailBuilder
import com.cinemacamera.app.diagnostics.FeedbackEmailPayload
import com.cinemacamera.app.diagnostics.GitHubIssueUrlBuilder
import com.cinemacamera.app.diagnostics.IssueKind
import com.cinemacamera.app.diagnostics.UpdateCheckState
import android.os.BatteryManager
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinemacamera.camera.CameraLifecyclePolicy
import com.cinemacamera.camera.NativePipeline
import com.cinemacamera.domain.CameraEngine
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.GimbalLink
import com.cinemacamera.domain.MotionCapture
import com.cinemacamera.domain.OutputMode
import com.cinemacamera.domain.Preset
import com.cinemacamera.domain.ProbeReport
import com.cinemacamera.domain.RecordingResult
import com.cinemacamera.domain.RecordingTarget
import com.cinemacamera.domain.ScopeConfig
import com.cinemacamera.domain.Sequence
import com.cinemacamera.domain.SequenceTransport
import com.cinemacamera.domain.SlateInfo
import com.cinemacamera.domain.StillCaptureFormat
import com.cinemacamera.domain.Timecode
import com.cinemacamera.domain.TimecodeSource
import com.cinemacamera.domain.WaveformData
import com.cinemacamera.remote.RemoteController
import com.cinemacamera.remote.RemoteJson
import com.cinemacamera.remote.RemoteServer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Ramp/builder params from [com.cinemacamera.app.ui.ProMovesPanel], hoisted here so
 * they survive the panel being closed and reopened (was lost `remember` state).
 */
class ProMovesUiState {
    var pullDurationS by mutableFloatStateOf(3.5f)

    var zoomFrom by mutableFloatStateOf(1.0f)
    var zoomTo by mutableFloatStateOf(2.0f)
    var zoomDurationS by mutableFloatStateOf(3.5f)

    var targetIso by mutableFloatStateOf(100f)
    var targetAngle by mutableFloatStateOf(180f)
    var rampDurationS by mutableFloatStateOf(3.5f)

    var seqName by mutableStateOf("")
    var seqDurationS by mutableFloatStateOf(5f)
    var selectedBuildTrack by mutableIntStateOf(0)
    var seqFocusA by mutableStateOf<Float?>(null)
    var seqFocusB by mutableStateOf<Float?>(null)
    var isoA by mutableStateOf<Int?>(null)
    var isoB by mutableStateOf<Int?>(null)
    var shutterA by mutableStateOf<Long?>(null)
    var shutterB by mutableStateOf<Long?>(null)
    var zoomA by mutableStateOf<Float?>(null)
    var zoomB by mutableStateOf<Float?>(null)
}

/** Battery/thermal/storage snapshot for the status HUD, refreshed every 5s. */
data class DeviceHealth(
    val batteryPct: Int = -1,
    val thermalStatus: String = "OK",
    val freeStorageGb: Float = -1f,
)

/** Pure-JVM formatter for video recording elapsed duration in `MM:SS` format. */
object RecordingTimerFormatter {
    fun formatMinSec(elapsedMs: Long): String {
        val totalSeconds = elapsedMs.coerceAtLeast(0L) / 1_000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

@HiltViewModel
class MainViewModel @Inject constructor(
    val engine: CameraEngine,
    val motion: MotionCapture,
    val gimbal: GimbalLink,
    private val presetsRepo: PresetsRepository,
    private val lutRepo: LutRepository,
    private val sequencesRepo: SequencesRepository,
    private val settingsStore: SettingsStore,
    private val preferencesBackupRepo: PreferencesBackupRepository,
    private val timecodeSource: TimecodeSource,
    private val remoteServer: RemoteServer,
    val filmRepo: FilmRepository,
    private val filmPreviewRenderer: FilmPreviewRenderer,
    val rollRepo: RollRepository,
    @ApplicationContext private val context: Context,
) : ViewModel(), RemoteController {

    val probeReport = MutableStateFlow<ProbeReport?>(null)
    val uiMessage = MutableStateFlow<String?>(null)

    val filmFavorites: StateFlow<Set<String>> = filmRepo.favorites
    val recentFilmKeys: StateFlow<List<String>> = filmRepo.recentKeys
    val backupStatus: StateFlow<PreferencesBackupStatus> = preferencesBackupRepo.status
    val galleryItems: StateFlow<List<GalleryItem>> = rollRepo.galleryItems
    val deviceOrientationDeg = MutableStateFlow(0)
    val previewRotationDeg: StateFlow<Int> = engine.previewRotationDeg
    val isCapturingPhoto = MutableStateFlow(false)
    val lastPhotoFlashMs = MutableStateFlow(0L)
    val filmStocks: List<FilmStock> get() = filmRepo.stocks
    val splashCompleted = MutableStateFlow(false)
    val coachMarksCompleted = MutableStateFlow(settingsStore.loadCoachMarksCompleted())
    val dollyConfig = MutableStateFlow(settingsStore.loadDollyConfig())
    val dollyRunning = MutableStateFlow(false)
    val dollyAfPromptVisible = MutableStateFlow(false)
    private var dollyJob: Job? = null

    fun markSplashCompleted() {
        splashCompleted.value = true
    }

    fun completeCoachMarks() {
        coachMarksCompleted.value = true
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveCoachMarksCompleted(true)
        }
    }

    fun replayCoachMarks() {
        coachMarksCompleted.value = false
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveCoachMarksCompleted(false)
        }
    }

    val isRecording: StateFlow<Boolean> = engine.state
        .map { it.phase == EnginePhase.RECORDING }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val feedbackDraft = MutableStateFlow<FeedbackDraft?>(null)
    val pendingCrash = MutableStateFlow<CrashRecord?>(CrashRecorder.readPendingCrash(context))
    val updateCheckState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    @Volatile private var lastReportableError: String? = null

    val appVersionName: String by lazy {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "0.2.6"
    }

    val appVersionCode: Long by lazy {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        }.getOrNull() ?: 206L
    }

    // --- Pro state -------------------------------------------------------
    val scopeConfig = MutableStateFlow(ScopeConfig())
    val waveform = MutableStateFlow<WaveformData?>(null)
    val zoomTopology: StateFlow<OpticalZoomMapper.ZoomTopology> = combine(
        engine.sensors,
        engine.settings.map { it.sensorId }.distinctUntilChanged(),
    ) { sensors, activeId ->
        OpticalZoomMapper.buildTopology(sensors, activeId)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, OpticalZoomMapper.buildTopology(emptyList()))
    val uiZoomRatio = MutableStateFlow(1.0f)
    val displayEquivFocalMm = MutableStateFlow(24)
    val presets = MutableStateFlow<List<Preset>>(emptyList())
    val lutNames = MutableStateFlow<List<String>>(emptyList())
    val sequences = MutableStateFlow<List<Sequence>>(emptyList())

    /** A/B focus marks for programmable pulls (diopters). */
    val focusA = MutableStateFlow<Float?>(null)
    val focusB = MutableStateFlow<Float?>(null)

    /** Hoisted MOVE panel state: survives the panel closing/reopening. */
    val proMoves = ProMovesUiState().apply {
        val cfg = dollyConfig.value
        zoomFrom = cfg.fromZoom
        zoomTo = cfg.toZoom
        zoomDurationS = cfg.durationS
    }

    /** Battery/thermal/storage HUD snapshot, polled every 5s. */
    val deviceHealth = MutableStateFlow(DeviceHealth())

    /** Timecode captured at the start of the current/last take, null when never recorded. */
    val recordingStartTimecode = MutableStateFlow<Timecode?>(null)

    /** Monotonic `SystemClock.elapsedRealtime()` anchor when active video recording began. */
    val recordingStartedAtMs = MutableStateFlow<Long?>(null)

    /** Roll/Scene/Take slate, restored from [settingsStore] on startup and persisted on every edit. */
    val slateInfo = MutableStateFlow(settingsStore.loadSlate() ?: SlateInfo())

    // --- V10a: Laptop Director remote control -----------------------------

    /** `http://<lan-ip>:8080`, best-effort; shown in the in-app REMOTE panel. */
    val remoteUrl: String get() = remoteServer.localUrl()

    /** Current pairing PIN; a StateFlow so the panel recomposes on [regenerateRemotePin]. */
    val remotePin = MutableStateFlow(remoteServer.pin)

    fun regenerateRemotePin() {
        remotePin.value = remoteServer.regeneratePin()
    }

    private var permissionsGranted = false
    private var engineInitialized = false
    @Volatile private var isAppForeground = true
    @Volatile private var latestPreviewSurface: Surface? = null
    @Volatile private var forceRestartRequested = false
    private var autoRecoveryAttempted = false
    private var reconcileRequested = false
    private var initJob: Job? = null
    private var lifecycleJob: Job? = null
    private var waveformJob: Job? = null
    private var zoomSwitchJob: Job? = null
    private var isoDialJob: Job? = null
    private var backupJob: Job? = null
    private var stillWaveformPreferred = false
    private var cineWaveformPreferred = true

    val focusState: StateFlow<FocusPointState> get() = engine.focusState
    val liveExposure: StateFlow<LiveExposureReadout> get() = engine.liveExposure

    /** Context captured at record-start, consumed at record-stop to write the JSON sidecar. */
    private data class ActiveTake(
        val slate: SlateInfo,
        val outputMode: OutputMode,
        /** The .mp4 file (VIDEO) or the take's own folder (CINEMA_DNG). */
        val videoFile: File,
        val gcsvFile: File,
        val jsonFile: File,
        val createdAt: String,
        val timecodeStart: String,
        val fps: Int,
        val width: Int,
        val height: Int,
        val logProfile: String,
        val stockKey: String,
        val stockName: String,
        val bakeFilmInVideo: Boolean,
        val focalLengthMm: Float,
        val sensorWidthMm: Float,
        val sensorHeightMm: Float,
        val focusDiopters: Float,
        val exposure: com.cinemacamera.domain.ExposureSettings,
    )

    private var activeTake: ActiveTake? = null

    private var recordingTransitionInFlight = false

    init {
        viewModelScope.launch {
            gimbal.recordTrigger.collect { onHardwareShutterTrigger() }
        }
        presets.value = presetsRepo.list()
        lutNames.value = lutRepo.list()
        sequences.value = sequencesRepo.list()
        refreshGalleryFromMediaStore()
        if (scopeConfig.value.waveform) startWaveformPolling()
        viewModelScope.launch {
            engine.settings.map { it.previewLutName }.distinctUntilChanged().collect { applyLut(it) }
        }
        viewModelScope.launch {
            var lastSeenMode: CaptureMode? = null
            engine.settings.map { it.captureMode }.distinctUntilChanged().collect { mode ->
                if (lastSeenMode != mode) {
                    lastSeenMode = mode
                    val desiredWfm = if (mode == CaptureMode.VIDEO) cineWaveformPreferred else stillWaveformPreferred
                    if (scopeConfig.value.waveform != desiredWfm) {
                        val next = scopeConfig.value.copy(waveform = desiredWfm)
                        scopeConfig.value = next
                        engine.setScopeConfig(next)
                        if (next.waveform) startWaveformPolling() else stopWaveformPolling()
                    }
                }
            }
        }
        viewModelScope.launch {
            engine.state.collect { st ->
                if (st.phase == EnginePhase.STREAMING) {
                    autoRecoveryAttempted = false
                    if (recordingStartedAtMs.value != null) {
                        recordingStartedAtMs.value = null
                    }
                } else if (st.phase == EnginePhase.ERROR) {
                    recordingStartedAtMs.value = null
                    if (!st.message.isNullOrBlank()) {
                        lastReportableError = st.message
                    }
                } else if (st.phase == EnginePhase.IDLE) {
                    recordingStartedAtMs.value = null
                }
            }
        }
        viewModelScope.launch {
            while (true) {
                deviceHealth.value = withContext(Dispatchers.IO) { readDeviceHealth() }
                delay(5_000)
            }
        }
    }

    private fun clipsDir(): File = File(context.getExternalFilesDir(null), "clips")

    private fun readDeviceHealth(): DeviceHealth {
        val batteryPct = runCatching {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        }.getOrDefault(-1)

        val thermalStatus = runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            when (pm?.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE,
                PowerManager.THERMAL_STATUS_LIGHT -> "OK"
                PowerManager.THERMAL_STATUS_MODERATE -> "WARM"
                PowerManager.THERMAL_STATUS_SEVERE -> "HOT"
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "CRIT"
                else -> "OK"
            }
        }.getOrDefault("OK")

        val freeStorageGb = runCatching {
            val dir = clipsDir().apply { mkdirs() }
            StatFs(dir.absolutePath).availableBytes / (1024f * 1024f * 1024f)
        }.getOrDefault(-1f)

        return DeviceHealth(batteryPct, thermalStatus, freeStorageGb)
    }

    private fun hasLiveCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Re-entrant permission grant handler; safely initializes once and re-reconciles if re-granted after revocation. */
    fun onPermissionsGranted(micGranted: Boolean = true) {
        if (!hasLiveCameraPermission()) return
        val wasGranted = permissionsGranted
        permissionsGranted = true
        if (wasGranted && engineInitialized) {
            scheduleLifecycleReconcile()
            return
        }
        if (initJob?.isActive == true) return
        initJob = viewModelScope.launch {
            probeReport.value = engine.initialize()
            engineInitialized = true
            // Restore persisted CaptureSettings (if any) over engine.initialize()'s
            // freshly-probed defaults, falling back to DCIM/Halide/Preferences backup on
            // fresh install / reinstall while keeping Continuous Autofocus (AF-C) enabled.
            val hasLocalSettings = withContext(Dispatchers.IO) { settingsStore.hasSavedSettings() }
            val hasLocalFilmPrefs = withContext(Dispatchers.IO) { filmRepo.hasSavedPrefs() }
            if (!hasLocalSettings || !hasLocalFilmPrefs) {
                val backupResult = withContext(Dispatchers.IO) { preferencesBackupRepo.readBackup() }
                if (backupResult is BackupReadResult.Found) {
                    val snap = backupResult.snapshot
                    withContext(Dispatchers.IO) {
                        if (!hasLocalSettings && snap.captureSettings != null) {
                            settingsStore.save(snap.captureSettings)
                        }
                        if (!hasLocalSettings && snap.slate != null) {
                            settingsStore.saveSlate(snap.slate)
                            slateInfo.value = snap.slate
                        }
                        if (!hasLocalFilmPrefs && (snap.favoriteFilmKeys.isNotEmpty() || snap.recentFilmKeys.isNotEmpty())) {
                            filmRepo.restoreFromBackup(snap.favoriteFilmKeys, snap.recentFilmKeys)
                        }
                    }
                    uiMessage.value = "Restored preferences & ${snap.favoriteFilmKeys.size} favorites from backup"
                }
            }
            val saved = withContext(Dispatchers.IO) { settingsStore.load() }
            if (saved != null) {
                val liveSensorIds = engine.sensors.value.mapTo(HashSet()) { it.id }
                val validSensorId = saved.sensorId?.takeIf { it in liveSensorIds }
                    ?: engine.sensors.value.firstOrNull()?.id
                engine.applySettings(saved.copy(sensorId = validSensorId, focusDiopters = -1f))
            }
            if (hasLocalSettings && hasLocalFilmPrefs) {
                // Keep external backup fresh on upgrade to builds with Preferences sync
                schedulePreferencesBackup()
            }
            pushActiveFilmLook(reloadLut = true)
            engine.setScopeConfig(scopeConfig.value)
            syncZoomDisplayToActiveSensor()
            if (!micGranted) {
                // Fall back to video-only; the native side never even sees a
                // request to open the mic.
                applyAndPersist(engine.settings.value.copy(audioEnabled = false))
                uiMessage.value = "Microphone permission denied — recording video only"
            }
            // Start auxiliary links off the Main thread and never let a port/BT
            // failure abort camera stream startup.
            withContext(Dispatchers.IO) {
                runCatching { gimbal.start() }
                    .onFailure { Log.w("MainViewModel", "Gimbal start failed", it) }
                runCatching { remoteServer.start(this@MainViewModel) }
                    .onFailure { Log.w("MainViewModel", "Remote server start failed", it) }
            }
            scheduleLifecycleReconcile()
        }
    }

    /** Called when Android revokes CAMERA permission (e.g. "Only this time" expired in background). */
    fun onCameraPermissionRevoked() {
        val hadPerm = permissionsGranted
        permissionsGranted = false
        forceRestartRequested = false
        zoomSwitchJob?.cancel()
        engine.cancelPendingStart()
        if (hadPerm || engineInitialized) {
            scheduleLifecycleReconcile()
        }
    }

    fun onAppBackgrounded() {
        isAppForeground = false
        forceRestartRequested = false
        zoomSwitchJob?.cancel()
        engine.cancelPendingStart()
        if (!permissionsGranted && !engineInitialized) return
        scheduleLifecycleReconcile()
    }

    fun onAppForegrounded() {
        isAppForeground = true
        if (!hasLiveCameraPermission()) {
            onCameraPermissionRevoked()
            return
        }
        if (!permissionsGranted) return
        scheduleLifecycleReconcile()
    }

    fun retryCameraStream() {
        if (!hasLiveCameraPermission()) {
            onCameraPermissionRevoked()
            uiMessage.value = "Camera permission required — please grant access"
            return
        }
        permissionsGranted = true
        autoRecoveryAttempted = false
        uiMessage.value = null
        isAppForeground = true
        forceRestartRequested = true
        scheduleLifecycleReconcile()
    }

    fun openFeedbackSheet(
        kind: IssueKind,
        errorOverride: String? = null,
        crash: CrashRecord? = null,
    ) {
        val settingsNow = engine.settings.value
        val stateNow = engine.state.value
        val sensorNow = engine.sensors.value.find { it.id == settingsNow.sensorId }
            ?: engine.sensors.value.firstOrNull()
        val effectiveErr = errorOverride ?: stateNow.message ?: lastReportableError
        val snap = DiagnosticsSanitizer.captureSnapshot(
            context = context,
            settings = settingsNow,
            engineState = stateNow,
            probe = probeReport.value,
            activeSensor = sensorNow,
            errorSummary = effectiveErr,
            crashTrace = crash?.stackTrace,
        )
        val diagMd = DiagnosticsSanitizer.formatMarkdown(snap)
        val suggestedTitle = when {
            crash != null -> "Crash: ${crash.exceptionClass}"
            kind == IssueKind.BUG_REPORT && !effectiveErr.isNullOrBlank() -> effectiveErr.take(80)
            else -> ""
        }
        val suggestedNotes = when {
            crash != null -> "${crash.exceptionClass}: ${crash.message}".trim()
            kind == IssueKind.BUG_REPORT && !effectiveErr.isNullOrBlank() -> "Error encountered: $effectiveErr"
            else -> ""
        }
        feedbackDraft.value = FeedbackDraft(
            kind = kind,
            title = suggestedTitle,
            summaryOrNotes = suggestedNotes,
            includeDiagnostics = true,
            diagnosticsMarkdown = diagMd,
            fromCrashReport = crash != null,
        )
    }

    fun updateFeedbackDraft(transform: (FeedbackDraft) -> FeedbackDraft) {
        val cur = feedbackDraft.value ?: return
        feedbackDraft.value = transform(cur)
    }

    fun dismissFeedbackSheet() {
        feedbackDraft.value = null
    }

    fun dismissPendingCrash() {
        CrashRecorder.clearPendingCrash(context)
        pendingCrash.value = null
    }

    fun checkForAppUpdates() {
        if (updateCheckState.value is UpdateCheckState.Checking) return
        updateCheckState.value = UpdateCheckState.Checking
        viewModelScope.launch {
            updateCheckState.value = AppUpdateChecker.checkForUpdates(appVersionName)
        }
    }

    fun copyIssueMarkdown(draft: FeedbackDraft) {
        val payload = if (draft.kind == IssueKind.FEEDBACK) {
            FeedbackEmailBuilder.buildEmailPayload(draft).body
        } else {
            buildString {
                if (draft.summaryOrNotes.isNotBlank()) appendLine(draft.summaryOrNotes.trim())
                if (draft.stepsToReproduce.isNotBlank()) {
                    appendLine()
                    appendLine(draft.stepsToReproduce.trim())
                }
                if (draft.includeDiagnostics && draft.diagnosticsMarkdown.isNotBlank()) {
                    appendLine()
                    appendLine(draft.diagnosticsMarkdown.trim())
                }
            }.trim()
        }
        copyToClipboard("Camera Diagnostics", payload)
        uiMessage.value = if (draft.kind == IssueKind.FEEDBACK) {
            "Feedback notes copied to clipboard"
        } else {
            "Diagnostic notes copied to clipboard"
        }
    }

    fun buildFeedbackEmailAndCopy(draft: FeedbackDraft): FeedbackEmailPayload {
        val payload = FeedbackEmailBuilder.buildEmailPayload(draft)
        copyToClipboard("Camera Feedback", "${payload.subject}\n\n${payload.body}")
        feedbackDraft.value = null
        uiMessage.value = "Opening email draft to ${payload.recipient}"
        return payload
    }

    fun buildFeedbackIssueUrlAndCopy(draft: FeedbackDraft): String {
        if (draft.includeDiagnostics && draft.diagnosticsMarkdown.isNotBlank()) {
            copyToClipboard("Camera Diagnostics", draft.diagnosticsMarkdown)
        }
        if (draft.fromCrashReport) {
            dismissPendingCrash()
        }
        feedbackDraft.value = null
        uiMessage.value = "Opening GitHub Issues (diagnostics copied if truncated)"
        return GitHubIssueUrlBuilder.buildIssueUrl(draft)
    }

    private fun copyToClipboard(label: String, text: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        }
    }

    /**
     * Serialized desired-state reconciler for foreground/background transitions.
     * Ensures rapid app switches, backgrounding mid-init, or surface recreation
     * never drop a resume event or leave the engine stranded in INITIALIZING/IDLE.
     */
    private fun scheduleLifecycleReconcile() {
        reconcileRequested = true
        if (lifecycleJob?.isActive == true) return
        lifecycleJob = viewModelScope.launch {
            initJob?.join()
            if (!engineInitialized) return@launch
            while (reconcileRequested) {
                reconcileRequested = false
                val hasCamPerm = permissionsGranted && hasLiveCameraPermission()
                if (!isAppForeground || !hasCamPerm) {
                    if (isRecording.value) {
                        stopActiveRecordingInternal()
                    }
                    if (engine.state.value.phase != EnginePhase.IDLE) {
                        engine.stopStream()
                    }
                    continue
                }

                val forced = forceRestartRequested
                forceRestartRequested = false
                val phase = engine.state.value.phase
                val surface = latestPreviewSurface?.takeIf { it.isValid }
                val needsStart = (forced && surface != null) || CameraLifecyclePolicy.shouldStartOnForeground(
                    phase = phase,
                    autoRecoveryAttempted = autoRecoveryAttempted,
                    hasPendingStop = false,
                    hasCameraPermission = hasCamPerm,
                    hasPreviewSurface = surface != null,
                )
                if (!needsStart) continue
                if (phase == EnginePhase.ERROR && !forced) {
                    autoRecoveryAttempted = true
                }
                engine.startStream(surface)
                if (!isAppForeground || !hasLiveCameraPermission()) {
                    reconcileRequested = true
                    continue
                }
                if (engine.state.value.phase == EnginePhase.STREAMING) {
                    latestPreviewSurface?.takeIf { it.isValid }?.let { engine.setPreviewSurface(it) }
                    pushActiveFilmLook(reloadLut = true)
                    engine.setScopeConfig(scopeConfig.value)
                    val topo = zoomTopology.value
                    val currentId = engine.settings.value.sensorId
                    val resolved = OpticalZoomMapper.resolveZoom(topo, uiZoomRatio.value, lockedSensorId = currentId)
                    engine.setZoomRatio(resolved.sensorDigitalZoom)
                }
            }
        }
    }

    fun tapToFocus(
        normX: Float,
        normY: Float,
        surfaceWidth: Int,
        surfaceHeight: Int,
        lockFocus: Boolean,
    ) {
        engine.tapToFocus(normX, normY, surfaceWidth, surfaceHeight, lockFocus)
        viewModelScope.launch(Dispatchers.IO) { settingsStore.save(engine.settings.value) }
    }

    fun setLiveViewfinderEv(ev: Float) {
        engine.setLiveExposureCompensation(ev, commit = false)
    }

    fun commitViewfinderEv() {
        val current = engine.settings.value.filmPushEv
        engine.setLiveExposureCompensation(current, commit = true)
        viewModelScope.launch(Dispatchers.IO) { settingsStore.save(engine.settings.value) }
    }

    fun holdFocusReticle(hold: Boolean) {
        engine.holdFocusReticle(hold)
    }

    fun unlockFocus() {
        engine.unlockFocus()
        viewModelScope.launch(Dispatchers.IO) { settingsStore.save(engine.settings.value) }
    }

    /** Returns immediately to Continuous Autofocus (AF-C) from AF-Lock or Manual Focus. */
    fun ensureContinuousAf() {
        val cur = engine.settings.value
        val locked = focusState.value.locked
        if (locked || cur.focusDiopters >= 0f || focusState.value.status != AfPointStatus.CONTINUOUS) {
            engine.unlockFocus()
            if (engine.settings.value.focusDiopters >= 0f) {
                updateSettings { it.copy(focusDiopters = -1f) }
            } else {
                viewModelScope.launch(Dispatchers.IO) { settingsStore.save(engine.settings.value) }
            }
            uiMessage.value = "Continuous AF (AF-C) enabled"
        } else {
            uiMessage.value = "Continuous AF (AF-C) active"
        }
    }

    fun onPreviewSurfaceAvailable(surface: Surface) {
        if (!surface.isValid) return
        latestPreviewSurface = surface
        engine.setPreviewSurface(surface)
        if (isAppForeground && permissionsGranted && hasLiveCameraPermission() && engineInitialized &&
            (engine.state.value.phase == EnginePhase.IDLE || engine.state.value.phase == EnginePhase.INITIALIZING)
        ) {
            scheduleLifecycleReconcile()
        }
    }

    fun onPreviewSurfaceDestroyed() {
        latestPreviewSurface = null
        engine.setPreviewSurface(null)
    }

    // --- Settings --------------------------------------------------------

    fun updateSettings(transform: (CaptureSettings) -> CaptureSettings) {
        viewModelScope.launch { applyAndPersist(transform(engine.settings.value)) }
    }

    /** Single funnel: pushes [new] to the engine, then persists the settings that
     * actually landed (the engine may clamp/adjust, e.g. invalid raw sizes). */
    private suspend fun applyAndPersist(new: CaptureSettings) {
        val oldKey = engine.settings.value.filmStockKey
        val oldMode = engine.settings.value.colorPipelineMode
        engine.applySettings(new)
        pushActiveFilmLook(reloadLut = (oldKey != new.filmStockKey || oldMode != new.colorPipelineMode))
        withContext(Dispatchers.IO) { settingsStore.save(engine.settings.value) }
        schedulePreferencesBackup()
    }

    fun setZoomFromSlider(targetUiZoom: Float, commitSensor: Boolean) {
        zoomSwitchJob?.cancel()
        val topo = zoomTopology.value
        val clamped = targetUiZoom.coerceIn(topo.minZoom, topo.maxZoom)
        uiZoomRatio.value = clamped
        val recordingLockedId = if (isRecording.value) engine.settings.value.sensorId else null
        val resolved = OpticalZoomMapper.resolveZoom(topo, clamped, lockedSensorId = recordingLockedId)
        displayEquivFocalMm.value = resolved.equivFocalMm
        val currentId = engine.settings.value.sensorId

        if (resolved.targetSensorId == currentId || recordingLockedId != null) {
            engine.setZoomRatio(resolved.sensorDigitalZoom)
            return
        }

        // Different optical sensor selected: preview digital crop immediately without interrupting stream,
        // then commit the optical switch smoothly on finger release or brief settle pause.
        val currentStopZoom = topo.stops.firstOrNull { it.sensorId == currentId }?.opticalZoom ?: 1f
        val interimDigital = (clamped / currentStopZoom).coerceAtLeast(1f)
        engine.setZoomRatio(interimDigital)

        zoomSwitchJob = viewModelScope.launch {
            if (!commitSensor) delay(220)
            val cur = engine.settings.value
            if (cur.sensorId != resolved.targetSensorId && !isRecording.value) {
                engine.setZoomRatio(resolved.sensorDigitalZoom)
                applyAndPersist(cur.copy(sensorId = resolved.targetSensorId))
            } else {
                engine.setZoomRatio(resolved.sensorDigitalZoom)
            }
        }
    }

    fun selectOpticalStop(stop: OpticalZoomMapper.OpticalStop) {
        setZoomFromSlider(stop.opticalZoom, commitSensor = true)
    }

    fun selectSensor(sensorId: String) {
        if (isRecording.value) return
        viewModelScope.launch {
            applyAndPersist(engine.settings.value.copy(sensorId = sensorId, rawWidth = 0, rawHeight = 0))
            syncZoomDisplayToActiveSensor()
        }
    }

    /** Switches cleanly between the primary rear and front camera sensors. */
    fun toggleCameraFacing() {
        if (isRecording.value) return
        val all = engine.sensors.value
        if (all.isEmpty()) return
        val current = all.firstOrNull { it.id == engine.settings.value.sensorId } ?: all.first()
        val targetFacing = if (current.facing.equals("FRONT", ignoreCase = true)) "BACK" else "FRONT"
        val publicMatches = all.filter { !it.hidden && it.facing.equals(targetFacing, ignoreCase = true) }
        val pool = publicMatches.ifEmpty { all.filter { it.facing.equals(targetFacing, ignoreCase = true) } }
        val target = pool.firstOrNull { it.supportsRaw } ?: pool.firstOrNull() ?: return
        if (target.id != current.id) {
            selectSensor(target.id)
        }
    }

    /** Adjust ISO from the top Rangefinder dial; null switches smoothly to Auto ISO (`A`). */
    fun setIsoFromDial(iso: Int?, commit: Boolean) {
        isoDialJob?.cancel()
        val cur = engine.settings.value
        val activeSensor = engine.sensors.value.find { it.id == cur.sensorId } ?: engine.sensors.value.firstOrNull()
        val nextExp = if (iso == null) {
            cur.exposure.copy(auto = true)
        } else {
            val minIso = activeSensor?.isoMin ?: 50
            val maxIso = activeSensor?.isoMax ?: 6400
            val inheritedShutter = if (cur.exposure.auto && cur.exposure.shutterNs <= 0L) {
                engine.liveExposure.value.shutterNs.takeIf { it > 0L } ?: 0L
            } else {
                cur.exposure.shutterNs
            }
            cur.exposure.copy(
                auto = false,
                iso = iso.coerceIn(minIso, maxIso),
                shutterNs = inheritedShutter,
            )
        }
        val next = cur.copy(exposure = nextExp)
        isoDialJob = viewModelScope.launch {
            engine.applySettings(next)
            if (commit) {
                withContext(Dispatchers.IO) { settingsStore.save(engine.settings.value) }
            }
        }
    }

    private fun syncZoomDisplayToActiveSensor() {
        val topo = zoomTopology.value
        val currentId = engine.settings.value.sensorId
        val stop = topo.stops.firstOrNull { it.sensorId == currentId }
        val z = stop?.opticalZoom ?: 1.0f
        uiZoomRatio.value = z
        displayEquivFocalMm.value = stop?.equivFocalMm ?: topo.defaultEquivFocalMm
        engine.setZoomRatio(1.0f)
    }

    fun setDeviceOrientationDegrees(degrees: Int) {
        deviceOrientationDeg.value = degrees
        engine.setDeviceOrientationDegrees(degrees)
    }

    fun setDisplayRotationDegrees(degrees: Int) {
        engine.setDisplayRotationDegrees(degrees)
    }

    fun currentFilmStock(): FilmStock? = filmRepo.findStock(engine.settings.value.filmStockKey)

    suspend fun loadFilmPreviewBitmap(stock: FilmStock): Bitmap? =
        filmPreviewRenderer.getPreviewBitmap(stock)

    fun selectFilmStock(key: String) {
        filmRepo.recordRecent(key)
        updateSettings { s ->
            s.copy(
                filmStockKey = key,
                colorPipelineMode = ColorPipelineMode.FILM_STOCK,
            )
        }
    }

    fun toggleFavoriteFilm(key: String) {
        filmRepo.toggleFavorite(key)
        schedulePreferencesBackup()
    }

    private fun schedulePreferencesBackup() {
        backupJob?.cancel()
        backupJob = viewModelScope.launch {
            delay(900L)
            withContext(Dispatchers.IO) {
                preferencesBackupRepo.saveBackup(
                    appVersion = appVersionName,
                    settings = engine.settings.value,
                    slate = slateInfo.value,
                    favoriteKeys = filmRepo.favorites.value,
                    recentKeys = filmRepo.recentKeys.value,
                )
            }
        }
    }

    fun backupPreferencesNow() {
        backupJob?.cancel()
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                preferencesBackupRepo.saveBackup(
                    appVersion = appVersionName,
                    settings = engine.settings.value,
                    slate = slateInfo.value,
                    favoriteKeys = filmRepo.favorites.value,
                    recentKeys = filmRepo.recentKeys.value,
                )
            }
            uiMessage.value = when (status) {
                is PreferencesBackupStatus.Saved -> "Saved preferences & ${status.favoriteCount} favorites to DCIM/Halide/Preferences"
                is PreferencesBackupStatus.Error -> status.message
                else -> null
            }
        }
    }

    fun restorePreferencesNow(onNeedsPicker: () -> Unit = {}) {
        viewModelScope.launch {
            when (val res = withContext(Dispatchers.IO) { preferencesBackupRepo.readBackup() }) {
                is BackupReadResult.Found -> applyRestoredBackup(res.snapshot)
                is BackupReadResult.NeedsPermission -> {
                    uiMessage.value = "Select halide_preferences.json to finish restoring"
                    onNeedsPicker()
                }
                is BackupReadResult.NotFound -> {
                    uiMessage.value = res.message
                    onNeedsPicker()
                }
                is BackupReadResult.Error -> uiMessage.value = res.message
            }
        }
    }

    fun restorePreferencesFromUri(uri: Uri) {
        viewModelScope.launch {
            when (val res = withContext(Dispatchers.IO) { preferencesBackupRepo.readFromUri(uri) }) {
                is BackupReadResult.Found -> applyRestoredBackup(res.snapshot)
                is BackupReadResult.NeedsPermission -> uiMessage.value = res.message
                is BackupReadResult.NotFound -> uiMessage.value = res.message
                is BackupReadResult.Error -> uiMessage.value = res.message
            }
        }
    }

    private suspend fun applyRestoredBackup(snap: PreferencesBackupSnapshot) {
        if (snap.favoriteFilmKeys.isNotEmpty() || snap.recentFilmKeys.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                filmRepo.restoreFromBackup(snap.favoriteFilmKeys, snap.recentFilmKeys)
            }
        }
        snap.slate?.let { s ->
            slateInfo.value = s
            withContext(Dispatchers.IO) { settingsStore.saveSlate(s) }
        }
        snap.captureSettings?.let { restored ->
            val liveSensorIds = engine.sensors.value.mapTo(HashSet()) { it.id }
            val validSensorId = restored.sensorId?.takeIf { it in liveSensorIds }
                ?: engine.sensors.value.firstOrNull()?.id
            val merged = restored.copy(sensorId = validSensorId, focusDiopters = -1f)
            engine.applySettings(merged)
            pushActiveFilmLook(reloadLut = true)
            withContext(Dispatchers.IO) { settingsStore.save(engine.settings.value) }
            syncZoomDisplayToActiveSensor()
        }
        uiMessage.value = "Restored preferences & ${snap.favoriteFilmKeys.size} favorites"
    }

    private fun pushActiveFilmLook(reloadLut: Boolean) {
        viewModelScope.launch(Dispatchers.Default) {
            val s = engine.settings.value
            val stock = filmRepo.findStock(s.filmStockKey)
            if (stock != null) {
                val params = filmRepo.buildLookParams(stock, s)
                val lutBytes = if (reloadLut && s.colorPipelineMode == ColorPipelineMode.FILM_STOCK) {
                    filmRepo.loadLutRgbBytes(stock)
                } else {
                    null
                }
                engine.setFilmLook(params, lutBytes)
            } else {
                engine.setFilmLook(FilmLookParams(enabled = false), null)
            }
        }
    }

    fun refreshGalleryFromMediaStore() {
        viewModelScope.launch(Dispatchers.IO) {
            rollRepo.syncFromMediaStore()
        }
    }

    fun setStillFormat(format: StillCaptureFormat) {
        updateSettings {
            it.copy(
                stillFormat = format,
                saveDngWithPhoto = format != StillCaptureFormat.JPEG,
            )
        }
    }

    fun captureStillPhoto() {
        if (isCapturingPhoto.value) return
        if (engine.state.value.phase != EnginePhase.STREAMING) {
            uiMessage.value = "Camera is initializing — wait for viewfinder"
            return
        }
        viewModelScope.launch {
            isCapturingPhoto.value = true
            lastPhotoFlashMs.value = System.currentTimeMillis()
            try {
                val s = engine.settings.value
                val stock = filmRepo.findStock(s.filmStockKey)
                val ts = System.currentTimeMillis()
                val workJpeg = File(rollRepo.tempWorkDir(), "cap_$ts.jpg")
                val activeSensor = engine.sensors.value.find { it.id == s.sensorId }
                    ?: engine.sensors.value.firstOrNull()
                val isRaw = engine.state.value.isRawActive && (activeSensor?.supportsRaw != false)
                val effectiveFormat = if (isRaw) s.stillFormat else StillCaptureFormat.JPEG
                val wantsDng = effectiveFormat == StillCaptureFormat.RAW || effectiveFormat == StillCaptureFormat.RAW_PLUS_JPEG
                val wantsJpeg = effectiveFormat != StillCaptureFormat.RAW
                val dngFile = if (wantsDng) {
                    File(rollRepo.dngStillsDir(), "MFILM_${ts}_${(stock?.key ?: "RAW").uppercase()}.dng")
                } else {
                    null
                }
                val cropAspect = if (s.guideAspect > 0.05f) s.guideAspect else 0f
                // Keep saved JPEGs non-destructive; the retro quartz LED date stamp is burned
                // in Darkroom preview and share export alongside the watermark strip.
                val res = engine.capturePhoto(workJpeg, dngFile, cropAspect, "")
                if (res != null && workJpeg.exists()) {
                    val savedItem = withContext(Dispatchers.IO) {
                        rollRepo.recordCapturedPhoto(
                            tempJpegFile = workJpeg,
                            dngFile = dngFile,
                            stockKey = stock?.key ?: res.stockKey,
                            stockName = stock?.fullName ?: res.stockName,
                            width = res.width,
                            height = res.height,
                            timestampMs = res.timestampMs,
                            publishJpeg = wantsJpeg,
                            publishDng = wantsDng,
                        )
                    }
                    val formatTag = when (effectiveFormat) {
                        StillCaptureFormat.RAW -> "RAW (.DNG)"
                        StillCaptureFormat.RAW_PLUS_JPEG -> "RAW + JPG"
                        StillCaptureFormat.JPEG -> "JPG"
                    }
                    uiMessage.value = if (wantsDng && res.dngPath != null) {
                        "Saved ${savedItem?.stockName ?: res.stockName} · $formatTag"
                    } else {
                        "Saved ${savedItem?.stockName ?: res.stockName}"
                    }
                } else {
                    uiMessage.value = "Still capture failed — wait for stream ready"
                }
            } finally {
                isCapturingPhoto.value = false
            }
        }
    }

    fun deleteGalleryItem(item: GalleryItem) {
        viewModelScope.launch(Dispatchers.IO) { rollRepo.deleteItem(item) }
    }

    suspend fun exportPhotoToGallery(item: GalleryItem): Boolean = withContext(Dispatchers.IO) {
        val status = rollRepo.exportStillToDcimHalide(item)
        withContext(Dispatchers.Main) {
            uiMessage.value = status ?: "Unable to export ${item.displayName}"
        }
        status != null
    }

    /** Edits Roll/Scene/Take and persists immediately (mirrors [applyAndPersist]). */
    fun updateSlate(transform: (SlateInfo) -> SlateInfo) {
        val next = transform(slateInfo.value)
        slateInfo.value = next
        settingsStore.saveSlate(next)
        schedulePreferencesBackup()
    }

    fun updateScopes(transform: (ScopeConfig) -> ScopeConfig) {
        val next = transform(scopeConfig.value)
        scopeConfig.value = next
        if (engine.settings.value.captureMode == CaptureMode.VIDEO) {
            cineWaveformPreferred = next.waveform
        } else {
            stillWaveformPreferred = next.waveform
        }
        engine.setScopeConfig(next)
        if (next.waveform) startWaveformPolling() else stopWaveformPolling()
    }

    private fun startWaveformPolling() {
        if (waveformJob?.isActive == true) return
        waveformJob = viewModelScope.launch {
            while (true) {
                engine.getWaveform()?.let { waveform.value = it }
                delay(100)
            }
        }
    }

    private fun stopWaveformPolling() {
        waveformJob?.cancel()
        waveformJob = null
        waveform.value = null
    }

    // --- Presets ---------------------------------------------------------

    override fun savePreset(name: String) {
        if (name.isBlank()) return
        presetsRepo.save(Preset(name.trim(), engine.settings.value))
        presets.value = presetsRepo.list()
        uiMessage.value = "Preset \"${name.trim()}\" saved"
    }

    fun applyPreset(preset: Preset) {
        viewModelScope.launch {
            applyAndPersist(preset.settings)
            uiMessage.value = "Preset \"${preset.name}\" applied"
        }
    }

    override fun deletePreset(name: String) {
        presetsRepo.delete(name)
        presets.value = presetsRepo.list()
    }

    // --- V4: LUT preview ---------------------------------------------------

    fun selectLut(name: String?) {
        updateSettings { it.copy(previewLutName = name) }
    }

    fun importLut(uri: Uri, displayName: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching { lutRepo.importFrom(uri, displayName) }
            withContext(Dispatchers.Main) {
                result.onSuccess { name ->
                    lutNames.value = lutRepo.list()
                    uiMessage.value = "Imported LUT \"$name\""
                }.onFailure { e ->
                    uiMessage.value = "LUT import failed: ${e.message}"
                }
            }
        }
    }

    private fun applyLut(name: String?) {
        viewModelScope.launch(Dispatchers.Default) {
            if (name == null) {
                NativePipeline.clearLut()
                return@launch
            }
            val lut = runCatching { lutRepo.load(name) }.getOrNull()
            if (lut == null) {
                withContext(Dispatchers.Main) { uiMessage.value = "Failed to load LUT \"$name\"" }
                NativePipeline.clearLut()
                return@launch
            }
            NativePipeline.setLut(lut.data, lut.size)
        }
    }

    // --- V3: focus pulls & ramps ------------------------------------------

    fun markFocusA() { focusA.value = currentFocusOrZero() }
    fun markFocusB() { focusB.value = currentFocusOrZero() }

    private fun currentFocusOrZero(): Float {
        val f = engine.settings.value.focusDiopters
        return if (f >= 0f) f else 0f
    }

    fun runFocusPull(durationMs: Long) {
        val a = focusA.value ?: return
        val b = focusB.value ?: return
        engine.startFocusPull(a, b, durationMs)
        uiMessage.value = "Focus pull ${"%.2f".format(a)} → ${"%.2f".format(b)} over ${durationMs / 1000f}s"
    }

    fun runExposureRamp(toIso: Int, toShutterNs: Long, durationMs: Long) =
        engine.startExposureRamp(toIso, toShutterNs, durationMs)

    fun runZoomRamp(from: Float, to: Float, durationMs: Long) =
        engine.startZoomRamp(from, to, durationMs)

    fun cancelRamps() = engine.cancelRamps()

    // --- Step 2: multi-track sequences ------------------------------------

    val activeSequence: StateFlow<Sequence?> = engine.activeSequence
    val sequenceTransport: StateFlow<SequenceTransport> = engine.sequenceTransport
    val sequencePositionMs: StateFlow<Long> = engine.sequencePositionMs
    val sequenceArmed: StateFlow<Boolean> = engine.sequenceArmed

    /** Current focus/iso/shutter/zoom, for "add keyframe at current values" builders. */
    data class KeyframeSnapshot(val focusDiopters: Float, val iso: Int, val shutterNs: Long, val zoomRatio: Float)

    fun captureKeyframeSnapshot(): KeyframeSnapshot {
        val s = engine.settings.value
        return KeyframeSnapshot(
            focusDiopters = if (s.focusDiopters >= 0f) s.focusDiopters else 0f,
            iso = s.exposure.iso,
            shutterNs = s.exposure.effectiveShutterNs(s.fps),
            zoomRatio = engine.currentZoomRatio(),
        )
    }

    fun saveSequence(seq: Sequence) {
        if (seq.name.isBlank()) return
        sequencesRepo.save(seq)
        sequences.value = sequencesRepo.list()
        uiMessage.value = "Sequence \"${seq.name}\" saved"
    }

    fun deleteSequence(name: String) {
        sequencesRepo.delete(name)
        sequences.value = sequencesRepo.list()
    }

    fun loadSequence(seq: Sequence?) = engine.loadSequence(seq)

    override fun playSequence() = engine.playSequence()

    override fun stopSequence() = engine.stopSequence()

    override fun armSequence(armed: Boolean) = engine.armSequence(armed)

    fun setOutputMode(mode: OutputMode) {
        val active = engine.sensors.value.firstOrNull { it.id == engine.settings.value.sensorId }
            ?: engine.sensors.value.firstOrNull()
        val effective = if (mode == OutputMode.CINEMA_DNG && active?.supportsRaw == false) {
            uiMessage.value = "CinemaDNG requires a RAW-capable sensor"
            OutputMode.VIDEO
        } else {
            mode
        }
        updateSettings { it.copy(outputMode = effective) }
    }

    fun saveDollyConfig(config: DollyConfig) {
        val normalized = config.copy(
            fromZoom = config.fromZoom.coerceIn(0.5f, 8.0f),
            toZoom = config.toZoom.coerceIn(0.5f, 8.0f),
            durationS = config.durationS.coerceIn(0.5f, 30.0f),
        )
        dollyConfig.value = normalized
        proMoves.zoomFrom = normalized.fromZoom
        proMoves.zoomTo = normalized.toZoom
        proMoves.zoomDurationS = normalized.durationS
        viewModelScope.launch(Dispatchers.IO) {
            settingsStore.saveDollyConfig(normalized)
        }
        uiMessage.value = "Dolly saved (${"%.1f".format(normalized.fromZoom)}x → ${"%.1f".format(normalized.toZoom)}x · ${"%.1f".format(normalized.durationS)}s)"
    }

    fun dismissDollyAfPrompt() {
        dollyAfPromptVisible.value = false
    }

    fun runDollyIgnoringAfLock() {
        dollyAfPromptVisible.value = false
        startDollyMoveInternal(dollyConfig.value)
    }

    fun runDollyMove(config: DollyConfig = dollyConfig.value, requireAfPrompt: Boolean = true) {
        saveDollyConfig(config)
        if (requireAfPrompt && !focusState.value.locked) {
            dollyAfPromptVisible.value = true
            return
        }
        dollyAfPromptVisible.value = false
        startDollyMoveInternal(dollyConfig.value)
    }

    fun stopDollyMove() {
        dollyJob?.cancel()
        dollyJob = null
        dollyRunning.value = false
        if (sequenceTransport.value == SequenceTransport.RUNNING) {
            stopSequence()
        }
    }

    fun toggleDollyMove() {
        if (dollyRunning.value || sequenceTransport.value == SequenceTransport.RUNNING) {
            stopDollyMove()
            uiMessage.value = "Dolly move stopped"
            return
        }
        if (!focusState.value.locked) {
            dollyAfPromptVisible.value = true
            return
        }
        startDollyMoveInternal(dollyConfig.value)
    }

    private fun startDollyMoveInternal(config: DollyConfig) {
        dollyJob?.cancel()
        zoomSwitchJob?.cancel()
        val topo = zoomTopology.value
        val startZ = config.fromZoom.coerceIn(topo.minZoom, topo.maxZoom)
        val endZ = config.toZoom.coerceIn(topo.minZoom, topo.maxZoom)
        val durationMs = (config.durationS * 1000f).toLong().coerceAtLeast(500L)
        val lockedDiopters = focusState.value.takeIf { it.locked }?.focusDiopters?.takeIf { it >= 0f }

        dollyRunning.value = true
        uiMessage.value = "Dolly ${"%.1f".format(startZ)}x → ${"%.1f".format(endZ)}x (${"%.1f".format(durationMs / 1000f)}s)"

        dollyJob = viewModelScope.launch {
            try {
                // Jump cleanly to start zoom (and switch sensor if needed when not recording)
                val initialResolved = OpticalZoomMapper.resolveZoom(
                    topo,
                    startZ,
                    lockedSensorId = if (isRecording.value) engine.settings.value.sensorId else null,
                )
                uiZoomRatio.value = startZ
                displayEquivFocalMm.value = initialResolved.equivFocalMm
                if (!isRecording.value && engine.settings.value.sensorId != initialResolved.targetSensorId) {
                    val cur = engine.settings.value
                    engine.setZoomRatio(initialResolved.sensorDigitalZoom)
                    applyAndPersist(
                        cur.copy(
                            sensorId = initialResolved.targetSensorId,
                            focusDiopters = lockedDiopters ?: cur.focusDiopters,
                        ),
                    )
                } else {
                    engine.setZoomRatio(initialResolved.sensorDigitalZoom)
                }

                val startNs = System.nanoTime()
                while (isActive) {
                    val rawT = ((System.nanoTime() - startNs) / 1_000_000.0 / durationMs).toFloat().coerceIn(0f, 1f)
                    val easedT = config.ease.apply(rawT)
                    val targetZ = startZ + (endZ - startZ) * easedT
                    uiZoomRatio.value = targetZ

                    val recLockedId = if (isRecording.value) engine.settings.value.sensorId else null
                    val resolved = OpticalZoomMapper.resolveZoom(topo, targetZ, lockedSensorId = recLockedId)
                    displayEquivFocalMm.value = resolved.equivFocalMm

                    val cur = engine.settings.value
                    if (resolved.targetSensorId != cur.sensorId && recLockedId == null) {
                        // Smooth optical sensor handoff preserving locked AF subject focus distance
                        engine.setZoomRatio(resolved.sensorDigitalZoom)
                        engine.applySettings(
                            cur.copy(
                                sensorId = resolved.targetSensorId,
                                focusDiopters = lockedDiopters ?: cur.focusDiopters,
                            ),
                        )
                    } else {
                        engine.setZoomRatio(resolved.sensorDigitalZoom)
                    }

                    if (rawT >= 1f) break
                    delay(33L)
                }
            } finally {
                dollyRunning.value = false
                dollyJob = null
            }
        }
    }

    // --- Recording ---------------------------------------------------------

    /** Timecode of the running take, recomputed on demand for the HUD (time-of-day advances live). */
    fun currentTimecode(): Timecode = timecodeSource.currentTimecode(engine.settings.value.fps)

    private suspend fun stopActiveRecordingInternal() {
        val active = activeTake
        recordingStartedAtMs.value = null
        if (active?.outputMode == OutputMode.CINEMA_DNG) {
            val frames = engine.stopDngRecording()
            val imuSamples = motion.stopSession()
            val warn = if (imuSamples == 0L && frames > 0) " — WARNING: no IMU sync data" else ""
            val tc = recordingStartTimecode.value?.let { " · TC $it" } ?: ""
            uiMessage.value = "${active.videoFile.name}: $frames DNG frames, $imuSamples IMU samples$warn$tc"
            withContext(Dispatchers.IO) { writeDngSidecar(active, frames, imuSamples) }
            updateSlate { it.copy(take = it.take + 1) }
            activeTake = null
        } else {
            val res = engine.stopRecording()
            val imuSamples = motion.stopSession()
            if (res == null) {
                uiMessage.value = "Stop failed: not recording"
                return
            }
            val take = res.videoFile.nameWithoutExtension
            val warn = if (imuSamples == 0L && res.frameCount > 0) " — WARNING: no IMU sync data" else ""
            val tc = recordingStartTimecode.value?.let { " · TC $it" } ?: ""
            uiMessage.value = "$take: ${res.frameCount} frames, $imuSamples IMU samples$warn$tc"

            // Publish the finished MP4 to DCIM/Halide, write the slate sidecar, and increment take.
            active?.let { a ->
                withContext(Dispatchers.IO) {
                    val publishedUri = publishVideoToDcimHalide(res.videoFile)
                    writeSlateSidecar(a, res, imuSamples, publishedUri?.toString())
                }
                updateSlate { it.copy(take = it.take + 1) }
            }
            activeTake = null
        }
    }

    private fun onHardwareShutterTrigger() {
        if (isRecording.value) {
            toggleRecording()
            return
        }
        if (engine.state.value.phase != EnginePhase.STREAMING) return
        if (engine.settings.value.captureMode == CaptureMode.VIDEO) {
            toggleRecording()
        } else {
            captureStillPhoto()
        }
    }

    fun toggleRecording() {
        if (recordingTransitionInFlight) return
        if (isRecording.value) {
            recordingTransitionInFlight = true
            viewModelScope.launch {
                try {
                    stopActiveRecordingInternal()
                } finally {
                    recordingTransitionInFlight = false
                }
            }
        } else {
            val preflight = engine.state.value
            if (preflight.phase != EnginePhase.STREAMING || preflight.rawWidth <= 0 || preflight.rawHeight <= 0) {
                uiMessage.value = "Camera is initializing — try again in a moment"
                return
            }
            recordingTransitionInFlight = true
            viewModelScope.launch {
                try {
                    val stateNow = engine.state.value
                    if (stateNow.phase != EnginePhase.STREAMING || stateNow.rawWidth <= 0 || stateNow.rawHeight <= 0) {
                        uiMessage.value = "Camera is initializing — try again in a moment"
                        return@launch
                    }
                    val clipsDir = clipsDir()
                    clipsDir.mkdirs()
                    val slate = slateInfo.value
                    val settingsNow = engine.settings.value
                    val startTc = timecodeSource.currentTimecode(settingsNow.fps)
                    recordingStartTimecode.value = startTc
                    val sensorNow = engine.sensors.value.find { it.id == settingsNow.sensorId }
                        ?: engine.sensors.value.firstOrNull()
                    val isRawNow = stateNow.isRawActive && (sensorNow?.supportsRaw != false)
                    val effectiveOutputMode = CameraLifecyclePolicy.effectiveOutputMode(settingsNow.outputMode, isRawNow)

                    val activeStock = filmRepo.findStock(settingsNow.filmStockKey)
                    val activeStockKey = activeStock?.key ?: settingsNow.filmStockKey
                    val activeStockName = activeStock?.name ?: settingsNow.filmStockKey

                    if (effectiveOutputMode == OutputMode.CINEMA_DNG) {
                        var stem = slate.fileStem()
                        if (File(clipsDir, stem).exists()) {
                            // Defensive: don't clobber an existing take with the same slate.
                            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                            stem = "${stem}_$timestamp"
                        }
                        val dngDir = File(clipsDir, stem)
                        dngDir.mkdirs()
                        val gcsvFile = File(dngDir, "$stem.gcsv")
                        val jsonFile = File(dngDir, "$stem.json")

                        activeTake = ActiveTake(
                            slate = slate,
                            outputMode = OutputMode.CINEMA_DNG,
                            videoFile = dngDir,
                            gcsvFile = gcsvFile,
                            jsonFile = jsonFile,
                            createdAt = Instant.now().toString(),
                            timecodeStart = startTc.toString(),
                            fps = settingsNow.fps,
                            width = stateNow.rawWidth,
                            height = stateNow.rawHeight,
                            logProfile = settingsNow.logProfile.name,
                            stockKey = activeStockKey,
                            stockName = activeStockName,
                            bakeFilmInVideo = settingsNow.bakeFilmInVideo,
                            focalLengthMm = sensorNow?.focalLengthMm ?: 0f,
                            sensorWidthMm = sensorNow?.sensorWidthMm ?: 0f,
                            sensorHeightMm = sensorNow?.sensorHeightMm ?: 0f,
                            focusDiopters = settingsNow.focusDiopters,
                            exposure = settingsNow.exposure,
                        )

                        motion.startSession(gcsvFile)
                        motion.setTimecodeStart(startTc.toString())
                        val ok = engine.startDngRecording(dngDir, stem)
                        if (!ok) {
                            motion.stopSession()
                            runCatching { gcsvFile.delete() }
                            runCatching { dngDir.delete() }
                            uiMessage.value = "DNG recording start failed"
                            activeTake = null
                            return@launch
                        }
                        recordingStartedAtMs.value = SystemClock.elapsedRealtime()
                    } else {
                        var stem = slate.fileStem()
                        if (File(clipsDir, "$stem.mp4").exists() || File(clipsDir, "$stem.gcsv").exists()) {
                            // Defensive: don't clobber an existing take with the same slate.
                            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                            stem = "${stem}_$timestamp"
                        }
                        val videoFile = File(clipsDir, "$stem.mp4")
                        val gcsvFile = File(clipsDir, "$stem.gcsv")
                        val jsonFile = File(clipsDir, "$stem.json")

                        activeTake = ActiveTake(
                            slate = slate,
                            outputMode = OutputMode.VIDEO,
                            videoFile = videoFile,
                            gcsvFile = gcsvFile,
                            jsonFile = jsonFile,
                            createdAt = Instant.now().toString(),
                            timecodeStart = startTc.toString(),
                            fps = settingsNow.fps,
                            width = stateNow.rawWidth,
                            height = stateNow.rawHeight,
                            logProfile = settingsNow.logProfile.name,
                            stockKey = activeStockKey,
                            stockName = activeStockName,
                            bakeFilmInVideo = settingsNow.bakeFilmInVideo,
                            focalLengthMm = sensorNow?.focalLengthMm ?: 0f,
                            sensorWidthMm = sensorNow?.sensorWidthMm ?: 0f,
                            sensorHeightMm = sensorNow?.sensorHeightMm ?: 0f,
                            focusDiopters = settingsNow.focusDiopters,
                            exposure = settingsNow.exposure,
                        )

                        motion.startSession(gcsvFile)
                        motion.setTimecodeStart(startTc.toString())
                        engine.startRecording(RecordingTarget(videoFile, gcsvFile))
                        if (engine.state.value.phase != EnginePhase.RECORDING) {
                            motion.stopSession()
                            runCatching { gcsvFile.delete() }
                            activeTake = null
                            uiMessage.value = engine.state.value.message ?: "Recording start failed — camera not streaming"
                            return@launch
                        }
                        recordingStartedAtMs.value = SystemClock.elapsedRealtime()
                    }

                    launch {
                        var waitedMs = 0L
                        while (waitedMs < 3_000L) {
                            val ts = engine.firstRecordedFrameTimestampNs()
                            if (ts != 0L) {
                                motion.setFrameAnchor(ts)
                                break
                            }
                            delay(50)
                            waitedMs += 50
                        }
                    }
                } finally {
                    recordingTransitionInFlight = false
                }
            }
        }
    }

    /** Writes `<stem>.json` next to the clip: slate + basic clip info captured at record-stop. */
    private fun writeSlateSidecar(
        active: ActiveTake,
        res: RecordingResult,
        imuSamples: Long,
        mediaStoreUri: String? = null,
    ) {
        runCatching {
            val json = JSONObject().apply {
                put("roll", active.slate.roll)
                put("scene", active.slate.scene)
                put("take", active.slate.take)
                put("fileName", active.videoFile.name)
                put("outputMode", active.outputMode.name)
                put("timecodeStart", active.timecodeStart)
                put("createdAt", active.createdAt)
                put("fps", active.fps)
                val encW = if (res.encodedWidth > 0) res.encodedWidth else active.width
                val encH = if (res.encodedHeight > 0) res.encodedHeight else active.height
                put("resolution", "${encW}x${encH}")
                put("rawResolution", "${active.width}x${active.height}")
                put("logProfile", active.logProfile)
                put("stockKey", active.stockKey)
                put("stockName", active.stockName)
                put("bakeFilmInVideo", active.bakeFilmInVideo)
                if (!mediaStoreUri.isNullOrBlank()) {
                    put("mediaStoreUri", mediaStoreUri)
                }
                put("durationMs", res.durationMs)
                put("frameCount", res.frameCount)
                put("imuSampleCount", imuSamples)
                put("camera", buildCameraJson(active))
            }
            active.jsonFile.writeText(json.toString(2))
        }.onFailure { e ->
            Log.w("MainViewModel", "Failed to write slate sidecar for ${active.videoFile.name}", e)
        }
    }

    /** Writes `<stem>.json` into the take's DNG folder: same slate metadata, frames instead of frameCount. */
    private fun writeDngSidecar(active: ActiveTake, framesWritten: Long, imuSamples: Long) {
        runCatching {
            val json = JSONObject().apply {
                put("roll", active.slate.roll)
                put("scene", active.slate.scene)
                put("take", active.slate.take)
                put("fileName", active.videoFile.name)
                put("outputMode", OutputMode.CINEMA_DNG.name)
                put("timecodeStart", active.timecodeStart)
                put("createdAt", active.createdAt)
                put("fps", active.fps)
                put("resolution", "${active.width}x${active.height}")
                put("logProfile", active.logProfile)
                put("stockKey", active.stockKey)
                put("stockName", active.stockName)
                put("bakeFilmInVideo", active.bakeFilmInVideo)
                put("frames", framesWritten)
                put("imuSampleCount", imuSamples)
                put("camera", buildCameraJson(active))
            }
            active.jsonFile.writeText(json.toString(2))
        }.onFailure { e ->
            Log.w("MainViewModel", "Failed to write DNG sidecar for ${active.videoFile.name}", e)
        }
    }

    /**
     * OpenMotionFX `.omfx` camera.json-compatible metadata block, nested into the
     * per-take sidecar so a take can later be matched up with a move file. Field
     * names match OpenMotionFX's camera.json exactly (see docs/MOTION_CONTROL.md).
     */
    private fun buildCameraJson(active: ActiveTake): JSONObject = JSONObject().apply {
        put("focalLengthMm", active.focalLengthMm)
        put(
            "sensorSizeMm",
            org.json.JSONArray().put(active.sensorWidthMm).put(active.sensorHeightMm)
        )
        val diopters = active.focusDiopters
        put("focusDistanceM", if (diopters > 0f) (1.0 / diopters) else JSONObject.NULL)
        put("iso", active.exposure.iso)
        put("shutterS", active.exposure.effectiveShutterNs(active.fps) / 1_000_000_000.0)
        put("principalPoint", JSONObject.NULL)
    }

    // --- Media browser (CLIPS panel) ----------------------------------------

    /** Directory recorded clips (mp4 + gcsv) land in. Exposed for the CLIPS panel. */
    fun clipsDirectory(): File = clipsDir()

    private fun publishVideoToDcimHalide(videoFile: File): Uri? = runCatching {
        if (!videoFile.exists() || videoFile.length() <= 0L) return@runCatching null
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, videoFile.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Halide")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert returned null")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                videoFile.inputStream().use { it.copyTo(out) }
            } ?: error("openOutputStream returned null")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }.onFailure { e ->
        Log.w("MainViewModel", "Failed to publish ${videoFile.name} to DCIM/Halide", e)
    }.getOrNull()

    private fun readSidecarMediaStoreUri(videoFile: File): String? {
        val jsonFile = File(videoFile.parentFile, videoFile.nameWithoutExtension + ".json")
        if (!jsonFile.exists()) return null
        return runCatching {
            JSONObject(jsonFile.readText()).optString("mediaStoreUri", "").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun updateSidecarMediaStoreUri(videoFile: File, mediaStoreUri: String) {
        val jsonFile = File(videoFile.parentFile, videoFile.nameWithoutExtension + ".json")
        runCatching {
            val json = if (jsonFile.exists()) JSONObject(jsonFile.readText()) else JSONObject()
            json.put("mediaStoreUri", mediaStoreUri)
            jsonFile.writeText(json.toString(2))
        }
    }

    /**
     * Stream-copies a clip into the public gallery (`DCIM/Halide`) via a
     * proper MediaStore insert (`IS_PENDING` handshake). Skips duplicating if
     * the sidecar already points to a live MediaStore entry.
     */
    suspend fun exportClipToGallery(videoFile: File): Boolean = withContext(Dispatchers.IO) {
        val existingUri = readSidecarMediaStoreUri(videoFile)
        val alreadyPublished = existingUri != null && runCatching {
            context.contentResolver.openFileDescriptor(Uri.parse(existingUri), "r")?.use { true } == true
        }.getOrDefault(false)
        if (alreadyPublished) {
            withContext(Dispatchers.Main) {
                uiMessage.value = "${videoFile.name} is already in DCIM/Halide"
            }
            return@withContext true
        }
        val uri = publishVideoToDcimHalide(videoFile)
        if (uri != null) {
            updateSidecarMediaStoreUri(videoFile, uri.toString())
        }
        withContext(Dispatchers.Main) {
            if (uri != null) {
                uiMessage.value = "Exported ${videoFile.name} to DCIM/Halide"
            } else {
                uiMessage.value = "Export failed for ${videoFile.name}"
            }
        }
        uri != null
    }

    /** Returns the persisted CinemaDNG export tree URI if still valid. */
    fun validDngExportTreeUri(): Uri? {
        val raw = settingsStore.loadDngExportTreeUri() ?: return null
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        if (!CinemaDngExporter.hasValidTreePermission(context, uri)) {
            settingsStore.saveDngExportTreeUri(null)
            return null
        }
        return uri
    }

    /** Persists user-granted SAF tree permission for exporting CinemaDNG sequences to CinemaDNG/. */
    fun saveDngExportTreeUri(treeUri: Uri): Boolean {
        return runCatching {
            CinemaDngExporter.persistTreePermission(context, treeUri)
            settingsStore.saveDngExportTreeUri(treeUri.toString())
        }.onFailure { e ->
            Log.w("MainViewModel", "Failed to persist DNG export folder permission", e)
            uiMessage.value = "Could not save folder permission: ${e.message}"
        }.isSuccess
    }

    /**
     * Copies a CinemaDNG take folder (all .dng frames + .gcsv + .json sidecars) into
     * `CinemaDNG/<take-name>/` via the persisted SAF tree URI. Originals stay put.
     */
    suspend fun exportDngClip(
        takeDir: File,
        treeUri: Uri,
        onProgress: (DngExportProgress) -> Unit = {},
    ): Boolean = withContext(Dispatchers.IO) {
        val result = runCatching {
            CinemaDngExporter.exportTake(
                context = context,
                takeDir = takeDir,
                treeUri = treeUri,
                onProgress = { progress ->
                    viewModelScope.launch(Dispatchers.Main) { onProgress(progress) }
                },
            )
        }
        withContext(Dispatchers.Main) {
            result.onSuccess { res ->
                uiMessage.value = "Exported ${res.copiedFiles} files to ${res.destinationLabel}"
            }.onFailure { e ->
                Log.w("MainViewModel", "CinemaDNG export failed for ${takeDir.name}", e)
                if (e is SecurityException) {
                    settingsStore.saveDngExportTreeUri(null)
                }
                uiMessage.value = "CinemaDNG export failed: ${e.message}"
            }
        }
        result.isSuccess
    }

    /** Deletes a take's mp4 + gcsv + json sidecar and its MediaStore DCIM/Halide entry (if present). */
    fun deleteClip(videoFile: File) {
        readSidecarMediaStoreUri(videoFile)?.let { uriStr ->
            runCatching { context.contentResolver.delete(Uri.parse(uriStr), null, null) }
        }
        videoFile.delete()
        File(videoFile.parentFile, videoFile.nameWithoutExtension + ".gcsv").delete()
        File(videoFile.parentFile, videoFile.nameWithoutExtension + ".json").delete()
        uiMessage.value = "Deleted ${videoFile.nameWithoutExtension}"
    }

    /** Deletes a CinemaDNG take's whole folder (all .dng frames + gcsv + json sidecar). */
    fun deleteDngClip(dir: File) {
        dir.deleteRecursively()
        uiMessage.value = "Deleted ${dir.name}"
    }

    /** Delegates hardware key events to the gimbal/volume shutter only while viewfinder is streaming or recording. */
    fun onKeyEvent(keyCode: Int, isDown: Boolean): Boolean {
        if (engine.state.value.phase != EnginePhase.STREAMING && !isRecording.value) {
            return false
        }
        return gimbal.onKeyEvent(keyCode, isDown)
    }

    override fun onCleared() {
        isAppForeground = false
        latestPreviewSurface = null
        engine.cancelPendingStart()
        engine.close()
        gimbal.stop()
        remoteServer.stop()
    }

    // --- RemoteController (V10a: Laptop Director) ---------------------------

    override fun statusJson(): JSONObject {
        val stats = engine.stats.value
        val health = deviceHealth.value
        val slate = slateInfo.value
        return JSONObject().apply {
            put("phase", engine.state.value.phase.name)
            put("recording", isRecording.value)
            put("fps", stats.fps.toDouble())
            put("framesDropped", stats.framesDropped)
            put("framesEncoded", stats.framesEncoded)
            put("battery", health.batteryPct)
            put("thermal", health.thermalStatus)
            put("freeGb", health.freeStorageGb.toDouble())
            put("timecode", currentTimecode().toString())
            put("roll", slate.roll)
            put("scene", slate.scene)
            put("take", slate.take)
            put("transport", sequenceTransport.value.name)
            put("sequencePositionMs", sequencePositionMs.value)
            put("activeSequence", activeSequence.value?.name ?: JSONObject.NULL)
            put("armed", sequenceArmed.value)
        }
    }

    override fun settingsJson(): JSONObject = RemoteJson.settingsToJson(engine.settings.value)

    override suspend fun applySettingsPatch(patch: JSONObject) {
        // Apply directly (not the fire-and-forget updateSettings) so this suspends
        // until engine.settings reflects the patch — the route's settingsJson echo is then truthful.
        applyAndPersist(RemoteJson.applySettingsPatch(engine.settings.value, patch))
    }

    override suspend fun setRecording(on: Boolean) {
        if (isRecording.value == on) return
        toggleRecording()
        // Wait for the async start/stop to actually flip the recording flag so the echo is correct.
        withTimeoutOrNull(4_000) { isRecording.first { it == on } }
    }

    override fun slateJson(): JSONObject = RemoteJson.slateToJson(slateInfo.value)

    override fun updateSlatePatch(patch: JSONObject) {
        updateSlate { RemoteJson.applySlatePatch(it, patch) }
    }

    override fun presetsJson(): JSONObject = JSONObject().apply {
        put("presets", JSONArray().apply {
            presets.value.forEach { put(RemoteJson.presetToJson(it)) }
        })
    }

    override suspend fun applyPreset(name: String) {
        val preset = presets.value.find { it.name == name } ?: return
        applyAndPersist(preset.settings)
        uiMessage.value = "Preset \"${preset.name}\" applied"
    }

    override fun sequencesJson(): JSONObject = JSONObject().apply {
        put("sequences", JSONArray().apply {
            sequences.value.forEach { put(RemoteJson.sequenceToJson(it)) }
        })
    }

    override fun loadSequence(name: String?) {
        val seq = name?.let { n -> sequences.value.find { it.name == n } }
        loadSequence(seq)
    }

    override fun clipsJson(): JSONObject {
        val dir = clipsDir()
        val videoFiles = dir.listFiles { f -> f.isFile && f.extension == "mp4" }?.toList() ?: emptyList()
        val dngDirs = dir.listFiles { f -> f.isDirectory && f.listFiles { c -> c.extension.equals("dng", true) }?.isNotEmpty() == true }
            ?.toList() ?: emptyList()

        val videoEntries = videoFiles.map { f ->
            val gcsv = File(dir, f.nameWithoutExtension + ".gcsv")
            val sidecar = File(dir, f.nameWithoutExtension + ".json")
            f.lastModified() to JSONObject().apply {
                put("name", f.name)
                put("type", "video")
                put("sizeBytes", f.length())
                put("hasGcsv", gcsv.exists())
                put(
                    "sidecar",
                    if (sidecar.exists()) {
                        runCatching { JSONObject(sidecar.readText()) }.getOrNull() ?: JSONObject.NULL
                    } else {
                        JSONObject.NULL
                    }
                )
            }
        }
        val dngEntries = dngDirs.map { d ->
            val frameCount = d.listFiles { f -> f.extension.equals("dng", true) }?.size ?: 0
            val sizeBytes = d.listFiles()?.sumOf { it.length() } ?: 0L
            val gcsv = File(d, d.name + ".gcsv")
            val sidecar = File(d, d.name + ".json")
            d.lastModified() to JSONObject().apply {
                put("name", d.name)
                put("type", "dng")
                put("frameCount", frameCount)
                put("sizeBytes", sizeBytes)
                put("hasGcsv", gcsv.exists())
                put(
                    "sidecar",
                    if (sidecar.exists()) {
                        runCatching { JSONObject(sidecar.readText()) }.getOrNull() ?: JSONObject.NULL
                    } else {
                        JSONObject.NULL
                    }
                )
            }
        }
        val sorted = (videoEntries + dngEntries).sortedByDescending { it.first }.map { it.second }
        return JSONObject().apply {
            put("clips", JSONArray().apply { sorted.forEach { put(it) } })
        }
    }

    override fun resolveClip(name: String): File? {
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name.contains("..")) return null
        if (!name.endsWith(".mp4")) return null
        val dir = clipsDir()
        val file = File(dir, name)
        if (file.parentFile?.canonicalFile != dir.canonicalFile) return null
        return if (file.exists()) file else null
    }
}
