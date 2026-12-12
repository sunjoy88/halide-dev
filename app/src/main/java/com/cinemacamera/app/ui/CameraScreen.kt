package com.cinemacamera.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.diagnostics.IssueKind
import com.cinemacamera.camera.ExposureCompensationMapper
import com.cinemacamera.domain.AfPointStatus
import com.cinemacamera.domain.CaptureMode
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.EnginePhase
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.FocusPointState
import com.cinemacamera.domain.GalleryItem
import com.cinemacamera.domain.RollState
import com.cinemacamera.domain.SensorInfo
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

enum class ActiveSheet {
    NONE,
    FILM_SHELF,
    QUICK_CONTROLS,
    GALLERY,
    STUDIO_SETTINGS,
}

@Composable
fun CameraScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val engineState by viewModel.engine.state.collectAsState()
    val sensors by viewModel.engine.sensors.collectAsState()
    val settings by viewModel.engine.settings.collectAsState()
    val audioLevels by viewModel.engine.audioLevels.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()
    val scopeConfig by viewModel.scopeConfig.collectAsState()
    val waveform by viewModel.waveform.collectAsState()
    val rollState by viewModel.rollState.collectAsState()
    val galleryItems by viewModel.galleryItems.collectAsState()
    val filmFavorites by viewModel.filmFavorites.collectAsState()
    val recentFilmKeys by viewModel.recentFilmKeys.collectAsState()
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

    var activeSheet by remember { mutableStateOf(ActiveSheet.NONE) }
    var liveClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var zoomExpanded by remember { mutableStateOf(false) }
    var zoomDragging by remember { mutableStateOf(false) }
    var filmStripExpanded by remember { mutableStateOf(false) }

    val activeSensor = remember(sensors, settings.sensorId) {
        sensors.firstOrNull { it.id == settings.sensorId } ?: sensors.firstOrNull()
    }
    val latestGalleryItem = remember(galleryItems, rollState.blindDevelopMode) {
        galleryItems.firstOrNull { it.isDeveloped || !rollState.blindDevelopMode }
    }
    val darkroomThumb by produceState<Bitmap?>(
        initialValue = null,
        latestGalleryItem?.id,
        latestGalleryItem?.uri,
        latestGalleryItem?.filePath,
    ) {
        value = if (latestGalleryItem == null) null else withContext(Dispatchers.IO) {
            loadThumbBitmap(context, latestGalleryItem, 180)
        }
    }

    LaunchedEffect(isRecording, settings.captureMode) {
        if (isRecording || settings.captureMode == CaptureMode.VIDEO) {
            while (true) {
                liveClockMs = System.currentTimeMillis()
                delay(250L)
            }
        }
    }

    LaunchedEffect(settings.captureMode) {
        if (settings.captureMode == CaptureMode.VIDEO) {
            filmStripExpanded = false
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

    var flashActive by remember { mutableStateOf(false) }
    LaunchedEffect(lastPhotoFlashMs) {
        if (lastPhotoFlashMs > 0L) {
            flashActive = true
            delay(180L)
            flashActive = false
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

    BackHandler(enabled = feedbackDraft != null || activeSheet != ActiveSheet.NONE || filmStripExpanded || zoomExpanded) {
        when {
            feedbackDraft != null -> viewModel.dismissFeedbackSheet()
            activeSheet != ActiveSheet.NONE -> activeSheet = ActiveSheet.NONE
            filmStripExpanded -> filmStripExpanded = false
            zoomExpanded -> zoomExpanded = false
        }
    }

    val activeStock = remember(settings.filmStockKey) {
        viewModel.currentFilmStock() ?: viewModel.filmStocks.firstOrNull()
    }
    val quickStripStocks = remember(filmFavorites, recentFilmKeys, settings.filmStockKey) {
        val byKey = viewModel.filmStocks.associateBy { it.key }
        val pinned = (listOf(settings.filmStockKey) + filmFavorites.toList() + recentFilmKeys)
            .mapNotNull { byKey[it] }
            .distinctBy { it.key }
        val defaults = listOf("portra400", "cinestill800t", "trix400", "gold200", "velvia50", "e100")
            .mapNotNull { byKey[it] }
        (pinned + defaults + viewModel.filmStocks).distinctBy { it.key }.take(10)
    }

    val selectCaptureMode: (CaptureMode) -> Unit = { mode ->
        zoomExpanded = false
        viewModel.updateSettings { it.copy(captureMode = mode) }
    }
    val toggleQuickControls: () -> Unit = {
        filmStripExpanded = false
        zoomExpanded = false
        activeSheet = if (activeSheet == ActiveSheet.QUICK_CONTROLS) ActiveSheet.NONE else ActiveSheet.QUICK_CONTROLS
    }
    val toggleStudioSettings: () -> Unit = {
        filmStripExpanded = false
        zoomExpanded = false
        activeSheet = if (activeSheet == ActiveSheet.STUDIO_SETTINGS) ActiveSheet.NONE else ActiveSheet.STUDIO_SETTINGS
    }
    val handleShutterOrRecord: () -> Unit = {
        filmStripExpanded = false
        zoomExpanded = false
        if (settings.captureMode == CaptureMode.VIDEO) viewModel.toggleRecording() else viewModel.captureStillPhoto()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(ViewfinderGlass),
    ) {
        val isLandscape = maxWidth > maxHeight
        val isCine = settings.captureMode == CaptureMode.VIDEO
        val previewOpen = activeSheet != ActiveSheet.GALLERY
        val timecodeText = remember(liveClockMs, isRecording, settings.fps) {
            viewModel.currentTimecode().toString()
        }

        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    RangefinderTopDeck(
                        settings = settings,
                        activeSensor = activeSensor,
                        liveIso = liveExposure.iso,
                        activeSheet = activeSheet,
                        compact = true,
                        insetSides = WindowInsetsSides.Top + WindowInsetsSides.Start,
                        onIsoChange = { iso, commit -> viewModel.setIsoFromDial(iso, commit) },
                        onOpenQuickControls = toggleQuickControls,
                        onOpenStudio = toggleStudioSettings,
                    )

                    RangefinderViewfinderAperture(
                        viewModel = viewModel,
                        previewOpen = previewOpen,
                        settings = settings,
                        isCine = isCine,
                        isRecording = isRecording,
                        flashActive = flashActive,
                        focusState = focusState,
                        scopeConfigWaveform = scopeConfig.waveform,
                        waveform = waveform,
                        audioLevels = audioLevels,
                        focusAMarked = focusA != null,
                        focusBMarked = focusB != null,
                        filmStripExpanded = filmStripExpanded,
                        zoomExpanded = zoomExpanded,
                        activeSheet = activeSheet,
                        feedbackOpen = feedbackDraft != null,
                        quickStripStocks = quickStripStocks,
                        zoomTopology = zoomTopology,
                        uiZoomRatio = uiZoomRatio,
                        equivFocalMm = equivFocalMm,
                        uiMessage = uiMessage,
                        engineState = engineState,
                        pendingCrash = pendingCrash,
                        insetSides = WindowInsetsSides.Start,
                        isLandscape = true,
                        onDismissQuickDrawers = {
                            filmStripExpanded = false
                            zoomExpanded = false
                        },
                        onDismissBannerUi = { viewModel.uiMessage.value = null },
                        onDismissCrash = { viewModel.dismissPendingCrash() },
                        onRetryStream = { viewModel.retryCameraStream() },
                        onReportIssue = { err, crash -> viewModel.openFeedbackSheet(IssueKind.BUG_REPORT, err, crash) },
                        onOpenQuickControls = { activeSheet = ActiveSheet.QUICK_CONTROLS },
                        onOpenFilmShelf = {
                            filmStripExpanded = false
                            activeSheet = ActiveSheet.FILM_SHELF
                        },
                        onZoomDragState = { zoomDragging = it },
                        onZoomExpandedChange = { zoomExpanded = it },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GaugeWellBg)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Start)),
                    ) {
                        ViewfinderTelemetryBezel(
                            isCine = isCine,
                            isRecording = isRecording,
                            timecodeText = timecodeText,
                            settings = settings,
                            activeSensor = activeSensor,
                            liveExposure = liveExposure,
                            equivFocalMm = equivFocalMm,
                            rollState = rollState,
                        )
                    }
                }

                MachinedSeamDivider(vertical = true)

                LandscapeRangefinderGrip(
                    captureMode = settings.captureMode,
                    isCine = isCine,
                    isRecording = isRecording,
                    isCapturingPhoto = isCapturingPhoto,
                    settings = settings,
                    activeStock = activeStock,
                    filmStripExpanded = filmStripExpanded,
                    rollState = rollState,
                    darkroomThumb = darkroomThumb,
                    zoomTopology = zoomTopology,
                    uiZoomRatio = uiZoomRatio,
                    equivFocalMm = equivFocalMm,
                    onToggleFilmOrShelf = {
                        zoomExpanded = false
                        if (isCine) {
                            activeSheet = ActiveSheet.FILM_SHELF
                        } else {
                            filmStripExpanded = !filmStripExpanded
                        }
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
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                RangefinderTopDeck(
                    settings = settings,
                    activeSensor = activeSensor,
                    liveIso = liveExposure.iso,
                    activeSheet = activeSheet,
                    compact = false,
                    insetSides = WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                    onIsoChange = { iso, commit -> viewModel.setIsoFromDial(iso, commit) },
                    onOpenQuickControls = toggleQuickControls,
                    onOpenStudio = toggleStudioSettings,
                )

                RangefinderViewfinderAperture(
                    viewModel = viewModel,
                    previewOpen = previewOpen,
                    settings = settings,
                    isCine = isCine,
                    isRecording = isRecording,
                    flashActive = flashActive,
                    focusState = focusState,
                    scopeConfigWaveform = scopeConfig.waveform,
                    waveform = waveform,
                    audioLevels = audioLevels,
                    focusAMarked = focusA != null,
                    focusBMarked = focusB != null,
                    filmStripExpanded = filmStripExpanded,
                    zoomExpanded = zoomExpanded,
                    activeSheet = activeSheet,
                    feedbackOpen = feedbackDraft != null,
                    quickStripStocks = quickStripStocks,
                    zoomTopology = zoomTopology,
                    uiZoomRatio = uiZoomRatio,
                    equivFocalMm = equivFocalMm,
                    uiMessage = uiMessage,
                    engineState = engineState,
                    pendingCrash = pendingCrash,
                    insetSides = WindowInsetsSides.Horizontal,
                    isLandscape = false,
                    onDismissQuickDrawers = {
                        filmStripExpanded = false
                        zoomExpanded = false
                    },
                    onDismissBannerUi = { viewModel.uiMessage.value = null },
                    onDismissCrash = { viewModel.dismissPendingCrash() },
                    onRetryStream = { viewModel.retryCameraStream() },
                    onReportIssue = { err, crash -> viewModel.openFeedbackSheet(IssueKind.BUG_REPORT, err, crash) },
                    onOpenQuickControls = { activeSheet = ActiveSheet.QUICK_CONTROLS },
                    onOpenFilmShelf = {
                        filmStripExpanded = false
                        activeSheet = ActiveSheet.FILM_SHELF
                    },
                    onZoomDragState = { zoomDragging = it },
                    onZoomExpandedChange = { zoomExpanded = it },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )

                ViewfinderTelemetryBezel(
                    isCine = isCine,
                    isRecording = isRecording,
                    timecodeText = timecodeText,
                    settings = settings,
                    activeSensor = activeSensor,
                    liveExposure = liveExposure,
                    equivFocalMm = equivFocalMm,
                    rollState = rollState,
                )

                PortraitRangefinderChassis(
                    captureMode = settings.captureMode,
                    isCine = isCine,
                    isRecording = isRecording,
                    isCapturingPhoto = isCapturingPhoto,
                    settings = settings,
                    activeStock = activeStock,
                    filmStripExpanded = filmStripExpanded,
                    rollState = rollState,
                    darkroomThumb = darkroomThumb,
                    zoomTopology = zoomTopology,
                    uiZoomRatio = uiZoomRatio,
                    equivFocalMm = equivFocalMm,
                    onToggleFilmOrShelf = {
                        zoomExpanded = false
                        if (isCine) {
                            activeSheet = ActiveSheet.FILM_SHELF
                        } else {
                            filmStripExpanded = !filmStripExpanded
                        }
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

        SheetHostOverlay(
            activeSheet = activeSheet,
            isLandscape = isLandscape,
            viewModel = viewModel,
            onDismiss = { activeSheet = ActiveSheet.NONE },
        )

        feedbackDraft?.let { draft ->
            DismissibleTranslucentOverlay(onDismiss = { viewModel.dismissFeedbackSheet() }) {
                FeedbackSheet(
                    draft = draft,
                    viewModel = viewModel,
                    isLandscape = isLandscape,
                    onDismiss = { viewModel.dismissFeedbackSheet() },
                    modifier = sheetPlacementModifier(isLandscape, portraitHeightFraction = 0.76f, landscapeWidthFraction = 0.56f)
                        .consumeSheetTaps(),
                )
            }
        }

        ShutterSplashOverlay(
            visible = !splashCompleted,
            onFinished = { viewModel.markSplashCompleted() },
        )
    }
}

@Composable
private fun RangefinderTopDeck(
    settings: CaptureSettings,
    activeSensor: SensorInfo?,
    liveIso: Int,
    activeSheet: ActiveSheet,
    compact: Boolean,
    insetSides: WindowInsetsSides,
    onIsoChange: (iso: Int?, commit: Boolean) -> Unit,
    onOpenQuickControls: () -> Unit,
    onOpenStudio: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(AnodizedDeckTop, Color(0xFF17181B))))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 48.dp else 54.dp)
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopDeckBrassButton(
                icon = MFilmIcons.Sliders,
                contentDescription = "Optics, Exposure & Scopes",
                active = activeSheet == ActiveSheet.QUICK_CONTROLS,
                onClick = onOpenQuickControls,
            )

            BrassIsoRulerDial(
                isAuto = settings.exposure.auto,
                manualIso = settings.exposure.iso,
                liveIso = liveIso,
                isoMin = activeSensor?.isoMin ?: 50,
                isoMax = activeSensor?.isoMax ?: 3200,
                onIsoChange = onIsoChange,
                height = if (compact) 38.dp else 44.dp,
                modifier = Modifier.width(if (compact) 178.dp else 196.dp),
            )

            TopDeckBrassButton(
                icon = MFilmIcons.Settings,
                contentDescription = "Roll, Hardware & Settings",
                active = activeSheet == ActiveSheet.STUDIO_SETTINGS,
                onClick = onOpenStudio,
            )
        }
        MachinedSeamDivider()
    }
}

