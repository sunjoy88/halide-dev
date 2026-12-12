package com.cinemacamera.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinemacamera.app.OpticalZoomMapper
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ZoomControlMode {
    EXPANDED_STACKED,
    COLLAPSIBLE_PILL,
    VERTICAL_RAIL,
}

/**
 * Continuous Ultrawide -> Main -> Telephoto optical vernier zoom control.
 *
 * Supports:
 * - [ZoomControlMode.COLLAPSIBLE_PILL]: 48dp single-handed compact pill that reveals full vernier track on swipe/tap.
 * - [ZoomControlMode.VERTICAL_RAIL]: slim Landscape inner-right vertical thumb slider (`UW` bottom -> `Tele` top).
 * - [ZoomControlMode.EXPANDED_STACKED]: full optical stops + continuous horizontal vernier track.
 */
@Composable
fun ZoomSliderControl(
    topology: OpticalZoomMapper.ZoomTopology,
    currentZoom: Float,
    equivFocalMm: Int,
    isRecording: Boolean,
    onZoomDrag: (Float) -> Unit,
    onZoomCommit: (Float) -> Unit,
    onSelectOpticalStop: (OpticalZoomMapper.OpticalStop) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    singleRow: Boolean = false,
    layoutMode: ZoomControlMode? = null,
    expanded: Boolean = true,
    onExpandedChange: (Boolean) -> Unit = {},
    onDragStateChange: (Boolean) -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    var trackSizePx by remember { mutableFloatStateOf(1f) }
    var lastHapticTick by remember { mutableIntStateOf(-1) }
    var activeDragZoom by remember { mutableFloatStateOf(currentZoom) }
    val latestZoom by rememberUpdatedState(currentZoom)
    val latestOnDrag by rememberUpdatedState(onZoomDrag)
    val latestOnCommit by rememberUpdatedState(onZoomCommit)
    val latestOnDragState by rememberUpdatedState(onDragStateChange)

    val minZ = topology.minZoom
    val maxZ = topology.maxZoom
    val activeFrac = OpticalZoomMapper.zoomToFraction(currentZoom, minZ, maxZ)
    val displayedMarks = remember(topology.quickMarks) { topology.quickMarks.take(5) }
    val closestMark = remember(displayedMarks, currentZoom) {
        val candidate = displayedMarks.minByOrNull { abs(currentZoom - it) }
        if (candidate != null && abs(currentZoom - candidate) < maxOf(0.15f, candidate * 0.14f)) {
            candidate
        } else null
    }

    fun mapFracToZoom(rawFrac: Float): Float {
        val frac = rawFrac.coerceIn(0f, 1f)
        val zoom = OpticalZoomMapper.fractionToZoom(frac, minZ, maxZ)
        val nearestStop = topology.stops.minByOrNull { abs(it.opticalZoom - zoom) }
        val nearOptical = nearestStop != null &&
            abs(nearestStop.opticalZoom - zoom) / maxOf(zoom, 0.5f) < 0.03f
        val bucket = (frac * 24f).roundToInt()
        if (bucket != lastHapticTick) {
            lastHapticTick = bucket
            haptics.performHapticFeedback(
                if (nearOptical) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
            )
        }
        return if (nearOptical) nearestStop!!.opticalZoom else zoom
    }

    fun mapOffsetXToZoom(xPx: Float): Float = mapFracToZoom(xPx / trackSizePx.coerceAtLeast(1f))

    fun applyStopOrZoom(mark: Float) {
        val matchingStop = topology.stops.firstOrNull { abs(it.opticalZoom - mark) < 0.08f }
        if (matchingStop != null) {
            onSelectOpticalStop(matchingStop)
        } else {
            onZoomCommit(mark)
        }
    }

    val resolvedMode = layoutMode ?: if (singleRow) ZoomControlMode.EXPANDED_STACKED else ZoomControlMode.EXPANDED_STACKED
    val shape = RoundedCornerShape(SpecPillRadius)

    when (resolvedMode) {
        ZoomControlMode.VERTICAL_RAIL -> {
            VerticalRightThumbZoomRail(
                topology = topology,
                marksHighToLow = displayedMarks.reversed(),
                closestMark = closestMark,
                currentZoom = currentZoom,
                equivFocalMm = equivFocalMm,
                isRecording = isRecording,
                activeFrac = activeFrac,
                onTrackHeight = { trackSizePx = it },
                mapYToZoom = { yPx ->
                    // Top = telephoto (maxZ -> frac=1), Bottom = ultrawide (minZ -> frac=0)
                    mapFracToZoom(1f - (yPx / trackSizePx.coerceAtLeast(1f)))
                },
                onDragValue = {
                    activeDragZoom = it
                    latestOnDragState(true)
                    latestOnDrag(it)
                },
                onCommitValue = {
                    latestOnCommit(it)
                    latestOnDragState(false)
                },
                latestZoom = { activeDragZoom.takeIf { it > 0f } ?: latestZoom },
                onSelectStopMark = ::applyStopOrZoom,
                modifier = modifier,
            )
        }

        ZoomControlMode.COLLAPSIBLE_PILL -> {
            if (!expanded) {
                val pillStops = remember(displayedMarks) {
                    if (displayedMarks.size <= 4) displayedMarks else displayedMarks.take(4)
                }
                Row(
                    modifier = modifier
                        .height(48.dp)
                        .clip(shape)
                        .background(ScrimHud)
                        .border(1.dp, HairlineScrim, shape)
                        .onSizeChanged { trackSizePx = it.width.toFloat().coerceAtLeast(1f) }
                        .pointerInput(topology) {
                            detectHorizontalDragGestures(
                                onDragStart = { offset ->
                                    onExpandedChange(true)
                                    latestOnDragState(true)
                                    val z = mapOffsetXToZoom(offset.x)
                                    activeDragZoom = z
                                    latestOnDrag(z)
                                },
                                onHorizontalDrag = { change, _ ->
                                    change.consume()
                                    val z = mapOffsetXToZoom(change.position.x)
                                    activeDragZoom = z
                                    latestOnDrag(z)
                                },
                                onDragEnd = {
                                    latestOnCommit(activeDragZoom.takeIf { it > 0f } ?: latestZoom)
                                    latestOnDragState(false)
                                },
                                onDragCancel = {
                                    latestOnCommit(activeDragZoom.takeIf { it > 0f } ?: latestZoom)
                                    latestOnDragState(false)
                                },
                            )
                        }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    pillStops.forEach { mark ->
                        val isSelected = mark == closestMark ||
                            (closestMark == null && abs(mark - currentZoom) == pillStops.minOf { abs(it - currentZoom) })
                        val matchingStop = topology.stops.firstOrNull { abs(it.opticalZoom - mark) < 0.08f }
                        val disabledSwitch = isRecording && matchingStop != null && abs(currentZoom - mark) > 0.25f
                        val shortLabel = OpticalZoomMapper.formatZoomShort(mark)
                        val displayLabel = if (isSelected) "$shortLabel·$equivFocalMm" else shortLabel
                        val chipShape = RoundedCornerShape(4.dp)

                        Box(
                            modifier = Modifier
                                .weight(if (isSelected) 1.35f else 1f)
                                .fillMaxHeight()
                                .clip(chipShape)
                                .background(if (isSelected) ElevatedSurface else Color.Transparent)
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) FilmAmber else Color.Transparent,
                                    shape = chipShape,
                                )
                                .clickable(enabled = !disabledSwitch) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (isSelected) {
                                        onExpandedChange(true)
                                    } else {
                                        applyStopOrZoom(mark)
                                    }
                                }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = displayLabel,
                                color = if (isSelected) FilmAmber else TextDim,
                                size = 10,
                                weight = FontWeight.Bold,
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = modifier
                        .clip(shape)
                        .background(ScrimDock)
                        .border(1.dp, FilmAmber.copy(alpha = 0.85f), shape)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            displayedMarks.forEach { mark ->
                                ZoomQuickMarkChip(
                                    mark = mark,
                                    selected = mark == closestMark,
                                    topology = topology,
                                    currentZoom = currentZoom,
                                    isRecording = isRecording,
                                    onSelectOpticalStop = onSelectOpticalStop,
                                    onZoomCommit = onZoomCommit,
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(SpecCellRadius))
                                .clickable { onExpandedChange(false) }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            ZoomFocalBadge(equivFocalMm = equivFocalMm, isRecording = isRecording)
                        }
                    }

                    ZoomRulerTrack(
                        topology = topology,
                        minZ = minZ,
                        maxZ = maxZ,
                        activeFrac = activeFrac,
                        onTrackWidth = { trackSizePx = it },
                        mapOffsetToZoom = ::mapOffsetXToZoom,
                        onDragValue = {
                            activeDragZoom = it
                            latestOnDragState(true)
                            latestOnDrag(it)
                        },
                        onCommitValue = {
                            latestOnCommit(it)
                            latestOnDragState(false)
                        },
                        latestZoom = { activeDragZoom.takeIf { it > 0f } ?: latestZoom },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    )
                }
            }
        }

        ZoomControlMode.EXPANDED_STACKED -> {
            if (singleRow) {
                Row(
                    modifier = modifier
                        .clip(shape)
                        .background(ScrimDock)
                        .border(1.dp, HairlineRule, shape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        displayedMarks.forEach { mark ->
                            ZoomQuickMarkChip(
                                mark = mark,
                                selected = mark == closestMark,
                                topology = topology,
                                currentZoom = currentZoom,
                                isRecording = isRecording,
                                onSelectOpticalStop = onSelectOpticalStop,
                                onZoomCommit = onZoomCommit,
                            )
                        }
                    }

                    ZoomRulerTrack(
                        topology = topology,
                        minZ = minZ,
                        maxZ = maxZ,
                        activeFrac = activeFrac,
                        onTrackWidth = { trackSizePx = it },
                        mapOffsetToZoom = ::mapOffsetXToZoom,
                        onDragValue = {
                            activeDragZoom = it
                            latestOnDrag(it)
                        },
                        onCommitValue = { latestOnCommit(it) },
                        latestZoom = { activeDragZoom.takeIf { it > 0f } ?: latestZoom },
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(min = 100.dp)
                            .height(48.dp),
                    )

                    ZoomFocalBadge(equivFocalMm = equivFocalMm, isRecording = isRecording)
                }
            } else {
                Column(
                    modifier = modifier
                        .clip(shape)
                        .background(ScrimDock)
                        .border(1.dp, HairlineRule, shape)
                        .padding(horizontal = 8.dp, vertical = if (compact) 4.dp else 6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            displayedMarks.forEach { mark ->
                                ZoomQuickMarkChip(
                                    mark = mark,
                                    selected = mark == closestMark,
                                    topology = topology,
                                    currentZoom = currentZoom,
                                    isRecording = isRecording,
                                    onSelectOpticalStop = onSelectOpticalStop,
                                    onZoomCommit = onZoomCommit,
                                )
                            }
                        }

                        ZoomFocalBadge(equivFocalMm = equivFocalMm, isRecording = isRecording)
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    ZoomRulerTrack(
                        topology = topology,
                        minZ = minZ,
                        maxZ = maxZ,
                        activeFrac = activeFrac,
                        onTrackWidth = { trackSizePx = it },
                        mapOffsetToZoom = ::mapOffsetXToZoom,
                        onDragValue = {
                            activeDragZoom = it
                            latestOnDrag(it)
                        },
                        onCommitValue = { latestOnCommit(it) },
                        latestZoom = { activeDragZoom.takeIf { it > 0f } ?: latestZoom },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    )
                }
            }
        }
    }
}

