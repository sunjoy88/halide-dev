package com.cinemacamera.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemacamera.app.OpticalZoomMapper
import com.cinemacamera.domain.CaptureMode
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.LiveExposureReadout
import com.cinemacamera.domain.RollState
import com.cinemacamera.domain.SensorInfo
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val STANDARD_ISO_STOPS = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400)

/** Engraved machined chassis plate seam (1dp shadow above 1dp highlight). */
@Composable
fun MachinedSeamDivider(
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
) {
    if (vertical) {
        Row(modifier = modifier.fillMaxHeight().width(2.dp)) {
            Box(modifier = Modifier.fillMaxHeight().width(1.dp).background(SeamShadow))
            Box(modifier = Modifier.fillMaxHeight().width(1.dp).background(SeamHighlight))
        }
    } else {
        Column(modifier = modifier.fillMaxWidth().height(2.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(SeamShadow))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(SeamHighlight))
        }
    }
}

/** Recessed smoked instrument gauge window with inner bevel shadow. */
@Composable
fun RecessedGaugeWell(
    modifier: Modifier = Modifier,
    radius: Dp = 6.dp,
    borderColor: Color = GaugeWellEdge,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(GaugeWellBg)
            .border(1.dp, borderColor, shape),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xDD020203), Color.Transparent),
                    ),
                ),
        )
        content()
    }
}

/**
 * Top Rangefinder recessed Manual ISO + Auto (`A`) dial window.
 * Horizontally scrubs between `A` (Auto ISO) and hardware ISO stops;
 * double-tap resets smoothly to `A`.
 */
