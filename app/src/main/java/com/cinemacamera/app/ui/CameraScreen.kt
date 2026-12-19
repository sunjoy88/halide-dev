package com.cinemacamera.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.RecordingTimerFormatter
import com.cinemacamera.app.diagnostics.IssueKind
import com.cinemacamera.camera.ExposureCompensationMapper
import com.cinemacamera.domain.AfPointStatus
import com.cinemacamera.domain.AspectGuide
import com.cinemacamera.domain.CaptureMode
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.FilmCategory
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.FlashMode
import com.cinemacamera.domain.FocusPointState
import com.cinemacamera.domain.GalleryItem
import com.cinemacamera.domain.GrainLevel
import com.cinemacamera.domain.HalationLevel
import com.cinemacamera.domain.NoiseReductionLevel
import com.cinemacamera.domain.SensorInfo
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class ActiveSheet {
    NONE,
    FILM_SHELF,
    GALLERY,
    STUDIO_SETTINGS,
}

private enum class ActiveTopStrip {
    NONE,
    ASPECT,
    FLASH,
    EV_WB,
    GRAIN,
    HALATION,
    NR,
}

private val TOP_STRIP_ASPECTS = listOf(
    AspectGuide.FULL,
    AspectGuide.RATIO_4_3,
    AspectGuide.RATIO_1_1,
    AspectGuide.RATIO_16_9,
)

private val MANUAL_ISO_QUICK_STOPS = listOf(100, 200, 400, 800, 1600, 3200)

