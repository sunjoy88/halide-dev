package com.cinemacamera.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinemacamera.app.DateStampFormatter
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.OpticalZoomMapper
import com.cinemacamera.app.QuartzDateStampRenderer
import com.cinemacamera.app.WatermarkPhotoMetadata
import com.cinemacamera.app.WatermarkRenderer
import com.cinemacamera.app.diagnostics.IssueKind
import com.cinemacamera.domain.DateStampFormat
import com.cinemacamera.domain.WatermarkTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class StudioTab(val label: String) {
    CAMERA("CAMERA"),
    FILM_ROLL("ROLL"),
    VIDEO_LOG("VIDEO HW"),
    MORE("MORE"),
}

private enum class MoreSubTab(val label: String) {
    MOVES("AUTOMATION"),
    ABOUT("FEEDBACK & ABOUT"),
}

/**
 * Unified Settings Sheet consolidating camera hardware, focus & scopes, quartz LED date stamp,
 * Light/Dark photo watermark, analog roll darkroom, video hardware calibration, automation,
 * and diagnostics/about into a single top-bar menu.
 *
 * Controls already present on the top bezel expandable strips (Aspect Ratio, Flash, EV Push/Pull,
 * WB Warmth, Noise Reduction, and Auto Exposure toggle) are intentionally excluded here to avoid
 * any duplication.
 */