@Composable
fun BrassIsoRulerDial(
    isAuto: Boolean,
    manualIso: Int,
    liveIso: Int,
    isoMin: Int,
    isoMax: Int,
    onIsoChange: (iso: Int?, commit: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 42.dp,
) {
    val haptics = LocalHapticFeedback.current
    val stops = remember(isoMin, isoMax) {
        val hwStops = STANDARD_ISO_STOPS.filter { it in isoMin..isoMax }
            .ifEmpty { listOf(isoMin, ((isoMin + isoMax) / 2).coerceAtLeast(isoMin), isoMax).distinct().sorted() }
        listOf(0) + hwStops
    }

    val targetIndex = remember(isAuto, manualIso, stops) {
        if (isAuto) 0f
        else stops.drop(1).withIndex().minByOrNull { abs(it.value - manualIso) }?.index?.plus(1)?.toFloat() ?: 1f
    }

    var dragging by remember { mutableStateOf(false) }
    var dragIndex by remember { mutableFloatStateOf(targetIndex) }
    LaunchedEffect(targetIndex, dragging) {
        if (!dragging) dragIndex = targetIndex
    }

    val animatedIndex by animateFloatAsState(
        targetValue = if (dragging) dragIndex else targetIndex,
        animationSpec = if (dragging) tween(0) else spring(stiffness = Spring.StiffnessMediumLow),
        label = "isoDialScroll",
    )

    var lastTickBucket by remember { mutableIntStateOf(-1) }
    val latestOnChange by rememberUpdatedState(onIsoChange)
    val latestStops by rememberUpdatedState(stops)
    val stepPx = with(LocalDensity.current) { 34.dp.toPx() }
    val activeIdxRounded = animatedIndex.roundToInt().coerceIn(0, stops.lastIndex)
    val activeStopVal = stops[activeIdxRounded]

    val a11yText = if (isAuto) {
        "Exposure ISO dial: Auto (live ISO ${if (liveIso > 0) liveIso else manualIso}). Drag horizontally to set manual ISO, double tap for Auto."
    } else {
        "Exposure ISO dial: Manual ISO $manualIso. Drag horizontally to adjust, double tap for Auto."
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 152.dp, minHeight = 48.dp)
            .semantics { contentDescription = a11yText }
            .pointerInput(stops) {
                detectTapGestures(
                    onDoubleTap = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestOnChange(null, true)
                    },
                    onTap = { tapOffset ->
                        val center = size.width * 0.5f
                        val dir = if (tapOffset.x < center - 24f) -1 else if (tapOffset.x > center + 24f) 1 else 0
                        if (dir != 0) {
                            val nextIdx = (dragIndex.roundToInt() + dir).coerceIn(0, latestStops.lastIndex)
                            val nextStop = latestStops[nextIdx]
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            latestOnChange(if (nextStop == 0) null else nextStop, true)
                        }
                    },
                )
            }
            .pointerInput(stops, stepPx) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        dragIndex = targetIndex
                        lastTickBucket = dragIndex.roundToInt()
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val deltaIdx = -dragAmount / stepPx.coerceAtLeast(1f)
                        dragIndex = (dragIndex + deltaIdx).coerceIn(0f, latestStops.lastIndex.toFloat())
                        val snappedIdx = dragIndex.roundToInt().coerceIn(0, latestStops.lastIndex)
                        if (snappedIdx != lastTickBucket) {
                            lastTickBucket = snappedIdx
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val st = latestStops[snappedIdx]
                            latestOnChange(if (st == 0) null else st, false)
                        }
                    },
                    onDragEnd = {
                        dragging = false
                        val snappedIdx = dragIndex.roundToInt().coerceIn(0, latestStops.lastIndex)
                        dragIndex = snappedIdx.toFloat()
                        val st = latestStops[snappedIdx]
                        latestOnChange(if (st == 0) null else st, true)
                    },
                    onDragCancel = {
                        dragging = false
                        val snappedIdx = dragIndex.roundToInt().coerceIn(0, latestStops.lastIndex)
                        val st = latestStops[snappedIdx]
                        latestOnChange(if (st == 0) null else st, true)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        RecessedGaugeWell(
            modifier = Modifier
                .fillMaxWidth()
                .height(height),
            radius = 7.dp,
        ) {
            // Engraved ticks + glowing brass triangle pointer
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val cx = w * 0.5f
                val subSteps = 4
                val totalSub = (stops.size - 1) * subSteps
                val minVisibleX = 8.dp.toPx()
                val maxVisibleX = w - 8.dp.toPx()

                for (s in 0..totalSub) {
                    val fIdx = s.toFloat() / subSteps
                    val tx = cx + (fIdx - animatedIndex) * stepPx
                    if (tx < minVisibleX || tx > maxVisibleX) continue
                    val isMajor = s % subSteps == 0
                    val isSelectedTick = isMajor && abs(fIdx - activeIdxRounded) < 0.05f
                    val distAlpha = (1f - (abs(tx - cx) / (w * 0.55f))).coerceIn(0.22f, 1f)
                    val tickH = if (isMajor) 7.5.dp.toPx() else 4.dp.toPx()
                    val tickYBottom = h - 7.5.dp.toPx()
                    drawLine(
                        color = when {
                            isSelectedTick -> BrassHighlight
                            isMajor -> InkMuted.copy(alpha = distAlpha)
                            else -> Color(0xFF4D525C).copy(alpha = distAlpha)
                        },
                        start = Offset(tx, tickYBottom - tickH),
                        end = Offset(tx, tickYBottom),
                        strokeWidth = if (isSelectedTick) 1.6.dp.toPx() else 1.dp.toPx(),
                    )
                }

                // Glowing brass index triangle at bottom center
                val ptrW = 8.dp.toPx()
                val ptrH = 5.dp.toPx()
                val base = h - 1.5.dp.toPx()
                val ptrPath = Path().apply {
                    moveTo(cx, base - ptrH)
                    lineTo(cx + ptrW * 0.5f, base)
                    lineTo(cx - ptrW * 0.5f, base)
                    close()
                }
                drawPath(ptrPath, color = BrassHighlight)
            }

            // Tabular stop numerals anchored cleanly above ticks
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, top = 4.dp, end = 6.dp)
                    .clip(RoundedCornerShape(4.dp)),
            ) {
                val boxWidthPx = with(LocalDensity.current) { maxWidth.toPx() }
                val labelW = 40.dp
                val labelHalfPx = with(LocalDensity.current) { (labelW * 0.5f).toPx() }
                stops.forEachIndexed { idx, stopVal ->
                    val relPx = (idx - animatedIndex) * stepPx
                    val xCenterPx = boxWidthPx * 0.5f + relPx
                    if (xCenterPx > labelHalfPx * 0.4f && xCenterPx < boxWidthPx - labelHalfPx * 0.4f) {
                        val isCenter = idx == activeIdxRounded
                        val distFrac = (abs(relPx) / (boxWidthPx * 0.52f)).coerceIn(0f, 1f)
                        val label = when {
                            stopVal == 0 && isCenter -> "[A]"
                            stopVal == 0 -> "A"
                            isCenter -> "[$stopVal]"
                            else -> "$stopVal"
                        }
                        Box(
                            modifier = Modifier
                                .width(labelW)
                                .offset { IntOffset((xCenterPx - labelHalfPx).roundToInt(), 0) },
                            contentAlignment = Alignment.Center,
                        ) {
                            MonoText(
                                text = label,
                                color = if (isCenter) BrassHighlight else InkMuted.copy(alpha = (1f - distFrac * 0.6f).coerceIn(0.35f, 0.9f)),
                                size = 10,
                                weight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Recessed 35mm film canister hardware slot displaying active film stock emulsion / roll state.
 */
@Composable
fun FilmCanisterButton(
    settings: CaptureSettings,
    activeStock: FilmStock?,
    rollState: RollState,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isFilm = settings.colorPipelineMode == ColorPipelineMode.FILM_STOCK && activeStock != null
    val canisterBg = if (isFilm) parseHexColor(activeStock!!.badge.bgHex, CardSurface) else ElevatedSurface
    val canisterAccent = if (isFilm) parseHexColor(activeStock!!.badge.accentHex, BrassMid) else LiveGreen
    val canisterFg = contrastForegroundFor(canisterBg)
    val stockShort = if (isFilm) {
        activeStock!!.name.uppercase()
            .replace("CINESTILL ", "")
            .replace("FUJICHROME ", "")
            .replace("KODAK ", "")
            .replace("ILFORD ", "")
            .replace(Regex("\\s+\\d{2,4}$"), "")
            .take(6)
    } else {
        settings.logProfile.name.take(5)
    }
    val subIso = if (isFilm) activeStock!!.boxIso.toString() else "LOG"
    val rollBadge = when {
        rollState.enabled -> String.format(Locale.US, "ROLL %02d", rollState.rollNumber)
        isFilm -> "69 STK"
        else -> "PRO LOG"
    }

    RecessedGaugeWell(
        modifier = modifier
            .defaultMinSize(minWidth = 82.dp, minHeight = 76.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Film stock $stockShort $subIso, tap to choose film look"
            },
        radius = 8.dp,
        borderColor = if (expanded) BrassHighlight else GaugeWellEdge,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            MonoText(
                text = "FILM",
                color = InkEngraved,
                size = 9,
                weight = FontWeight.Bold,
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                // 35mm metal film cartridge + label wrap
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(width = 14.dp, height = 3.dp)
                            .clip(RoundedCornerShape(topStart = 1.dp, topEnd = 1.dp))
                            .background(InkMuted),
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 32.dp, height = 38.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color(0xFF1E2025))
                            .border(1.dp, Color(0xFF4C525E), RoundedCornerShape(3.dp))
                            .padding(1.5.dp),
                    ) {
                        Row(modifier = Modifier.fillMaxSize().background(canisterBg)) {
                            Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(canisterAccent))
                            Column(
                                modifier = Modifier.fillMaxSize().padding(vertical = 2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceEvenly,
                            ) {
                                androidx.compose.material3.Text(
                                    text = stockShort.uppercase(Locale.US),
                                    color = canisterFg,
                                    fontSize = 6.5.sp,
                                    fontFamily = BarlowCondensed,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                androidx.compose.material3.Text(
                                    text = subIso.uppercase(Locale.US),
                                    color = canisterFg,
                                    fontSize = 7.sp,
                                    fontFamily = BarlowCondensed,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                // Perforated 35mm film tongue leader + ROLL tag
                Column(
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 25.dp, height = 19.dp)
                            .background(Color(0xFF282B31))
                            .border(0.75.dp, Color(0xFF474C56)),
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val holeW = 3.dp.toPx()
                            val holeH = 2.5.dp.toPx()
                            val step = 6.dp.toPx()
                            var hx = 3.dp.toPx()
                            while (hx + holeW <= size.width - 2.dp.toPx()) {
                                drawRect(GaugeWellBg, Offset(hx, 2.dp.toPx()), Size(holeW, holeH))
                                drawRect(GaugeWellBg, Offset(hx, size.height - 4.5.dp.toPx()), Size(holeW, holeH))
                                hx += step
                            }
                        }
                    }
                    MonoText(
                        text = rollBadge,
                        color = BrassHighlight,
                        size = 7,
                        weight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 2.dp),
                    )
                }
            }
        }
    }
}

/**
 * Tactile machined shutter / CINE record trigger with 32 radial knurled ridges,
 * deep crimson anodized collar, and brushed brass center plunger.
 */
@Composable
fun KnurledShutterButton(
    isCine: Boolean,
    isRecording: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 76.dp,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.92f
            busy -> 0.94f
            else -> 1.0f
        },
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "knurledShutterScale",
    )
    val collarColor by animateColorAsState(
        targetValue = if (isCine && isRecording) RecSignalRed else ShutterCrimson,
        animationSpec = tween(180),
        label = "shutterCollar",
    )

    Box(
        modifier = modifier
            .size(buttonSize)
            .scale(scale)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
            .semantics {
                contentDescription = if (isCine) {
                    if (isRecording) "Stop Video Recording" else "Start Video Recording"
                } else {
                    "Capture Photograph"
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val cx = w * 0.5f
            val cy = w * 0.5f
            val rOuter = w * 0.49f

            // Outer dark machined skirt
            drawCircle(color = Color(0xFF191B20), radius = rOuter, center = Offset(cx, cy))
            drawCircle(
                color = Color(0xFF3E424C),
                radius = rOuter - 0.8.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 1.2.dp.toPx()),
            )

            // 32 radial knurled notches
            val rKnurlInner = rOuter * 0.80f
            val rKnurlOuter = rOuter * 0.98f
            val tickStroke = 1.6.dp.toPx()
            for (k in 0 until 32) {
                val angle = (k * 2.0 * PI / 32.0)
                val x1 = cx + (rKnurlInner * cos(angle)).toFloat()
                val y1 = cy + (rKnurlInner * sin(angle)).toFloat()
                val x2 = cx + (rKnurlOuter * cos(angle)).toFloat()
                val y2 = cy + (rKnurlOuter * sin(angle)).toFloat()
                drawLine(Color(0xFF3A3E48), Offset(x1, y1), Offset(x2, y2), strokeWidth = tickStroke, cap = StrokeCap.Round)
            }

            // Recessed bezel groove + crimson collar ring
            drawCircle(color = GaugeWellBg, radius = rOuter * 0.78f, center = Offset(cx, cy))
            drawCircle(color = collarColor, radius = rOuter * 0.72f, center = Offset(cx, cy))

            if (isCine && isRecording) {
                // CINE active stop indicator: glowing crimson face + rounded stop square
                drawCircle(color = GaugeWellBg, radius = rOuter * 0.54f, center = Offset(cx, cy))
                val sq = rOuter * 0.58f
                drawRoundRect(
                    color = RecSignalRed,
                    topLeft = Offset(cx - sq * 0.5f, cy - sq * 0.5f),
                    size = Size(sq, sq),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
                drawRoundRect(
                    color = BrassHighlight.copy(alpha = 0.85f),
                    topLeft = Offset(cx - sq * 0.5f, cy - sq * 0.5f),
                    size = Size(sq, sq),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            } else {
                // Brushed brass center plunger
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(BrassHighlight, BrassMid, BrassDim),
                        center = Offset(cx - rOuter * 0.10f, cy - rOuter * 0.12f),
                        radius = rOuter * 0.65f,
                    ),
                    radius = rOuter * 0.50f,
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = BrassHighlight.copy(alpha = 0.75f),
                    radius = rOuter * 0.50f,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.dp.toPx()),
                )
                if (isCine) {
                    // Subtle crimson inner tally center for CINE standby distinction
                    drawCircle(color = RecSignalRed, radius = rOuter * 0.16f, center = Offset(cx, cy))
                }
            }
        }
    }
}