@Composable
fun CameraScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val engineState by viewModel.engine.state.collectAsState()
    val sensors by viewModel.engine.sensors.collectAsState()
    val settings by viewModel.engine.settings.collectAsState()
    val audioLevels by viewModel.engine.audioLevels.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()
    val recordingStartedAtMs by viewModel.recordingStartedAtMs.collectAsState()
    val scopeConfig by viewModel.scopeConfig.collectAsState()
    val waveform by viewModel.waveform.collectAsState()
    val galleryItems by viewModel.galleryItems.collectAsState()
    val filmFavorites by viewModel.filmFavorites.collectAsState()
    val lutNames by viewModel.lutNames.collectAsState()
    val isCapturingPhoto by viewModel.isCapturingPhoto.collectAsState()
    val lastPhotoFlashMs by viewModel.lastPhotoFlashMs.collectAsState()
    val uiMessage by viewModel.uiMessage.collectAsState()
    val zoomTopology by viewModel.zoomTopology.collectAsState()
    val uiZoomRatio by viewModel.uiZoomRatio.collectAsState()
    val equivFocalMm by viewModel.displayEquivFocalMm.collectAsState()
    val focusA by viewModel.focusA.collectAsState()
    val focusB by viewModel.focusB.collectAsState()
    val focusState by viewModel.focusState.collectAsState()
    val liveExposure by viewModel.liveExposure.collectAsState()
    val feedbackDraft by viewModel.feedbackDraft.collectAsState()
    val pendingCrash by viewModel.pendingCrash.collectAsState()
    val splashCompleted by viewModel.splashCompleted.collectAsState()

    val importCustomLutLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importLut(it, queryDisplayName(context, it) ?: "LUT") }
    }

    var activeSheet by remember { mutableStateOf(ActiveSheet.NONE) }
    var activeTopStrip by remember { mutableStateOf(ActiveTopStrip.NONE) }
    var liveElapsedTickMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var zoomExpanded by remember { mutableStateOf(false) }
    var zoomDragging by remember { mutableStateOf(false) }
    var filmDrawerOpen by remember { mutableStateOf(false) }
    var filmDrawerCategory by remember { mutableStateOf(FilmCategory.FAVORITES) }
    var threadingStockName by remember { mutableStateOf<String?>(null) }

    val activeSensor = remember(sensors, settings.sensorId) {
        sensors.firstOrNull { it.id == settings.sensorId } ?: sensors.firstOrNull()
    }
    val recentDevelopedItems = remember(galleryItems) {
        galleryItems.take(3)
    }
    val stackedThumbs by produceState<List<Bitmap?>>(
        initialValue = emptyList(),
        recentDevelopedItems.map { "${it.id}:${it.uri}:${it.filePath}" },
    ) {
        value = if (recentDevelopedItems.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                recentDevelopedItems.map { loadThumbBitmap(context, it, 160) }
            }
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (true) {
                liveElapsedTickMs = SystemClock.elapsedRealtime()
                delay(250L)
            }
        }
    }

    LaunchedEffect(zoomExpanded, zoomDragging, uiZoomRatio) {
        if (zoomExpanded && !zoomDragging) {
            delay(1600L)
            zoomExpanded = false
        }
    }

    LaunchedEffect(uiMessage) {
        if (uiMessage != null) {
            delay(3200L)
            viewModel.uiMessage.value = null
        }
    }

    // 120ms Mirror-Slap Blackout on still capture
    var mirrorSlapActive by remember { mutableStateOf(false) }
    LaunchedEffect(lastPhotoFlashMs) {
        if (lastPhotoFlashMs > 0L) {
            mirrorSlapActive = true
            delay(120L)
            mirrorSlapActive = false
        }
    }

    // 0.8s Leader-Threading Overlay when switching film stocks
    LaunchedEffect(threadingStockName) {
        if (threadingStockName != null) {
            delay(800L)
            threadingStockName = null
        }
    }

    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val displayRotDeg = when (view.display?.rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }
    LaunchedEffect(displayRotDeg, configuration.orientation) {
        viewModel.setDisplayRotationDegrees(displayRotDeg)
    }

    BackHandler(
        enabled = feedbackDraft != null ||
            activeSheet != ActiveSheet.NONE ||
            activeTopStrip != ActiveTopStrip.NONE ||
            filmDrawerOpen ||
            zoomExpanded,
    ) {
        when {
            feedbackDraft != null -> viewModel.dismissFeedbackSheet()
            activeSheet != ActiveSheet.NONE -> activeSheet = ActiveSheet.NONE
            activeTopStrip != ActiveTopStrip.NONE -> activeTopStrip = ActiveTopStrip.NONE
            filmDrawerOpen -> filmDrawerOpen = false
            zoomExpanded -> zoomExpanded = false
        }
    }

    val activeStock = remember(settings.filmStockKey) {
        viewModel.currentFilmStock() ?: viewModel.filmStocks.firstOrNull()
    }

    val selectCaptureMode: (CaptureMode) -> Unit = { mode ->
        zoomExpanded = false
        activeTopStrip = ActiveTopStrip.NONE
        viewModel.updateSettings { it.copy(captureMode = mode) }
    }
    val toggleTopStrip: (ActiveTopStrip) -> Unit = { strip ->
        filmDrawerOpen = false
        zoomExpanded = false
        activeSheet = ActiveSheet.NONE
        activeTopStrip = if (activeTopStrip == strip) ActiveTopStrip.NONE else strip
    }
    val toggleStudioSettings: () -> Unit = {
        activeTopStrip = ActiveTopStrip.NONE
        filmDrawerOpen = false
        zoomExpanded = false
        activeSheet = if (activeSheet == ActiveSheet.STUDIO_SETTINGS) ActiveSheet.NONE else ActiveSheet.STUDIO_SETTINGS
    }
    val handleShutterOrRecord: () -> Unit = {
        activeTopStrip = ActiveTopStrip.NONE
        filmDrawerOpen = false
        zoomExpanded = false
        if (settings.captureMode == CaptureMode.VIDEO) viewModel.toggleRecording() else viewModel.captureStillPhoto()
    }
    val handleSelectFilmFromDrawer: (FilmStock) -> Unit = { stock ->
        viewModel.selectFilmStock(stock.key)
        filmDrawerOpen = false
        threadingStockName = stock.name
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(K1000Obsidian),
    ) {
        val isLandscape = maxWidth > maxHeight
        val isCine = settings.captureMode == CaptureMode.VIDEO
        val previewOpen = activeSheet != ActiveSheet.GALLERY
        val recordingElapsedText = remember(liveElapsedTickMs, isRecording, recordingStartedAtMs) {
            val startedAt = recordingStartedAtMs
            val elapsedMs = if (isRecording && startedAt != null) {
                (liveElapsedTickMs - startedAt).coerceAtLeast(0L)
            } else {
                0L
            }
            RecordingTimerFormatter.formatMinSec(elapsedMs)
        }

        val density = LocalDensity.current
        var topBarHeightDp by remember { mutableStateOf(if (isLandscape) 46.dp else 54.dp) }
        val filmShelfOpen = activeSheet == ActiveSheet.FILM_SHELF
        val isCameraLive = engineState.phase == EnginePhase.STREAMING || engineState.phase == EnginePhase.RECORDING

        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    K1000ViewfinderStage(
                        viewModel = viewModel,
                        previewOpen = previewOpen,
                        settings = settings,
                        activeSensor = activeSensor,
                        liveExposure = liveExposure,
                        isCine = isCine,
                        isRecording = isRecording,
                        timecodeText = recordingElapsedText,
                        mirrorSlapActive = mirrorSlapActive,
                        threadingStockName = threadingStockName,
                        focusState = focusState,
                        scopeConfigWaveform = scopeConfig.waveform,
                        waveform = waveform,
                        audioLevels = audioLevels,
                        focusAMarked = focusA != null,
                        focusBMarked = focusB != null,
                        activeTopStrip = activeTopStrip,
                        zoomExpanded = zoomExpanded,
                        filmDrawerOpen = filmDrawerOpen,
                        activeSheet = activeSheet,
                        feedbackOpen = feedbackDraft != null,
                        zoomTopology = zoomTopology,
                        uiZoomRatio = uiZoomRatio,
                        equivFocalMm = equivFocalMm,
                        uiMessage = uiMessage,
                        engineState = engineState,
                        pendingCrash = pendingCrash,
                        insetSides = WindowInsetsSides.Start,
                        isLandscape = true,
                        topOverlayOffset = topBarHeightDp,
                        onDismissOverlays = {
                            activeTopStrip = ActiveTopStrip.NONE
                            filmDrawerOpen = false
                            zoomExpanded = false
                        },
                        onCloseTopStrip = { activeTopStrip = ActiveTopStrip.NONE },
                        onDismissBannerUi = { viewModel.uiMessage.value = null },
                        onDismissCrash = { viewModel.dismissPendingCrash() },
                        onRetryStream = { viewModel.retryCameraStream() },
                        onReportIssue = { err, crash -> viewModel.openFeedbackSheet(IssueKind.BUG_REPORT, err, crash) },
                        onOpenSettings = toggleStudioSettings,
                        onTapAfBadge = { viewModel.ensureContinuousAf() },
                        onZoomDragState = { zoomDragging = it },
                        onZoomExpandedChange = { zoomExpanded = it },
                        modifier = Modifier.fillMaxSize(),
                    )

                    if (!filmShelfOpen) {
                        K1000TopIconBezel(
                            settings = settings,
                            activeTopStrip = activeTopStrip,
                            activeSheet = activeSheet,
                            compact = true,
                            insetSides = WindowInsetsSides.Top + WindowInsetsSides.Start,
                            onToggleStrip = toggleTopStrip,
                            onOpenSettings = toggleStudioSettings,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .onSizeChanged { size ->
                                    topBarHeightDp = with(density) { size.height.toDp() }
                                },
                        )
                    }
                }

                if (!filmShelfOpen) {
                    K1000ChromeTrimDivider(vertical = true)

                    K1000LandscapeThumbGrip(
                        captureMode = settings.captureMode,
                        isCine = isCine,
                        isRecording = isRecording,
                        isCapturingPhoto = isCapturingPhoto,
                        settings = settings,
                        activeStock = activeStock,
                        filmDrawerOpen = filmDrawerOpen,
                        stackedThumbs = stackedThumbs,
                        zoomTopology = zoomTopology,
                        uiZoomRatio = uiZoomRatio,
                        equivFocalMm = equivFocalMm,
                        onToggleFilmDrawer = {
                            activeTopStrip = ActiveTopStrip.NONE
                            zoomExpanded = false
                            filmDrawerOpen = !filmDrawerOpen
                        },
                        onZoomDrag = { viewModel.setZoomFromSlider(it, commitSensor = false) },
                        onZoomCommit = { viewModel.setZoomFromSlider(it, commitSensor = true) },
                        onSelectOpticalStop = { viewModel.selectOpticalStop(it) },
                        onExpandVernier = { zoomExpanded = it; zoomDragging = it },
                        onShutterOrRecord = handleShutterOrRecord,
                        onModeSelect = selectCaptureMode,
                        onOpenGallery = { activeSheet = ActiveSheet.GALLERY },
                    )
                }
            }

            // Inline film drawer anchored at bottom in landscape
            AnimatedVisibility(
                visible = filmDrawerOpen && !filmShelfOpen,
                enter = fadeIn(tween(150)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(140)) + shrinkVertically(shrinkTowards = Alignment.Bottom),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                K1000InlineFilmDrawer(
                    allStocks = viewModel.filmStocks,
                    favorites = filmFavorites,
                    activeStockKey = settings.filmStockKey,
                    isFilmPipeline = settings.colorPipelineMode == ColorPipelineMode.FILM_STOCK,
                    selectedCategory = filmDrawerCategory,
                    onSelectCategory = { filmDrawerCategory = it },
                    previewLoader = { viewModel.loadFilmPreviewBitmap(it) },
                    onSelectStock = handleSelectFilmFromDrawer,
                    onToggleFavorite = { key -> viewModel.toggleFavoriteFilm(key) },
                    onOpenFullShelf = {
                        filmDrawerOpen = false
                        activeSheet = ActiveSheet.FILM_SHELF
                    },
                    onClose = { filmDrawerOpen = false },
                    customLutNames = lutNames,
                    activeLutName = settings.previewLutName,
                    onSelectLut = { name -> viewModel.selectLut(name) },
                    onImportCustomLut = { importCustomLutLauncher.launch(arrayOf("*/*")) },
                    isProLogMode = settings.colorPipelineMode == ColorPipelineMode.PRO_LOG,
                    activeLogProfile = settings.logProfile,
                    onSelectLogProfile = { profile ->
                        viewModel.updateSettings {
                            it.copy(
                                colorPipelineMode = ColorPipelineMode.PRO_LOG,
                                logProfile = profile,
                            )
                        }
                        filmDrawerOpen = false
                    },
                    insetSides = WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                )
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                // ZONE 1 & 2: VIEWFINDER WITH TRANSLUCENT BLACK TOP ICON BAR OVERLAID
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    K1000ViewfinderStage(
                        viewModel = viewModel,
                        previewOpen = previewOpen,
                        settings = settings,
                        activeSensor = activeSensor,
                        liveExposure = liveExposure,
                        isCine = isCine,
                        isRecording = isRecording,
                        timecodeText = recordingElapsedText,
                        mirrorSlapActive = mirrorSlapActive,
                        threadingStockName = threadingStockName,
                        focusState = focusState,
                        scopeConfigWaveform = scopeConfig.waveform,
                        waveform = waveform,
                        audioLevels = audioLevels,
                        focusAMarked = focusA != null,
                        focusBMarked = focusB != null,
                        activeTopStrip = activeTopStrip,
                        zoomExpanded = zoomExpanded,
                        filmDrawerOpen = filmDrawerOpen,
                        activeSheet = activeSheet,
                        feedbackOpen = feedbackDraft != null,
                        zoomTopology = zoomTopology,
                        uiZoomRatio = uiZoomRatio,
                        equivFocalMm = equivFocalMm,
                        uiMessage = uiMessage,
                        engineState = engineState,
                        pendingCrash = pendingCrash,
                        insetSides = WindowInsetsSides.Horizontal,
                        isLandscape = false,
                        topOverlayOffset = topBarHeightDp,
                        onDismissOverlays = {
                            activeTopStrip = ActiveTopStrip.NONE
                            filmDrawerOpen = false
                            zoomExpanded = false
                        },
                        onCloseTopStrip = { activeTopStrip = ActiveTopStrip.NONE },
                        onDismissBannerUi = { viewModel.uiMessage.value = null },
                        onDismissCrash = { viewModel.dismissPendingCrash() },
                        onRetryStream = { viewModel.retryCameraStream() },
                        onReportIssue = { err, crash -> viewModel.openFeedbackSheet(IssueKind.BUG_REPORT, err, crash) },
                        onOpenSettings = toggleStudioSettings,
                        onTapAfBadge = { viewModel.ensureContinuousAf() },
                        onZoomDragState = { zoomDragging = it },
                        onZoomExpandedChange = { zoomExpanded = it },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // ZONE 1: TRANSLUCENT BLACK ICON TOP BAR
                    if (!filmShelfOpen) {
                        K1000TopIconBezel(
                            settings = settings,
                            activeTopStrip = activeTopStrip,
                            activeSheet = activeSheet,
                            compact = false,
                            insetSides = WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                            onToggleStrip = toggleTopStrip,
                            onOpenSettings = toggleStudioSettings,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .onSizeChanged { size ->
                                    topBarHeightDp = with(density) { size.height.toDp() }
                                },
                        )
                    }
                }

                // ZONE 3: NATURAL THUMB-ARC CONTROL DECK (.brushed-deck)
                if (!filmShelfOpen) {
                    K1000PortraitThumbDeck(
                        captureMode = settings.captureMode,
                        isCine = isCine,
                        isRecording = isRecording,
                        isCapturingPhoto = isCapturingPhoto,
                        settings = settings,
                        activeStock = activeStock,
                        filmDrawerOpen = filmDrawerOpen,
                        stackedThumbs = stackedThumbs,
                        zoomTopology = zoomTopology,
                        uiZoomRatio = uiZoomRatio,
                        equivFocalMm = equivFocalMm,
                        onToggleFilmDrawer = {
                            activeTopStrip = ActiveTopStrip.NONE
                            zoomExpanded = false
                            filmDrawerOpen = !filmDrawerOpen
                        },
                        onZoomDrag = { viewModel.setZoomFromSlider(it, commitSensor = false) },
                        onZoomCommit = { viewModel.setZoomFromSlider(it, commitSensor = true) },
                        onSelectOpticalStop = { viewModel.selectOpticalStop(it) },
                        onExpandVernier = { zoomExpanded = it; zoomDragging = it },
                        onShutterOrRecord = handleShutterOrRecord,
                        onModeSelect = selectCaptureMode,
                        onOpenGallery = { activeSheet = ActiveSheet.GALLERY },
                    )
                }
            }

            // Inline film drawer overlaid smoothly from the bottom without shifting the viewfinder
            AnimatedVisibility(
                visible = filmDrawerOpen && !filmShelfOpen,
                enter = fadeIn(tween(150)) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(140)) + shrinkVertically(shrinkTowards = Alignment.Bottom),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                K1000InlineFilmDrawer(
                    allStocks = viewModel.filmStocks,
                    favorites = filmFavorites,
                    activeStockKey = settings.filmStockKey,
                    isFilmPipeline = settings.colorPipelineMode == ColorPipelineMode.FILM_STOCK,
                    selectedCategory = filmDrawerCategory,
                    onSelectCategory = { filmDrawerCategory = it },
                    previewLoader = { viewModel.loadFilmPreviewBitmap(it) },
                    onSelectStock = handleSelectFilmFromDrawer,
                    onToggleFavorite = { key -> viewModel.toggleFavoriteFilm(key) },
                    onOpenFullShelf = {
                        filmDrawerOpen = false
                        activeSheet = ActiveSheet.FILM_SHELF
                    },
                    onClose = { filmDrawerOpen = false },
                    customLutNames = lutNames,
                    activeLutName = settings.previewLutName,
                    onSelectLut = { name -> viewModel.selectLut(name) },
                    onImportCustomLut = { importCustomLutLauncher.launch(arrayOf("*/*")) },
                    isProLogMode = settings.colorPipelineMode == ColorPipelineMode.PRO_LOG,
                    activeLogProfile = settings.logProfile,
                    onSelectLogProfile = { profile ->
                        viewModel.updateSettings {
                            it.copy(
                                colorPipelineMode = ColorPipelineMode.PRO_LOG,
                                logProfile = profile,
                            )
                        }
                        filmDrawerOpen = false
                    },
                    insetSides = WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
                )
            }
        }

        SheetHostOverlay(
            activeSheet = activeSheet,
            isLandscape = isLandscape,
            isCameraLive = isCameraLive,
            viewModel = viewModel,
            onDismiss = { activeSheet = ActiveSheet.NONE },
        )

        feedbackDraft?.let { draft ->
            FeedbackSheet(
                draft = draft,
                viewModel = viewModel,
                onDismiss = { viewModel.dismissFeedbackSheet() },
            )
        }

        ShutterSplashOverlay(
            visible = !splashCompleted,
            onFinished = { viewModel.markSplashCompleted() },
        )
    }
}

