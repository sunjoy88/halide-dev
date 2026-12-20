package com.cinemacamera.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinemacamera.app.DateStampFormatter
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.PreferencesBackupRepository
import com.cinemacamera.app.PreferencesBackupStatus
import com.cinemacamera.app.QuartzDateStampRenderer
import com.cinemacamera.app.ReleaseNotesRegistry
import com.cinemacamera.app.WatermarkPhotoMetadata
import com.cinemacamera.app.WatermarkRenderer
import com.cinemacamera.app.diagnostics.AppUpdateChecker
import com.cinemacamera.app.diagnostics.FeedbackEmailBuilder
import com.cinemacamera.app.diagnostics.IssueKind
import com.cinemacamera.app.diagnostics.UpdateCheckState
import com.cinemacamera.domain.DateStampFormat
import com.cinemacamera.domain.StabilizationMode
import com.cinemacamera.domain.WatermarkTheme
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class SettingsCategory(
    val label: String,
    val icon: ImageVector,
) {
    PHOTO("PHOTO", MFilmIcons.StillCamera),
    VIDEO("VIDEO", MFilmIcons.CineCamera),
    STUDIO("STUDIO", MFilmIcons.WifiRemote),
    GENERAL("GENERAL", MFilmIcons.Settings),
}

/**
 * Full-screen, brand-neutral, one-handed Settings instrument interface matching the app's
 * matte obsidian darkroom aesthetic:
 * - Minimal brushed top header with `←` back arrow and active category title
 * - Reimagined 4-category IA: **Photo**, **Video**, **Studio**, and **General**
 * - Persistent ergonomic bottom thumb navigation bar with warm-amber active indicator
 */
@Composable
fun StudioSettingsSheet(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
    initialOpenStudio: Boolean = false,
) {
    var activeCategory by remember(initialOpenStudio) {
        mutableStateOf(if (initialOpenStudio) SettingsCategory.STUDIO else SettingsCategory.PHOTO)
    }
    val headerTitle = activeCategory.label

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(K1000Obsidian)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        DarkroomTopBar(
            onBack = onDismiss,
            backContentDescription = "Back to Viewfinder",
            trailingContent = {
                FilmTitleText(
                    text = headerTitle,
                    color = K1000EngravedWhite,
                    size = 15,
                    weight = FontWeight.Bold,
                    modifier = Modifier.padding(end = 12.dp),
                )
            },
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            Crossfade(
                targetState = activeCategory,
                animationSpec = tween(durationMillis = 150),
                label = "settingsCategoryCrossfade",
            ) { category ->
                when (category) {
                    SettingsCategory.PHOTO -> PhotoSettingsTab(viewModel = viewModel)
                    SettingsCategory.VIDEO -> LensDeck(viewModel = viewModel)
                    SettingsCategory.STUDIO -> StudioToolsTab(viewModel = viewModel)
                    SettingsCategory.GENERAL -> GeneralSettingsTab(
                        viewModel = viewModel,
                        onReplayGuide = {
                            viewModel.replayCoachMarks()
                            onDismiss()
                        },
                    )
                }
            }
        }

        SettingsBottomThumbBar(
            activeCategory = activeCategory,
            compact = isLandscape,
            onSelectCategory = { activeCategory = it },
        )
    }
}

@Composable
internal fun SettingsInstrumentCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF1A1D22))
            .border(1.dp, Color(0xFF2B3038), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MonoText(
            text = title,
            color = K1000WarmAmber,
            size = 10,
            weight = FontWeight.Bold,
        )
        content()
    }
}