@Composable
fun StudioSettingsSheet(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
) {
    val context = LocalContext.current
    val settings by viewModel.engine.settings.collectAsState()
    val sensors by viewModel.engine.sensors.collectAsState()
    val engineState by viewModel.engine.state.collectAsState()
    val scopeConfig by viewModel.scopeConfig.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()
    val rollState by viewModel.rollState.collectAsState()
    val galleryItems by viewModel.galleryItems.collectAsState()
    val remotePin by viewModel.remotePin.collectAsState()

    var activeTab by remember { mutableStateOf(StudioTab.CAMERA) }
    var moreSubTab by remember { mutableStateOf(MoreSubTab.MOVES) }

    val currentSensor = sensors.firstOrNull { it.id == settings.sensorId } ?: sensors.firstOrNull()
    val isRaw = engineState.isRawActive && (currentSensor?.supportsRaw != false)
    val pendingCount = remember(galleryItems) { galleryItems.count { !it.isVideo && !it.isDeveloped } }
    val creditsText = remember {
        runCatching {
            context.assets.open("THIRD_PARTY.md").bufferedReader().use { it.readText() }
        }.getOrDefault("Halide Camera — OpenLumen & Third-Party Emulations")
    }

    val shape = if (isLandscape) {
        RoundedCornerShape(topStart = SheetTopRadius, bottomStart = SheetTopRadius)
    } else {
        RoundedCornerShape(topStart = SheetTopRadius, topEnd = SheetTopRadius)
    }
    val insetSides = if (isLandscape) {
        WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom
    } else {
        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(DeckFill)
            .border(1.dp, DeckBorder, shape)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "CAMERA & STUDIO SETTINGS",
                color = BrassHighlight,
                size = 12,
                weight = FontWeight.Bold,
            )
            IconSquareButton(
                icon = MFilmIcons.Close,
                contentDescription = "Close Settings",
                onClick = onDismiss,
                size = 48.dp,
            )
        }

        MachinedSeamDivider(modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MicroTab(
                icon = MFilmIcons.Optics,
                label = StudioTab.CAMERA.label,
                selected = activeTab == StudioTab.CAMERA,
                onClick = { activeTab = StudioTab.CAMERA },
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.FilmRoll,
                label = StudioTab.FILM_ROLL.label,
                selected = activeTab == StudioTab.FILM_ROLL,
                onClick = { activeTab = StudioTab.FILM_ROLL },
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.CineCamera,
                label = StudioTab.VIDEO_LOG.label,
                selected = activeTab == StudioTab.VIDEO_LOG,
                onClick = { activeTab = StudioTab.VIDEO_LOG },
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.Layers,
                label = StudioTab.MORE.label,
                selected = activeTab == StudioTab.MORE,
                onClick = { activeTab = StudioTab.MORE },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        when (activeTab) {
            StudioTab.CAMERA -> Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionLabel("Camera Sensors & 35mm Equivalent")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(sensors, key = { it.id }) { s ->
                        val eq = OpticalZoomMapper.equiv35mmFocalMm(s).roundToInt()
                        val eqSuffix = if (eq > 0) " (${eq}mm)" else ""
                        val stdSuffix = if (s.supportsRaw) "" else " · STD"
                        Chip(
                            text = "${s.facing.take(1)}${s.id}$eqSuffix$stdSuffix",
                            selected = s.id == settings.sensorId,
                            onClick = {
                                if (!isRecording) viewModel.selectSensor(s.id)
                            },
                        )
                    }
                }

                SwitchRow(
                    label = "Save RAW (.DNG) alongside film JPEG",
                    checked = settings.saveDngWithPhoto && isRaw,
                    enabled = isRaw,
                    subtitle = if (!isRaw) "RAW sensor required" else null,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(saveDngWithPhoto = on) } },
                )

                if (!settings.exposure.auto) {
                    SectionLabel("Fine Manual Exposure")
                    val isoMin = (currentSensor?.isoMin ?: 100).toFloat()
                    val isoMax = (currentSensor?.isoMax ?: 3200).toFloat()
                    TactileRulerSlider(
                        label = "ISO Sensitivity",
                        valueText = "${settings.exposure.iso}",
                        value = settings.exposure.iso.toFloat().coerceIn(isoMin, isoMax),
                        onValueChange = { v ->
                            val iso = ((v / 25f).roundToInt() * 25).coerceIn(isoMin.toInt(), isoMax.toInt())
                            viewModel.updateSettings { it.copy(exposure = it.exposure.copy(iso = iso)) }
                        },
                        valueRange = isoMin..isoMax,
                    )

                    val angleChoices = listOf(45f, 90f, 180f, 360f)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        angleChoices.forEach { ang ->
                            Chip(
                                text = "${ang.toInt()}°",
                                selected = settings.exposure.shutterNs == 0L && abs(settings.exposure.shutterAngle - ang) < 1f,
                                onClick = {
                                    viewModel.updateSettings {
                                        it.copy(exposure = it.exposure.copy(shutterNs = 0L, shutterAngle = ang))
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                SectionLabel("Focus & Precision Scopes")
                val af = settings.focusDiopters < 0f
                SwitchRow(
                    label = "Continuous Autofocus (C-AF)",
                    checked = af,
                    onCheckedChange = { on ->
                        viewModel.updateSettings {
                            it.copy(focusDiopters = if (on) -1f else 0.5f)
                        }
                    },
                )

                if (!af) {
                    val maxD = (currentSensor?.minFocusDiopters ?: 10f).coerceAtLeast(1f)
                    TactileRulerSlider(
                        label = "Manual Focus Distance",
                        valueText = String.format(Locale.US, "%.2f D", settings.focusDiopters.coerceAtLeast(0f)),
                        value = settings.focusDiopters.coerceIn(0f, maxD),
                        onValueChange = { d -> viewModel.updateSettings { it.copy(focusDiopters = d) } },
                        valueRange = 0f..maxD,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip(
                        text = "WFM",
                        selected = scopeConfig.waveform,
                        accent = LiveGreen,
                        onClick = { viewModel.updateScopes { it.copy(waveform = !it.waveform) } },
                        modifier = Modifier.weight(1f),
                    )
                    Chip(
                        text = "PEAK",
                        selected = scopeConfig.focusPeaking,
                        accent = LiveGreen,
                        onClick = { viewModel.updateScopes { it.copy(focusPeaking = !it.focusPeaking) } },
                        modifier = Modifier.weight(1f),
                    )
                    Chip(
                        text = "ZEBRA",
                        selected = scopeConfig.zebras,
                        accent = LiveGreen,
                        onClick = { viewModel.updateScopes { it.copy(zebras = !it.zebras) } },
                        modifier = Modifier.weight(1f),
                    )
                    Chip(
                        text = "F-COL",
                        selected = scopeConfig.falseColor,
                        accent = LiveGreen,
                        onClick = { viewModel.updateScopes { it.copy(falseColor = !it.falseColor) } },
                        modifier = Modifier.weight(1f),
                    )
                }

                // ── Image Stabilization ──
                SectionLabel("Image Stabilization")
                val stabModes = com.cinemacamera.domain.StabilizationMode.entries
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    stabModes.forEach { mode ->
                        Chip(
                            text = mode.label,
                            selected = settings.stabilizationMode == mode,
                            onClick = {
                                viewModel.updateSettings {
                                    it.copy(
                                        stabilizationMode = mode,
                                        processing = it.processing.copy(
                                            videoStabilization = mode == com.cinemacamera.domain.StabilizationMode.AUTO ||
                                                mode == com.cinemacamera.domain.StabilizationMode.ACTIVE,
                                        ),
                                    )
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                LabelText(
                    text = when (settings.stabilizationMode) {
                        com.cinemacamera.domain.StabilizationMode.OFF ->
                            "Disabled — uncropped frames for tripods and Gyroflow post-stabilization."
                        com.cinemacamera.domain.StabilizationMode.OIS ->
                            "Hardware OIS + lucky-frame picker with zero crop."
                        com.cinemacamera.domain.StabilizationMode.AUTO ->
                            "Hardware OIS + rolling-shutter GPU EIS (1.10x), adaptive shutter & HDR burst."
                        com.cinemacamera.domain.StabilizationMode.ACTIVE ->
                            "Vehicle boost: OIS + rolling-shutter GPU EIS (1.16x) & fast anti-blur shutter."
                    },
                    color = TextFaint,
                    size = 11,
                    maxLines = 2,
                    uppercase = false,
                )

                // ── Quartz LED Date Stamp ──
                SectionLabel("Quartz LED Date Stamp")
                SwitchRow(
                    label = "Enable Date Stamp on Share",
                    checked = settings.dateImprintEnabled,
                    onCheckedChange = { on ->
                        viewModel.updateSettings { it.copy(dateImprintEnabled = on) }
                    },
                )
                if (settings.dateImprintEnabled) {
                    val sampleTs = remember { System.currentTimeMillis() }
                    val formattedSample = remember(sampleTs, settings.dateStampFormat) {
                        DateStampFormatter.format(sampleTs, settings.dateStampFormat)
                    }
                    val datePreviewBmp by produceState<Bitmap?>(
                        initialValue = null,
                        formattedSample,
                    ) {
                        value = withContext(Dispatchers.Default) {
                            QuartzDateStampRenderer.renderPreviewBitmap(
                                width = 760,
                                height = 112,
                                dateText = formattedSample,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(SpecCellRadius))
                            .background(CardSurface)
                            .border(1.dp, HairlineRule, RoundedCornerShape(SpecCellRadius))
                            .padding(6.dp),
                    ) {
                        if (datePreviewBmp != null) {
                            Image(
                                bitmap = datePreviewBmp!!.asImageBitmap(),
                                contentDescription = "Quartz LED date stamp preview: $formattedSample",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(760f / 112f)
                                    .clip(RoundedCornerShape(3.dp)),
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(DateStampFormat.entries) { fmt ->
                            Chip(
                                text = fmt.label,
                                selected = settings.dateStampFormat == fmt,
                                onClick = {
                                    viewModel.updateSettings { it.copy(dateStampFormat = fmt) }
                                },
                            )
                        }
                    }

                    LabelText(
                        text = "Burned onto shared JPEG stills in glowing 1990s quartz LED style using each photo's original capture date.",
                        color = TextFaint,
                        size = 11,
                        maxLines = 3,
                        uppercase = false,
                    )
                }

                // ── Photo Watermark ──
                val wm = settings.watermark
                val activeStock = remember(settings.filmStockKey) {
                    viewModel.filmRepo.findStock(settings.filmStockKey)
                }

                SectionLabel("Photo Watermark")
                SwitchRow(
                    label = "Enable Watermark Strip",
                    checked = wm.enabled,
                    onCheckedChange = { on ->
                        viewModel.updateSettings {
                            it.copy(watermark = it.watermark.copy(enabled = on))
                        }
                    },
                )
                if (wm.enabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Chip(
                            text = "LIGHT PAPER",
                            selected = wm.theme == WatermarkTheme.LIGHT,
                            onClick = {
                                viewModel.updateSettings {
                                    it.copy(watermark = it.watermark.copy(theme = WatermarkTheme.LIGHT))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                        Chip(
                            text = "DARK OBSIDIAN",
                            selected = wm.theme == WatermarkTheme.DARK,
                            onClick = {
                                viewModel.updateSettings {
                                    it.copy(watermark = it.watermark.copy(theme = WatermarkTheme.DARK))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    val sampleMeta = remember(activeStock) {
                        WatermarkPhotoMetadata(
                            iso = activeStock?.boxIso ?: 400,
                            apertureF = 1.8f,
                            exposureTimeSec = 1.0 / 250.0,
                            focalLengthMm = 24f,
                            stockKey = activeStock?.key ?: settings.filmStockKey,
                            stockName = activeStock?.fullName ?: "Kodak Portra 400",
                            stock = activeStock,
                        )
                    }
                    val stripPreview by produceState<Bitmap?>(
                        initialValue = null,
                        wm,
                        sampleMeta,
                    ) {
                        value = withContext(Dispatchers.Default) {
                            WatermarkRenderer.renderStripPreviewBitmap(
                                context = context,
                                width = 1080,
                                height = 132,
                                metadata = sampleMeta,
                                settings = wm,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(SpecCellRadius))
                            .background(CardSurface)
                            .border(1.dp, HairlineRule, RoundedCornerShape(SpecCellRadius))
                            .padding(6.dp),
                    ) {
                        if (stripPreview != null) {
                            Image(
                                bitmap = stripPreview!!.asImageBitmap(),
                                contentDescription = "Watermark strip preview",
                                contentScale = ContentScale.FillWidth,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1080f / 132f)
                                    .clip(RoundedCornerShape(3.dp)),
                            )
                        }
                    }

                    SwitchRow(
                        label = "Custom Signature",
                        checked = wm.showCustomSignature,
                        onCheckedChange = { on ->
                            viewModel.updateSettings {
                                it.copy(watermark = it.watermark.copy(showCustomSignature = on))
                            }
                        },
                    )
                    if (wm.showCustomSignature) {
                        GlassField(
                            value = wm.customSignature,
                            onValueChange = { text ->
                                val cleaned = text.replace("\n", "").take(36)
                                viewModel.updateSettings {
                                    it.copy(watermark = it.watermark.copy(customSignature = cleaned))
                                }
                            },
                            placeholder = "e.g. Shot by Alex",
                        )
                    }

                    SwitchRow(
                        label = "Picture Telemetry (ISO · f-stop · Shutter)",
                        checked = wm.showTelemetry,
                        onCheckedChange = { on ->
                            viewModel.updateSettings {
                                it.copy(watermark = it.watermark.copy(showTelemetry = on))
                            }
                        },
                    )

                    SwitchRow(
                        label = "Film Stock Info & Canister",
                        checked = wm.showFilmStock,
                        onCheckedChange = { on ->
                            viewModel.updateSettings {
                                it.copy(watermark = it.watermark.copy(showFilmStock = on))
                            }
                        },
                    )

                    LabelText(
                        text = "Logo + Halide name always show when watermark is enabled. You can also toggle watermark and date stamp while sharing from the Darkroom.",
                        color = TextFaint,
                        size = 11,
                        maxLines = 3,
                        uppercase = false,
                    )
                }
            }

            StudioTab.FILM_ROLL -> Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionLabel("Analog Film Roll Darkroom")
                SwitchRow(
                    label = "Enable Fixed Roll Mode (24 / 36 exp)",
                    checked = rollState.enabled,
                    onCheckedChange = { viewModel.setRollEnabled(it) },
                )
                if (rollState.enabled || pendingCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Chip(
                            text = "24 EXP",
                            selected = rollState.capacity == 24,
                            onClick = { viewModel.setRollCapacity(24) },
                            modifier = Modifier.weight(1f),
                        )
                        Chip(
                            text = "36 EXP",
                            selected = rollState.capacity == 36,
                            onClick = { viewModel.setRollCapacity(36) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    SwitchRow(
                        label = "Blind Develop (hide previews until Develop)",
                        checked = rollState.blindDevelopMode,
                        onCheckedChange = { viewModel.setBlindDevelop(it) },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (pendingCount > 0) {
                            MicroTab(
                                icon = MFilmIcons.Check,
                                label = "DEVELOP ($pendingCount)",
                                selected = true,
                                onClick = { viewModel.developCurrentRoll() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        MicroTab(
                            icon = MFilmIcons.FilmRoll,
                            label = "NEW ROLL #${rollState.rollNumber + 1}",
                            selected = false,
                            onClick = { viewModel.startFreshRoll() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                SectionLabel("Film Video Baking")
                SwitchRow(
                    label = "Burn Active Film Stock into MP4 Recording",
                    checked = settings.bakeFilmInVideo,
                    onCheckedChange = { on -> viewModel.updateSettings { it.copy(bakeFilmInVideo = on) } },
                )

                SectionLabel("Laptop Director LAN Remote")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .specCell(bg = CardSurface, border = HairlineRule)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        MonoText(viewModel.remoteUrl, color = TextPrimary, size = 11, weight = FontWeight.Bold)
                        MonoText("PAIRING PIN: $remotePin", color = FilmAmber, size = 11, weight = FontWeight.Bold)
                    }
                    MicroTab(
                        icon = MFilmIcons.WifiRemote,
                        label = "NEW PIN",
                        selected = false,
                        onClick = { viewModel.regenerateRemotePin() },
                    )
                }
            }

            StudioTab.VIDEO_LOG -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LensDeck(viewModel)
            }

            StudioTab.MORE -> Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MoreSubTab.entries.forEach { sub ->
                        Chip(
                            text = sub.label,
                            selected = moreSubTab == sub,
                            onClick = { moreSubTab = sub },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                when (moreSubTab) {
                    MoreSubTab.MOVES -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        MovesDeck(viewModel)
                    }
                    MoreSubTab.ABOUT -> Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SectionLabel("Error Reports & User Feedback")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MicroTab(
                                icon = MFilmIcons.Refresh,
                                label = "REPORT BUG",
                                selected = false,
                                accent = FilmVermilion,
                                onClick = {
                                    onDismiss()
                                    viewModel.openFeedbackSheet(IssueKind.BUG_REPORT)
                                },
                                modifier = Modifier.weight(1f),
                            )
                            MicroTab(
                                icon = MFilmIcons.FilmRoll,
                                label = "SEND FEEDBACK",
                                selected = true,
                                onClick = {
                                    onDismiss()
                                    viewModel.openFeedbackSheet(IssueKind.FEEDBACK)
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        SectionLabel("Third-Party Emulations & Open Licenses")
                        LabelText(creditsText, color = TextDim, size = 12, maxLines = 400, uppercase = false)
                    }
                }
            }
        }
    }
}