/**
 * ZONE 1: Consolidated 7-Shortcut Top Bar — translucent black with white icons,
 * micro-value readouts, active bottom indicator bar, and golden-yellow highlights:
 *   Aspect | Flash | EV/WB | Grain | Halation | NR | Settings
 */
@Composable
private fun K1000TopIconBezel(
    settings: CaptureSettings,
    activeTopStrip: ActiveTopStrip,
    activeSheet: ActiveSheet,
    compact: Boolean,
    insetSides: WindowInsetsSides,
    onToggleStrip: (ActiveTopStrip) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val flashIcon = when (settings.flashMode) {
        FlashMode.AUTO -> MFilmIcons.FlashAuto
        FlashMode.ON -> MFilmIcons.FlashOn
        FlashMode.ALWAYS_ON -> MFilmIcons.FlashlightOn
        FlashMode.OFF -> MFilmIcons.FlashOff
    }
    val currentAspect = AspectGuide.fromRatio(settings.guideAspect)
    val aspectNonDefault = currentAspect != AspectGuide.FULL
    val evOrWbActive = !settings.exposure.auto ||
        abs(settings.filmPushEv) > 0.04f ||
        abs(settings.wbWarmthOffset) > 0.04f
    val evLabel = when {
        abs(settings.filmPushEv) > 0.04f -> String.format(Locale.US, "%+.1f", settings.filmPushEv)
        !settings.exposure.auto -> "MAN"
        abs(settings.wbWarmthOffset) > 0.04f -> "WB"
        else -> "EV"
    }
    val flashShort = when (settings.flashMode) {
        FlashMode.OFF -> "OFF"
        FlashMode.AUTO -> "AUTO"
        FlashMode.ON -> "ON"
        FlashMode.ALWAYS_ON -> "TORCH"
    }
    val grainShort = when (settings.grainLevel) {
        GrainLevel.OFF -> "OFF"
        GrainLevel.FINE -> "FINE"
        GrainLevel.STOCK -> "STK"
        GrainLevel.STRONG -> "HVY"
    }
    val halationShort = when (settings.halationLevel) {
        HalationLevel.OFF -> "OFF"
        HalationLevel.SUBTLE -> "SUB"
        HalationLevel.STOCK -> "STK"
        HalationLevel.STRONG -> "STR"
    }
    val nrShort = settings.noiseReductionLevel.label

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(K1000TopBarTranslucent),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 46.dp else 54.dp)
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TopBezelIconButton(
                    icon = MFilmIcons.GridOn,
                    valueLabel = currentAspect.label,
                    contentDescription = "Select aspect ratio",
                    highlighted = activeTopStrip == ActiveTopStrip.ASPECT || aspectNonDefault,
                    stripExpanded = activeTopStrip == ActiveTopStrip.ASPECT,
                    compact = compact,
                    onClick = { onToggleStrip(ActiveTopStrip.ASPECT) },
                    modifier = Modifier.weight(1f),
                )
                TopBezelIconButton(
                    icon = flashIcon,
                    valueLabel = flashShort,
                    contentDescription = "Flash ${settings.flashMode.label.lowercase(Locale.US)}",
                    highlighted = activeTopStrip == ActiveTopStrip.FLASH || settings.flashMode != FlashMode.OFF,
                    stripExpanded = activeTopStrip == ActiveTopStrip.FLASH,
                    compact = compact,
                    onClick = { onToggleStrip(ActiveTopStrip.FLASH) },
                    modifier = Modifier.weight(1f),
                )
                TopBezelIconButton(
                    icon = MFilmIcons.ExposurePlusMinus,
                    valueLabel = evLabel,
                    contentDescription = "Exposure and white balance",
                    highlighted = activeTopStrip == ActiveTopStrip.EV_WB || evOrWbActive,
                    stripExpanded = activeTopStrip == ActiveTopStrip.EV_WB,
                    compact = compact,
                    onClick = { onToggleStrip(ActiveTopStrip.EV_WB) },
                    modifier = Modifier.weight(1f),
                )
                TopBezelIconButton(
                    icon = MFilmIcons.FilmGrain,
                    valueLabel = grainShort,
                    contentDescription = "Film grain ${settings.grainLevel.label.lowercase(Locale.US)}",
                    highlighted = activeTopStrip == ActiveTopStrip.GRAIN || settings.grainLevel != GrainLevel.STOCK,
                    stripExpanded = activeTopStrip == ActiveTopStrip.GRAIN,
                    compact = compact,
                    onClick = { onToggleStrip(ActiveTopStrip.GRAIN) },
                    modifier = Modifier.weight(1f),
                )
                TopBezelIconButton(
                    icon = MFilmIcons.HalationGlow,
                    valueLabel = halationShort,
                    contentDescription = "Film halation ${settings.halationLevel.label.lowercase(Locale.US)}",
                    highlighted = activeTopStrip == ActiveTopStrip.HALATION || settings.halationLevel != HalationLevel.STOCK,
                    stripExpanded = activeTopStrip == ActiveTopStrip.HALATION,
                    compact = compact,
                    onClick = { onToggleStrip(ActiveTopStrip.HALATION) },
                    modifier = Modifier.weight(1f),
                )
                TopBezelIconButton(
                    icon = MFilmIcons.NoiseReduction,
                    valueLabel = nrShort,
                    contentDescription = "Noise reduction ${settings.noiseReductionLevel.label.lowercase(Locale.US)}",
                    highlighted = activeTopStrip == ActiveTopStrip.NR || settings.noiseReductionLevel != NoiseReductionLevel.OFF,
                    stripExpanded = activeTopStrip == ActiveTopStrip.NR,
                    compact = compact,
                    onClick = { onToggleStrip(ActiveTopStrip.NR) },
                    modifier = Modifier.weight(1f),
                )
                TopBezelIconButton(
                    icon = MFilmIcons.Settings,
                    valueLabel = "MENU",
                    contentDescription = "Camera and studio settings",
                    highlighted = activeSheet == ActiveSheet.STUDIO_SETTINGS,
                    stripExpanded = activeSheet == ActiveSheet.STUDIO_SETTINGS,
                    compact = compact,
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(K1000TopBarHairline),
            )
        }
    }
}

