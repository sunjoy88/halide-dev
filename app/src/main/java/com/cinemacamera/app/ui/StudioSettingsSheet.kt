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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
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
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.WatermarkPhotoMetadata
import com.cinemacamera.app.WatermarkRenderer
import com.cinemacamera.app.diagnostics.IssueKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class StudioTab(val label: String) {
    FILM_ROLL("ROLL"),
    VIDEO_LOG("VIDEO HW"),
    PRO_TOOLS("MOVES"),
    CREDITS("ABOUT"),
}

/**
 * Consolidated Studio Drawer — Roll Darkroom, Video HW Calibration, Automated Moves, and Credits.
 * Optical look parameters, sensors, aspect guides, and scopes live strictly in FilmShelfSheet
 * and QuickControlsSheet so no setting is ever duplicated across sheets.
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
    val rollState by viewModel.rollState.collectAsState()
    val galleryItems by viewModel.galleryItems.collectAsState()
    val remotePin by viewModel.remotePin.collectAsState()

    var activeTab by remember { mutableStateOf(StudioTab.FILM_ROLL) }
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
                text = "ROLL, HARDWARE & AUTOMATION",
                color = BrassHighlight,
                size = 12,
                weight = FontWeight.Bold,
            )
            IconSquareButton(
                icon = MFilmIcons.Close,
                contentDescription = "Close Studio Settings",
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
                icon = MFilmIcons.Optics,
                label = StudioTab.PRO_TOOLS.label,
                selected = activeTab == StudioTab.PRO_TOOLS,
                onClick = { activeTab = StudioTab.PRO_TOOLS },
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.Layers,
                label = StudioTab.CREDITS.label,
                selected = activeTab == StudioTab.CREDITS,
                onClick = { activeTab = StudioTab.CREDITS },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        when (activeTab) {
            StudioTab.FILM_ROLL -> Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                        text = "Logo + Halide name always show when watermark is enabled. You can also toggle the watermark on or off while sharing from the Darkroom.",
                        color = TextFaint,
                        size = 11,
                        maxLines = 3,
                        uppercase = false,
                    )
                }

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

            StudioTab.PRO_TOOLS -> Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                MovesDeck(viewModel)
            }

            StudioTab.CREDITS -> Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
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