/**
 * Slim 54dp inner-right vertical UW -> Tele zoom rail for Landscape.
 * Positioned immediately beside the right thumb for one-handed vertical scrubbing with zero height cost.
 */
@Composable
private fun VerticalRightThumbZoomRail(
    topology: OpticalZoomMapper.ZoomTopology,
    marksHighToLow: List<Float>,
    closestMark: Float?,
    currentZoom: Float,
    equivFocalMm: Int,
    isRecording: Boolean,
    activeFrac: Float,
    onTrackHeight: (Float) -> Unit,
    mapYToZoom: (Float) -> Float,
    onDragValue: (Float) -> Unit,
    onCommitValue: (Float) -> Unit,
    latestZoom: () -> Float,
    onSelectStopMark: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val shape = RoundedCornerShape(SpecPillRadius)
    Column(
        modifier = modifier
            .width(54.dp)
            .heightIn(min = 180.dp, max = 232.dp)
            .clip(shape)
            .background(ScrimHud)
            .border(1.dp, HairlineScrim, shape)
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .semantics { contentDescription = "Vertical Ultrawide to Telephoto Zoom Rail" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MonoText(
            text = "${equivFocalMm}mm",
            color = FilmAmber,
            size = 9,
            weight = FontWeight.Bold,
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { onTrackHeight(it.height.toFloat().coerceAtLeast(1f)) }
                .pointerInput(topology) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val z = mapYToZoom(offset.y)
                            onDragValue(z)
                        },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            val z = mapYToZoom(change.position.y)
                            onDragValue(z)
                        },
                        onDragEnd = { onCommitValue(latestZoom()) },
                        onDragCancel = { onCommitValue(latestZoom()) },
                    )
                },
        ) {
            Canvas(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(12.dp)
                    .fillMaxHeight()
                    .padding(vertical = 6.dp),
            ) {
                val h = size.height
                val spineX = 5.dp.toPx()
                val needleY = ((1f - activeFrac) * h).coerceIn(0f, h)

                drawLine(
                    color = HairlineScrim,
                    start = Offset(spineX, 0f),
                    end = Offset(spineX, h),
                    strokeWidth = 2.dp.toPx(),
                )
                drawLine(
                    color = FilmAmber,
                    start = Offset(spineX, h),
                    end = Offset(spineX, needleY),
                    strokeWidth = 2.5.dp.toPx(),
                )
                topology.stops.forEach { stop ->
                    val f = OpticalZoomMapper.zoomToFraction(stop.opticalZoom, topology.minZoom, topology.maxZoom)
                    val sy = (1f - f) * h
                    drawLine(
                        color = TextPrimary.copy(alpha = 0.7f),
                        start = Offset(1.dp.toPx(), sy),
                        end = Offset(spineX + 3.dp.toPx(), sy),
                        strokeWidth = 1.4.dp.toPx(),
                    )
                }
                drawLine(
                    color = FilmVermilion,
                    start = Offset(0f, needleY),
                    end = Offset(size.width, needleY),
                    strokeWidth = 2.5.dp.toPx(),
                )
                drawCircle(
                    color = FilmAmber,
                    radius = 3.5.dp.toPx(),
                    center = Offset(spineX, needleY),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 11.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                marksHighToLow.forEach { mark ->
                    val selected = mark == closestMark ||
                        (closestMark == null && abs(mark - currentZoom) == marksHighToLow.minOf { abs(it - currentZoom) })
                    val matchingStop = topology.stops.firstOrNull { abs(it.opticalZoom - mark) < 0.08f }
                    val disabledSwitch = isRecording && matchingStop != null && abs(currentZoom - mark) > 0.25f
                    val stopShape = RoundedCornerShape(3.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 28.dp)
                            .clip(stopShape)
                            .background(if (selected) ElevatedSurface else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (selected) FilmAmber else Color.Transparent,
                                shape = stopShape,
                            )
                            .clickable(enabled = !disabledSwitch) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onSelectStopMark(mark)
                            }
                            .padding(horizontal = 2.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MonoText(
                            text = OpticalZoomMapper.formatZoomShort(mark),
                            color = if (selected) FilmAmber else TextDim,
                            size = 9,
                            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomQuickMarkChip(
    mark: Float,
    selected: Boolean,
    topology: OpticalZoomMapper.ZoomTopology,
    currentZoom: Float,
    isRecording: Boolean,
    onSelectOpticalStop: (OpticalZoomMapper.OpticalStop) -> Unit,
    onZoomCommit: (Float) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val matchingStop = topology.stops.firstOrNull { abs(it.opticalZoom - mark) < 0.08f }
    val disabledSwitch = isRecording && matchingStop != null && abs(currentZoom - mark) > 0.25f
    val chipShape = RoundedCornerShape(SpecCellRadius)

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(chipShape)
            .background(if (selected) ElevatedSurface else Color.Transparent)
            .border(1.dp, if (selected) FilmAmber else HairlineRule, chipShape)
            .clickable(enabled = !disabledSwitch) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (matchingStop != null) {
                    onSelectOpticalStop(matchingStop)
                } else {
                    onZoomCommit(mark)
                }
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        MonoText(
            text = OpticalZoomMapper.formatZoomShort(mark),
            color = if (selected) FilmAmber else TextDim,
            size = 11,
            weight = if (selected) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

@Composable
private fun ZoomFocalBadge(equivFocalMm: Int, isRecording: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = MFilmIcons.Optics,
            contentDescription = null,
            tint = FilmAmber,
            modifier = Modifier.size(13.dp),
        )
        MonoText(
            text = "${equivFocalMm}mm",
            color = TextPrimary,
            size = 11,
            weight = FontWeight.Bold,
        )
        if (isRecording) {
            MonoText(
                text = "DIGI",
                color = LiveGreen,
                size = 9,
                weight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun ZoomRulerTrack(
    topology: OpticalZoomMapper.ZoomTopology,
    minZ: Float,
    maxZ: Float,
    activeFrac: Float,
    onTrackWidth: (Float) -> Unit,
    mapOffsetToZoom: (Float) -> Float,
    onDragValue: (Float) -> Unit,
    onCommitValue: (Float) -> Unit,
    latestZoom: () -> Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .semantics { contentDescription = "Continuous Ultrawide to Telephoto Zoom Slider" }
            .onSizeChanged { onTrackWidth(it.width.toFloat().coerceAtLeast(1f)) }
            .pointerInput(topology) {
                detectTapGestures { offset ->
                    val z = mapOffsetToZoom(offset.x)
                    onDragValue(z)
                    onCommitValue(z)
                }
            }
            .pointerInput(topology) {
                detectDragGestures(
                    onDragStart = { offset ->
                        val z = mapOffsetToZoom(offset.x)
                        onDragValue(z)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val z = mapOffsetToZoom(change.position.x)
                        onDragValue(z)
                    },
                    onDragEnd = { onCommitValue(latestZoom()) },
                    onDragCancel = { onCommitValue(latestZoom()) },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
            val w = size.width
            val midY = size.height * 0.56f
            val ticks = 36

            for (i in 0..ticks) {
                val f = i.toFloat() / ticks
                val x = f * w
                val isMajor = i % 6 == 0
                val tickH = if (isMajor) 10.dp.toPx() else 5.dp.toPx()
                drawLine(
                    color = if (f <= activeFrac) FilmAmber.copy(alpha = 0.55f) else HairlineRule,
                    start = Offset(x, midY - tickH * 0.5f),
                    end = Offset(x, midY + tickH * 0.5f),
                    strokeWidth = if (isMajor) 1.4.dp.toPx() else 1.dp.toPx(),
                )
            }

            topology.stops.forEach { stop ->
                val f = OpticalZoomMapper.zoomToFraction(stop.opticalZoom, minZ, maxZ)
                val sx = f * w
                drawLine(
                    color = TextPrimary.copy(alpha = 0.85f),
                    start = Offset(sx, 0f),
                    end = Offset(sx, 7.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                )
            }

            drawLine(
                color = HairlineRule,
                start = Offset(0f, midY),
                end = Offset(w, midY),
                strokeWidth = 1.5.dp.toPx(),
            )
            val needleX = (activeFrac * w).coerceIn(0f, w)
            drawLine(
                color = FilmAmber,
                start = Offset(0f, midY),
                end = Offset(needleX, midY),
                strokeWidth = 2.5.dp.toPx(),
            )
            drawLine(
                color = FilmVermilion,
                start = Offset(needleX, 1.dp.toPx()),
                end = Offset(needleX, size.height - 1.dp.toPx()),
                strokeWidth = 2.2.dp.toPx(),
            )
            drawCircle(
                color = FilmAmber,
                radius = 4.dp.toPx(),
                center = Offset(needleX, midY),
            )
        }
    }
}