@Composable
private fun TopBezelIconButton(
    icon: ImageVector,
    valueLabel: String,
    contentDescription: String,
    highlighted: Boolean,
    stripExpanded: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val tint = if (highlighted) K1000GoldenYellow else Color.White
    val labelColor = if (highlighted) K1000GoldenYellow else Color(0xFFB7BDC7)
    Box(
        modifier = modifier
            .height(if (compact) 44.dp else 52.dp)
            .clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(if (compact) 17.dp else 19.dp),
            )
            Text(
                text = valueLabel,
                color = labelColor,
                fontSize = if (compact) 8.sp else 8.5.sp,
                fontFamily = JetBrainsMono,
                fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = 0.2.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
        }
        if (stripExpanded) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .width(24.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(K1000GoldenYellow),
            )
        }
    }
}

/**
 * Expandable top bezel overlay strips anchored cleanly at top of the viewfinder:
 *   - ASPECT:   `FULL`, `4:3`, `1:1`, `16:9`
 *   - FLASH:    `AUTO`, `ON`, `ALWAYS ON`, `OFF`
 *   - EV_WB:    `AUTO EXP / MANUAL` toggle + `EV` slider + `WB COLD <-> WARM` gradient slider
 *   - GRAIN:    `OFF`, `FINE`, `STOCK`, `HEAVY`
 *   - HALATION: `OFF`, `SUBTLE`, `STOCK`, `STRONG`
 *   - NR:       `OFF`, `LOW`, `MED`, `HIGH`
 */