@Composable
private fun TopDeckBrassButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(SpecPillRadius))
            .background(if (active) Color(0x33D4AC63) else Color.Transparent)
            .border(
                width = if (active) 1.dp else 0.dp,
                color = if (active) BrassMid.copy(alpha = 0.7f) else Color.Transparent,
                shape = RoundedCornerShape(SpecPillRadius),
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) BrassHighlight else BrassMid,
            modifier = Modifier.size(23.dp),
        )
    }
}

@Composable
private fun RangefinderViewfinderAperture(
    viewModel: MainViewModel,
    previewOpen: Boolean,
    settings: CaptureSettings,
    isCine: Boolean,
    isRecording: Boolean,
    flashActive: Boolean,
    focusState: FocusPointState,
    scopeConfigWaveform: Boolean,
    waveform: com.cinemacamera.domain.WaveformData?,
    audioLevels: FloatArray,
    focusAMarked: Boolean,
    focusBMarked: Boolean,
    filmStripExpanded: Boolean,
    zoomExpanded: Boolean,
    activeSheet: ActiveSheet,
    feedbackOpen: Boolean,
    quickStripStocks: List<FilmStock>,
    zoomTopology: com.cinemacamera.app.OpticalZoomMapper.ZoomTopology,
    uiZoomRatio: Float,
    equivFocalMm: Int,
    uiMessage: String?,
    engineState: com.cinemacamera.domain.EngineState,
    pendingCrash: com.cinemacamera.app.diagnostics.CrashRecord?,
    insetSides: WindowInsetsSides,
    isLandscape: Boolean,
    onDismissQuickDrawers: () -> Unit,
    onDismissBannerUi: () -> Unit,
    onDismissCrash: () -> Unit,
    onRetryStream: () -> Unit,
    onReportIssue: (String?, com.cinemacamera.app.diagnostics.CrashRecord?) -> Unit,
    onOpenQuickControls: () -> Unit,
    onOpenFilmShelf: () -> Unit,
    onZoomDragState: (Boolean) -> Unit,
    onZoomExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.background(ViewfinderGlass)) {
        if (previewOpen) {
            ViewfinderPreviewLayer(
                viewModel = viewModel,
                guideAspect = settings.guideAspect,
                flashActive = flashActive,
                isRecording = isRecording,
                focusState = focusState,
                evBias = settings.filmPushEv,
                onTapFocus = { nx, ny, w, h, lock ->
                    viewModel.tapToFocus(nx, ny, w, h, lock)
                },
            )
        }

        if (activeSheet == ActiveSheet.NONE && !feedbackOpen && (filmStripExpanded || zoomExpanded)) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onDismissQuickDrawers,
                    ),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides)),
        ) {
            // Top-End optical monitoring scopes: hidden in STILL unless enabled via Sliders; active in CINE.
            val scopeModifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = 10.dp)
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
                            onClick = onOpenQuickControls,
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
                            onClick = onOpenQuickControls,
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

            if (focusState.locked) {
                AfLockBadge(
                    focusDiopters = focusState.focusDiopters,
                    onUnlock = { viewModel.unlockFocus() },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp),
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
                    .padding(top = if (focusState.locked) 46.dp else 10.dp),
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
                        .padding(end = 10.dp, bottom = 10.dp)
                        .widthIn(min = 152.dp, max = 212.dp),
                )
            }

            // Translucent floating Quick Film Strip drawer OR Vernier Zoom Strip
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AnimatedVisibility(
                    visible = !isCine && filmStripExpanded,
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeckFill)
                            .border(1.dp, BrassDim.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                    ) {
                        QuickFilmStrip(
                            stocks = quickStripStocks,
                            activeStockKey = settings.filmStockKey,
                            isFilmPipeline = settings.colorPipelineMode == ColorPipelineMode.FILM_STOCK,
                            previewLoader = { viewModel.loadFilmPreviewBitmap(it) },
                            onSelectStock = { viewModel.selectFilmStock(it.key) },
                            onOpenAll = onOpenFilmShelf,
                        )
                    }
                }

                AnimatedVisibility(
                    visible = zoomExpanded,
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DeckFill)
                            .border(1.dp, BrassDim.copy(alpha = 0.72f), RoundedCornerShape(10.dp))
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
            }
        }
    }
}