@Composable
private fun SettingsBottomThumbBar(
    activeCategory: SettingsCategory,
    compact: Boolean,
    onSelectCategory: (SettingsCategory) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF111316)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0xFF2B3038)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 52.dp else 62.dp)
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsCategory.entries.forEach { category ->
                val selected = category == activeCategory
                val tint = if (selected) K1000WarmAmber else K1000MutedInk
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(role = Role.Tab) {
                            if (!selected) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onSelectCategory(category)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.56f)
                            .height(2.dp)
                            .background(if (selected) K1000WarmAmber else Color.Transparent),
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Icon(
                        imageVector = category.icon,
                        contentDescription = category.label,
                        tint = tint,
                        modifier = Modifier.size(if (compact) 18.dp else 20.dp),
                    )
                    Spacer(modifier = Modifier.height(if (compact) 2.dp else 4.dp))
                    MonoText(
                        text = category.label,
                        color = if (selected) K1000EngravedWhite else K1000MutedInk,
                        size = if (compact) 9 else 10,
                        weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun PhotoSettingsTab(viewModel: MainViewModel) {
    val context = LocalContext.current
    val settings by viewModel.engine.settings.collectAsState()
    val sensors by viewModel.engine.sensors.collectAsState()
    val engineState by viewModel.engine.state.collectAsState()
    val scopeConfig by viewModel.scopeConfig.collectAsState()

    val currentSensor = sensors.firstOrNull { it.id == settings.sensorId } ?: sensors.firstOrNull()
    val isRaw = engineState.isRawActive && (currentSensor?.supportsRaw != false)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsInstrumentCard(title = "CAPTURE OUTPUT") {
            val savesRaw = settings.stillFormat != com.cinemacamera.domain.StillCaptureFormat.JPEG
            SwitchRow(
                label = "Save RAW (.DNG) alongside JPEG",
                checked = savesRaw && isRaw,
                enabled = isRaw,
                subtitle = if (!isRaw) "RAW sensor required" else "Format: ${settings.stillFormat.label}",
                onCheckedChange = { on ->
                    viewModel.updateSettings {
                        it.copy(
                            saveDngWithPhoto = on,
                            stillFormat = if (on) {
                                com.cinemacamera.domain.StillCaptureFormat.RAW_PLUS_JPEG
                            } else {
                                com.cinemacamera.domain.StillCaptureFormat.JPEG
                            },
                        )
                    }
                },
            )
        }

        if (!settings.exposure.auto) {
            SettingsInstrumentCard(title = "FINE MANUAL EXPOSURE") {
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
        }

        SettingsInstrumentCard(title = "FOCUS & MONITORING SCOPES") {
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

            if (scopeConfig.zebras) {
                LabeledSlider(
                    label = "ZEBRA THRESHOLD · ${scopeConfig.zebraHighIre.roundToInt()} IRE",
                    value = scopeConfig.zebraHighIre,
                    valueRange = 70f..100f,
                    onValueChange = { v -> viewModel.updateScopes { it.copy(zebraHighIre = v) } },
                )
            }
        }

        SettingsInstrumentCard(title = "IMAGE STABILIZATION") {
            val stabModes = StabilizationMode.entries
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
                                        videoStabilization = mode == StabilizationMode.AUTO ||
                                            mode == StabilizationMode.ACTIVE,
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
                    StabilizationMode.OFF ->
                        "Disabled — uncropped frames for tripods and Gyroflow post-stabilization."
                    StabilizationMode.OIS ->
                        "Hardware OIS + lucky-frame picker with zero crop."
                    StabilizationMode.AUTO ->
                        "Hardware OIS + rolling-shutter GPU EIS (1.10x), adaptive shutter & HDR burst."
                    StabilizationMode.ACTIVE ->
                        "Vehicle boost: OIS + rolling-shutter GPU EIS (1.16x) & fast anti-blur shutter."
                },
                color = TextFaint,
                size = 11,
                maxLines = 2,
                uppercase = false,
            )
        }

        SettingsInstrumentCard(title = "QUARTZ LED DATE STAMP") {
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
                        .background(Color(0xFF0E1013))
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
        }

        val wm = settings.watermark
        val activeStock = remember(settings.filmStockKey) {
            viewModel.filmRepo.findStock(settings.filmStockKey)
        }

        SettingsInstrumentCard(title = "PHOTO WATERMARK") {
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
                        .background(Color(0xFF0E1013))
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
                    text = "Emblem and border strip are applied on export when watermark is enabled. You can also toggle watermark and date stamp while sharing from the Darkroom.",
                    color = TextFaint,
                    size = 11,
                    maxLines = 3,
                    uppercase = false,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun StudioToolsTab(viewModel: MainViewModel) {
    val remotePin by viewModel.remotePin.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsInstrumentCard(title = "LAPTOP DIRECTOR LAN REMOTE") {
            LabelText(
                text = "Connect a browser on the same Wi-Fi network for remote framing, slate, and shutter control.",
                color = TextFaint,
                size = 11,
                maxLines = 2,
                uppercase = false,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF111316))
                    .border(1.dp, Color(0xFF2B3038), RoundedCornerShape(4.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    MonoText(
                        text = viewModel.remoteUrl,
                        color = K1000EngravedWhite,
                        size = 11,
                        weight = FontWeight.Bold,
                        uppercase = false,
                    )
                    MonoText(
                        text = "PAIRING PIN: $remotePin",
                        color = K1000WarmAmber,
                        size = 11,
                        weight = FontWeight.Bold,
                    )
                }
                MicroTab(
                    icon = MFilmIcons.WifiRemote,
                    label = "NEW PIN",
                    selected = false,
                    onClick = { viewModel.regenerateRemotePin() },
                )
            }
        }

        SettingsInstrumentCard(title = "AUTOMATION & MOTION CONTROL") {
            MovesDeck(viewModel = viewModel, scrollable = false)
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun GeneralSettingsTab(
    viewModel: MainViewModel,
    onReplayGuide: () -> Unit,
) {
    val context = LocalContext.current
    val updateState by viewModel.updateCheckState.collectAsState()
    val backupStatus by viewModel.backupStatus.collectAsState()
    val favorites by viewModel.filmFavorites.collectAsState()
    var showCredits by remember { mutableStateOf(false) }
    var showReleaseNotes by remember { mutableStateOf(false) }

    val restorePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { viewModel.restorePreferencesFromUri(it) }
    }

    val versionDisplay = remember(viewModel.appVersionName) {
        AppUpdateChecker.formatDisplayTag(viewModel.appVersionName)
    }
    val creditsText = remember {
        runCatching {
            context.assets.open("THIRD_PARTY.md").bufferedReader().use { it.readText() }
        }.getOrDefault("Open-source components and third-party libraries.")
    }

    fun openUrl(url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }.onFailure {
            viewModel.uiMessage.value = "Unable to open browser for $url"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SettingsInstrumentCard(title = "APPLICATION OVERVIEW") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MonoText(
                        text = "INSTALLED VERSION",
                        color = TextFaint,
                        size = 9,
                        weight = FontWeight.Bold,
                    )
                    MonoText(
                        text = "$versionDisplay (${viewModel.appVersionCode})",
                        color = K1000EngravedWhite,
                        size = 15,
                        weight = FontWeight.Bold,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF111316))
                        .border(1.dp, K1000WarmAmber.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    MonoText(
                        text = "ANDROID CAMERA2",
                        color = K1000WarmAmber,
                        size = 9,
                        weight = FontWeight.Bold,
                    )
                }
            }

            LabelText(
                text = "A manual still and cinema camera engineered around full-sensor RAW16 capture, real-time 35mm film emulsion grading, live optical scopes, CinemaDNG recording, wireless director remote control, and automated motion-control sequences.",
                color = TextDim,
                size = 12,
                maxLines = 8,
                uppercase = false,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF262A31)),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 36.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button) { showReleaseNotes = !showReleaseNotes }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MonoText(
                    text = "RELEASE NOTES & CHANGELOG",
                    color = K1000EngravedWhite,
                    size = 10,
                    weight = FontWeight.Bold,
                )
                MonoText(
                    text = if (showReleaseNotes) "HIDE" else "EXPAND",
                    color = K1000WarmAmber,
                    size = 10,
                    weight = FontWeight.Bold,
                )
            }

            if (showReleaseNotes) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReleaseNotesRegistry.entries.forEach { entry ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF111316))
                                .border(1.dp, Color(0xFF262A31), RoundedCornerShape(4.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MonoText(
                                    text = entry.version,
                                    color = K1000WarmAmber,
                                    size = 11,
                                    weight = FontWeight.Bold,
                                )
                            }
                            LabelText(
                                text = entry.title,
                                color = K1000EngravedWhite,
                                size = 11,
                                weight = FontWeight.SemiBold,
                                maxLines = 2,
                                uppercase = false,
                            )
                            entry.sections.forEach { section ->
                                MonoText(
                                    text = section.heading.uppercase(Locale.US),
                                    color = TextFaint,
                                    size = 9,
                                    weight = FontWeight.Bold,
                                )
                                section.items.forEach { item ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        MonoText("•", color = K1000WarmAmber, size = 10, weight = FontWeight.Bold)
                                        LabelText(
                                            text = item,
                                            color = TextDim,
                                            size = 11,
                                            maxLines = 4,
                                            uppercase = false,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        SettingsInstrumentCard(title = "PREFERENCES BACKUP & RESTORE") {
            LabelText(
                text = "Auto-saves your camera settings, slate, and favorite film stocks (${favorites.size} saved) to ${PreferencesBackupRepository.RELATIVE_PATH_LABEL} and restores on upgrade or reinstall.",
                color = TextDim,
                size = 11,
                maxLines = 4,
                uppercase = false,
            )

            val (statusLabel, statusColor, statusDetail) = when (val st = backupStatus) {
                PreferencesBackupStatus.Idle -> Triple("AUTO-SYNC READY", K1000MutedInk, "Changes save automatically to ${PreferencesBackupRepository.RELATIVE_PATH}")
                PreferencesBackupStatus.Saving -> Triple("SAVING BACKUP...", K1000WarmAmber, "Writing ${PreferencesBackupRepository.BACKUP_FILE_NAME}")
                PreferencesBackupStatus.Restoring -> Triple("RESTORING...", K1000WarmAmber, "Reading ${PreferencesBackupRepository.RELATIVE_PATH_LABEL}")
                is PreferencesBackupStatus.Saved -> Triple(
                    "BACKED UP",
                    LiveGreen,
                    "Saved ${st.favoriteCount} favorites · ${PreferencesBackupRepository.formatTimestamp(st.updatedAtMs)}",
                )
                is PreferencesBackupStatus.Restored -> Triple(
                    "RESTORED",
                    LiveGreen,
                    "Loaded ${st.favoriteCount} favorites from ${st.source}",
                )
                is PreferencesBackupStatus.NeedsPermission -> Triple("PERMISSION REQUIRED", K1000WarmAmber, st.message)
                is PreferencesBackupStatus.NotFound -> Triple("NO BACKUP FOUND", K1000MutedInk, st.message)
                is PreferencesBackupStatus.Error -> Triple("BACKUP ISSUE", K1000SafelightRed, st.message)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF111316))
                    .border(1.dp, statusColor.copy(alpha = 0.4f), RoundedCornerShape(4.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MonoText(
                    text = statusLabel,
                    color = statusColor,
                    size = 10,
                    weight = FontWeight.Bold,
                )
                LabelText(
                    text = statusDetail,
                    color = TextDim,
                    size = 11,
                    maxLines = 3,
                    uppercase = false,
                )
            }

            val busy = backupStatus is PreferencesBackupStatus.Saving || backupStatus is PreferencesBackupStatus.Restoring
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1.3f)
                        .defaultMinSize(minHeight = 44.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (busy) Color(0xFF262A31) else K1000WarmAmber)
                        .clickable(enabled = !busy, role = Role.Button) {
                            viewModel.restorePreferencesNow {
                                restorePickerLauncher.launch(arrayOf("application/json", "*/*"))
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    MonoText(
                        text = "RESTORE / RETRY",
                        color = if (busy) K1000MutedInk else Color.Black,
                        size = 10,
                        weight = FontWeight.Bold,
                    )
                }
                Chip(
                    text = "SAVE NOW",
                    selected = false,
                    onClick = { if (!busy) viewModel.backupPreferencesNow() },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        SettingsInstrumentCard(title = "SUPPORT & FEEDBACK") {
            GeneralActionRow(
                icon = MFilmIcons.AlertTriangle,
                iconTint = K1000SafelightRed,
                title = "Report Bug",
                subtitle = "Submit an issue with live $versionDisplay (${viewModel.appVersionCode}) diagnostics",
                trailingBadge = null,
                onClick = { viewModel.openFeedbackSheet(IssueKind.BUG_REPORT) },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF262A31)),
            )
            GeneralActionRow(
                icon = MFilmIcons.Mail,
                iconTint = K1000WarmAmber,
                title = "Send Feedback",
                subtitle = "Direct email draft to ${FeedbackEmailBuilder.FEEDBACK_RECIPIENT}",
                trailingBadge = null,
                onClick = { viewModel.openFeedbackSheet(IssueKind.FEEDBACK) },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF262A31)),
            )
            GeneralActionRow(
                icon = MFilmIcons.ShareExport,
                iconTint = K1000WarmAmber,
                title = "Share Halide",
                subtitle = "Share the GitHub page & app overview via WhatsApp, Telegram, Instagram, Facebook & more",
                trailingBadge = null,
                onClick = {
                    val shareText = "Check out Halide — a manual Android RAW16 still & cinema camera with real-time 35mm film simulation, live optical scopes, CinemaDNG recording, and motion-control sequences.\n\n${AppUpdateChecker.GITHUB_PAGES_URL}"
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Halide — Android RAW Film Camera")
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(sendIntent, "Share Halide"))
                    }.onFailure {
                        viewModel.uiMessage.value = "No app available to share link"
                    }
                },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF262A31)),
            )
            GeneralActionRow(
                icon = MFilmIcons.Info,
                iconTint = K1000EngravedWhite,
                title = "Replay Camera Guide",
                subtitle = "Walk through the 4-step viewfinder & controls tour again",
                trailingBadge = null,
                onClick = onReplayGuide,
            )
        }

        SettingsInstrumentCard(title = "SOFTWARE UPDATES") {
            val isChecking = updateState is UpdateCheckState.Checking
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isChecking) Color(0xFF262A31) else K1000WarmAmber)
                    .clickable(enabled = !isChecking, role = Role.Button) {
                        viewModel.checkForAppUpdates()
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (isChecking) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = K1000WarmAmber,
                        )
                        MonoText(
                            text = "CHECKING FOR UPDATES...",
                            color = K1000EngravedWhite,
                            size = 11,
                            weight = FontWeight.Bold,
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = MFilmIcons.Refresh,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(16.dp),
                        )
                        MonoText(
                            text = "CHECK FOR UPDATES",
                            color = Color.Black,
                            size = 11,
                            weight = FontWeight.Bold,
                        )
                    }
                }
            }

            when (val state = updateState) {
                UpdateCheckState.Idle -> {
                    LabelText(
                        text = "Checks the live release manifest for newer builds and release notes.",
                        color = TextFaint,
                        size = 11,
                        maxLines = 2,
                        uppercase = false,
                    )
                }

                UpdateCheckState.Checking -> Unit

                is UpdateCheckState.UpToDate -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF111316))
                            .border(1.dp, LiveGreen.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = MFilmIcons.Check,
                                contentDescription = null,
                                tint = LiveGreen,
                                modifier = Modifier.size(15.dp),
                            )
                            MonoText(
                                text = "UP TO DATE · ${state.currentVersion}",
                                color = LiveGreen,
                                size = 11,
                                weight = FontWeight.Bold,
                            )
                        }
                        LabelText(
                            text = "You are running the latest available release (published ${state.latestVersion}).",
                            color = TextDim,
                            size = 11,
                            maxLines = 2,
                            uppercase = false,
                        )
                    }
                }

                is UpdateCheckState.UpdateAvailable -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF111316))
                            .border(1.dp, K1000WarmAmber.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonoText(
                                text = "UPDATE AVAILABLE · ${state.latestVersion}",
                                color = K1000WarmAmber,
                                size = 11,
                                weight = FontWeight.Bold,
                            )
                            MonoText(
                                text = "FROM ${state.currentVersion}",
                                color = TextFaint,
                                size = 9,
                                weight = FontWeight.Medium,
                            )
                        }

                        LabelText(
                            text = state.title,
                            color = K1000EngravedWhite,
                            size = 13,
                            weight = FontWeight.SemiBold,
                            maxLines = 3,
                            uppercase = false,
                        )

                        if (state.notes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                state.notes.forEach { bullet ->
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        MonoText("•", color = K1000WarmAmber, size = 11, weight = FontWeight.Bold)
                                        LabelText(
                                            text = bullet,
                                            color = TextDim,
                                            size = 11,
                                            maxLines = 5,
                                            uppercase = false,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1.4f)
                                    .defaultMinSize(minHeight = 44.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(K1000WarmAmber)
                                    .clickable(role = Role.Button) { openUrl(state.downloadUrl) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = MFilmIcons.Download,
                                        contentDescription = null,
                                        tint = Color.Black,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    MonoText(
                                        text = "DOWNLOAD APK",
                                        color = Color.Black,
                                        size = 10,
                                        weight = FontWeight.Bold,
                                    )
                                }
                            }
                            Chip(
                                text = "RELEASE NOTES",
                                selected = false,
                                onClick = { openUrl(state.releaseUrl) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                is UpdateCheckState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF111316))
                            .border(1.dp, K1000SafelightRed.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MonoText(
                            text = "UPDATE CHECK FAILED",
                            color = K1000SafelightRed,
                            size = 10,
                            weight = FontWeight.Bold,
                        )
                        LabelText(
                            text = state.message,
                            color = TextDim,
                            size = 11,
                            maxLines = 3,
                            uppercase = false,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0xFF262A31)),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button) { openUrl(AppUpdateChecker.GITHUB_PAGES_URL) }
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    LabelText(
                        text = "Open Releases & APK Download Page",
                        color = K1000EngravedWhite,
                        size = 12,
                        weight = FontWeight.SemiBold,
                        uppercase = false,
                    )
                    MonoText(
                        text = AppUpdateChecker.GITHUB_PAGES_URL,
                        color = K1000WarmAmber,
                        size = 10,
                        weight = FontWeight.Medium,
                        uppercase = false,
                    )
                }
                Icon(
                    imageVector = MFilmIcons.ExternalLink,
                    contentDescription = "Open releases page",
                    tint = K1000WarmAmber,
                    modifier = Modifier.size(17.dp),
                )
            }
        }

        SettingsInstrumentCard(title = "OPEN-SOURCE LICENSES") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button) { showCredits = !showCredits }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LabelText(
                    text = if (showCredits) "Hide Third-Party Attributions" else "View Third-Party Attributions",
                    color = K1000EngravedWhite,
                    size = 12,
                    weight = FontWeight.SemiBold,
                    uppercase = false,
                )
                MonoText(
                    text = if (showCredits) "HIDE" else "EXPAND",
                    color = K1000WarmAmber,
                    size = 10,
                    weight = FontWeight.Bold,
                )
            }
            if (showCredits) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF0E1013))
                        .border(1.dp, Color(0xFF2B3038), RoundedCornerShape(4.dp))
                        .padding(10.dp),
                ) {
                    LabelText(
                        text = creditsText,
                        color = TextDim,
                        size = 11,
                        maxLines = 400,
                        uppercase = false,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun GeneralActionRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    trailingBadge: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(4.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF111316))
                .border(1.dp, Color(0xFF2B3038), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = iconTint,
                modifier = Modifier.size(18.dp),
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            LabelText(
                text = title,
                color = K1000EngravedWhite,
                size = 14,
                weight = FontWeight.SemiBold,
                uppercase = false,
            )
            LabelText(
                text = subtitle,
                color = K1000MutedInk,
                size = 11,
                maxLines = 2,
                uppercase = false,
            )
        }

        if (!trailingBadge.isNullOrBlank()) {
            MonoText(
                text = trailingBadge,
                color = K1000WarmAmber,
                size = 11,
                weight = FontWeight.Bold,
            )
        }

        Icon(
            imageVector = MFilmIcons.ChevronRight,
            contentDescription = null,
            tint = K1000MutedInk,
            modifier = Modifier.size(18.dp),
        )
    }
}