@Composable
private fun K1000ExpandableTopStrips(
    activeTopStrip: ActiveTopStrip,
    settings: CaptureSettings,
    activeSensor: SensorInfo?,
    viewModel: MainViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // Aspect Ratio Strip
        AnimatedVisibility(
            visible = activeTopStrip == ActiveTopStrip.ASPECT,
            enter = fadeIn(tween(110)) + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut(tween(100)) + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            val currentAspect = AspectGuide.fromRatio(settings.guideAspect)
            TopStripContainer {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TOP_STRIP_ASPECTS.forEach { aspect ->
                        TopStripOptionPill(
                            label = aspect.label,
                            selected = currentAspect == aspect,
                            onClick = {
                                viewModel.updateSettings {
                                    it.copy(guideAspect = aspect.ratio, cropAspectInCapture = true)
                                }
                                onClose()
                            },
                        )
                    }
                }
            }
        }

        // Flash Mode Strip
        AnimatedVisibility(
            visible = activeTopStrip == ActiveTopStrip.FLASH,
            enter = fadeIn(tween(110)) + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut(tween(100)) + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            TopStripContainer {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FlashMode.entries.forEach { mode ->
                        TopStripOptionPill(
                            label = mode.label,
                            selected = settings.flashMode == mode,
                            onClick = {
                                viewModel.updateSettings { it.copy(flashMode = mode) }
                                onClose()
                            },
                        )
                    }
                }
            }
        }

        // EV & White Balance Strip
        AnimatedVisibility(
            visible = activeTopStrip == ActiveTopStrip.EV_WB,
            enter = fadeIn(tween(110)) + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut(tween(100)) + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            val kelvinApprox = (5500 + (settings.wbWarmthOffset * 850f)).roundToInt().coerceIn(2800, 8000)
            TopStripContainer {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Row 1: AUTO EXP / MANUAL toggle + EV Slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RecessedGaugeWell(radius = 999.dp, borderColor = K1000Outline) {
                            Row(
                                modifier = Modifier.padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TopStripOptionPill(
                                    label = "AUTO EXP",
                                    selected = settings.exposure.auto,
                                    onClick = {
                                        viewModel.updateSettings { it.copy(exposure = it.exposure.copy(auto = true)) }
                                    },
                                )
                                TopStripOptionPill(
                                    label = "MANUAL",
                                    selected = !settings.exposure.auto,
                                    onClick = {
                                        viewModel.updateSettings { it.copy(exposure = it.exposure.copy(auto = false)) }
                                    },
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = "EV",
                                color = K1000MutedInk,
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Medium,
                            )
                            Slider(
                                value = settings.filmPushEv.coerceIn(-2.0f, 2.0f),
                                onValueChange = { v ->
                                    val stepped = (v * 10f).roundToInt() / 10f
                                    viewModel.setLiveViewfinderEv(stepped)
                                },
                                onValueChangeFinished = { viewModel.commitViewfinderEv() },
                                valueRange = -2.0f..2.0f,
                                colors = SliderDefaults.colors(
                                    thumbColor = K1000WarmAmber,
                                    activeTrackColor = K1000WarmAmber,
                                    inactiveTrackColor = K1000Gunmetal,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp),
                            )
                            Text(
                                text = String.format(Locale.US, "%+.1f", settings.filmPushEv),
                                color = K1000EngravedWhite,
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.width(34.dp),
                            )
                        }
                    }

                    // Compact Manual ISO quick stops when MANUAL exposure is selected
                    if (!settings.exposure.auto) {
                        val isoMin = activeSensor?.isoMin ?: 50
                        val isoMax = activeSensor?.isoMax ?: 3200
                        val stops = remember(isoMin, isoMax) {
                            MANUAL_ISO_QUICK_STOPS.filter { it in isoMin..isoMax }
                                .ifEmpty { listOf(isoMin, ((isoMin + isoMax) / 2).coerceAtLeast(isoMin), isoMax).distinct() }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "ISO",
                                color = K1000MutedInk,
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Medium,
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                items(stops) { iso ->
                                    TopStripOptionPill(
                                        label = "$iso",
                                        selected = abs(settings.exposure.iso - iso) <= 25,
                                        onClick = { viewModel.setIsoFromDial(iso, commit = true) },
                                    )
                                }
                            }
                        }
                    }

                    // Row 2: WB Cold-to-Warm Gradient Slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "WB",
                            color = K1000MutedInk,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "COLD",
                            color = K1000WbColdBlue,
                            fontSize = 9.5.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        )
                        K1000WarmthGradientSlider(
                            value = settings.wbWarmthOffset.coerceIn(-3.0f, 3.0f),
                            onValueChange = { v ->
                                val stepped = (v * 10f).roundToInt() / 10f
                                viewModel.updateSettings { it.copy(wbWarmthOffset = stepped) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(24.dp),
                        )
                        Text(
                            text = "WARM",
                            color = K1000WarmAmber,
                            fontSize = 9.5.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "${kelvinApprox}K",
                            color = K1000EngravedWhite,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                            style = TextStyle(fontFeatureSettings = "tnum"),
                            modifier = Modifier.width(40.dp),
                        )
                    }
                }
            }
        }

        // Film Grain Quick Strip
        AnimatedVisibility(
            visible = activeTopStrip == ActiveTopStrip.GRAIN,
            enter = fadeIn(tween(110)) + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut(tween(100)) + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            TopStripContainer {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        Text(
                            text = "GRAIN",
                            color = K1000MutedInk,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        )
                        RecessedGaugeWell(radius = 999.dp, borderColor = K1000Outline) {
                            Row(
                                modifier = Modifier.padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                GrainLevel.entries.forEach { level ->
                                    TopStripOptionPill(
                                        label = level.label.uppercase(Locale.US),
                                        selected = settings.grainLevel == level,
                                        onClick = {
                                            viewModel.updateSettings { it.copy(grainLevel = level) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = when (settings.grainLevel) {
                            GrainLevel.OFF -> "Clean sensor readout · synthetic grain bypassed"
                            GrainLevel.FINE -> "Subtle silver-halide texture · 0.6× stock"
                            GrainLevel.STOCK -> "Calibrated emulsion grain for active film stock"
                            GrainLevel.STRONG -> "Pronounced organic grain · 1.45× stock"
                        },
                        color = K1000MutedInk.copy(alpha = 0.85f),
                        fontSize = 9.sp,
                        fontFamily = JetBrainsMono,
                        maxLines = 1,
                    )
                }
            }
        }

        // Halation Quick Strip
        AnimatedVisibility(
            visible = activeTopStrip == ActiveTopStrip.HALATION,
            enter = fadeIn(tween(110)) + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut(tween(100)) + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            TopStripContainer {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        Text(
                            text = "HALATION",
                            color = K1000MutedInk,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        )
                        RecessedGaugeWell(radius = 999.dp, borderColor = K1000Outline) {
                            Row(
                                modifier = Modifier.padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HalationLevel.entries.forEach { level ->
                                    TopStripOptionPill(
                                        label = level.label.uppercase(Locale.US),
                                        selected = settings.halationLevel == level,
                                        onClick = {
                                            viewModel.updateSettings { it.copy(halationLevel = level) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = when (settings.halationLevel) {
                            HalationLevel.OFF -> "Crisp highlights · optical halation bypassed"
                            HalationLevel.SUBTLE -> "Gentle red-orange glow · 0.55× stock"
                            HalationLevel.STOCK -> "Calibrated emulsion scatter for active film stock"
                            HalationLevel.STRONG -> "Pronounced cinema highlight bloom · 1.5× stock"
                        },
                        color = K1000MutedInk.copy(alpha = 0.85f),
                        fontSize = 9.sp,
                        fontFamily = JetBrainsMono,
                        maxLines = 1,
                    )
                }
            }
        }

        // Edge-Preserving Noise Reduction Quick Strip
        AnimatedVisibility(
            visible = activeTopStrip == ActiveTopStrip.NR,
            enter = fadeIn(tween(110)) + expandVertically(expandFrom = Alignment.Top),
            exit = fadeOut(tween(100)) + shrinkVertically(shrinkTowards = Alignment.Top),
        ) {
            TopStripContainer {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        Text(
                            text = "NR",
                            color = K1000MutedInk,
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Medium,
                        )
                        RecessedGaugeWell(radius = 999.dp, borderColor = K1000Outline) {
                            Row(
                                modifier = Modifier.padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NoiseReductionLevel.entries.forEach { level ->
                                    TopStripOptionPill(
                                        label = level.label,
                                        selected = settings.noiseReductionLevel == level,
                                        onClick = {
                                            viewModel.updateSettings {
                                                it.copy(
                                                    noiseReductionLevel = level,
                                                    processing = it.processing.copy(
                                                        noiseReduction = level != NoiseReductionLevel.OFF,
                                                    ),
                                                )
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = when (settings.noiseReductionLevel) {
                            NoiseReductionLevel.OFF -> "Process Zero · NR bypassed"
                            NoiseReductionLevel.LOW -> "Filmic · ISO chroma & light temporal"
                            NoiseReductionLevel.MEDIUM -> "Filmic · ISO chroma, temporal & 4f night burst"
                            NoiseReductionLevel.HIGH -> "Deep shadow chroma, temporal & 6f night burst"
                        },
                        color = K1000MutedInk.copy(alpha = 0.85f),
                        fontSize = 9.sp,
                        fontFamily = JetBrainsMono,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopStripContainer(
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(K1000Obsidian.copy(alpha = 0.88f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {},
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            content = content,
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(1.dp)
                .background(K1000Outline),
        )
    }
}

@Composable
private fun TopStripOptionPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) K1000WarmAmber else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) K1000OnWarmAmber else K1000MutedInk,
            fontSize = 10.sp,
            fontFamily = JetBrainsMono,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            letterSpacing = 0.4.sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Custom Cold (#60A5FA) -> Neutral (#EAE6DF) -> Warm (#F5A623) horizontal scrub bar matching Stitch `#wb-slider`. */
@Composable
private fun K1000WarmthGradientSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val norm = ((value + 3.0f) / 6.0f).coerceIn(0f, 1f)
    var widthPx by remember { mutableFloatStateOf(1f) }
    val latestOnChange by rememberUpdatedState(onValueChange)

    Box(
        modifier = modifier
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(widthPx) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    latestOnChange(-3.0f + frac * 6.0f)
                }
            }
            .pointerInput(widthPx) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val frac = (change.position.x / widthPx).coerceIn(0f, 1f)
                    latestOnChange(-3.0f + frac * 6.0f)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackH = 6.dp.toPx()
            val cy = size.height * 0.5f
            val r = trackH * 0.5f
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    0.0f to K1000WbColdBlue,
                    0.5f to Color(0xFFEAE6DF),
                    1.0f to K1000WarmAmber,
                ),
                topLeft = Offset(0f, cy - r),
                size = androidx.compose.ui.geometry.Size(size.width, trackH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
            )
            // Center neutral detent notch (5500K)
            drawLine(
                color = K1000Obsidian.copy(alpha = 0.6f),
                start = Offset(size.width * 0.5f, cy - r),
                end = Offset(size.width * 0.5f, cy + r),
                strokeWidth = 1.dp.toPx(),
            )
            val thumbR = 7.dp.toPx()
            val tx = (thumbR + norm * (size.width - thumbR * 2f)).coerceIn(thumbR, size.width - thumbR)
            drawCircle(color = K1000Obsidian, radius = thumbR + 1.2.dp.toPx(), center = Offset(tx, cy))
            drawCircle(color = K1000EngravedWhite, radius = thumbR, center = Offset(tx, cy))
        }
    }
}

/**
 * ZONE 2: Direct-Manipulation Optical Viewfinder containing live Camera2 feed, framing masks,
 * microprism reticle + vertical EV indicator, expandable top strips, 120ms mirror-slap blackout,
 * 0.8s leader-threading overlay, and the 50% transparent centered telemetry strip (with `● AF-C`).
 */
@Composable
private fun K1000ViewfinderStage(
    viewModel: MainViewModel,
    previewOpen: Boolean,
    settings: CaptureSettings,
    activeSensor: SensorInfo?,
    liveExposure: com.cinemacamera.domain.LiveExposureReadout,
    isCine: Boolean,
    isRecording: Boolean,
    timecodeText: String,
    mirrorSlapActive: Boolean,
    threadingStockName: String?,
    focusState: FocusPointState,
    scopeConfigWaveform: Boolean,
    waveform: com.cinemacamera.domain.WaveformData?,
    audioLevels: FloatArray,
    focusAMarked: Boolean,
    focusBMarked: Boolean,
    activeTopStrip: ActiveTopStrip,
    zoomExpanded: Boolean,
    filmDrawerOpen: Boolean,
    activeSheet: ActiveSheet,
    feedbackOpen: Boolean,
    zoomTopology: com.cinemacamera.app.OpticalZoomMapper.ZoomTopology,
    uiZoomRatio: Float,
    equivFocalMm: Int,
    uiMessage: String?,
    engineState: com.cinemacamera.domain.EngineState,
    pendingCrash: com.cinemacamera.app.diagnostics.CrashRecord?,
    insetSides: WindowInsetsSides,
    isLandscape: Boolean,
    topOverlayOffset: Dp = 0.dp,
    onDismissOverlays: () -> Unit,
    onCloseTopStrip: () -> Unit,
    onDismissBannerUi: () -> Unit,
    onDismissCrash: () -> Unit,
    onRetryStream: () -> Unit,
    onReportIssue: (String?, com.cinemacamera.app.diagnostics.CrashRecord?) -> Unit,
    onOpenSettings: () -> Unit,
    onTapAfBadge: () -> Unit,
    onZoomDragState: (Boolean) -> Unit,
    onZoomExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewRotDeg by viewModel.previewRotationDeg.collectAsState()
    val showChromeOverlays = activeSheet != ActiveSheet.FILM_SHELF
    Box(modifier = modifier.background(K1000Obsidian)) {
        if (previewOpen) {
            ViewfinderPreviewLayer(
                viewModel = viewModel,
                guideAspect = settings.guideAspect,
                rawWidth = engineState.rawWidth.takeIf { it > 0 } ?: 4096,
                rawHeight = engineState.rawHeight.takeIf { it > 0 } ?: 3072,
                previewRotDeg = previewRotDeg,
                mirrorSlapActive = mirrorSlapActive,
                isRecording = isRecording,
                focusState = focusState,
                evBias = settings.filmPushEv,
                interactive = showChromeOverlays,
                showOverlays = showChromeOverlays,
                onTapFocus = { nx, ny, w, h, lock ->
                    viewModel.tapToFocus(nx, ny, w, h, lock)
                },
            )
        }

        // Dismiss top strips / film drawer / vernier zoom on outside tap inside viewfinder
        if (activeSheet == ActiveSheet.NONE && !feedbackOpen &&
            (activeTopStrip != ActiveTopStrip.NONE || filmDrawerOpen || zoomExpanded)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onDismissOverlays,
                    ),
            )
        }

        if (showChromeOverlays) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides)),
            ) {
            // Optional scopes (hidden in STILL unless enabled via Preferences; active in CINE)
            val scopeModifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topOverlayOffset + 10.dp, end = 10.dp)
            if (isLandscape) {
                Row(
                    modifier = scopeModifier,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (isCine) {
                        VuMeter(
                            levels = audioLevels,
                            compact = true,
                            modifier = Modifier.width(74.dp).height(44.dp),
                        )
                    }
                    if (scopeConfigWaveform) {
                        WaveformOverlay(
                            data = waveform,
                            compact = true,
                            onClick = onOpenSettings,
                        )
                    }
                }
            } else {
                Column(
                    modifier = scopeModifier,
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (scopeConfigWaveform) {
                        WaveformOverlay(
                            data = waveform,
                            compact = true,
                            onClick = onOpenSettings,
                        )
                    }
                    if (isCine) {
                        VuMeter(
                            levels = audioLevels,
                            compact = true,
                            modifier = Modifier.width(96.dp),
                        )
                    }
                }
            }

            if (focusState.locked && activeTopStrip == ActiveTopStrip.NONE) {
                AfLockBadge(
                    focusDiopters = focusState.focusDiopters,
                    onUnlock = { viewModel.unlockFocus() },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = topOverlayOffset + 10.dp),
                )
            }

            CameraStatusBannerHost(
                uiMessage = uiMessage,
                engineState = engineState,
                pendingCrash = pendingCrash,
                onDismissUiMessage = onDismissBannerUi,
                onDismissCrash = onDismissCrash,
                onRetry = onRetryStream,
                onReport = onReportIssue,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topOverlayOffset + if (focusState.locked) 46.dp else 10.dp),
            )

            // Expandable Top Bezel Strips (Aspect / Flash / EV & WB)
            K1000ExpandableTopStrips(
                activeTopStrip = activeTopStrip,
                settings = settings,
                activeSensor = activeSensor,
                viewModel = viewModel,
                onClose = onCloseTopStrip,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = topOverlayOffset),
            )

            if (isCine) {
                FocusPullRowControls(
                    focusAMarked = focusAMarked,
                    focusBMarked = focusBMarked,
                    onMarkA = { viewModel.markFocusA() },
                    onMarkB = { viewModel.markFocusB() },
                    onRunPull = { viewModel.runFocusPull((viewModel.proMoves.pullDurationS * 1000L).toLong()) },
                    translucent = true,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 10.dp, bottom = 36.dp)
                        .widthIn(min = 152.dp, max = 212.dp),
                )
            }

            // Vernier Continuous Zoom Slider floating above telemetry strip when dragging lens pill
            AnimatedVisibility(
                visible = zoomExpanded,
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 34.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(DeckFill)
                        .border(1.dp, K1000Outline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    ZoomSliderControl(
                        topology = zoomTopology,
                        currentZoom = uiZoomRatio,
                        equivFocalMm = equivFocalMm,
                        isRecording = isRecording,
                        layoutMode = ZoomControlMode.COLLAPSIBLE_PILL,
                        expanded = true,
                        onExpandedChange = onZoomExpandedChange,
                        onDragStateChange = onZoomDragState,
                        onZoomDrag = { z -> viewModel.setZoomFromSlider(z, commitSensor = false) },
                        onZoomCommit = { z -> viewModel.setZoomFromSlider(z, commitSensor = true) },
                        onSelectOpticalStop = { stop -> viewModel.selectOpticalStop(stop) },
                    )
                }
            }

            // 50% Transparent Centered Telemetry Strip directly above the lens/shutter deck
            K1000ViewfinderTelemetryStrip(
                isCine = isCine,
                isRecording = isRecording,
                timecodeText = timecodeText,
                settings = settings,
                activeSensor = activeSensor,
                liveExposure = liveExposure,
                focusState = focusState,
                onTapAfBadge = onTapAfBadge,
                isRawActive = engineState.isRawActive && (activeSensor?.supportsRaw != false),
                modifier = Modifier.align(Alignment.BottomCenter),
            )

            // 0.8s Leader-Threading Overlay on film stock switch
            K1000LeaderThreadingOverlay(
                stockName = threadingStockName,
                modifier = Modifier.fillMaxSize(),
            )
            }
        }
    }
}

