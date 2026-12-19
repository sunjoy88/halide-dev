package com.cinemacamera.app.ui

import android.content.Context
import android.database.Cursor
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.camera.CameraLifecyclePolicy
import com.cinemacamera.domain.NoiseReductionLevel
import com.cinemacamera.domain.OutputMode
import com.cinemacamera.domain.SensorInfo
import com.cinemacamera.domain.VideoCodec

/**
 * Video tab content: open-gate resolution & FPS, MP4/CinemaDNG recording output, film stock baking,
 * codec & bitrate, audio, noise reduction & ISP switches, custom `.cube` preview LUT, slate & presets.
 *
 * Stabilization and Zebra Threshold live exclusively in the Photo tab (Single Source of Truth).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LensDeck(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
) {
    val sensors by viewModel.engine.sensors.collectAsState()
    val settings by viewModel.engine.settings.collectAsState()
    val engineState by viewModel.engine.state.collectAsState()
    val selectedSensor: SensorInfo? = sensors.find { it.id == settings.sensorId } ?: sensors.firstOrNull()
    val isRaw = engineState.isRawActive && (selectedSensor?.supportsRaw != false)
    val effectiveOutputMode = CameraLifecyclePolicy.effectiveOutputMode(settings.outputMode, isRaw)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selectedSensor != null) {
            SettingsInstrumentCard(title = "FORMAT & FRAME RATE") {
                SectionLabel("Resolution — Open Gate")
                LabelText("Full sensor readout is always captured", color = TextFaint, size = 11, uppercase = false)
                Spacer(modifier = Modifier.height(4.dp))
                FlowChips(
                    labels = selectedSensor.rawSizes.map { it.toString() },
                    isSelected = { i ->
                        val r = selectedSensor.rawSizes[i]
                        r.width == settings.rawWidth && r.height == settings.rawHeight
                    },
                    onSelect = { i ->
                        val r = selectedSensor.rawSizes[i]
                        viewModel.updateSettings { it.copy(rawWidth = r.width, rawHeight = r.height) }
                    },
                )

                SectionLabel("Frame Rate (FPS)")
                FlowChips(
                    labels = selectedSensor.fpsOptions.map { "$it" },
                    isSelected = { i -> selectedSensor.fpsOptions[i] == settings.fps },
                    onSelect = { i ->
                        viewModel.updateSettings { it.copy(fps = selectedSensor.fpsOptions[i]) }
                    },
                )
            }
        }

        SettingsInstrumentCard(title = "RECORDING & ENCODING") {
            SectionLabel("Recording Output")
            val outputModes = listOf(OutputMode.VIDEO, OutputMode.CINEMA_DNG)
            ChipRow(
                items = listOf("Video MP4", "CinemaDNG"),
                selectedIndex = outputModes.indexOf(effectiveOutputMode),
                disabledIndices = if (isRaw) emptySet() else setOf(1),
                onSelect = { i -> viewModel.updateSettings { it.copy(outputMode = outputModes[i]) } },
            )
            if (!isRaw) {
                LabelText("RAW sensor required for CinemaDNG", color = TextFaint, size = 11, uppercase = false)
            }

            SwitchRow(
                label = "Full-res encode",
                checked = settings.encodeFullRes,
                onCheckedChange = { v -> viewModel.updateSettings { it.copy(encodeFullRes = v) } },
            )

            SwitchRow(
                label = "Burn active film stock into MP4 recording",
                checked = settings.bakeFilmInVideo,
                onCheckedChange = { v -> viewModel.updateSettings { it.copy(bakeFilmInVideo = v) } },
            )

            SectionLabel("Codec")
            val codecs = VideoCodec.entries
            ChipRow(
                items = codecs.map { it.label },
                selectedIndex = codecs.indexOf(settings.codec),
                onSelect = { i -> viewModel.updateSettings { it.copy(codec = codecs[i]) } },
            )

            SectionLabel("Bitrate (Mbps)")
            val bitrates = listOf(60, 120, 200, 300)
            ChipRow(
                items = bitrates.map { "$it" },
                selectedIndex = bitrates.indexOf(settings.bitrateMbps),
                onSelect = { i -> viewModel.updateSettings { it.copy(bitrateMbps = bitrates[i]) } },
            )
        }

        SettingsInstrumentCard(title = "AUDIO") {
            SwitchRow(
                label = "Record audio (AAC 48kHz)",
                checked = settings.audioEnabled,
                onCheckedChange = { v -> viewModel.updateSettings { it.copy(audioEnabled = v) } },
            )
        }

        SettingsInstrumentCard(title = "IMAGE PIPELINE & COLOR") {
            SectionLabel("Noise Reduction — Filmic ISO-Adaptive")
            val nrLevels = NoiseReductionLevel.entries
            ChipRow(
                items = nrLevels.map { it.label },
                selectedIndex = nrLevels.indexOf(settings.noiseReductionLevel).coerceAtLeast(0),
                onSelect = { idx ->
                    val level = nrLevels[idx]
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

            val p = settings.processing
            SwitchRow("Sharpen", p.edgeEnhancement) { v ->
                viewModel.updateSettings { it.copy(processing = it.processing.copy(edgeEnhancement = v)) }
            }
            SwitchRow(
                label = "Lens shading",
                checked = p.lensShading,
                enabled = isRaw,
                subtitle = if (!isRaw) "RAW sensor required" else null,
            ) { v ->
                viewModel.updateSettings { it.copy(processing = it.processing.copy(lensShading = v)) }
            }
            SwitchRow(
                label = "Hot pixel",
                checked = p.hotPixel,
                enabled = isRaw,
                subtitle = if (!isRaw) "RAW sensor required" else null,
            ) { v ->
                viewModel.updateSettings { it.copy(processing = it.processing.copy(hotPixel = v)) }
            }
            SwitchRow(
                label = "Identity tonemap",
                checked = p.forceIdentityTonemap,
                enabled = isRaw,
                subtitle = if (!isRaw) "RAW sensor required" else null,
            ) { v ->
                viewModel.updateSettings { it.copy(processing = it.processing.copy(forceIdentityTonemap = v)) }
            }

            SectionLabel("Custom Preview .cube LUT")
            val lutNames by viewModel.lutNames.collectAsState()
            val lutLabels = listOf("OFF") + lutNames
            FlowChips(
                labels = lutLabels,
                isSelected = { i ->
                    if (i == 0) settings.previewLutName == null else lutNames[i - 1] == settings.previewLutName
                },
                onSelect = { i -> viewModel.selectLut(if (i == 0) null else lutNames[i - 1]) },
            )
            val context = LocalContext.current
            val importLutLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                uri?.let { viewModel.importLut(it, queryDisplayName(context, it) ?: "LUT") }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Chip(text = "IMPORT .CUBE LUT", selected = false, onClick = { importLutLauncher.launch(arrayOf("*/*")) })
        }

        SettingsInstrumentCard(title = "PRODUCTION SLATE & PRESETS") {
            val slate by viewModel.slateInfo.collectAsState()
            Row(modifier = Modifier.fillMaxWidth()) {
                LabeledTextField(
                    label = "ROLL",
                    value = slate.roll,
                    onValueChange = { v -> viewModel.updateSlate { it.copy(roll = v) } },
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                LabeledTextField(
                    label = "SCENE",
                    value = slate.scene,
                    onValueChange = { v -> viewModel.updateSlate { it.copy(scene = v) } },
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                LabeledTextField(
                    label = "TAKE",
                    value = slate.take.toString(),
                    onValueChange = { v ->
                        val n = v.toIntOrNull()
                        if (v.isEmpty() || n != null) viewModel.updateSlate { it.copy(take = n ?: 1) }
                    },
                    numeric = true,
                    modifier = Modifier.weight(1f),
                )
            }
            val nextSuffix = if (effectiveOutputMode == OutputMode.CINEMA_DNG) "/ (CinemaDNG)" else ".mp4"
            MonoText("next: ${slate.fileStem()}$nextSuffix", color = TextFaint, size = 11)

            PresetsSection(viewModel)
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

internal fun queryDisplayName(context: Context, uri: android.net.Uri): String? {
    var cursor: Cursor? = null
    return try {
        cursor = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        if (cursor != null && cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx) else null
        } else {
            null
        }
    } catch (_: Exception) {
        null
    } finally {
        cursor?.close()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FlowChips(
    labels: List<String>,
    isSelected: (Int) -> Boolean,
    onSelect: (Int) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { i, label ->
            Chip(
                text = label,
                selected = isSelected(i),
                onClick = { onSelect(i) },
            )
        }
    }
}