@Composable
private fun PortraitRangefinderChassis(
    captureMode: CaptureMode,
    isCine: Boolean,
    isRecording: Boolean,
    isCapturingPhoto: Boolean,
    settings: CaptureSettings,
    activeStock: FilmStock?,
    filmStripExpanded: Boolean,
    rollState: RollState,
    darkroomThumb: Bitmap?,
    zoomTopology: com.cinemacamera.app.OpticalZoomMapper.ZoomTopology,
    uiZoomRatio: Float,
    equivFocalMm: Int,
    onToggleFilmOrShelf: () -> Unit,
    onZoomDrag: (Float) -> Unit,
    onZoomCommit: (Float) -> Unit,
    onSelectOpticalStop: (com.cinemacamera.app.OpticalZoomMapper.OpticalStop) -> Unit,
    onExpandVernier: (Boolean) -> Unit,
    onShutterOrRecord: () -> Unit,
    onModeSelect: (CaptureMode) -> Unit,
    onOpenGallery: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(AnodizedDeckMid, AnodizedDeckLow)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(174.dp),
        ) {
            val shutterSize = if (maxWidth < 368.dp) 74.dp else 80.dp
            val sideSpace = ((maxWidth - shutterSize) * 0.5f - 18.dp).coerceAtLeast(100.dp)
            val canisterW = 92.dp.coerceAtMost(sideSpace)
            val focalW = sideSpace.coerceIn(112.dp, 138.dp)
            val seamY = 92.dp
            val shutterTop = seamY - shutterSize * 0.5f

            // Tier 1 / Tier 2 lower chassis deck separator
            MachinedSeamDivider(
                modifier = Modifier.padding(top = seamY),
            )

            // Tier 1 Left: 35mm FILM canister slot
            FilmCanisterButton(
                settings = settings,
                activeStock = activeStock,
                rollState = rollState,
                expanded = filmStripExpanded,
                onClick = onToggleFilmOrShelf,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 16.dp, top = 8.dp)
                    .size(width = canisterW, height = 78.dp),
            )

            // Tier 1 Right: Mechanical focal-length selector (Real Device Lenses)
            FocalTrackWindow(
                topology = zoomTopology,
                currentZoom = uiZoomRatio,
                equivFocalMm = equivFocalMm,
                onZoomDrag = onZoomDrag,
                onZoomCommit = onZoomCommit,
                onSelectOpticalStop = onSelectOpticalStop,
                onExpandVernier = onExpandVernier,
                windowHeight = 38.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 14.dp, top = 21.dp)
                    .width(focalW),
            )

            // Tier 2 Left: STILL / CINE mechanical rocker
            MechanicalModeToggle(
                captureMode = captureMode,
                isRecording = isRecording,
                onSelect = onModeSelect,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 14.dp),
            )

            // Tier 2 Right: 35mm DARKROOM slide frame
            DarkroomSlideThumb(
                thumbBitmap = darkroomThumb,
                rollState = rollState,
                onClick = onOpenGallery,
                width = 74.dp,
                height = 54.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp),
            )

            // Center Knurled Shutter / CINE Record Plunger straddling the horizontal seam
            KnurledShutterButton(
                isCine = isCine,
                isRecording = isRecording,
                busy = isCapturingPhoto,
                onClick = onShutterOrRecord,
                buttonSize = shutterSize,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = shutterTop),
            )
        }
    }
}