/**
 * ZONE 3 (Portrait): Natural Thumb-Arc Control Deck (`.brushed-deck` with 2dp `#C8CDD4` top chrome rail):
 *   Row 1: Centered Prime Lens Detent Pill (`recessed-glass`)
 *   Row 2: Film Canister (Left) | Brushed Chrome Shutter (Center) | 3D Stacked Last 3 Frames (Right)
 *   Row 3: Centered `PHOTO` / `VIDEO` Mode Toggle Pill
 */
@Composable
private fun K1000PortraitThumbDeck(
    captureMode: CaptureMode,
    isCine: Boolean,
    isRecording: Boolean,
    isCapturingPhoto: Boolean,
    settings: CaptureSettings,
    activeStock: FilmStock?,
    filmDrawerOpen: Boolean,
    stackedThumbs: List<Bitmap?>,
    zoomTopology: com.cinemacamera.app.OpticalZoomMapper.ZoomTopology,
    uiZoomRatio: Float,
    equivFocalMm: Int,
    onToggleFilmDrawer: () -> Unit,
    onZoomDrag: (Float) -> Unit,
    onZoomCommit: (Float) -> Unit,
    onSelectOpticalStop: (com.cinemacamera.app.OpticalZoomMapper.OpticalStop) -> Unit,
    onExpandVernier: (Boolean) -> Unit,
    onShutterOrRecord: () -> Unit,
    onModeSelect: (CaptureMode) -> Unit,
    onOpenGallery: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(K1000DeckBase),
    ) {
        K1000LeatheretteDeckBackground(
            modifier = Modifier.matchParentSize(),
            topChromeRail = true,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(start = 16.dp, end = 16.dp, top = 11.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Centered Prime Lens Detent Pill
            K1000PrimeLensPill(
                topology = zoomTopology,
                currentZoom = uiZoomRatio,
                equivFocalMm = equivFocalMm,
                onZoomDrag = onZoomDrag,
                onZoomCommit = onZoomCommit,
                onSelectOpticalStop = onSelectOpticalStop,
                onExpandVernier = onExpandVernier,
            )

            // 3-Column Thumb-Arc Primary Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    K1000FilmCanisterButton(
                        settings = settings,
                        activeStock = activeStock,
                        expanded = filmDrawerOpen,
                        onClick = onToggleFilmDrawer,
                        buttonSize = 76.dp,
                    )
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    K1000ChromeShutterButton(
                        isCine = isCine,
                        isRecording = isRecording,
                        busy = isCapturingPhoto,
                        onClick = onShutterOrRecord,
                        buttonSize = 80.dp,
                    )
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    K1000StackedGalleryButton(
                        thumbs = stackedThumbs,
                        onClick = onOpenGallery,
                        buttonSize = 76.dp,
                    )
                }
            }

            // Centered PHOTO / VIDEO Mode Toggle Pill
            K1000CaptureModePill(
                captureMode = captureMode,
                isRecording = isRecording,
                onSelect = onModeSelect,
            )
        }
    }
}

/**
 * ZONE 3 (Landscape): Symmetrical Right-Hand Leatherette Thumb Grip preserving full wide viewfinder.
 */
@Composable
private fun K1000LandscapeThumbGrip(
    captureMode: CaptureMode,
    isCine: Boolean,
    isRecording: Boolean,
    isCapturingPhoto: Boolean,
    settings: CaptureSettings,
    activeStock: FilmStock?,
    filmDrawerOpen: Boolean,
    stackedThumbs: List<Bitmap?>,
    zoomTopology: com.cinemacamera.app.OpticalZoomMapper.ZoomTopology,
    uiZoomRatio: Float,
    equivFocalMm: Int,
    onToggleFilmDrawer: () -> Unit,
    onZoomDrag: (Float) -> Unit,
    onZoomCommit: (Float) -> Unit,
    onSelectOpticalStop: (com.cinemacamera.app.OpticalZoomMapper.OpticalStop) -> Unit,
    onExpandVernier: (Boolean) -> Unit,
    onShutterOrRecord: () -> Unit,
    onModeSelect: (CaptureMode) -> Unit,
    onOpenGallery: () -> Unit,
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxHeight()
            .background(K1000DeckBase)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Top + WindowInsetsSides.Bottom)),
    ) {
        K1000LeatheretteDeckBackground(
            modifier = Modifier.matchParentSize(),
            topChromeRail = false,
        )
        val compactH = maxHeight < 370.dp
        val sideBtnSize = if (compactH) 56.dp else 64.dp
        val shutterSize = if (compactH) 62.dp else 70.dp

        Column(
            modifier = Modifier
                .width(136.dp)
                .fillMaxHeight()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            K1000FilmCanisterButton(
                settings = settings,
                activeStock = activeStock,
                expanded = filmDrawerOpen,
                onClick = onToggleFilmDrawer,
                buttonSize = sideBtnSize,
            )

            K1000PrimeLensPill(
                topology = zoomTopology,
                currentZoom = uiZoomRatio,
                equivFocalMm = equivFocalMm,
                onZoomDrag = onZoomDrag,
                onZoomCommit = onZoomCommit,
                onSelectOpticalStop = onSelectOpticalStop,
                onExpandVernier = onExpandVernier,
                compact = true,
            )

            K1000ChromeShutterButton(
                isCine = isCine,
                isRecording = isRecording,
                busy = isCapturingPhoto,
                onClick = onShutterOrRecord,
                buttonSize = shutterSize,
            )

            K1000CaptureModePill(
                captureMode = captureMode,
                isRecording = isRecording,
                onSelect = onModeSelect,
                compact = true,
            )

            K1000StackedGalleryButton(
                thumbs = stackedThumbs,
                onClick = onOpenGallery,
                buttonSize = sideBtnSize,
            )
        }
    }
}

