package com.cinemacamera.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Typeface
import android.media.ExifInterface
import com.cinemacamera.domain.AfPointStatus
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmLookParams
import com.cinemacamera.domain.FocusPointState
import com.cinemacamera.domain.PhotoResult
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.hardware.camera2.params.TonemapCurve
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import com.cinemacamera.domain.AutoTrackKind
import com.cinemacamera.domain.CameraEngine
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.EngineState
import com.cinemacamera.domain.LiveExposureReadout
import com.cinemacamera.domain.LogProfile
import com.cinemacamera.domain.ProbeReport
import com.cinemacamera.domain.RawSize
import com.cinemacamera.domain.RecordingResult
import com.cinemacamera.domain.RecordingTarget
import com.cinemacamera.domain.ScopeConfig
import com.cinemacamera.domain.Sequence
import com.cinemacamera.domain.SequenceTransport
import com.cinemacamera.domain.SensorInfo
import com.cinemacamera.domain.StreamStats
import com.cinemacamera.domain.WaveformData
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

@Singleton
class Camera2Engine @Inject constructor(
    @ApplicationContext private val context: Context,
) : CameraEngine {

    private val manager: CameraManager = context.getSystemService(CameraManager::class.java)

    private val _state = MutableStateFlow(EngineState())
    override val state: StateFlow<EngineState> = _state
    private val _stats = MutableStateFlow(StreamStats())
    override val stats: StateFlow<StreamStats> = _stats
    private val _sensors = MutableStateFlow<List<SensorInfo>>(emptyList())
    override val sensors: StateFlow<List<SensorInfo>> = _sensors
    private val _settings = MutableStateFlow(CaptureSettings())
    override val settings: StateFlow<CaptureSettings> = _settings
    private val _audioLevels = MutableStateFlow(floatArrayOf(0f, 0f))
    override val audioLevels: StateFlow<FloatArray> = _audioLevels
    private val _focusState = MutableStateFlow(FocusPointState())
    override val focusState: StateFlow<FocusPointState> = _focusState
    private val _liveExposure = MutableStateFlow(LiveExposureReadout())
    override val liveExposure: StateFlow<LiveExposureReadout> = _liveExposure

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val restartLock = Mutex()
    private val threadLock = Any()
    private val streamGen = AtomicLong(0)

    private var camThread: HandlerThread? = null
    private var camHandler: Handler? = null
    // Dedicated thread for the RAW frame firehose; nothing else runs on it.
    private var frameThread: HandlerThread? = null
    private var frameHandler: Handler? = null

    private fun ensureThreadsAlive(): Pair<Handler, Handler> = synchronized(threadLock) {
        var ct = camThread
        var ch = camHandler
        if (ct == null || !ct.isAlive || ch == null) {
            ct = HandlerThread("cam-engine").apply { start() }
            ch = Handler(ct.looper)
            camThread = ct
            camHandler = ch
        }
        var ft = frameThread
        var fh = frameHandler
        if (ft == null || !ft.isAlive || fh == null) {
            ft = HandlerThread("raw-frames", android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY).apply { start() }
            fh = Handler(ft.looper)
            frameThread = ft
            frameHandler = fh
        }
        ch to fh
    }

    private val camExecutor = Executor { runnable ->
        val handler = ensureThreadsAlive().first
        if (!handler.post(runnable)) {
            Log.w(TAG, "camHandler rejected runnable; recreating camera thread")
            synchronized(threadLock) {
                camThread = null
                camHandler = null
            }
            ensureThreadsAlive().first.post(runnable)
        }
    }

    private fun postToCamThread(block: () -> Unit) {
        camExecutor.execute(block)
    }

    private var allChars = mapOf<String, CameraCharacteristics>()
    private var characteristics: CameraCharacteristics? = null
    private var probeReport: ProbeReport? = null
    @Volatile private var device: CameraDevice? = null
    @Volatile private var deviceClosedDeferred: CompletableDeferred<Unit>? = null
    @Volatile private var session: CameraCaptureSession? = null
    @Volatile private var rawReader: ImageReader? = null
    @Volatile private var dummyReader: ImageReader? = null
    private var rawSize: Size = Size(0, 0)
    private var activeSensor: SensorInfo? = null
    private var scopeConfig = ScopeConfig()

    private val framesCaptured = AtomicLong(0)
    @Volatile private var recording = false
    @Volatile private var dngActive = false
    @Volatile private var firstRecordedTsNs = 0L
    @Volatile private var lastTsNs = 0L
    private var recordingTarget: RecordingTarget? = null
    private var statsJob: Job? = null
    private var audioLevelsJob: Job? = null
    private var rampJob: Job? = null
    private var sequenceJob: Job? = null
    private var nativeReady = false
    private val waveformBuf = ByteArray(NativePipeline.WAVEFORM_COLS * NativePipeline.WAVEFORM_ROWS)
    private var lastWaveformSeq = -1L

    // Live overrides written by ramps, merged into every repeating request.
    @Volatile private var dynIso: Int? = null
    @Volatile private var dynShutterNs: Long? = null
    @Volatile private var dynFocus: Float? = null
    @Volatile private var dynZoom: Float = 1f
    @Volatile private var lastZoomRequestNs: Long = 0L
    @Volatile private var lastEvRequestNs: Long = 0L

    // AWB gains & dynamic sensor levels read from CaptureResult, throttled before JNI.
    @Volatile private var lastWbGain: FloatArray = floatArrayOf(1f, 1f, 1f)
    @Volatile private var lastWbPushNs: Long = 0L
    @Volatile private var lastDynamicBlack: Float = -1f
    @Volatile private var lastDynamicWhite: Float = -1f
    @Volatile private var lastLiveExpPushNs: Long = 0L
    @Volatile private var deviceOrientationDeg: Int = 0
    @Volatile private var displayRotationDeg: Int = 0
    @Volatile private var currentFilmKey: String = "portra400"
    @Volatile private var currentFilmName: String = "Portra 400"
    @Volatile private var lastFilmParams: FilmLookParams? = null
    @Volatile private var lastFilmLutBytes: ByteArray? = null
    @Volatile private var lastEncodeWidth: Int = 0
    @Volatile private var lastEncodeHeight: Int = 0
    @Volatile private var lastShadingPushNs: Long = 0L
    @Volatile private var shadingUploaded: Boolean = false
    @Volatile private var intentionallyClosing: Boolean = false
    @Volatile private var manualAfOverrideMode: Boolean = false
    @Volatile private var afLockedRequested: Boolean = false
    @Volatile private var activeAfRegion: MeteringRectangle? = null
    @Volatile private var lastObservedFocusDiopters: Float = -1f
    private var afTimeoutJob: Job? = null
    private var afAutoReturnJob: Job? = null
    private val afGeneration = AtomicLong(0)
    private val afStateLock = Any()

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult,
        ) {
            // Prefer SENSOR_NEUTRAL_COLOR_POINT (the authoritative RAW_SENSOR / DNG
            // AsShotNeutral white point) over COLOR_CORRECTION_GAINS, which many HALs
            // report in ISP/YUV space and can exaggerate R/B gains on RAW buffers.
            val neutral = result.get(CaptureResult.SENSOR_NEUTRAL_COLOR_POINT)
            val neutralGain: FloatArray? = if (neutral != null && neutral.size >= 3) {
                val rn = neutral[0].toDouble()
                val gn = neutral[1].toDouble()
                val bn = neutral[2].toDouble()
                if (rn > 1e-5 && gn > 1e-5 && bn > 1e-5 &&
                    rn.isFinite() && gn.isFinite() && bn.isFinite()
                ) {
                    val rg = (gn / rn).toFloat()
                    val bg = (gn / bn).toFloat()
                    if (rg.isFinite() && bg.isFinite()) floatArrayOf(rg, 1f, bg) else null
                } else null
            } else null

            val rawGain: FloatArray = neutralGain ?: run {
                val gains = result.get(CaptureResult.COLOR_CORRECTION_GAINS)
                if (gains != null) {
                    val r = gains.red
                    val g = (gains.greenEven + gains.greenOdd) / 2f
                    val b = gains.blue
                    if (g > 0f && r.isFinite() && g.isFinite() && b.isFinite()) {
                        floatArrayOf(r / g, 1f, b / g)
                    } else DEFAULT_WB_GAIN
                } else {
                    DEFAULT_WB_GAIN
                }
            }
            val gain = floatArrayOf(
                rawGain[0].coerceIn(0.25f, 8.0f),
                1f,
                rawGain[2].coerceIn(0.25f, 8.0f),
            )
            maybePushWbGain(gain)
            maybePushSensorLevels(result)
            maybePushShadingMap(result)
            maybePushLiveExposure(
                shutterNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME),
                iso = result.get(CaptureResult.SENSOR_SENSITIVITY),
            )

            val lensDist = result.get(CaptureResult.LENS_FOCUS_DISTANCE)
            if (lensDist != null && lensDist >= 0f) {
                lastObservedFocusDiopters = lensDist
            }
            if (_focusState.value.status == AfPointStatus.SEARCHING) {
                val afState = result.get(CaptureResult.CONTROL_AF_STATE)
                if (afState == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED ||
                    afState == CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED ||
                    afState == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED
                ) {
                    onAfConverged(
                        gen = afGeneration.get(),
                        focused = afState != CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
                        lensDist = lensDist ?: lastObservedFocusDiopters,
                    )
                }
            }
        }
    }

    private fun maybePushLiveExposure(shutterNs: Long?, iso: Int?) {
        val nextShutter = shutterNs ?: 0L
        val nextIso = iso ?: 0
        if (nextShutter <= 0L && nextIso <= 0) return
        val now = System.nanoTime()
        val elapsedMs = (now - lastLiveExpPushNs) / 1_000_000L
        val prev = _liveExposure.value
        val significantShutter = prev.shutterNs <= 0L ||
            kotlin.math.abs(nextShutter - prev.shutterNs) > (prev.shutterNs / 10L).coerceAtLeast(1L)
        val significantIso = prev.iso <= 0 ||
            kotlin.math.abs(nextIso - prev.iso) > (prev.iso / 16).coerceAtLeast(5)
        if (elapsedMs >= 200L || (elapsedMs >= 80L && (significantShutter || significantIso))) {
            lastLiveExpPushNs = now
            _liveExposure.value = LiveExposureReadout(
                shutterNs = if (nextShutter > 0L) nextShutter else prev.shutterNs,
                iso = if (nextIso > 0) nextIso else prev.iso,
            )
        }
    }

    /** Throttle: only push to the native setter on >1% channel change or >=500ms elapsed. */
    private fun maybePushWbGain(gain: FloatArray) {
        val now = System.nanoTime()
        val elapsedMs = (now - lastWbPushNs) / 1_000_000L
        val last = lastWbGain
        val changed = (0 until 3).any { i ->
            val denom = if (last[i] != 0f) last[i] else 1f
            kotlin.math.abs(gain[i] - last[i]) / kotlin.math.abs(denom) > 0.01f
        }
        if (changed || elapsedMs >= 500L) {
            lastWbGain = gain
            lastWbPushNs = now
            val biased = applyWbWarmth(gain)
            NativePipeline.setWbGain(biased)
        }
    }

    /** Push dynamic per-frame sensor black/white levels when the HAL reports them. */
    private fun maybePushSensorLevels(result: TotalCaptureResult) {
        val sensor = activeSensor ?: return
        val dynBlackArr = result.get(CaptureResult.SENSOR_DYNAMIC_BLACK_LEVEL)
        val dynBlack = dynBlackArr
            ?.takeIf { it.isNotEmpty() }
            ?.average()
            ?.toFloat()
            ?.takeIf { it.isFinite() && it >= 0f }
            ?: -1f
        val dynWhiteRaw = result.get(CaptureResult.SENSOR_DYNAMIC_WHITE_LEVEL)
        val baseBlack = if (dynBlack >= 0f) dynBlack else sensor.blackLevel.toFloat()
        val dynWhite = dynWhiteRaw
            ?.toFloat()
            ?.takeIf { it.isFinite() && it > baseBlack + 16f }
            ?: -1f
        if (dynBlack < 0f && dynWhite < 0f) return
        val blackChanged = kotlin.math.abs(dynBlack - lastDynamicBlack) >= 0.5f
        val whiteChanged = kotlin.math.abs(dynWhite - lastDynamicWhite) >= 0.5f
        if (blackChanged || whiteChanged) {
            lastDynamicBlack = dynBlack
            lastDynamicWhite = dynWhite
            NativePipeline.setSensorLevels(dynBlack, dynWhite)
        }
    }

    private fun maybePushShadingMap(result: TotalCaptureResult) {
        val on = _settings.value.processing.lensShading
        if (!on) { shadingUploaded = false; return }
        val now = System.nanoTime()
        // Shading changes slowly; refresh at most every 2s (and once on enable).
        if (shadingUploaded && (now - lastShadingPushNs) / 1_000_000L < 2000L) return
        val map = result.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP) ?: return
        val cols = map.columnCount
        val rows = map.rowCount
        val rggb = FloatArray(cols * rows * 4)
        map.copyGainFactors(rggb, 0)
        // RGGB gain map -> per-pixel RGB gains (average the two greens).
        val rgb = FloatArray(cols * rows * 3)
        for (i in 0 until cols * rows) {
            rgb[i * 3]     = rggb[i * 4]
            rgb[i * 3 + 1] = (rggb[i * 4 + 1] + rggb[i * 4 + 2]) * 0.5f
            rgb[i * 3 + 2] = rggb[i * 4 + 3]
        }
        NativePipeline.setShadingMap(rgb, cols, rows)
        lastShadingPushNs = now
        shadingUploaded = true
    }

    private val _activeSequence = MutableStateFlow<Sequence?>(null)
    override val activeSequence: StateFlow<Sequence?> = _activeSequence
    private val _sequenceTransport = MutableStateFlow(SequenceTransport.IDLE)
    override val sequenceTransport: StateFlow<SequenceTransport> = _sequenceTransport
    private val _sequencePositionMs = MutableStateFlow(0L)
    override val sequencePositionMs: StateFlow<Long> = _sequencePositionMs
    private val _sequenceArmed = MutableStateFlow(false)
    override val sequenceArmed: StateFlow<Boolean> = _sequenceArmed

    override suspend fun initialize(): ProbeReport = withContext(Dispatchers.IO) {
        restartLock.withLock {
            ensureThreadsAlive()
            // Invalidate any stale close() queued by a previous ViewModel.onCleared()
            // and cleanly stop any leftover stream if the Activity was recreated in-process.
            streamGen.incrementAndGet()
            if (device != null || session != null) {
                intentionallyClosing = true
                stopStreamInternal()
            }
            intentionallyClosing = false
            _state.value = EngineState(EnginePhase.INITIALIZING)
            val sel = CameraProber(manager).probe()
            probeReport = sel.report
            characteristics = sel.characteristics
            allChars = sel.rawCandidates

            _sensors.value = sel.rawCandidates.map { (id, ch) ->
                buildSensorInfo(id, ch, id in sel.hidden)
            }

            val defaultSensor = _sensors.value.firstOrNull()
            if (defaultSensor == null) {
                _state.value = EngineState(
                    EnginePhase.ERROR,
                    message = "No RAW_SENSOR access on any visible camera — see probe notes",
                )
                return@withLock sel.report
            }
            activeSensor = defaultSensor
            val size = defaultRawSize(defaultSensor)
            rawSize = Size(size.width, size.height)
            _settings.value = CaptureSettings(
                sensorId = defaultSensor.id,
                rawWidth = size.width,
                rawHeight = size.height,
                fps = defaultSensor.fpsOptions.filter { it <= 30 }.maxOrNull()
                    ?: defaultSensor.fpsOptions.minOrNull() ?: 30,
            )
            nativeReady = initNative(defaultSensor, size)
            pushLook()
            // Define the WB uniform before the first CaptureResult arrives.
            // LookParams.wbGain already defaults to {1,1,1}; push explicitly here
            // to be the single obvious init point.
            NativePipeline.setWbGain(DEFAULT_WB_GAIN)
            sel.report
        }
    }

    private fun buildSensorInfo(id: String, ch: CameraCharacteristics, hidden: Boolean): SensorInfo {
        val facing = when (ch.get(CameraCharacteristics.LENS_FACING)) {
            CameraMetadata.LENS_FACING_BACK -> "BACK"
            CameraMetadata.LENS_FACING_FRONT -> "FRONT"
            else -> "EXTERNAL"
        }
        val fps = (ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray())
            .filter { it.lower == it.upper }.map { it.upper }.distinct().sorted()
        val isoRange = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val focalLengths = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val physicalSize = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val zoomRange = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        val apertures = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
        return SensorInfo(
            id = id,
            hidden = hidden,
            facing = facing,
            rawSizes = CameraProber(manager).rawSizes(ch).map { RawSize(it.width, it.height) },
            fpsOptions = fps.ifEmpty { listOf(30) },
            isoMin = isoRange?.lower ?: 100,
            isoMax = isoRange?.upper ?: 3200,
            exposureMinNs = expRange?.lower ?: 100_000L,
            exposureMaxNs = expRange?.upper ?: 100_000_000L,
            minFocusDiopters = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            hasManualSensor = caps.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR),
            cfaPattern = ch.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT) ?: 0,
            whiteLevel = ch.get(CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL) ?: 1023,
            blackLevel = ch.get(CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN)
                ?.let { p -> (0..3).map { p.getOffsetForIndex(it % 2, it / 2) }.average().toInt() }
                ?: 64,
            focalLengthMm = focalLengths?.firstOrNull() ?: 0f,
            sensorWidthMm = physicalSize?.width ?: 0f,
            sensorHeightMm = physicalSize?.height ?: 0f,
            minZoomRatio = zoomRange?.lower ?: 1f,
            maxDigitalZoom = (zoomRange?.upper ?: 4f).coerceAtLeast(1f),
            aperture = apertures?.firstOrNull() ?: 0f,
        )
    }

    /** Largest RAW size that still fits the ring comfortably (open gate, binned preferred). */
    private fun defaultRawSize(s: SensorInfo): RawSize {
        val fitting = s.rawSizes.filter { it.width.toLong() * it.height <= 4096L * 3072L }
        return fitting.maxByOrNull { it.width.toLong() * it.height }
            ?: s.rawSizes.minByOrNull { it.width.toLong() * it.height }
            ?: RawSize(4096, 3072)
    }

    private fun initNative(s: SensorInfo, size: RawSize): Boolean {
        val frameBytes = size.width.toLong() * size.height * 2
        if (frameBytes > MAX_FRAME_BYTES) {
            _state.value = _state.value.copy(message = "RAW $size too large for the ring buffer")
            return false
        }
        val slots = (512L * 1024 * 1024 / frameBytes).toInt().coerceIn(3, 8)
        lastDynamicBlack = -1f
        lastDynamicWhite = -1f
        val ok = NativePipeline.init(size.width, size.height, slots, s.whiteLevel, s.blackLevel, s.cfaPattern)
        Log.i(TAG, "Native: RAW $size white=${s.whiteLevel} black=${s.blackLevel} cfa=${s.cfaPattern} slots=$slots ok=$ok")
        return ok
    }

    override fun cancelPendingStart() {
        intentionallyClosing = true
        streamGen.incrementAndGet()
    }

    @SuppressLint("MissingPermission")
    override suspend fun startStream(previewSurface: Surface?) = withContext(Dispatchers.IO) {
        restartLock.withLock {
            if (probeReport == null) {
                Log.w(TAG, "startStream called before initialize(); ignoring")
                return@withLock
            }
            ensureThreadsAlive()
            val gen = streamGen.incrementAndGet()
            intentionallyClosing = false
            previewSurface?.takeIf { it.isValid }?.let { NativePipeline.setPreviewSurface(it) }
            if (device != null && session != null && nativeReady &&
                (_state.value.phase == EnginePhase.STREAMING || _state.value.phase == EnginePhase.RECORDING)
            ) {
                pushPreviewRotation()
                return@withLock
            }
            _state.value = EngineState(EnginePhase.INITIALIZING)
            stopStreamInternal()
            if (intentionallyClosing || gen != streamGen.get()) {
                _state.value = EngineState(EnginePhase.IDLE)
                return@withLock
            }
            var reinitializedNative = false
            if (!nativeReady) {
                val sensor = activeSensor ?: _sensors.value.firstOrNull()
                if (sensor != null) {
                    val sz = if (rawSize.width > 0 && rawSize.height > 0) {
                        RawSize(rawSize.width, rawSize.height)
                    } else {
                        defaultRawSize(sensor).also { rawSize = Size(it.width, it.height) }
                    }
                    nativeReady = initNative(sensor, sz)
                    reinitializedNative = nativeReady
                }
            }
            pushLook()
            pushFilmLookIfPresent(pushLut = reinitializedNative)
            NativePipeline.setDigitalZoom(dynZoom.coerceAtLeast(1f))
            openAndConfigure(gen)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun openAndConfigure(gen: Long) {
        val report = probeReport ?: return
        val wanted = _settings.value.sensorId ?: report.selectedCameraId
        // Hidden physical ids may refuse to open for third-party apps on BBK
        // builds; walk down: selected id -> logical parent -> first logical.
        val fallbacks = buildList {
            add(wanted)
            report.physicalIds.entries.firstOrNull { wanted in it.value }?.let { add(it.key) }
            report.logicalIds.firstOrNull()?.let { add(it) }
        }.distinct()

        var lastErr: Throwable? = null
        val retryDelays = CameraLifecyclePolicy.OPEN_RETRY_DELAYS_MS
        for (attempt in 0..retryDelays.size) {
            if (intentionallyClosing || gen != streamGen.get()) {
                _state.value = EngineState(EnginePhase.IDLE)
                return
            }
            for (id in fallbacks) {
                if (intentionallyClosing || gen != streamGen.get()) {
                    _state.value = EngineState(EnginePhase.IDLE)
                    return
                }
                try {
                    val (dev, closedSignal) = withTimeout(CameraLifecyclePolicy.OPEN_CAMERA_TIMEOUT_MS) {
                        openCamera(id)
                    }
                    if (intentionallyClosing || gen != streamGen.get()) {
                        runCatching { dev.close() }
                        _state.value = EngineState(EnginePhase.IDLE)
                        return
                    }
                    device = dev
                    deviceClosedDeferred = closedSignal
                    characteristics = allChars[id] ?: manager.getCameraCharacteristics(id)
                    pushPreviewRotation()
                    withTimeout(CameraLifecyclePolicy.CONFIGURE_SESSION_TIMEOUT_MS) {
                        configureSession(dev)
                    }
                    if (intentionallyClosing || gen != streamGen.get()) {
                        stopStreamInternal()
                        _state.value = EngineState(EnginePhase.IDLE)
                        return
                    }
                    _state.value = EngineState(
                        if (recording) EnginePhase.RECORDING else EnginePhase.STREAMING,
                        cameraId = id,
                        rawWidth = rawSize.width,
                        rawHeight = rawSize.height,
                        message = if (id == wanted) null else "Fell back from $wanted to $id",
                    )
                    startStatsJob()
                    return
                } catch (e: CancellationException) {
                    if (e !is TimeoutCancellationException) {
                        runCatching { session?.close() }; session = null
                        closeDevice()
                        runCatching { rawReader?.close() }; rawReader = null
                        runCatching { dummyReader?.close() }; dummyReader = null
                        throw e
                    }
                    lastErr = e
                    Log.w(TAG, "open/configure $id attempt=$attempt timed out", e)
                    runCatching { session?.close() }; session = null
                    closeDevice()
                    runCatching { rawReader?.close() }; rawReader = null
                    runCatching { dummyReader?.close() }; dummyReader = null
                } catch (e: Exception) {
                    lastErr = e
                    Log.w(TAG, "open/configure $id attempt=$attempt failed", e)
                    runCatching { session?.close() }; session = null
                    closeDevice()
                    runCatching { rawReader?.close() }; rawReader = null
                    runCatching { dummyReader?.close() }; dummyReader = null
                }
            }
            if (intentionallyClosing || gen != streamGen.get()) {
                _state.value = EngineState(EnginePhase.IDLE)
                return
            }
            if (attempt < retryDelays.size &&
                lastErr != null &&
                CameraLifecyclePolicy.isRetryableOpenFailure(lastErr)
            ) {
                delay(retryDelays[attempt])
            } else {
                break
            }
        }
        if (intentionallyClosing || gen != streamGen.get()) {
            _state.value = EngineState(EnginePhase.IDLE)
            return
        }
        _state.value = EngineState(EnginePhase.ERROR, message = "Camera open failed: ${lastErr?.message ?: lastErr}")
    }

    @SuppressLint("MissingPermission")
    private suspend fun openCamera(id: String): Pair<CameraDevice, CompletableDeferred<Unit>> =
        suspendCancellableCoroutine { cont ->
            val closedSignal = CompletableDeferred<Unit>()
            try {
                manager.openCamera(id, camExecutor, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (cont.isActive) {
                            cont.resume(camera to closedSignal)
                        } else {
                            // Coroutine timed out or was cancelled while HAL was opening; close immediately so camera isn't leaked.
                            runCatching { camera.close() }
                        }
                    }

                    override fun onClosed(camera: CameraDevice) {
                        closedSignal.complete(Unit)
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException("camera closed while opening"))
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        runCatching { camera.close() }
                        closedSignal.complete(Unit)
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException("disconnected"))
                        } else if (!intentionallyClosing && device === camera) {
                            onStreamLost("Camera disconnected — tap RETRY")
                        }
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        runCatching { camera.close() }
                        closedSignal.complete(Unit)
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException("open error $error"))
                        } else if (!intentionallyClosing && device === camera) {
                            onStreamLost(CameraLifecyclePolicy.formatCameraError(error))
                        }
                    }
                })
            } catch (e: Throwable) {
                closedSignal.complete(Unit)
                if (cont.isActive) cont.resumeWithException(e)
            }
        }

    private fun onStreamLost(why: String) {
        if (intentionallyClosing) return
        statsJob?.cancel(); statsJob = null
        afTimeoutJob?.cancel(); afTimeoutJob = null
        afAutoReturnJob?.cancel(); afAutoReturnJob = null
        cancelRamps()
        stopSequence()
        session = null
        device = null
        deviceClosedDeferred = null
        runCatching { rawReader?.close() }; rawReader = null
        runCatching { dummyReader?.close() }; dummyReader = null
        if (dngActive || recording) {
            val wasDng = dngActive
            val wasRec = recording
            recording = false
            dngActive = false
            stopAudioLevelsPolling()
            recordingTarget = null
            scope.launch(Dispatchers.IO) {
                if (wasDng) runCatching { NativePipeline.stopDngSequence() }
                else if (wasRec) runCatching { NativePipeline.stopEncoder() }
            }
        }
        _state.value = EngineState(EnginePhase.ERROR, message = why)
    }

    private suspend fun configureSession(dev: CameraDevice) {
        val (_, fh) = ensureThreadsAlive()
        runCatching { rawReader?.close() }
        val reader = ImageReader.newInstance(
            rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, /*maxImages=*/6,
        )
        reader.setOnImageAvailableListener({ r ->
            val img = try {
                r.acquireNextImage()
            } catch (_: IllegalStateException) {
                // Reader closed concurrently during teardown/background switch.
                null
            } ?: return@setOnImageAvailableListener
            try {
                val ts = img.timestamp
                lastTsNs = ts
                framesCaptured.incrementAndGet()
                if (recording && firstRecordedTsNs == 0L) firstRecordedTsNs = ts
                val plane = img.planes[0]
                NativePipeline.pushFrame(plane.buffer, plane.rowStride, ts)
            } catch (_: IllegalStateException) {
                // Image buffer invalidated during concurrent reader shutdown.
            } finally {
                runCatching { img.close() }
            }
        }, fh)
        rawReader = reader

        // The viewfinder renders from the RAW stream via GL, so no HAL preview
        // stream carries pixels. A small PRIVATE stream is still CONFIGURED
        // (never targeted by any request): without it the vivo HAL drops the
        // sensor into a ~20fps readout mode for RAW-only sessions.
        runCatching { dummyReader?.close() }
        val dummy = ImageReader.newInstance(1920, 1080, ImageFormat.PRIVATE, 2)
        dummyReader = dummy
        session = suspendCancellableCoroutine { cont ->
            try {
                val cfg = SessionConfiguration(
                    SessionConfiguration.SESSION_REGULAR,
                    listOf(OutputConfiguration(reader.surface), OutputConfiguration(dummy.surface)),
                    camExecutor,
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            if (cont.isActive) {
                                cont.resume(s)
                            } else {
                                runCatching { s.close() }
                            }
                        }

                        override fun onConfigureFailed(s: CameraCaptureSession) {
                            if (cont.isActive) {
                                cont.resumeWithException(IllegalStateException("session configure failed"))
                            }
                        }

                        override fun onClosed(s: CameraCaptureSession) {
                            if (cont.isActive) {
                                cont.resumeWithException(IllegalStateException("session closed while configuring"))
                            }
                        }
                    },
                )
                dev.createCaptureSession(cfg)
            } catch (e: Throwable) {
                if (cont.isActive) cont.resumeWithException(e)
            }
        }
        updateRepeatingNow()
    }

    /** Rebuild + resubmit the repeating request from settings and ramp overrides off the main thread. */
    private fun updateRepeating() {
        postToCamThread { updateRepeatingNow() }
    }

    private fun updateRepeatingNow() {
        val dev = device ?: return
        val s = session ?: return
        if (rawReader == null || characteristics == null) return
        val (ch, _) = ensureThreadsAlive()
        try {
            s.setRepeatingRequest(buildRequest(dev, CaptureRequest.CONTROL_AF_TRIGGER_IDLE), captureCallback, ch)
        } catch (e: Exception) {
            Log.w(TAG, "setRepeatingRequest failed", e)
        }
    }

    private fun submitAfTrigger(trigger: Int) {
        postToCamThread {
            val dev = device ?: return@postToCamThread
            val s = session ?: return@postToCamThread
            if (rawReader == null || characteristics == null) return@postToCamThread
            val (ch, _) = ensureThreadsAlive()
            try {
                s.capture(buildRequest(dev, trigger), captureCallback, ch)
            } catch (e: Exception) {
                Log.w(TAG, "AF trigger capture failed", e)
            }
        }
    }

    /**
     * Capture request from [CaptureSettings]: Process-Zero by default with
     * per-stage opt-in, manual exposure with hard CFR via frame duration, and
     * manual focus / zoom hooks used by the V3 ramps.
     */
    private fun buildRequest(dev: CameraDevice, afTrigger: Int = CaptureRequest.CONTROL_AF_TRIGGER_IDLE): CaptureRequest {
        val ch = characteristics!!
        val cfg = _settings.value
        val raw = rawReader!!.surface
        val b = dev.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
        b.addTarget(raw)

        fun supports(key: CameraCharacteristics.Key<IntArray>, mode: Int) =
            ch.get(key)?.contains(mode) == true

        fun setStage(
            availKey: CameraCharacteristics.Key<IntArray>,
            reqKey: CaptureRequest.Key<Int>,
            enabled: Boolean,
            onMode: Int,
            offMode: Int,
        ) {
            val mode = if (enabled) onMode else offMode
            if (supports(availKey, mode)) b.set(reqKey, mode)
        }

        val p = cfg.processing
        val nrLevel = effectiveNoiseReductionLevel(cfg)
        val nrMode = when (nrLevel) {
            com.cinemacamera.domain.NoiseReductionLevel.OFF -> CameraMetadata.NOISE_REDUCTION_MODE_OFF
            com.cinemacamera.domain.NoiseReductionLevel.LOW,
            com.cinemacamera.domain.NoiseReductionLevel.MEDIUM -> CameraMetadata.NOISE_REDUCTION_MODE_FAST
            com.cinemacamera.domain.NoiseReductionLevel.HIGH ->
                if (supports(
                        CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES,
                        CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY,
                    )
                ) {
                    CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
                } else {
                    CameraMetadata.NOISE_REDUCTION_MODE_FAST
                }
        }
        if (supports(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES, nrMode)) {
            b.set(CaptureRequest.NOISE_REDUCTION_MODE, nrMode)
        }
        setStage(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES,
            CaptureRequest.EDGE_MODE, p.edgeEnhancement,
            CameraMetadata.EDGE_MODE_FAST, CameraMetadata.EDGE_MODE_OFF)
        setStage(CameraCharacteristics.SHADING_AVAILABLE_MODES,
            CaptureRequest.SHADING_MODE, p.lensShading,
            CameraMetadata.SHADING_MODE_FAST, CameraMetadata.SHADING_MODE_OFF)
        setStage(CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES,
            CaptureRequest.HOT_PIXEL_MODE, p.hotPixel,
            CameraMetadata.HOT_PIXEL_MODE_FAST, CameraMetadata.HOT_PIXEL_MODE_OFF)
        setStage(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES,
            CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, p.aberrationCorrection,
            CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_FAST,
            CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_OFF)
        setStage(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES,
            CaptureRequest.DISTORTION_CORRECTION_MODE, p.distortionCorrection,
            CameraMetadata.DISTORTION_CORRECTION_MODE_FAST,
            CameraMetadata.DISTORTION_CORRECTION_MODE_OFF)
        if (p.forceIdentityTonemap &&
            supports(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES,
                CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE)
        ) {
            b.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE)
            val linear = floatArrayOf(0f, 0f, 1f, 1f)
            b.set(CaptureRequest.TONEMAP_CURVE, TonemapCurve(linear, linear, linear))
        }
        b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            if (p.videoStabilization) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        if (supports(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES,
                CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON)) {
            b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE,
                if (p.lensShading) CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON
                else CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_OFF)
        }

        // --- Exposure ---
        val sensor = activeSensor
        val manualOk = sensor?.hasManualSensor == true
        if (!cfg.exposure.auto && manualOk) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val frameNs = 1_000_000_000L / cfg.fps
            val iso = (dynIso ?: cfg.exposure.iso).coerceIn(sensor!!.isoMin, sensor.isoMax)
            val shutter = (dynShutterNs ?: cfg.exposure.effectiveShutterNs(cfg.fps))
                .coerceIn(sensor.exposureMinNs, minOf(sensor.exposureMaxNs, frameNs - 200_000L))
            b.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
            // Hard CFR: lock the sensor readout cadence, no HAL fps drifting.
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, frameNs)
            val hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            if (hasFlash) {
                b.set(
                    CaptureRequest.FLASH_MODE,
                    if (cfg.flashMode == com.cinemacamera.domain.FlashMode.ALWAYS_ON) {
                        CameraMetadata.FLASH_MODE_TORCH
                    } else {
                        CameraMetadata.FLASH_MODE_OFF
                    },
                )
            }
        } else {
            val hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val aeMode = when {
                !hasFlash -> CameraMetadata.CONTROL_AE_MODE_ON
                cfg.flashMode == com.cinemacamera.domain.FlashMode.AUTO &&
                    supports(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES, CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH) ->
                    CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                cfg.flashMode == com.cinemacamera.domain.FlashMode.ON &&
                    supports(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES, CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH) ->
                    CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                else -> CameraMetadata.CONTROL_AE_MODE_ON
            }
            b.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
            if (hasFlash) {
                b.set(
                    CaptureRequest.FLASH_MODE,
                    if (cfg.flashMode == com.cinemacamera.domain.FlashMode.ALWAYS_ON) {
                        CameraMetadata.FLASH_MODE_TORCH
                    } else {
                        CameraMetadata.FLASH_MODE_OFF
                    },
                )
            }
            b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(cfg.fps, cfg.fps))
            val aeRange = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val aeStep = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)
            if (aeRange != null && aeStep != null && aeRange.upper > aeRange.lower) {
                val aeIdx = ExposureCompensationMapper.evToAeIndex(
                    ev = cfg.filmPushEv,
                    stepNumerator = aeStep.numerator,
                    stepDenominator = aeStep.denominator,
                    minIndex = aeRange.lower,
                    maxIndex = aeRange.upper,
                )
                b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, aeIdx)
            }
        }

        // --- Focus ---
        val focus = dynFocus ?: cfg.focusDiopters
        val maxAfRegions = ch.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0
        val maxAeRegions = ch.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0
        val region = activeAfRegion
        if (focus >= 0f) {
            if (supports(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, CameraMetadata.CONTROL_AF_MODE_OFF)) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            }
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus)
            if (region != null && maxAeRegions > 0 && cfg.exposure.auto) {
                b.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
            }
        } else if (manualAfOverrideMode && region != null) {
            if (supports(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, CameraMetadata.CONTROL_AF_MODE_AUTO)) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
            } else if (supports(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES,
                    CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            }
            if (maxAfRegions > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
            if (maxAeRegions > 0 && cfg.exposure.auto) b.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
            if (afTrigger != CaptureRequest.CONTROL_AF_TRIGGER_IDLE) {
                b.set(CaptureRequest.CONTROL_AF_TRIGGER, afTrigger)
            }
        } else {
            val preferPictureAf = cfg.captureMode == com.cinemacamera.domain.CaptureMode.PHOTO
            val primaryAf = if (preferPictureAf) {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            } else {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            }
            val fallbackAf = if (preferPictureAf) {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            } else {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            }
            when {
                supports(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, primaryAf) ->
                    b.set(CaptureRequest.CONTROL_AF_MODE, primaryAf)
                supports(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES, fallbackAf) ->
                    b.set(CaptureRequest.CONTROL_AF_MODE, fallbackAf)
            }
            if (afTrigger != CaptureRequest.CONTROL_AF_TRIGGER_IDLE) {
                b.set(CaptureRequest.CONTROL_AF_TRIGGER, afTrigger)
            }
        }

        val zoomRange = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        if (zoomRange != null) {
            val clampedZoom = dynZoom.coerceIn(zoomRange.lower, zoomRange.upper)
            if (clampedZoom != 1f || zoomRange.lower > 1f) {
                b.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampedZoom)
            }
        }

        // AWB runs independently of the manual/auto AE path above; force AUTO
        // explicitly (TEMPLATE_RECORD already defaults to it) so
        // COLOR_CORRECTION_GAINS is always populated for white balance.
        if (supports(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES,
                CameraMetadata.CONTROL_AWB_MODE_AUTO)) {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
        }
        return b.build()
    }

    override suspend fun applySettings(new: CaptureSettings) = withContext(Dispatchers.IO) {
        restartLock.withLock {
            val old = _settings.value
            val sensor = _sensors.value.firstOrNull { it.id == new.sensorId } ?: activeSensor
            var applied = new
            if (sensor != null && (new.rawWidth == 0 || new.rawHeight == 0 ||
                    sensor.rawSizes.none { it.width == new.rawWidth && it.height == new.rawHeight })
            ) {
                val d = defaultRawSize(sensor)
                applied = applied.copy(rawWidth = d.width, rawHeight = d.height)
            }
            if (applied.rawWidth.toLong() * applied.rawHeight * 2 > MAX_FRAME_BYTES) {
                _state.value = _state.value.copy(
                    message = "${applied.rawWidth}x${applied.rawHeight} exceeds the RAW ring budget")
                return@withLock
            }

            val needsRestart = applied.sensorId != old.sensorId ||
                applied.rawWidth != old.rawWidth || applied.rawHeight != old.rawHeight
            if (needsRestart && recording) {
                _state.value = _state.value.copy(message = "Stop recording before switching sensor/resolution")
                return@withLock
            }
            if (needsRestart || applied.focusDiopters != old.focusDiopters) {
                synchronized(afStateLock) {
                    afGeneration.incrementAndGet()
                    afTimeoutJob?.cancel(); afTimeoutJob = null
                    afAutoReturnJob?.cancel(); afAutoReturnJob = null
                    afLockedRequested = applied.focusDiopters >= 0f
                    manualAfOverrideMode = false
                    if (needsRestart) activeAfRegion = null
                    _focusState.value = if (applied.focusDiopters >= 0f && !needsRestart) {
                        _focusState.value.copy(
                            status = AfPointStatus.LOCKED,
                            locked = true,
                            focusDiopters = applied.focusDiopters,
                            updatedAtMs = System.currentTimeMillis(),
                        )
                    } else {
                        FocusPointState(status = AfPointStatus.CONTINUOUS)
                    }
                }
            }
            _settings.value = applied
            pushLook()

            if (needsRestart && _state.value.phase == EnginePhase.STREAMING) {
                val gen = streamGen.incrementAndGet()
                intentionallyClosing = false
                _state.value = EngineState(EnginePhase.INITIALIZING)
                stopStreamInternal()
                activeSensor = sensor
                characteristics = sensor?.let { allChars[it.id] } ?: characteristics
                rawSize = Size(applied.rawWidth, applied.rawHeight)
                nativeReady = sensor != null && initNative(sensor, RawSize(applied.rawWidth, applied.rawHeight))
                // Native init resets render-thread state; resend the look/IDT.
                pushLook()
                pushFilmLookIfPresent()
                NativePipeline.setDigitalZoom(dynZoom.coerceAtLeast(1f))
                pushPreviewRotation()
                openAndConfigure(gen)
            } else {
                if (sensor != null) activeSensor = sensor
                if (needsRestart && sensor != null) {
                    // Sensor/resolution changed while IDLE/INITIALIZING: update target dimensions so
                    // the next startStream() opens and configures native with the restored sensor.
                    characteristics = allChars[sensor.id] ?: characteristics
                    rawSize = Size(applied.rawWidth, applied.rawHeight)
                    nativeReady = initNative(sensor, RawSize(applied.rawWidth, applied.rawHeight))
                }
                if (old.colorPipelineMode != applied.colorPipelineMode ||
                    old.acesIdt != applied.acesIdt ||
                    old.bakeFilmInVideo != applied.bakeFilmInVideo ||
                    old.filmPushEv != applied.filmPushEv ||
                    old.exposure.auto != applied.exposure.auto ||
                    needsRestart
                ) {
                    pushFilmLookIfPresent(pushLut = old.colorPipelineMode != applied.colorPipelineMode || needsRestart)
                }
                if (old.wbWarmthOffset != applied.wbWarmthOffset) {
                    NativePipeline.setWbGain(applyWbWarmth(lastWbGain))
                }
                updateRepeating()
            }
        }
    }

    override fun setPreviewSurface(surface: Surface?) {
        NativePipeline.setPreviewSurface(surface)
    }

    override fun setScopeConfig(config: ScopeConfig) {
        scopeConfig = config
        pushLook()
    }

    private fun pushLook() {
        val log = when (_settings.value.logProfile) {
            LogProfile.CINE_FLAT -> 0
            LogProfile.CINE_STD -> 1
            LogProfile.REC709 -> 2
            LogProfile.ACES_CCT -> 3
        }
        val sc = scopeConfig
        NativePipeline.setLook(
            log, sc.falseColor, sc.zebras, (sc.zebraHighIre / 100f).coerceIn(0.1f, 1f),
            sc.focusPeaking, sc.peakingGain, sc.waveform,
        )
        pushColorMatrix()
        pushProcessing()
    }

    /** Sensor IDT (camera RGB -> ACES AP1), or identity when disabled/unavailable. */
    private fun pushColorMatrix() {
        val matrix = if (_settings.value.acesIdt || _settings.value.colorPipelineMode == ColorPipelineMode.FILM_STOCK) {
            computeIdtMatrix()
        } else {
            ColorMatrices.IDENTITY
        }
        NativePipeline.setColorMatrix(matrix)
    }

    private fun effectiveNoiseReductionLevel(cfg: CaptureSettings): com.cinemacamera.domain.NoiseReductionLevel =
        if (cfg.noiseReductionLevel != com.cinemacamera.domain.NoiseReductionLevel.OFF) {
            cfg.noiseReductionLevel
        } else if (cfg.processing.noiseReduction) {
            com.cinemacamera.domain.NoiseReductionLevel.MEDIUM
        } else {
            com.cinemacamera.domain.NoiseReductionLevel.OFF
        }

    private fun pushProcessing() {
        val cfg = _settings.value
        val p = cfg.processing
        val sharpen = if (p.edgeEnhancement) 0.6f else 0f
        val denoise = effectiveNoiseReductionLevel(cfg).strength
        NativePipeline.setProcessing(if (p.hotPixel) 1 else 0, sharpen, denoise, p.lensShading)
        if (!p.lensShading) NativePipeline.clearShadingMap()
    }

    private fun computeIdtMatrix(): FloatArray {
        val ch = characteristics ?: return ColorMatrices.IDENTITY
        val transform = ch.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)
            ?: ch.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2)
        if (transform == null) {
            Log.w(TAG, "No SENSOR_COLOR_TRANSFORM available; IDT falls back to identity")
            return ColorMatrices.IDENTITY
        }
        val illuminant = ch.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1)?.toInt()
            ?: ch.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt()
        return if (_settings.value.colorPipelineMode == ColorPipelineMode.FILM_STOCK) {
            ColorMatrices.buildSrgbIdtMatrix(colorTransformToRowMajor(transform), illuminant)
        } else {
            ColorMatrices.buildIdtMatrix(colorTransformToRowMajor(transform), illuminant)
        }
    }

    private fun colorTransformToRowMajor(t: ColorSpaceTransform): FloatArray {
        val m = FloatArray(9)
        for (row in 0..2) for (col in 0..2) m[row * 3 + col] = t.getElement(col, row).toFloat()
        return m
    }

    override fun getWaveform(): WaveformData? {
        val seq = NativePipeline.getWaveform(waveformBuf)
        if (seq < 0 || seq == lastWaveformSeq) return null
        lastWaveformSeq = seq
        return WaveformData(
            NativePipeline.WAVEFORM_COLS, NativePipeline.WAVEFORM_ROWS,
            waveformBuf.copyOf(), seq,
        )
    }

    // --- V3: ramps -------------------------------------------------------

    override fun startFocusPull(fromDiopters: Float, toDiopters: Float, durationMs: Long) {
        runRamp(durationMs) { t ->
            dynFocus = fromDiopters + (toDiopters - fromDiopters) * smooth(t)
        } onDone {
            dynFocus = null
            _settings.value = _settings.value.copy(focusDiopters = toDiopters)
        }
    }

    override fun startExposureRamp(toIso: Int, toShutterNs: Long, durationMs: Long) {
        val cfg = _settings.value
        val fromIso = (dynIso ?: cfg.exposure.iso).toDouble()
        val fromShutter = (dynShutterNs ?: cfg.exposure.effectiveShutterNs(cfg.fps)).toDouble()
        runRamp(durationMs) { t ->
            val e = smooth(t)
            // Geometric interpolation: perceptually linear exposure change.
            dynIso = (fromIso * Math.pow(toIso / fromIso, e.toDouble())).toInt()
            dynShutterNs = (fromShutter * Math.pow(toShutterNs / fromShutter, e.toDouble())).toLong()
        } onDone {
            dynIso = null; dynShutterNs = null
            _settings.value = _settings.value.copy(
                exposure = _settings.value.exposure.copy(auto = false, iso = toIso, shutterNs = toShutterNs))
        }
    }

    override fun setZoomRatio(ratio: Float) {
        val clamped = ratio.coerceIn(0.5f, 16f)
        dynZoom = clamped
        NativePipeline.setDigitalZoom(clamped.coerceAtLeast(1f))
        val now = System.nanoTime()
        if (now - lastZoomRequestNs >= 45_000_000L) {
            lastZoomRequestNs = now
            updateRepeating()
        }
    }

    override fun startZoomRamp(fromRatio: Float, toRatio: Float, durationMs: Long) {
        runRamp(durationMs) { t ->
            dynZoom = fromRatio + (toRatio - fromRatio) * smooth(t)
            NativePipeline.setDigitalZoom(dynZoom.coerceAtLeast(1f))
        } onDone { /* keep final zoom in dynZoom */ }
    }

    override fun cancelRamps() {
        rampJob?.cancel()
        rampJob = null
    }

    override fun currentZoomRatio(): Float = dynZoom

    private class RampHandle(val job: Job)

    private fun runRamp(durationMs: Long, step: (Float) -> Unit): RampHandle {
        rampJob?.cancel()
        sequenceJob?.cancel()
        val job = scope.launch {
            val start = System.nanoTime()
            while (isActive) {
                val t = ((System.nanoTime() - start) / 1e6 / durationMs).toFloat()
                step(t.coerceAtMost(1f))
                updateRepeating()
                if (t >= 1f) break
                delay(33)
            }
        }
        rampJob = job
        return RampHandle(job)
    }

    private infix fun RampHandle.onDone(block: () -> Unit) {
        scope.launch {
            job.join()
            if (!job.isCancelled) {
                block()
                updateRepeating()
            }
        }
    }

    private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

    // --- Step 2: multi-track sequences ------------------------------------

    override fun loadSequence(seq: Sequence?) {
        if (_sequenceTransport.value == SequenceTransport.RUNNING) stopSequence()
        _activeSequence.value = seq
    }

    override fun playSequence() {
        val seq = _activeSequence.value ?: return
        cancelRamps()
        sequenceJob?.cancel()
        _sequenceTransport.value = SequenceTransport.RUNNING
        val job = scope.launch {
            val start = System.nanoTime()
            while (isActive) {
                val elapsedMs = (System.nanoTime() - start) / 1_000_000L
                val pos = elapsedMs.coerceAtMost(seq.durationMs)
                _sequencePositionMs.value = pos
                applySequenceValues(seq, pos)
                updateRepeating()
                if (elapsedMs >= seq.durationMs) break
                delay(33)
            }
        }
        sequenceJob = job
        scope.launch {
            job.join()
            if (!job.isCancelled) {
                bakeSequenceFinal(seq)
                updateRepeating()
            }
            _sequenceTransport.value = SequenceTransport.IDLE
            _sequencePositionMs.value = 0L
        }
    }

    override fun stopSequence() {
        sequenceJob?.cancel()
        sequenceJob = null
    }

    override fun armSequence(armed: Boolean) {
        _sequenceArmed.value = armed
    }

    /** Evaluate every track in [seq] at [elapsedMs] and write the dyn* overrides. */
    private fun applySequenceValues(seq: Sequence, elapsedMs: Long) {
        val values = AutomationEngine.evaluate(seq, elapsedMs)
        values[AutoTrackKind.FOCUS]?.let { dynFocus = it.toFloat() }
        values[AutoTrackKind.ISO]?.let { dynIso = it.toInt() }
        values[AutoTrackKind.SHUTTER_NS]?.let { dynShutterNs = it.toLong() }
        values[AutoTrackKind.ZOOM]?.let {
            dynZoom = it.toFloat()
            NativePipeline.setDigitalZoom(dynZoom.coerceAtLeast(1f))
        }
    }

    /** Bake the final dyn* values a completed sequence produced into [_settings]. */
    private fun bakeSequenceFinal(seq: Sequence) {
        val kinds = seq.tracks.map { it.kind }.toSet()
        if (AutoTrackKind.FOCUS in kinds) {
            val f = dynFocus
            dynFocus = null
            if (f != null) _settings.value = _settings.value.copy(focusDiopters = f)
        }
        if (AutoTrackKind.ISO in kinds || AutoTrackKind.SHUTTER_NS in kinds) {
            val iso = dynIso
            val shutter = dynShutterNs
            dynIso = null; dynShutterNs = null
            val exp = _settings.value.exposure
            _settings.value = _settings.value.copy(
                exposure = exp.copy(
                    auto = false,
                    iso = iso ?: exp.iso,
                    shutterNs = shutter ?: exp.effectiveShutterNs(_settings.value.fps),
                ),
            )
        }
        // ZOOM has no CaptureSettings field; final value stays live in dynZoom,
        // matching startZoomRamp's onDone.
    }

    // --- Recording -------------------------------------------------------

    private fun startStatsJob() {
        statsJob?.cancel()
        statsJob = scope.launch {
            var lastCount = 0L
            var lastAt = System.nanoTime()
            while (isActive) {
                delay(500)
                val now = System.nanoTime()
                val count = framesCaptured.get()
                val fps = (count - lastCount) * 1e9f / (now - lastAt)
                lastCount = count; lastAt = now
                // While a DNG sequence is recording, the interesting drop/written
                // counters come from the DNG writer pool, not the video encoder.
                val dropped = if (!nativeReady) 0L
                    else if (dngActive) NativePipeline.dngFramesDropped() else NativePipeline.framesDropped()
                val encoded = if (!nativeReady) 0L
                    else if (dngActive) NativePipeline.dngFramesWritten() else NativePipeline.framesEncoded()
                if (count % 4 == 0L || recording) {
                    Log.i(TAG, "stats fps=%.1f cap=%d drop=%d enc=%d".format(fps, count, dropped, encoded))
                }
                _stats.value = StreamStats(
                    fps = fps,
                    framesCaptured = count,
                    framesDropped = dropped,
                    framesEncoded = encoded,
                    lastSensorTimestampNs = lastTsNs,
                )
            }
        }
    }

    override suspend fun startRecording(target: RecordingTarget) {
        if (_state.value.phase != EnginePhase.STREAMING || !nativeReady || rawSize.width <= 0 || rawSize.height <= 0) {
            Log.w(
                TAG,
                "startRecording ignored: phase=${_state.value.phase} nativeReady=$nativeReady raw=${rawSize.width}x${rawSize.height}",
            )
            return
        }
        val cfg = _settings.value
        var ow: Int
        var oh: Int
        if (cfg.encodeFullRes) {
            ow = rawSize.width.and(0x7FFFFFFE)
            oh = rawSize.height.and(0x7FFFFFFE)
        } else {
            ow = (rawSize.width / 2).and(0x7FFFFFFE)
            oh = (rawSize.height / 2).and(0x7FFFFFFE)
        }
        firstRecordedTsNs = 0L
        recordingTarget = target
        lastEncodeWidth = ow
        lastEncodeHeight = oh
        var ok = withContext(Dispatchers.IO) {
            NativePipeline.startEncoder(
                target.videoFile.absolutePath, ow, oh, cfg.fps, cfg.bitrateMbps * 1_000_000,
                cfg.audioEnabled, cfg.codec.mime,
            )
        }
        if (!ok && cfg.encodeFullRes) {
            // Codec rejected full open-gate res; drop to half and retry.
            ow = (rawSize.width / 2).and(0x7FFFFFFE)
            oh = (rawSize.height / 2).and(0x7FFFFFFE)
            ok = withContext(Dispatchers.IO) {
                NativePipeline.startEncoder(
                    target.videoFile.absolutePath, ow, oh, cfg.fps, cfg.bitrateMbps * 1_000_000,
                    cfg.audioEnabled, cfg.codec.mime,
                )
            }
            lastEncodeWidth = ow
            lastEncodeHeight = oh
            if (ok) _state.value = _state.value.copy(message = "Full-res encode unsupported; using ${ow}x$oh")
        }
        if (!ok) {
            _state.value = _state.value.copy(message = "Encoder start failed")
            return
        }
        recording = true
        _state.value = _state.value.copy(phase = EnginePhase.RECORDING)
        if (cfg.audioEnabled) startAudioLevelsPolling()
        if (_sequenceArmed.value && _activeSequence.value != null) playSequence()
    }

    private fun startAudioLevelsPolling() {
        audioLevelsJob?.cancel()
        audioLevelsJob = scope.launch {
            while (isActive) {
                _audioLevels.value = NativePipeline.getAudioLevels()
                delay(100)
            }
        }
    }

    private fun stopAudioLevelsPolling() {
        audioLevelsJob?.cancel()
        audioLevelsJob = null
        _audioLevels.value = floatArrayOf(0f, 0f)
    }

    override suspend fun stopRecording(): RecordingResult? {
        if (!recording) return null
        if (_sequenceArmed.value && _sequenceTransport.value == SequenceTransport.RUNNING) stopSequence()
        recording = false
        stopAudioLevelsPolling()
        val target = recordingTarget ?: return null
        val frames = withContext(Dispatchers.IO) { NativePipeline.stopEncoder() }
        val durationMs = if (firstRecordedTsNs > 0) (lastTsNs - firstRecordedTsNs) / 1_000_000 else 0
        _state.value = _state.value.copy(phase = EnginePhase.STREAMING)
        recordingTarget = null
        return RecordingResult(
            videoFile = target.videoFile,
            gcsvFile = target.gcsvFile,
            frameCount = frames,
            durationMs = durationMs,
            imuSampleCount = 0, // filled in by the caller after MotionCapture.stopSession()
            encodedWidth = lastEncodeWidth,
            encodedHeight = lastEncodeHeight,
        )
    }

    override fun firstRecordedFrameTimestampNs(): Long = firstRecordedTsNs

    /**
     * Start a CinemaDNG image sequence: one uncompressed DNG per RAW frame
     * written into [dir] as `<stem>_NNNNNN.dng`. Mirrors [startRecording]'s
     * contract (must be STREAMING, sets [recording] so the ImageReader
     * callback anchors [firstRecordedTsNs] the same way for IMU sync) but
     * skips the video encoder entirely.
     */
    override fun startDngRecording(dir: File, stem: String): Boolean {
        if (_state.value.phase != EnginePhase.STREAMING || !nativeReady || rawSize.width <= 0 || rawSize.height <= 0) {
            Log.w(
                TAG,
                "startDngRecording ignored: phase=${_state.value.phase} nativeReady=$nativeReady raw=${rawSize.width}x${rawSize.height}",
            )
            return false
        }
        val sensor = activeSensor ?: return false
        val (colorMatrix1, illuminant1) = computeDngColorMatrix1()
        val gain = lastWbGain
        val neutral = floatArrayOf(
            if (gain[0] != 0f) 1f / gain[0] else 1f,
            if (gain[1] != 0f) 1f / gain[1] else 1f,
            if (gain[2] != 0f) 1f / gain[2] else 1f,
        )
        val model = "${Build.MODEL} OpenLumen"
        firstRecordedTsNs = 0L
        val ok = NativePipeline.startDngSequence(
            dir.absolutePath, stem, rawSize.width, rawSize.height, sensor.cfaPattern,
            sensor.blackLevel, sensor.whiteLevel, colorMatrix1, illuminant1, neutral, model,
        )
        if (ok) {
            dngActive = true
            recording = true
            _state.value = _state.value.copy(phase = EnginePhase.RECORDING)
        }
        return ok
    }

    /** Stop the DNG sequence (draining any still-queued frames). Returns frames written. */
    override suspend fun stopDngRecording(): Long {
        if (!dngActive) return 0
        recording = false
        dngActive = false
        val frames = withContext(Dispatchers.IO) { NativePipeline.stopDngSequence() }
        _state.value = _state.value.copy(phase = EnginePhase.STREAMING)
        return frames
    }

    /**
     * DNG's ColorMatrix1: the sensor's raw XYZ->camera transform (not the
     * display/ACES IDT [computeIdtMatrix] builds), plus the illuminant it was
     * characterized under. Identity + D65 if the sensor doesn't publish one.
     */
    private fun computeDngColorMatrix1(): Pair<FloatArray, Int> {
        val ch = characteristics
        val transform = ch?.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1)
        if (ch == null || transform == null) {
            return ColorMatrices.IDENTITY to 21 // 21 = SENSOR_REFERENCE_ILLUMINANT1_D65
        }
        val illuminant = ch.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1)?.toInt() ?: 21
        return colorTransformToRowMajor(transform) to illuminant
    }

    private suspend fun stopStreamInternal() {
        cancelRamps()
        stopSequence()
        afTimeoutJob?.cancel(); afTimeoutJob = null
        afAutoReturnJob?.cancel(); afAutoReturnJob = null
        val s = session
        session = null
        if (s != null) {
            runCatching { s.stopRepeating() }
            runCatching { s.abortCaptures() }
            runCatching { s.close() }
        }
        closeDevice()
        val rr = rawReader; rawReader = null
        runCatching { rr?.close() }
        val dr = dummyReader; dummyReader = null
        runCatching { dr?.close() }
        statsJob?.cancel(); statsJob = null
    }

    private suspend fun closeDevice() {
        val dev = device ?: return
        val closed = deviceClosedDeferred
        device = null
        deviceClosedDeferred = null
        // close() is async and can block Binder on BBK/vivo HALs; always runs on Dispatchers.IO.
        runCatching { dev.close() }
        if (closed != null) {
            withTimeoutOrNull(CameraLifecyclePolicy.CLOSE_DEVICE_WAIT_MS) { closed.await() }
        }
        // Brief settle beat so the HAL releases the physical sensor before any immediate reopen.
        delay(80)
    }

    override suspend fun stopStream() {
        // Abort any in-flight open/retry loop immediately without waiting for restartLock.
        intentionallyClosing = true
        streamGen.incrementAndGet()
        withContext(Dispatchers.IO) {
            restartLock.withLock {
                intentionallyClosing = true
                stopStreamInternal()
                _state.value = EngineState(EnginePhase.IDLE)
            }
        }
    }

    override fun tapToFocus(
        normX: Float,
        normY: Float,
        surfaceWidth: Int,
        surfaceHeight: Int,
        lockFocus: Boolean,
    ) {
        val ch = characteristics ?: return
        if (device == null || session == null) return
        val activeArray = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            ?: Rect(0, 0, rawSize.width, rawSize.height)
        val sensorOrient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val facing = ch.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
        val rot = if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrient + displayRotationDeg) % 360
        } else {
            (sensorOrient - displayRotationDeg + 360) % 360
        }
        val sensorNorm = TapFocusMapper.surfaceTapToSensorNormalized(
            tapNormX = normX,
            tapNormY = normY,
            surfaceW = surfaceWidth,
            surfaceH = surfaceHeight,
            rawW = rawSize.width,
            rawH = rawSize.height,
            previewRotDeg = rot,
            digitalZoomRatio = dynZoom,
        )
        val box = TapFocusMapper.sensorNormalizedToMeteringBox(
            sensorNorm = sensorNorm,
            activeLeft = activeArray.left,
            activeTop = activeArray.top,
            activeRight = activeArray.right,
            activeBottom = activeArray.bottom,
        )
        val rect = MeteringRectangle(
            box.left,
            box.top,
            (box.right - box.left).coerceAtLeast(16),
            (box.bottom - box.top).coerceAtLeast(16),
            MeteringRectangle.METERING_WEIGHT_MAX,
        )

        val gen = afGeneration.incrementAndGet()
        synchronized(afStateLock) {
            afTimeoutJob?.cancel()
            afAutoReturnJob?.cancel()
            activeAfRegion = rect
            manualAfOverrideMode = true
            afLockedRequested = lockFocus
            dynFocus = null
            if (_settings.value.focusDiopters >= 0f) {
                _settings.value = _settings.value.copy(
                    focusDiopters = -1f,
                )
            }
            pushFilmLookIfPresent(pushLut = false)
            _focusState.value = FocusPointState(
                normX = normX.coerceIn(0f, 1f),
                normY = normY.coerceIn(0f, 1f),
                status = AfPointStatus.SEARCHING,
                locked = false,
                updatedAtMs = System.currentTimeMillis(),
            )
        }

        val afModes = ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        val fixedFocusOnly = (activeSensor?.minFocusDiopters ?: 0f) <= 0f &&
            !afModes.contains(CameraMetadata.CONTROL_AF_MODE_AUTO) &&
            !afModes.contains(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)

        updateRepeating()
        if (fixedFocusOnly) {
            onAfConverged(gen = gen, focused = true, lensDist = -1f)
            return
        }
        submitAfTrigger(CaptureRequest.CONTROL_AF_TRIGGER_START)
        afTimeoutJob = scope.launch {
            delay(1100L)
            onAfConverged(gen = gen, focused = true, lensDist = lastObservedFocusDiopters)
        }
    }

    private fun onAfConverged(gen: Long, focused: Boolean, lensDist: Float) {
        var lockRequested = false
        synchronized(afStateLock) {
            if (gen != afGeneration.get()) return
            val cur = _focusState.value
            if (cur.status != AfPointStatus.SEARCHING) return
            afTimeoutJob?.cancel()
            lockRequested = afLockedRequested
            val finalDist = if (lensDist >= 0f) lensDist else lastObservedFocusDiopters
            if (lockRequested) {
                val minD = activeSensor?.minFocusDiopters ?: 0f
                val afOffSupported = characteristics?.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                    ?.contains(CameraMetadata.CONTROL_AF_MODE_OFF) == true
                if (minD > 0f && finalDist >= 0f && afOffSupported) {
                    val clampedDist = finalDist.coerceIn(0f, minD)
                    dynFocus = clampedDist
                    _settings.value = _settings.value.copy(focusDiopters = clampedDist)
                } else {
                    manualAfOverrideMode = true
                }
                _focusState.value = cur.copy(
                    status = AfPointStatus.LOCKED,
                    locked = true,
                    focusDiopters = finalDist,
                    updatedAtMs = System.currentTimeMillis(),
                )
            } else {
                _focusState.value = cur.copy(
                    status = if (focused) AfPointStatus.FOCUSED else AfPointStatus.FAILED,
                    locked = false,
                    focusDiopters = finalDist,
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
        }
        if (lockRequested) {
            updateRepeating()
        } else {
            scheduleAfAutoReturn(afGeneration.get())
        }
    }

    private fun scheduleAfAutoReturn(gen: Long) {
        afAutoReturnJob?.cancel()
        afAutoReturnJob = scope.launch {
            delay(3500L)
            synchronized(afStateLock) {
                if (gen != afGeneration.get() || afLockedRequested) return@launch
                manualAfOverrideMode = false
                activeAfRegion = null
                _focusState.value = _focusState.value.copy(
                    status = AfPointStatus.CONTINUOUS,
                    locked = false,
                    updatedAtMs = System.currentTimeMillis(),
                )
            }
            submitAfTrigger(CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)
            updateRepeating()
        }
    }

    override fun setLiveExposureCompensation(ev: Float, commit: Boolean) {
        val clamped = ev.coerceIn(ExposureCompensationMapper.MIN_EV, ExposureCompensationMapper.MAX_EV)
        val cur = _settings.value
        if (kotlin.math.abs(cur.filmPushEv - clamped) > 0.005f || commit) {
            _settings.value = cur.copy(filmPushEv = clamped)
            pushFilmLookIfPresent(pushLut = false)
        }
        val now = System.nanoTime()
        if (commit || now - lastEvRequestNs >= 45_000_000L) {
            lastEvRequestNs = now
            updateRepeating()
        }
    }

    override fun holdFocusReticle(hold: Boolean) {
        if (hold) {
            afAutoReturnJob?.cancel()
            afAutoReturnJob = null
        } else if (!afLockedRequested &&
            (_focusState.value.status == AfPointStatus.FOCUSED || _focusState.value.status == AfPointStatus.FAILED)
        ) {
            scheduleAfAutoReturn(afGeneration.get())
        }
    }

    override fun unlockFocus() {
        synchronized(afStateLock) {
            afGeneration.incrementAndGet()
            afTimeoutJob?.cancel(); afTimeoutJob = null
            afAutoReturnJob?.cancel(); afAutoReturnJob = null
            afLockedRequested = false
            manualAfOverrideMode = false
            activeAfRegion = null
            dynFocus = null
            if (_settings.value.focusDiopters >= 0f) {
                _settings.value = _settings.value.copy(
                    focusDiopters = -1f,
                )
            }
            pushFilmLookIfPresent(pushLut = false)
            _focusState.value = FocusPointState(
                status = AfPointStatus.CONTINUOUS,
                locked = false,
                updatedAtMs = System.currentTimeMillis(),
            )
        }
        submitAfTrigger(CaptureRequest.CONTROL_AF_TRIGGER_CANCEL)
        updateRepeating()
    }

    private fun applyWbWarmth(gain: FloatArray): FloatArray {
        val bias = ColorMatrices.warmthGainBias(_settings.value.wbWarmthOffset)
        return floatArrayOf(gain[0] * bias[0], gain[1] * bias[1], gain[2] * bias[2])
    }

    override fun setDeviceOrientationDegrees(degrees: Int) {
        deviceOrientationDeg = ((degrees % 360) + 360) % 360
    }

    override fun setDisplayRotationDegrees(degrees: Int) {
        displayRotationDeg = ((degrees % 360) + 360) % 360
        pushPreviewRotation()
    }

    private fun pushPreviewRotation() {
        if (!nativeReady) return
        val ch = characteristics ?: return
        val sensorOrient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val facing = ch.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
        val rot = if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrient + displayRotationDeg) % 360
        } else {
            (sensorOrient - displayRotationDeg + 360) % 360
        }
        NativePipeline.setPreviewRotation(rot)
    }

    override fun setFilmLook(params: FilmLookParams, lutRgbBytes: ByteArray?) {
        currentFilmKey = params.stockKey
        currentFilmName = params.stockName
        lastFilmParams = params
        if (lutRgbBytes != null) {
            lastFilmLutBytes = lutRgbBytes
        }
        pushFilmLookIfPresent(pushLut = lutRgbBytes != null)
    }

    private fun pushFilmLookIfPresent(pushLut: Boolean = true) {
        val params = lastFilmParams
        val curSettings = _settings.value
        val useFilm = (curSettings.colorPipelineMode == ColorPipelineMode.FILM_STOCK) && (params?.enabled == true)
        if (params != null) {
            val liveEvOffset = ExposureCompensationMapper.effectiveFilmEvOffset(
                paramsEvOffset = params.evOffset,
                paramsAppliedPushEv = params.pushEv,
                livePushEv = curSettings.filmPushEv,
            )
            val liveAutoKeyOn = ExposureCompensationMapper.effectiveAutoKeyEnabled(
                lookAutoKeyEnabled = params.autoKeyEnabled,
                autoExposure = curSettings.exposure.auto,
            )
            NativePipeline.setFilmLook(
                filmEnabled = useFilm,
                evOffset = liveEvOffset,
                autoKeyTarget = params.autoKeyTarget,
                autoKeyOn = liveAutoKeyOn,
                vignette = params.vignetteStrength,
                halStrength = params.halationStrength,
                halThr = params.halationThreshold,
                halTintR = params.halationTintR,
                halTintG = params.halationTintG,
                halTintB = params.halationTintB,
                grain = params.grainStrength,
                grainSize = params.grainSize,
                mono = params.monochrome,
                monoMixR = params.monoMixR,
                monoMixG = params.monoMixG,
                monoMixB = params.monoMixB,
                lutStrength = params.lutStrength,
                bakeFilmInVideo = curSettings.bakeFilmInVideo,
            )
            if (pushLut) {
                lastFilmLutBytes?.let { bytes ->
                    if (bytes.size >= 33 * 33 * 33 * 3) {
                        NativePipeline.setLutRgb8(bytes, 33)
                    }
                }
            }
        }
        pushColorMatrix()
    }

    override suspend fun capturePhoto(
        outJpegFile: File,
        outDngFile: File?,
        cropAspect: Float,
        dateStampText: String,
    ): PhotoResult? = withContext(Dispatchers.IO) {
        if (rawSize.width <= 0 || rawSize.height <= 0 || device == null) return@withContext null

        val dims = IntArray(2)
        val (cm1, illum1) = if (outDngFile != null) computeDngColorMatrix1() else (FloatArray(9) to 21)
        val g = lastWbGain
        val neutral = floatArrayOf(
            if (g[0] > 0f) 1f / g[0] else 1f,
            1f,
            if (g[2] > 0f) 1f / g[2] else 1f,
        )
        val rgba = NativePipeline.captureStill(
            dngPath = outDngFile?.absolutePath,
            cropAspect = cropAspect,
            outDims = dims,
            dngColorMatrix1 = if (outDngFile != null) cm1 else null,
            dngIlluminant1 = illum1,
            dngNeutral = if (outDngFile != null) neutral else null,
            dngModel = if (outDngFile != null) Build.MODEL else null,
        ) ?: return@withContext null

        val capW = dims[0]
        val capH = dims[1]
        if (capW <= 0 || capH <= 0 || rgba.size < capW * capH * 4) return@withContext null

        var bmp = Bitmap.createBitmap(capW, capH, Bitmap.Config.ARGB_8888)
        bmp.copyPixelsFromBuffer(ByteBuffer.wrap(rgba))

        // Rotate upright based on sensor mounting & physical device orientation
        val ch = characteristics
        val sensorOrientation = ch?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        val facing = ch?.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
        val rotDeg = if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrientation - deviceOrientationDeg + 360) % 360
        } else {
            (sensorOrientation + deviceOrientationDeg) % 360
        }
        if (rotDeg != 0) {
            val matrix = Matrix().apply { postRotate(rotDeg.toFloat()) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (rotated !== bmp) {
                bmp.recycle()
                bmp = rotated
            }
        }

        if (dateStampText.isNotBlank()) {
            val canvas = Canvas(bmp)
            val shortSide = minOf(bmp.width, bmp.height).toFloat()
            val textSize = (shortSide * 0.026f).coerceAtLeast(24f)
            val marginX = shortSide * 0.045f
            val marginY = shortSide * 0.038f
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(150, 224, 68, 47)
                typeface = Typeface.MONOSPACE
                this.textSize = textSize
                textAlign = Paint.Align.RIGHT
                setShadowLayer(textSize * 0.28f, 0f, 0f, Color.argb(200, 224, 68, 47))
            }
            val mainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 166, 48)
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                this.textSize = textSize
                textAlign = Paint.Align.RIGHT
            }
            val x = bmp.width - marginX
            val y = bmp.height - marginY
            canvas.drawText(dateStampText, x, y, glowPaint)
            canvas.drawText(dateStampText, x, y, mainPaint)
        }

        outJpegFile.parentFile?.mkdirs()
        FileOutputStream(outJpegFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 96, fos)
        }
        val finalW = bmp.width
        val finalH = bmp.height
        bmp.recycle()

        try {
            val exif = ExifInterface(outJpegFile.absolutePath)
            exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
            exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
            exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Halide")
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            val dateStr = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date())
            exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, dateStr)
            exif.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, "Film: $currentFilmName ($currentFilmKey)")
            exif.setAttribute(ExifInterface.TAG_USER_COMMENT, "Halide Stock=$currentFilmName;EV=${_settings.value.filmPushEv}")
            val iso = dynIso ?: _settings.value.exposure.iso
            exif.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, iso.toString())
            val shutterNs = dynShutterNs ?: _settings.value.exposure.effectiveShutterNs(_settings.value.fps)
            if (shutterNs > 0L) {
                exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, (shutterNs / 1_000_000_000.0).toString())
            }
            ch?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()?.let { fl ->
                val flNum = (fl * 100f).toInt()
                exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "$flNum/100")
            }
            ch?.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull()?.let { ap ->
                exif.setAttribute(ExifInterface.TAG_F_NUMBER, ap.toString())
            }
            exif.saveAttributes()
        } catch (_: Throwable) {
            // Non-fatal if vendor ExifInterface rejects a tag
        }

        PhotoResult(
            jpegPath = outJpegFile.absolutePath,
            dngPath = outDngFile?.takeIf { it.exists() }?.absolutePath,
            width = finalW,
            height = finalH,
            stockKey = currentFilmKey,
            stockName = currentFilmName,
            timestampMs = System.currentTimeMillis(),
        )
    }

    override fun close() {
        intentionallyClosing = true
        val closeGen = streamGen.incrementAndGet()
        scope.launch(Dispatchers.IO) {
            if (closeGen != streamGen.get()) return@launch
            if (dngActive) stopDngRecording() else if (recording) stopRecording()
            restartLock.withLock {
                if (closeGen != streamGen.get()) return@withLock
                intentionallyClosing = true
                stopStreamInternal()
                if (nativeReady) {
                    nativeReady = false
                    NativePipeline.release()
                }
                _state.value = EngineState(EnginePhase.IDLE)
                // Quit threads safely and clear references so this @Singleton can
                // cleanly revive fresh HandlerThreads if MainActivity is recreated
                // in the same OS process.
                synchronized(threadLock) {
                    camThread?.quitSafely()
                    frameThread?.quitSafely()
                    camThread = null
                    camHandler = null
                    frameThread = null
                    frameHandler = null
                }
            }
        }
    }

    private companion object {
        const val TAG = "Camera2Engine"
        // 96 MB/frame cap (~48 MP RAW16) protects the ring allocation.
        const val MAX_FRAME_BYTES = 96L * 1024 * 1024
        val DEFAULT_WB_GAIN = floatArrayOf(1f, 1f, 1f)
    }
}