@Composable
private fun LandscapeRangefinderGrip(
    captureMode: CaptureMode,
    isCine: Boolean,
    isRecording: Boolean,
    isCapturingPhoto: Boolean,
    settings: CaptureSettings,
    activeStock: FilmStock?,
    filmStripExpanded: Boolean,
    rollState: RollState,
    darkroomThumb: Bitmap?,
    zoomTopology: com.cinemacamera.app.OpticalZoomMapper.ZoomTopology,
    uiZoomRatio: Float,
    equivFocalMm: Int,
    onToggleFilmOrShelf: () -> Unit,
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
            .background(Brush.verticalGradient(listOf(AnodizedDeckMid, AnodizedDeckLow)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Top + WindowInsetsSides.Bottom)),
    ) {
        val compactH = maxHeight < 365.dp
        val canisterH = if (compactH) 68.dp else 74.dp
        val shutterSize = if (compactH) 62.dp else 68.dp
        val darkroomH = if (compactH) 46.dp else 52.dp

        Column(
            modifier = Modifier
                .width(128.dp)
                .fillMaxHeight()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            FilmCanisterButton(
                settings = settings,
                activeStock = activeStock,
                rollState = rollState,
                expanded = filmStripExpanded,
                onClick = onToggleFilmOrShelf,
                modifier = Modifier.size(width = 86.dp, height = canisterH),
            )

            MachinedSeamDivider()

            FocalTrackWindow(
                topology = zoomTopology,
                currentZoom = uiZoomRatio,
                equivFocalMm = equivFocalMm,
                onZoomDrag = onZoomDrag,
                onZoomCommit = onZoomCommit,
                onSelectOpticalStop = onSelectOpticalStop,
                onExpandVernier = onExpandVernier,
                windowHeight = 34.dp,
                modifier = Modifier.fillMaxWidth(),
            )

            MachinedSeamDivider()

            KnurledShutterButton(
                isCine = isCine,
                isRecording = isRecording,
                busy = isCapturingPhoto,
                onClick = onShutterOrRecord,
                buttonSize = shutterSize,
            )

            MachinedSeamDivider()

            MechanicalModeToggle(
                captureMode = captureMode,
                isRecording = isRecording,
                onSelect = onModeSelect,
            )

            DarkroomSlideThumb(
                thumbBitmap = darkroomThumb,
                rollState = rollState,
                onClick = onOpenGallery,
                width = 76.dp,
                height = darkroomH,
            )
        }
    }
}