@Composable
private fun ViewfinderPreviewLayer(
    viewModel: MainViewModel,
    guideAspect: Float,
    rawWidth: Int,
    rawHeight: Int,
    previewRotDeg: Int,
    mirrorSlapActive: Boolean,
    isRecording: Boolean,
    focusState: FocusPointState,
    evBias: Float,
    interactive: Boolean = true,
    showOverlays: Boolean = true,
    onTapFocus: (Float, Float, Int, Int, Boolean) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    var evDragging by remember { mutableStateOf(false) }
    var dragEvAccumulator by remember { mutableFloatStateOf(evBias) }
    val currentEvUpdated by rememberUpdatedState(evBias)
    val evDragSpanPx = with(density) { 200.dp.toPx() }

    val gestureModifier = if (interactive) {
        Modifier
            .pointerInput(surfaceSize) {
                detectTapGestures(
                    onTap = { pos ->
                        if (surfaceSize.width > 0 && surfaceSize.height > 0) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTapFocus(
                                (pos.x / surfaceSize.width).coerceIn(0f, 1f),
                                (pos.y / surfaceSize.height).coerceIn(0f, 1f),
                                surfaceSize.width,
                                surfaceSize.height,
                                false,
                            )
                        }
                    },
                    onDoubleTap = { pos ->
                        if (surfaceSize.width > 0 && surfaceSize.height > 0) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onTapFocus(
                                (pos.x / surfaceSize.width).coerceIn(0f, 1f),
                                (pos.y / surfaceSize.height).coerceIn(0f, 1f),
                                surfaceSize.width,
                                surfaceSize.height,
                                true,
                            )
                        }
                    },
                )
            }
            .pointerInput(surfaceSize, evDragSpanPx) {
                detectVerticalDragGestures(
                    onDragStart = {
                        evDragging = true
                        dragEvAccumulator = currentEvUpdated
                        viewModel.holdFocusReticle(true)
                    },
                    onVerticalDrag = { _, dragAmount ->
                        val prevStep = kotlin.math.round(dragEvAccumulator * 2f)
                        val nextEv = ExposureCompensationMapper.applyVerticalDragEv(
                            currentEv = dragEvAccumulator,
                            dragDeltaY = dragAmount,
                            dragSpanPx = evDragSpanPx,
                        )
                        dragEvAccumulator = nextEv
                        if (kotlin.math.round(nextEv * 2f) != prevStep) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        viewModel.setLiveViewfinderEv(nextEv)
                    },
                    onDragEnd = {
                        evDragging = false
                        viewModel.commitViewfinderEv()
                        viewModel.holdFocusReticle(false)
                    },
                    onDragCancel = {
                        evDragging = false
                        viewModel.commitViewfinderEv()
                        viewModel.holdFocusReticle(false)
                    },
                )
            }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { surfaceSize = it }
            .then(gestureModifier),
    ) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            val surface = holder.surface
                            if (surface != null && surface.isValid) {
                                viewModel.onPreviewSurfaceAvailable(surface)
                            }
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            val surface = holder.surface
                            if (surface != null && surface.isValid && width > 0 && height > 0) {
                                viewModel.onPreviewSurfaceAvailable(surface)
                            }
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            viewModel.onPreviewSurfaceDestroyed()
                        }
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (showOverlays) {
            FramingGuideOverlay(
                guideAspect = guideAspect,
                rawWidth = rawWidth,
                rawHeight = rawHeight,
                previewRotDeg = previewRotDeg,
                modifier = Modifier.fillMaxSize(),
            )

            K1000MicroprismReticleOverlay(
                focusState = focusState,
                evBias = evBias,
                evDragging = evDragging,
                surfaceSize = surfaceSize,
            )

            // 120ms Mirror-Slap Blackout matching Stitch `#shutter-blackout`
            val blackoutAlpha by animateFloatAsState(
                targetValue = if (mirrorSlapActive) 0.96f else 0f,
                animationSpec = tween(durationMillis = 120),
                label = "mirrorSlapBlackout",
            )
            if (blackoutAlpha > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(blackoutAlpha)
                        .background(K1000Obsidian),
                )
            }

            if (isRecording) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(2.dp, K1000SafelightRed.copy(alpha = 0.78f)),
                )
            }
        }
    }
}

/**
 * Tap-at-Point Microprism Reticle + Discoverable Vertical EV Indicator matching Stitch `#reticle-group`:
 *   - 80dp circular outer ring (`border-warm-amber/75`) with 4 cardinal hairline dashes
 *   - 36dp inner microprism dot-grid circle (`border-engraved-white/75`)
 *   - Compact dark bordered vertical EV gauge (`Sun` icon + 2dp x 40dp Warm Amber fill bar) right beside the reticle.
 */
@Composable
private fun K1000MicroprismReticleOverlay(
    focusState: FocusPointState,
    evBias: Float,
    evDragging: Boolean,
    surfaceSize: IntSize,
) {
    if (surfaceSize.width <= 0 || surfaceSize.height <= 0) return

    val targetNormX = if (focusState.status == AfPointStatus.CONTINUOUS) 0.5f else focusState.normX.coerceIn(0f, 1f)
    val targetNormY = if (focusState.status == AfPointStatus.CONTINUOUS) 0.5f else focusState.normY.coerceIn(0f, 1f)

    val animNormX by animateFloatAsState(
        targetValue = targetNormX,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "reticleNormX",
    )
    val animNormY by animateFloatAsState(
        targetValue = targetNormY,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "reticleNormY",
    )

    val reticleSizeDp = 80.dp
    val density = LocalDensity.current
    val reticlePx = with(density) { reticleSizeDp.toPx() }
    val halfPx = reticlePx * 0.5f
    val padPx = with(density) { 48.dp.toPx() }
    val cx = (animNormX * surfaceSize.width).coerceIn(padPx, (surfaceSize.width - padPx).coerceAtLeast(padPx))
    val cy = (animNormY * surfaceSize.height).coerceIn(padPx, (surfaceSize.height - padPx).coerceAtLeast(padPx))

    val pulseScale by animateFloatAsState(
        targetValue = when (focusState.status) {
            AfPointStatus.SEARCHING -> 1.12f
            AfPointStatus.LOCKED -> 0.94f
            else -> 1.0f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "focusReticleScale",
    )

    val ringColor = when (focusState.status) {
        AfPointStatus.LOCKED -> K1000WarmAmber
        AfPointStatus.FOCUSED -> LiveGreen
        AfPointStatus.FAILED -> K1000SafelightRed
        AfPointStatus.SEARCHING -> K1000WarmAmber
        AfPointStatus.CONTINUOUS -> K1000WarmAmber.copy(alpha = 0.78f)
    }

    val evNorm = ((evBias - ExposureCompensationMapper.MIN_EV) /
        (ExposureCompensationMapper.MAX_EV - ExposureCompensationMapper.MIN_EV)).coerceIn(0f, 1f)
    val placeEvOnLeft = cx > surfaceSize.width * 0.76f

    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.offset {
                val evBlockW = if (placeEvOnLeft) with(density) { 30.dp.toPx() } else 0f
                IntOffset(
                    x = (cx - halfPx - evBlockW).toInt(),
                    y = (cy - halfPx).toInt(),
                )
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (placeEvOnLeft) {
                ReticleEvPill(evNorm = evNorm, evBias = evBias, evDragging = evDragging)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Canvas(
                    modifier = Modifier
                        .size(reticleSizeDp)
                        .scale(pulseScale),
                ) {
                    val r = size.minDimension * 0.44f
                    val rInner = size.minDimension * 0.225f
                    val midX = size.width * 0.5f
                    val midY = size.height * 0.5f
                    val strokePx = 1.2.dp.toPx()
                    val dashLen = 8.dp.toPx()
                    val dashOut = 5.dp.toPx()

                    // Outer Warm Amber ring
                    drawCircle(
                        color = ringColor,
                        radius = r,
                        center = Offset(midX, midY),
                        style = Stroke(width = strokePx),
                    )

                    // 4 Cardinal hairline calibration ticks
                    drawLine(ringColor, Offset(midX, midY - r - dashOut), Offset(midX, midY - r - dashOut + dashLen), strokeWidth = strokePx, cap = StrokeCap.Round)
                    drawLine(ringColor, Offset(midX, midY + r + dashOut - dashLen), Offset(midX, midY + r + dashOut), strokeWidth = strokePx, cap = StrokeCap.Round)
                    drawLine(ringColor, Offset(midX - r - dashOut, midY), Offset(midX - r - dashOut + dashLen, midY), strokeWidth = strokePx, cap = StrokeCap.Round)
                    drawLine(ringColor, Offset(midX + r + dashOut - dashLen, midY), Offset(midX + r + dashOut, midY), strokeWidth = strokePx, cap = StrokeCap.Round)

                    // Inner microprism dot-grid pattern (.microprism-grid)
                    val dotStep = 3.2.dp.toPx()
                    val dotR = 0.65.dp.toPx()
                    var dx = -rInner
                    while (dx <= rInner) {
                        var dy = -rInner
                        while (dy <= rInner) {
                            if (dx * dx + dy * dy <= (rInner - dotR) * (rInner - dotR)) {
                                drawCircle(
                                    color = K1000EngravedWhite.copy(alpha = 0.24f),
                                    radius = dotR,
                                    center = Offset(midX + dx, midY + dy),
                                )
                            }
                            dy += dotStep
                        }
                        dx += dotStep
                    }

                    // Inner engraved-white microprism border
                    drawCircle(
                        color = K1000EngravedWhite.copy(alpha = 0.78f),
                        radius = rInner,
                        center = Offset(midX, midY),
                        style = Stroke(width = 1.dp.toPx()),
                    )

                    if (focusState.status == AfPointStatus.LOCKED) {
                        drawCircle(color = K1000WarmAmber, radius = 2.4.dp.toPx(), center = Offset(midX, midY))
                    }
                }

                val tag = when (focusState.status) {
                    AfPointStatus.LOCKED -> "AF LOCK"
                    AfPointStatus.FOCUSED -> "AF"
                    AfPointStatus.SEARCHING -> "..."
                    AfPointStatus.FAILED -> "AF"
                    AfPointStatus.CONTINUOUS -> if (evDragging) String.format(Locale.US, "%+.1f EV", evBias) else ""
                }
                if (tag.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(K1000Obsidian.copy(alpha = 0.85f))
                            .border(0.75.dp, ringColor.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (focusState.status == AfPointStatus.LOCKED) {
                            Icon(
                                imageVector = MFilmIcons.Lock,
                                contentDescription = null,
                                tint = ringColor,
                                modifier = Modifier.size(9.dp),
                            )
                        }
                        Text(
                            text = tag,
                            color = ringColor,
                            fontSize = 9.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (!placeEvOnLeft) {
                ReticleEvPill(evNorm = evNorm, evBias = evBias, evDragging = evDragging)
            }
        }
    }
}

@Composable
private fun ReticleEvPill(
    evNorm: Float,
    evBias: Float,
    evDragging: Boolean,
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(K1000Obsidian.copy(alpha = if (evDragging) 0.90f else 0.72f))
            .border(
                width = 0.9.dp,
                color = if (evDragging || abs(evBias) > 0.04f) K1000WarmAmber.copy(alpha = 0.85f) else K1000Outline,
                shape = RoundedCornerShape(3.dp),
            )
            .padding(horizontal = 4.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = MFilmIcons.Sun,
            contentDescription = "Exposure Compensation",
            tint = K1000WarmAmber,
            modifier = Modifier.size(12.dp),
        )
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(40.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(K1000Gunmetal),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(evNorm.coerceIn(0.04f, 1f))
                    .background(K1000WarmAmber),
            )
        }
    }
}

@Composable
private fun AfLockBadge(
    focusDiopters: Float,
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (focusDiopters > 0.01f) {
        val m = 1f / focusDiopters
        "AF LOCK · ${"%.2f".format(Locale.US, m)}m"
    } else if (focusDiopters == 0f) {
        "AF LOCK · INF"
    } else {
        "AF LOCK"
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(SpecPillRadius))
            .background(K1000Obsidian.copy(alpha = 0.88f))
            .border(1.dp, K1000WarmAmber.copy(alpha = 0.85f), RoundedCornerShape(SpecPillRadius))
            .clickable(onClick = onUnlock)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = MFilmIcons.Lock,
            contentDescription = "Focus Locked — tap to unlock",
            tint = K1000WarmAmber,
            modifier = Modifier.size(12.dp),
        )
        MonoText(label, color = K1000WarmAmber, size = 10, weight = FontWeight.Bold)
        MonoText("UNLOCK", color = K1000MutedInk, size = 9, weight = FontWeight.Medium)
    }
}