/**
 * Smoked horizontal focal-length mechanical selector window displaying ONLY the device's
 * detected 35mm-equivalent optical focal stops (e.g. `15 · [24] · 50 · 100`).
 * Supports tapping any stop directly or horizontal drag for continuous zoom + Vernier reveal.
 */
@Composable
fun FocalTrackWindow(
    topology: OpticalZoomMapper.ZoomTopology,
    currentZoom: Float,
    equivFocalMm: Int,
    onZoomDrag: (Float) -> Unit,
    onZoomCommit: (Float) -> Unit,
    onSelectOpticalStop: (OpticalZoomMapper.OpticalStop) -> Unit,
    onExpandVernier: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    windowHeight: Dp = 38.dp,
) {
    val haptics = LocalHapticFeedback.current
    val marks = remember(topology.quickMarks, topology.stops, topology.defaultEquivFocalMm) {
        val list = topology.quickMarks.take(4).ifEmpty { listOf(1.0f, 2.0f) }
        list.map { zoomMark ->
            val opticalStop = topology.stops.firstOrNull { abs(it.opticalZoom - zoomMark) < 0.08f }
            val mm = opticalStop?.equivFocalMm ?: (topology.defaultEquivFocalMm * zoomMark).roundToInt()
            Triple(zoomMark, mm, opticalStop)
        }
    }

    val minZ = (marks.firstOrNull()?.first ?: topology.minZoom).coerceAtLeast(0.4f)
    val maxZ = maxOf(topology.maxZoom, marks.lastOrNull()?.first ?: minZ)
    val activeIdx = remember(marks, currentZoom) {
        marks.withIndex().minByOrNull { abs(it.value.first - currentZoom) }?.index ?: 0
    }
    val targetSlotFrac = remember(marks, currentZoom) {
        if (marks.size <= 1) {
            0.5f
        } else {
            val zVals = marks.map { it.first }
            val slotFloat = when {
                currentZoom <= zVals.first() -> 0f
                currentZoom >= zVals.last() -> zVals.lastIndex.toFloat()
                else -> {
                    var seg = 0
                    for (i in 0 until zVals.lastIndex) {
                        if (currentZoom >= zVals[i] && currentZoom <= zVals[i + 1]) {
                            seg = i
                            break
                        }
                    }
                    val span = (zVals[seg + 1] - zVals[seg]).coerceAtLeast(1e-4f)
                    seg + ((currentZoom - zVals[seg]) / span).coerceIn(0f, 1f)
                }
            }
            ((slotFloat + 0.5f) / marks.size.toFloat()).coerceIn(0.08f, 0.92f)
        }
    }
    val lugFrac by animateFloatAsState(
        targetValue = targetSlotFrac,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "focalLugFrac",
    )

    var widthPx by remember { mutableFloatStateOf(1f) }
    var lastHapticIdx by remember { mutableIntStateOf(-1) }
    val latestOnDrag by rememberUpdatedState(onZoomDrag)
    val latestOnCommit by rememberUpdatedState(onZoomCommit)
    val latestExpand by rememberUpdatedState(onExpandVernier)

    val hPadPx = with(LocalDensity.current) { 4.dp.toPx() }
    val lugHalfPx = with(LocalDensity.current) { 6.dp.toPx() }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 116.dp, minHeight = 52.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(marks, widthPx) {
                detectTapGestures { offset ->
                    val usable = (widthPx - hPadPx * 2f).coerceAtLeast(1f)
                    val tapFrac = ((offset.x - hPadPx) / usable).coerceIn(0f, 0.9999f)
                    val idx = (tapFrac * marks.size).toInt().coerceIn(0, marks.lastIndex)
                    val (zoomMark, _, opticalStop) = marks[idx]
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (opticalStop != null) onSelectOpticalStop(opticalStop) else latestOnCommit(zoomMark)
                }
            }
            .pointerInput(marks, minZ, maxZ, widthPx) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        latestExpand(true)
                        lastHapticIdx = -1
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val usable = (widthPx - hPadPx * 2f).coerceAtLeast(1f)
                        val frac = ((change.position.x - hPadPx) / usable).coerceIn(0f, 1f)
                        val z = OpticalZoomMapper.fractionToZoom(frac, minZ, maxZ)
                        val bucket = (frac * 18f).roundToInt()
                        if (bucket != lastHapticIdx) {
                            lastHapticIdx = bucket
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestOnDrag(z)
                    },
                    onDragEnd = {
                        latestOnCommit(currentZoom)
                        latestExpand(false)
                    },
                    onDragCancel = {
                        latestOnCommit(currentZoom)
                        latestExpand(false)
                    },
                )
            }
            .semantics {
                contentDescription = "Focal length selector ${equivFocalMm}mm. Tap stop or drag horizontally to zoom."
            },
        contentAlignment = Alignment.Center,
    ) {
        val usableLugPx = (widthPx - hPadPx * 2f).coerceAtLeast(0f)
        val rawCenterPx = if (usableLugPx > lugHalfPx * 2f) {
            (hPadPx + lugFrac * usableLugPx).coerceIn(lugHalfPx, (widthPx - lugHalfPx).coerceAtLeast(lugHalfPx))
        } else {
            widthPx * 0.5f
        }
        val lugX = (rawCenterPx - lugHalfPx).roundToInt()

        // Protruding top & bottom mechanical slider lugs straddling the smoked window
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .offset { IntOffset(lugX, 1) }
                .size(width = 12.dp, height = 7.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0xFF2B2E35))
                .border(1.dp, BrassDim, RoundedCornerShape(2.dp)),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset { IntOffset(lugX, -1) }
                .size(width = 12.dp, height = 7.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0xFF2B2E35))
                .border(1.dp, BrassDim, RoundedCornerShape(2.dp)),
        )

        RecessedGaugeWell(
            modifier = Modifier
                .fillMaxWidth()
                .height(windowHeight),
            radius = 6.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                marks.forEachIndexed { idx, (_, mm, _) ->
                    val isAct = idx == activeIdx
                    val displayedMm = if (isAct && abs(currentZoom - marks[idx].first) > 0.15f) {
                        "[${equivFocalMm}]"
                    } else if (isAct) {
                        "[$mm]"
                    } else {
                        "$mm"
                    }
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        MonoText(
                            text = displayedMm,
                            color = if (isAct) BrassHighlight else InkMuted,
                            size = 10,
                            weight = if (isAct) FontWeight.Bold else FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Recessed mechanical rocker pill switching cleanly between `STILL` (`Camera`) and `CINE` (`Video`).
 */
@Composable
fun MechanicalModeToggle(
    captureMode: CaptureMode,
    isRecording: Boolean,
    onSelect: (CaptureMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isCine = captureMode == CaptureMode.VIDEO
    val keyOffset by animateDpAsState(
        targetValue = if (isCine) 35.dp else 3.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "modeKnobSlide",
    )

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 72.dp, minHeight = 48.dp)
            .semantics {
                contentDescription = if (isCine) "Capture mode Cinema Video, tap to switch" else "Capture mode Still Film, tap to switch"
            },
        contentAlignment = Alignment.Center,
    ) {
        RecessedGaugeWell(
            modifier = Modifier.size(width = 72.dp, height = 34.dp),
            radius = 17.dp,
        ) {
            // Sliding metallic keycap under active glyph
            val keycapBg = if (isCine) Color(0xFF291517) else Color(0xFF23252C)
            val keycapRim = if (isCine) RecSignalRed else BrassMid
            Box(
                modifier = Modifier
                    .offset(x = keyOffset, y = 3.dp)
                    .size(width = 34.dp, height = 28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(keycapBg)
                    .border(1.dp, keycapRim, RoundedCornerShape(14.dp)),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(enabled = !isRecording, role = Role.Tab) { onSelect(CaptureMode.PHOTO) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MFilmIcons.StillCamera,
                        contentDescription = "Still Photography Mode",
                        tint = if (!isCine) BrassHighlight else TextFaint,
                        modifier = Modifier.size(17.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(enabled = !isRecording, role = Role.Tab) { onSelect(CaptureMode.VIDEO) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MFilmIcons.CineCamera,
                        contentDescription = "Cinema Video Mode",
                        tint = if (isCine) RecSignalRed else TextFaint,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }
        }
    }
}

/**
 * Beveled 35mm slide mount framing latest Darkroom capture + frame counter badge.
 */
@Composable
fun DarkroomSlideThumb(
    thumbBitmap: Bitmap?,
    rollState: RollState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 74.dp,
    height: Dp = 54.dp,
) {
    RecessedGaugeWell(
        modifier = modifier
            .size(width = width, height = height)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Open Darkroom Gallery" },
        radius = 7.dp,
        borderColor = if (rollState.enabled && rollState.frameCount > 0) BrassMid else GaugeWellEdge,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                // Physical 35mm off-white cardboard slide frame
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 2.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xFFD8D6CF))
                        .border(1.dp, Color(0xFF52565E), RoundedCornerShape(2.dp))
                        .padding(2.5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbBitmap != null) {
                        Image(
                            bitmap = thumbBitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize().background(GaugeWellBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MFilmIcons.GalleryGrid,
                                contentDescription = null,
                                tint = InkMuted,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
                if (rollState.enabled && rollState.frameCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .clip(RoundedCornerShape(2.dp))
                            .background(AnodizedDeckLow)
                            .border(0.75.dp, BrassMid, RoundedCornerShape(2.dp))
                            .padding(horizontal = 3.dp, vertical = 0.5.dp),
                    ) {
                        MonoText(
                            text = String.format(Locale.US, "%02d", rollState.frameCount),
                            color = BrassHighlight,
                            size = 7,
                            weight = FontWeight.Bold,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            MonoText(
                text = "DARKROOM",
                color = InkMuted,
                size = 7,
                weight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Recessed telemetry bezel directly along bottom optical viewfinder edge (`1/250s   f/1.8   ISO 200      EV +0.0`).
 */
@Composable
fun ViewfinderTelemetryBezel(
    isCine: Boolean,
    isRecording: Boolean,
    timecodeText: String,
    settings: CaptureSettings,
    activeSensor: SensorInfo?,
    liveExposure: LiveExposureReadout,
    equivFocalMm: Int,
    rollState: RollState,
    modifier: Modifier = Modifier,
) {
    val shutterNs = when {
        !settings.exposure.auto -> settings.exposure.effectiveShutterNs(settings.fps)
        liveExposure.shutterNs > 0L -> liveExposure.shutterNs
        else -> 0L
    }
    val shutterStr = formatShutterSpeed(shutterNs)
    val apertureStr = activeSensor?.aperture?.takeIf { it > 0.4f }?.let {
        String.format(Locale.US, "f/%.1f", it)
    } ?: ""
    val isoVal = when {
        !settings.exposure.auto -> settings.exposure.iso
        liveExposure.iso > 0 -> liveExposure.iso
        else -> settings.exposure.iso
    }
    val evStr = String.format(Locale.US, "EV %+.1f", settings.filmPushEv)
    val evNonZero = abs(settings.filmPushEv) > 0.04f

    Column(modifier = modifier.fillMaxWidth().background(GaugeWellBg)) {
        MachinedSeamDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!isCine) {
                val leftParts = buildList {
                    if (shutterStr.isNotEmpty()) add(shutterStr) else add("AUTO")
                    if (apertureStr.isNotEmpty()) add(apertureStr)
                    if (isoVal > 0) add("ISO $isoVal")
                    if (rollState.enabled) add("#${rollState.rollNumber} ${rollState.frameCount}/${rollState.capacity}")
                }.joinToString("   ")
                MonoText(
                    text = leftParts,
                    color = InkEngraved,
                    size = 11,
                    weight = FontWeight.Medium,
                    modifier = Modifier.weight(1f, fill = false),
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (isRecording) RecSignalRed else TextFaint),
                    )
                    val cineLine = buildList {
                        add("${if (isRecording) "REC" else "STBY"}  $timecodeText")
                        add("${settings.fps}P")
                        if (shutterStr.isNotEmpty()) add(shutterStr)
                        if (isoVal > 0) add("ISO $isoVal")
                        if (apertureStr.isNotEmpty()) add(apertureStr)
                        add("${equivFocalMm}mm")
                    }.joinToString(" · ")
                    MonoText(
                        text = cineLine,
                        color = if (isRecording) SpecRedText else InkEngraved,
                        size = 10,
                        weight = FontWeight.Bold,
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))
            MonoText(
                text = evStr,
                color = if (evNonZero) BrassHighlight else InkEngraved,
                size = 11,
                weight = if (evNonZero) FontWeight.Bold else FontWeight.Medium,
            )
        }
        MachinedSeamDivider()
    }
}

internal fun formatShutterSpeed(ns: Long): String {
    if (ns <= 0L) return ""
    val sec = ns / 1_000_000_000.0
    return when {
        sec >= 0.99 -> String.format(Locale.US, "%.1f\"", sec)
        sec >= 0.25 -> String.format(Locale.US, "%.2fs", sec)
        else -> {
            val denom = (1_000_000_000.0 / ns).roundToInt().coerceAtLeast(1)
            "1/${denom}s"
        }
    }
}