@Composable
private fun ViewfinderPreviewLayer(
    viewModel: MainViewModel,
    guideAspect: Float,
    flashActive: Boolean,
    isRecording: Boolean,
    focusState: FocusPointState,
    evBias: Float,
    onTapFocus: (Float, Float, Int, Int, Boolean) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var surfaceSize by remember { mutableStateOf(IntSize.Zero) }
    var evDragging by remember { mutableStateOf(false) }
    var evDragOverlayVisible by remember { mutableStateOf(false) }
    var dragEvAccumulator by remember { mutableFloatStateOf(evBias) }
    val currentEvUpdated by rememberUpdatedState(evBias)
    val evDragSpanPx = with(density) { 210.dp.toPx() }

    LaunchedEffect(evDragging, evDragOverlayVisible, focusState.status) {
        if (!evDragging && evDragOverlayVisible && focusState.status == AfPointStatus.CONTINUOUS) {
            delay(2400L)
            evDragOverlayVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { surfaceSize = it }
            .pointerInput(surfaceSize) {
                detectTapGestures(
                    onTap = { pos ->
                        if (surfaceSize.width > 0 && surfaceSize.height > 0) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            evDragOverlayVisible = true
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
                            evDragOverlayVisible = true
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
                        evDragOverlayVisible = true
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
            },
    ) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            viewModel.onPreviewSurfaceAvailable(holder.surface)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            viewModel.onPreviewSurfaceAvailable(holder.surface)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            viewModel.onPreviewSurfaceDestroyed()
                        }
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        FramingGuideOverlay(
            guideAspect = guideAspect,
            modifier = Modifier.fillMaxSize(),
        )

        TapFocusReticleOverlay(
            focusState = focusState,
            evBias = evBias,
            evDragging = evDragging,
            showEvRail = evDragging || evDragOverlayVisible || focusState.status != AfPointStatus.CONTINUOUS,
            surfaceSize = surfaceSize,
        )

        val flashAlpha by animateFloatAsState(
            targetValue = if (flashActive) 0.85f else 0f,
            animationSpec = tween(durationMillis = 120),
            label = "shutterFlash",
        )
        if (flashAlpha > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(flashAlpha)
                    .border(3.dp, InkEngraved),
            )
        }

        if (isRecording) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, RecSignalRed.copy(alpha = 0.72f)),
            )
        }
    }
}