@Composable
private fun FocusPullRowControls(
    focusAMarked: Boolean,
    focusBMarked: Boolean,
    onMarkA: () -> Unit,
    onMarkB: () -> Unit,
    onRunPull: () -> Unit,
    modifier: Modifier = Modifier,
    translucent: Boolean = false,
) {
    val bg = if (translucent) ScrimDock else CardSurface
    val border = if (translucent) K1000Outline else HairlineRule
    Row(
        modifier = modifier
            .height(48.dp)
            .specCell(bg = bg, border = border)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarkFocusButton("A", focusAMarked, onMarkA, Modifier.size(width = 40.dp, height = 40.dp))
        MarkFocusButton("B", focusBMarked, onMarkB, Modifier.size(width = 40.dp, height = 40.dp))
        PullExecuteButton(
            enabled = focusAMarked && focusBMarked,
            onClick = onRunPull,
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun MarkFocusButton(
    label: String,
    marked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(SpecCellRadius))
            .background(if (marked) ElevatedSurface else Color.Transparent)
            .border(1.dp, if (marked) K1000WarmAmber else HairlineRule, RoundedCornerShape(SpecCellRadius))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(label, color = if (marked) K1000WarmAmber else K1000MutedInk, size = 11, weight = FontWeight.Bold)
    }
}

@Composable
private fun PullExecuteButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(SpecCellRadius))
            .background(if (enabled) K1000SafelightRed else ElevatedSurface)
            .border(
                1.dp,
                if (enabled) K1000SafelightRed else HairlineRule,
                RoundedCornerShape(SpecCellRadius),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = "PULL",
            color = if (enabled) Color.White else TextFaint,
            size = 10,
            weight = FontWeight.Bold,
        )
    }
}

@Composable
private fun CameraStatusBannerHost(
    uiMessage: String?,
    engineState: com.cinemacamera.domain.EngineState,
    pendingCrash: com.cinemacamera.app.diagnostics.CrashRecord?,
    onDismissUiMessage: () -> Unit,
    onDismissCrash: () -> Unit,
    onRetry: () -> Unit,
    onReport: (errorMessage: String?, crash: com.cinemacamera.app.diagnostics.CrashRecord?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val bannerCrash = pendingCrash.takeIf {
        engineState.phase != EnginePhase.ERROR && uiMessage == null && it != null
    }
    TransientBanner(
        message = when {
            bannerCrash != null -> "Halide recovered from an unexpected close"
            else -> uiMessage ?: engineState.message
        },
        onDismiss = {
            if (bannerCrash != null) onDismissCrash() else onDismissUiMessage()
        },
        actionLabel = when {
            engineState.phase == EnginePhase.ERROR -> "RETRY"
            bannerCrash != null -> "REPORT"
            else -> null
        },
        onAction = {
            if (bannerCrash != null) onReport(null, bannerCrash) else onRetry()
        },
        secondaryActionLabel = when {
            engineState.phase == EnginePhase.ERROR -> "REPORT"
            bannerCrash != null -> "DISMISS"
            else -> null
        },
        onSecondaryAction = {
            if (engineState.phase == EnginePhase.ERROR) onReport(engineState.message, null) else if (bannerCrash != null) onDismissCrash()
        },
        modifier = modifier,
    )
}

@Composable
private fun TransientBanner(
    message: String?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .widthIn(max = 380.dp)
                .clip(RoundedCornerShape(SpecPillRadius))
                .background(K1000Obsidian.copy(alpha = 0.92f))
                .border(1.dp, K1000WarmAmber.copy(alpha = 0.80f), RoundedCornerShape(SpecPillRadius))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LabelText(
                text = message ?: "",
                color = K1000EngravedWhite,
                size = 12,
                maxLines = 2,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(K1000WarmAmber)
                        .clickable(onClick = onAction)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MonoText(actionLabel, color = K1000OnWarmAmber, size = 10, weight = FontWeight.Bold)
                }
            }
            if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CardSurface)
                        .border(1.dp, K1000Outline, RoundedCornerShape(6.dp))
                        .clickable(onClick = onSecondaryAction)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(secondaryActionLabel, color = K1000EngravedWhite, size = 10, weight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DismissibleTranslucentOverlay(
    onDismiss: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.16f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss,
            ),
        content = content,
    )
}

private fun BoxScope.sheetPlacementModifier(
    isLandscape: Boolean,
    portraitHeightFraction: Float,
    landscapeWidthFraction: Float,
): Modifier = if (isLandscape) {
    Modifier
        .align(Alignment.CenterEnd)
        .fillMaxHeight()
        .fillMaxWidth(landscapeWidthFraction)
} else {
    Modifier
        .align(Alignment.BottomCenter)
        .fillMaxWidth()
        .fillMaxHeight(portraitHeightFraction)
}

@Composable
private fun Modifier.consumeSheetTaps(): Modifier = clickable(
    indication = null,
    interactionSource = remember { MutableInteractionSource() },
    onClick = {},
)

@Composable
private fun SheetHostOverlay(
    activeSheet: ActiveSheet,
    isLandscape: Boolean,
    isCameraLive: Boolean,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
) {
    when (activeSheet) {
        ActiveSheet.NONE -> Unit
        ActiveSheet.FILM_SHELF -> FilmShelfSheet(
            viewModel = viewModel,
            isLandscape = isLandscape,
            isCameraLive = isCameraLive,
            onDismiss = onDismiss,
            modifier = Modifier.fillMaxSize(),
        )
        ActiveSheet.STUDIO_SETTINGS -> StudioSettingsSheet(
            viewModel = viewModel,
            isLandscape = isLandscape,
            onDismiss = onDismiss,
        )
        ActiveSheet.GALLERY -> GalleryScreen(
            viewModel = viewModel,
            onDismiss = onDismiss,
        )
    }
}

private fun loadThumbBitmap(
    context: android.content.Context,
    item: GalleryItem,
    maxDim: Int,
): Bitmap? = runCatching {
    val path = item.filePath
    val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    if (path != null && File(path).exists()) {
        BitmapFactory.decodeFile(path, optsBounds)
        val scale = maxOf(1, maxOf(optsBounds.outWidth, optsBounds.outHeight) / maxDim)
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = scale })
    } else if (item.uri.isNotBlank()) {
        val uri = android.net.Uri.parse(item.uri)
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, optsBounds)
        }
        val scale = maxOf(1, maxOf(optsBounds.outWidth, optsBounds.outHeight) / maxDim)
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = scale })
        }
    } else {
        null
    }
}.getOrNull()
