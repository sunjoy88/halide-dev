package com.cinemacamera.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.OpticalZoomMapper
import com.cinemacamera.domain.AspectGuide
import com.cinemacamera.domain.NoiseReductionLevel
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Optics, Exposure, Focus, Frame Ratio & Live Scope controls.
 */
@Composable
fun QuickControlsSheet(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
) {
    val settings by viewModel.engine.settings.collectAsState()
    val sensors by viewModel.engine.sensors.collectAsState()
    val engineState by viewModel.engine.state.collectAsState()
    val scopeConfig by viewModel.scopeConfig.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()

    val currentSensor = sensors.firstOrNull { it.id == settings.sensorId }
        ?: sensors.firstOrNull()
    val isRaw = engineState.isRawActive && (currentSensor?.supportsRaw != false)
    val currentAspect = AspectGuide.fromRatio(settings.guideAspect)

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
                text = "OPTICS, EXPOSURE & SCOPES",
                color = BrassHighlight,
                size = 12,
                weight = FontWeight.Bold,
            )
            IconSquareButton(
                icon = MFilmIcons.Close,
                contentDescription = "Close Optics Sheet",
                onClick = onDismiss,
                size = 48.dp,
            )
        }

        MachinedSeamDivider(modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))

        Column(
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

            SectionLabel("Aspect Ratio Crop (Viewfinder + Capture)")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AspectGuide.entries) { aspect ->
                    Chip(
                        text = aspect.label,
                        selected = currentAspect == aspect,
                        onClick = {
                            viewModel.updateSettings {
                                it.copy(guideAspect = aspect.ratio, cropAspectInCapture = true)
                            }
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

            SectionLabel("Exposure & Color Bias")
            TactileRulerSlider(
                label = "Film Exposure Push / Pull",
                valueText = String.format(Locale.US, "%+.2f EV", settings.filmPushEv),
                value = settings.filmPushEv,
                onValueChange = { v ->
                    val stepped = (v * 4f).roundToInt() / 4f
                    viewModel.updateSettings { it.copy(filmPushEv = stepped) }
                },
                valueRange = -2.0f..2.0f,
                steps = 15,
            )

            TactileRulerSlider(
                label = "White Balance Warmth Bias",
                valueText = String.format(Locale.US, "%+.1f", settings.wbWarmthOffset),
                value = settings.wbWarmthOffset,
                onValueChange = { v ->
                    val stepped = (v * 10f).roundToInt() / 10f
                    viewModel.updateSettings { it.copy(wbWarmthOffset = stepped) }
                },
                valueRange = -3.0f..3.0f,
            )

            SectionLabel("Noise Reduction (Edge-Preserving)")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NoiseReductionLevel.entries.forEach { level ->
                    Chip(
                        text = level.label,
                        selected = settings.noiseReductionLevel == level,
                        onClick = {
                            viewModel.updateSettings {
                                it.copy(
                                    noiseReductionLevel = level,
                                    processing = it.processing.copy(noiseReduction = level != NoiseReductionLevel.OFF),
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            SwitchRow(
                label = "Auto Exposure (AE)",
                checked = settings.exposure.auto,
                onCheckedChange = { auto ->
                    viewModel.updateSettings { it.copy(exposure = it.exposure.copy(auto = auto)) }
                },
            )

            if (!settings.exposure.auto) {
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
                            selected = settings.exposure.shutterNs == 0L && kotlin.math.abs(settings.exposure.shutterAngle - ang) < 1f,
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
        }
    }
}