/**
 * Circular split-rangefinder optical reticle with Vivo-style vertical Sun EV compensation track.
 */
@Composable
private fun TapFocusReticleOverlay(
    focusState: FocusPointState,
    evBias: Float,
    evDragging: Boolean,
    showEvRail: Boolean,
    surfaceSize: IntSize,
) {
    if (surfaceSize.width <= 0 || surfaceSize.height <= 0) return

    val atRest = focusState.status == AfPointStatus.CONTINUOUS && !evDragging && !showEvRail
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

    val reticleSizeDp = 76.dp
    val density = LocalDensity.current
    val reticlePx = with(density) { reticleSizeDp.toPx() }
    val halfPx = reticlePx * 0.5f
    val cx = (animNormX * surfaceSize.width).coerceIn(halfPx, (surfaceSize.width - halfPx).coerceAtLeast(halfPx))
    val cy = (animNormY * surfaceSize.height).coerceIn(halfPx, (surfaceSize.height - halfPx).coerceAtLeast(halfPx))

    val pulseScale by animateFloatAsState(
        targetValue = when (focusState.status) {
            AfPointStatus.SEARCHING -> 1.14f
            AfPointStatus.LOCKED -> 0.94f
            else -> 1.0f
        },
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "focusReticleScale",
    )

    val strokeColor = when (focusState.status) {
        AfPointStatus.LOCKED -> BrassHighlight
        AfPointStatus.FOCUSED -> LiveGreen
        AfPointStatus.FAILED -> RecSignalRed
        AfPointStatus.SEARCHING -> BrassHighlight
        AfPointStatus.CONTINUOUS -> if (atRest) InkEngraved.copy(alpha = 0.72f) else BrassHighlight
    }

    val placeRailOnLeft = cx > surfaceSize.width * 0.78f
    val railWidthPx = with(density) { 46.dp.toPx() }
    val trackHeightDp = 104.dp
    val trackHeightPx = with(density) { trackHeightDp.toPx() }
    val evNorm = ((evBias - ExposureCompensationMapper.MIN_EV) /
        (ExposureCompensationMapper.MAX_EV - ExposureCompensationMapper.MIN_EV)).coerceIn(0f, 1f)

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.offset {
                IntOffset(
                    x = (cx - halfPx).toInt(),
                    y = (cy - halfPx).toInt(),
                )
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Canvas(
                modifier = Modifier
                    .size(reticleSizeDp)
                    .scale(pulseScale),
            ) {
                val r = size.minDimension * 0.44f
                val midX = size.width * 0.5f
                val midY = size.height * 0.5f
                val ringStroke = 1.4.dp.toPx()
                val tickIn = 5.dp.toPx()
                val tickOut = 5.dp.toPx()
                val crossArm = 7.dp.toPx()

                // Circular rangefinder ring
                drawCircle(
                    color = strokeColor,
                    radius = r,
                    center = Offset(midX, midY),
                    style = Stroke(width = ringStroke),
                )
                // 4 cardinal compass rangefinder ticks
                drawLine(strokeColor, Offset(midX, midY - r - tickOut), Offset(midX, midY - r + tickIn), strokeWidth = ringStroke, cap = StrokeCap.Round)
                drawLine(strokeColor, Offset(midX, midY + r - tickIn), Offset(midX, midY + r + tickOut), strokeWidth = ringStroke, cap = StrokeCap.Round)
                drawLine(strokeColor, Offset(midX - r - tickOut, midY), Offset(midX - r + tickIn, midY), strokeWidth = ringStroke, cap = StrokeCap.Round)
                drawLine(strokeColor, Offset(midX + r - tickIn, midY), Offset(midX + r + tickOut, midY), strokeWidth = ringStroke, cap = StrokeCap.Round)
                // Split center optical crosshair
                drawLine(strokeColor, Offset(midX - crossArm, midY), Offset(midX + crossArm, midY), strokeWidth = ringStroke)
                drawLine(strokeColor, Offset(midX, midY - crossArm), Offset(midX, midY + crossArm), strokeWidth = ringStroke)
                if (focusState.status == AfPointStatus.LOCKED) {
                    drawCircle(color = BrassHighlight, radius = 2.5.dp.toPx(), center = Offset(midX, midY))
                }
            }

            val tag = when (focusState.status) {
                AfPointStatus.LOCKED -> "AF LOCK"
                AfPointStatus.FOCUSED -> "AF"
                AfPointStatus.SEARCHING -> "..."
                AfPointStatus.FAILED -> "AF"
                AfPointStatus.CONTINUOUS -> if (evDragging) "EV" else ""
            }
            if (tag.isNotEmpty()) {
                Spacer(modifier = Modifier.height(3.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(GaugeWellBg.copy(alpha = 0.85f))
                        .border(0.75.dp, strokeColor.copy(alpha = 0.8f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    if (focusState.status == AfPointStatus.LOCKED) {
                        Icon(
                            imageVector = MFilmIcons.Lock,
                            contentDescription = null,
                            tint = strokeColor,
                            modifier = Modifier.size(10.dp),
                        )
                    }
                    MonoText(tag, color = strokeColor, size = 9, weight = FontWeight.Bold)
                }
            }
        }

        if (showEvRail) {
            val railOffsetX = if (placeRailOnLeft) {
                (cx - halfPx - railWidthPx - with(density) { 8.dp.toPx() }).coerceAtLeast(with(density) { 8.dp.toPx() })
            } else {
                (cx + halfPx + with(density) { 8.dp.toPx() }).coerceAtMost((surfaceSize.width - railWidthPx).coerceAtLeast(0f))
            }
            val topPadPx = with(density) { 12.dp.toPx() }
            val railOffsetY = (cy - trackHeightPx * 0.5f)
                .coerceIn(topPadPx, (surfaceSize.height - trackHeightPx - with(density) { 28.dp.toPx() }).coerceAtLeast(topPadPx))

            Column(
                modifier = Modifier.offset {
                    IntOffset(x = railOffsetX.toInt(), y = railOffsetY.toInt())
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(24.dp)
                        .height(trackHeightDp),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val centerX = size.width * 0.5f
                        val padV = 10.dp.toPx()
                        val usableH = (size.height - padV * 2f).coerceAtLeast(1f)
                        val sunY = padV + (1f - evNorm) * usableH
                        val midY = padV + usableH * 0.5f
                        drawLine(
                            color = InkEngraved.copy(alpha = if (evDragging) 0.58f else 0.34f),
                            start = Offset(centerX, padV),
                            end = Offset(centerX, (sunY - 12.dp.toPx()).coerceAtLeast(padV)),
                            strokeWidth = 1.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = BrassHighlight.copy(alpha = if (evDragging) 0.92f else 0.68f),
                            start = Offset(centerX, (sunY + 12.dp.toPx()).coerceAtMost(size.height - padV)),
                            end = Offset(centerX, size.height - padV),
                            strokeWidth = 1.5.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                        drawCircle(
                            color = BrassMid.copy(alpha = 0.72f),
                            radius = 2.dp.toPx(),
                            center = Offset(centerX, midY),
                        )
                    }

                    val sunIconY = with(density) {
                        val padV = 10.dp.toPx()
                        val usableH = (trackHeightPx - padV * 2f).coerceAtLeast(1f)
                        padV + (1f - evNorm) * usableH - 10.dp.toPx()
                    }
                    Icon(
                        imageVector = MFilmIcons.Sun,
                        contentDescription = "Exposure Compensation",
                        tint = BrassHighlight,
                        modifier = Modifier
                            .offset { IntOffset(0, sunIconY.toInt()) }
                            .size(20.dp),
                    )
                }

                if (evDragging || kotlin.math.abs(evBias) > 0.04f) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(GaugeWellBg.copy(alpha = 0.88f))
                            .border(0.75.dp, BrassMid.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        MonoText(
                            text = String.format(Locale.US, "%+.1f EV", evBias),
                            color = BrassHighlight,
                            size = 9,
                            weight = FontWeight.Bold,
                        )
                    }
                }
            }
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
            .background(GaugeWellBg.copy(alpha = 0.88f))
            .border(1.dp, BrassMid.copy(alpha = 0.85f), RoundedCornerShape(SpecPillRadius))
            .clickable(onClick = onUnlock)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = MFilmIcons.Lock,
            contentDescription = "Focus Locked — tap to unlock",
            tint = BrassHighlight,
            modifier = Modifier.size(12.dp),
        )
        MonoText(label, color = BrassHighlight, size = 10, weight = FontWeight.Bold)
        MonoText("UNLOCK", color = InkMuted, size = 9, weight = FontWeight.Medium)
    }
}

@Composable
private fun QuickFilmStrip(
    stocks: List<FilmStock>,
    activeStockKey: String,
    isFilmPipeline: Boolean,
    previewLoader: suspend (FilmStock) -> Bitmap?,
    onSelectStock: (FilmStock) -> Unit,
    onOpenAll: () -> Unit,
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(end = 4.dp),
    ) {
        items(stocks, key = { it.key }) { stock ->
            val selected = isFilmPipeline && stock.key == activeStockKey
            val bg = parseHexColor(stock.badge.bgHex, CardSurface)
            val accent = parseHexColor(stock.badge.accentHex, BrassMid)
            val fg = contrastForegroundFor(bg)
            val shape = RoundedCornerShape(SpecCellRadius)
            val previewBmp by produceState<Bitmap?>(initialValue = null, key1 = stock.key) {
                value = previewLoader(stock)
            }

            Column(
                modifier = Modifier
                    .width(80.dp)
                    .clip(shape)
                    .background(if (selected) bg else CardSurface)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) BrassHighlight else GaugeWellEdge,
                        shape = shape,
                    )
                    .clickable { onSelectStock(stock) },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(if (selected) accent else GaugeWellEdge),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .background(bg.copy(alpha = 0.45f)),
                ) {
                    previewBmp?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "${stock.name} preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Column(modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)) {
                    FilmTitleText(
                        text = stock.name.uppercase(),
                        color = if (selected) fg else InkEngraved,
                        size = 10,
                        weight = FontWeight.Bold,
                    )
                    MonoText(
                        text = "ISO ${stock.boxIso}",
                        color = if (selected) fg.copy(alpha = 0.85f) else TextFaint,
                        size = 9,
                    )
                }
            }
        }

        item {
            val shape = RoundedCornerShape(SpecCellRadius)
            Row(
                modifier = Modifier
                    .defaultMinSize(minWidth = 58.dp, minHeight = 78.dp)
                    .clip(shape)
                    .background(ElevatedSurface)
                    .border(1.dp, BrassMid.copy(alpha = 0.72f), shape)
                    .clickable(onClick = onOpenAll)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = MFilmIcons.FilmRoll,
                    contentDescription = "All 69 Film Stocks",
                    tint = BrassHighlight,
                    modifier = Modifier.size(16.dp),
                )
                MonoText("69", color = BrassHighlight, size = 11, weight = FontWeight.Bold)
            }
        }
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
    val border = if (translucent) BrassDim.copy(alpha = 0.65f) else HairlineRule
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
            .border(1.dp, if (marked) BrassMid else HairlineRule, RoundedCornerShape(SpecCellRadius))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(label, color = if (marked) BrassHighlight else InkMuted, size = 11, weight = FontWeight.Bold)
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
            .background(if (enabled) ShutterCrimson else ElevatedSurface)
            .border(
                1.dp,
                if (enabled) RecSignalRed else HairlineRule,
                RoundedCornerShape(SpecCellRadius),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = "PULL",
            color = if (enabled) InkEngraved else TextFaint,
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
                .background(AnodizedDeckMid.copy(alpha = 0.92f))
                .border(1.dp, BrassMid.copy(alpha = 0.78f), RoundedCornerShape(SpecPillRadius))
                .clickable(onClick = onDismiss)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LabelText(
                text = message ?: "",
                color = InkEngraved,
                size = 12,
                maxLines = 2,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!actionLabel.isNullOrBlank() && onAction != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(BrassMid)
                        .clickable(onClick = onAction)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MonoText(actionLabel, color = Color.Black, size = 10, weight = FontWeight.Bold)
                }
            }
            if (!secondaryActionLabel.isNullOrBlank() && onSecondaryAction != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CardSurface)
                        .border(1.dp, GaugeWellEdge, RoundedCornerShape(6.dp))
                        .clickable(onClick = onSecondaryAction)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MonoText(secondaryActionLabel, color = InkEngraved, size = 10, weight = FontWeight.Bold)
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
            .background(Color.Black.copy(alpha = 0.14f))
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
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
) {
    when (activeSheet) {
        ActiveSheet.NONE -> Unit
        ActiveSheet.FILM_SHELF -> DismissibleTranslucentOverlay(onDismiss = onDismiss) {
            FilmShelfSheet(
                viewModel = viewModel,
                isLandscape = isLandscape,
                onDismiss = onDismiss,
                modifier = sheetPlacementModifier(isLandscape, portraitHeightFraction = 0.56f, landscapeWidthFraction = 0.54f)
                    .consumeSheetTaps(),
            )
        }
        ActiveSheet.QUICK_CONTROLS -> DismissibleTranslucentOverlay(onDismiss = onDismiss) {
            QuickControlsSheet(
                viewModel = viewModel,
                isLandscape = isLandscape,
                onDismiss = onDismiss,
                modifier = sheetPlacementModifier(isLandscape, portraitHeightFraction = 0.56f, landscapeWidthFraction = 0.48f)
                    .consumeSheetTaps(),
            )
        }
        ActiveSheet.STUDIO_SETTINGS -> DismissibleTranslucentOverlay(onDismiss = onDismiss) {
            StudioSettingsSheet(
                viewModel = viewModel,
                isLandscape = isLandscape,
                onDismiss = onDismiss,
                modifier = sheetPlacementModifier(isLandscape, portraitHeightFraction = 0.72f, landscapeWidthFraction = 0.56f)
                    .consumeSheetTaps(),
            )
        }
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
