package com.cinemacamera.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.cinemacamera.app.OpticalZoomMapper
import com.cinemacamera.domain.AfPointStatus
import com.cinemacamera.domain.CaptureMode
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmCategory
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.FocusPointState
import com.cinemacamera.domain.LiveExposureReadout
import com.cinemacamera.domain.LogProfile
import com.cinemacamera.domain.OutputMode
import com.cinemacamera.domain.SensorInfo
import com.cinemacamera.domain.StillCaptureFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Engraved machined chassis plate seam (1dp shadow above 1dp chrome outline). */
@Composable
fun MachinedSeamDivider(
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
) {
    if (vertical) {
        Row(modifier = modifier.fillMaxHeight().width(2.dp)) {
            Box(modifier = Modifier.fillMaxHeight().width(1.dp).background(SeamShadow))
            Box(modifier = Modifier.fillMaxHeight().width(1.dp).background(K1000OutlineSubtle))
        }
    } else {
        Column(modifier = modifier.fillMaxWidth().height(2.dp)) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(SeamShadow))
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(K1000OutlineSubtle))
        }
    }
}

/** Pentax K1000 Classic Chrome 2dp solid #C8CDD4 trim rail. */
@Composable
fun K1000ChromeTrimDivider(
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
) {
    if (vertical) {
        Row(modifier = modifier.fillMaxHeight().width(2.dp)) {
            Box(modifier = Modifier.fillMaxHeight().width(2.dp).background(K1000SecondaryChrome))
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(K1000SecondaryChrome),
        )
    }
}

/**
 * Brushed gunmetal-chrome chassis surface (`.brushed-chassis` from Stitch K1000 Classic Chrome):
 * horizontal metallic reflection sweep with 1dp alternating brushed striations and top specular edge.
 */
@Composable
fun BrushedChassisBackground(
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        drawRect(
            brush = Brush.horizontalGradient(
                0.00f to K1000ChassisStop0,
                0.26f to K1000ChassisStop1,
                0.50f to K1000ChassisStop2,
                0.76f to K1000ChassisStop3,
                1.00f to K1000ChassisStop4,
            ),
        )
        val band = 1.dp.toPx().coerceAtLeast(1f)
        var y = 0f
        var row = 0
        while (y < size.height) {
            drawRect(
                color = if (row % 2 == 0) Color.White.copy(alpha = 0.04f) else Color.Black.copy(alpha = 0.12f),
                topLeft = Offset(0f, y),
                size = Size(size.width, band),
            )
            y += band
            row++
        }
        // Top specular rim & bottom recessed shadow
        drawLine(
            color = Color.White.copy(alpha = 0.22f),
            start = Offset(0f, 0.5f),
            end = Offset(size.width, 0.5f),
            strokeWidth = 1.dp.toPx(),
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)),
                startY = (size.height - 4.dp.toPx()).coerceAtLeast(0f),
                endY = size.height,
            ),
            topLeft = Offset(0f, (size.height - 4.dp.toPx()).coerceAtLeast(0f)),
            size = Size(size.width, 4.dp.toPx()),
        )
    }
}

/**
 * Pentax K1000 pebble-grain black vulcanite leatherette deck (`.brushed-deck` from Stitch):
 * deep #16171A textured leatherette with vertical shading and inset top shadow beneath the
 * 2dp `#C8CDD4` classic chrome trim rail.
 */
@Composable
fun K1000LeatheretteDeckBackground(
    modifier: Modifier = Modifier,
    topChromeRail: Boolean = true,
) {
    Canvas(modifier = modifier.background(K1000DeckBase)) {
        val step = 6.5.dp.toPx()
        val r = 1.35.dp.toPx()
        val cols = (size.width / step).toInt() + 1
        val rows = (size.height / step).toInt() + 1
        for (row in 0..rows) {
            val rowOffset = if (row % 2 == 0) 0f else step * 0.5f
            val y = row * step
            for (col in 0..cols) {
                val hash = ((row * 73856093) xor (col * 19349663)) and 0xFF
                val jitterX = ((hash and 0x0F) / 15f - 0.5f) * step * 0.34f
                val jitterY = (((hash shr 4) and 0x0F) / 15f - 0.5f) * step * 0.34f
                val x = col * step + rowOffset + jitterX
                val py = y + jitterY
                drawCircle(
                    color = K1000VulcanitePebbleLo,
                    radius = r * 1.15f,
                    center = Offset(x + 0.5f, py + 0.7f),
                )
                drawCircle(
                    color = if ((hash and 1) == 0) K1000VulcanitePebbleHi else Color(0xFF1A1C21),
                    radius = r,
                    center = Offset(x, py),
                )
            }
        }
        // Stitch vertical vignette overlay
        drawRect(
            brush = Brush.verticalGradient(
                0.00f to Color.Black.copy(alpha = 0.30f),
                0.20f to Color.Black.copy(alpha = 0.08f),
                1.00f to Color.Black.copy(alpha = 0.36f),
            ),
        )
        // Inset top shadow under the chrome trim rail
        val shadowH = 6.dp.toPx()
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent),
                startY = 0f,
                endY = shadowH,
            ),
            size = Size(size.width, shadowH),
        )
        if (topChromeRail) {
            drawRect(
                color = K1000SecondaryChrome,
                topLeft = Offset.Zero,
                size = Size(size.width, 2.dp.toPx()),
            )
        }
    }
}

/** Recessed instrument glass surface (`.recessed-glass` from Stitch). */
@Composable
fun RecessedGaugeWell(
    modifier: Modifier = Modifier,
    radius: Dp = 6.dp,
    borderColor: Color = K1000Outline,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(listOf(K1000RecessedTop, K1000RecessedBottom)),
            )
            .drawWithContent {
                drawContent()
                val shadowH = 4.dp.toPx()
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color(0x99000000), Color.Transparent),
                        startY = 0f,
                        endY = shadowH,
                    ),
                    size = Size(size.width, shadowH),
                )
            }
            .let { if (borderColor != Color.Transparent) it.border(1.dp, borderColor, shape) else it },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * Centered Above Shutter: Prime Lens Detent Pill (`recessed-glass`, rounded-full).
 * Shows the device's real 35mm-equivalent optical focal stops (e.g. `15mm · 24mm · 50mm · 100mm`).
 * Tap any focal length to jump cleanly; drag horizontally across the pill to open continuous Vernier zoom.
 */
@Composable
fun K1000PrimeLensPill(
    topology: OpticalZoomMapper.ZoomTopology,
    currentZoom: Float,
    equivFocalMm: Int,
    onZoomDrag: (Float) -> Unit,
    onZoomCommit: (Float) -> Unit,
    onSelectOpticalStop: (OpticalZoomMapper.OpticalStop) -> Unit,
    onExpandVernier: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    compact: Boolean = false,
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

    var widthPx by remember { mutableFloatStateOf(1f) }
    var lastHapticBucket by remember { mutableIntStateOf(-1) }
    var dragZoom by remember { mutableFloatStateOf(currentZoom) }
    val latestZoom by rememberUpdatedState(currentZoom)
    val latestOnDrag by rememberUpdatedState(onZoomDrag)
    val latestOnCommit by rememberUpdatedState(onZoomCommit)
    val latestExpand by rememberUpdatedState(onExpandVernier)
    val hPadPx = with(LocalDensity.current) { 10.dp.toPx() }

    RecessedGaugeWell(
        modifier = modifier
            .height(if (compact) 34.dp else 38.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(marks, minZ, maxZ, widthPx) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        dragZoom = latestZoom
                        lastHapticBucket = -1
                        val usable = (widthPx - hPadPx * 2f).coerceAtLeast(1f)
                        val frac = ((startOffset.x - hPadPx) / usable).coerceIn(0f, 1f)
                        val z = OpticalZoomMapper.fractionToZoom(frac, minZ, maxZ)
                        dragZoom = z
                        latestExpand(false)
                        latestOnDrag(z)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val usable = (widthPx - hPadPx * 2f).coerceAtLeast(1f)
                        val frac = ((change.position.x - hPadPx) / usable).coerceIn(0f, 1f)
                        val z = OpticalZoomMapper.fractionToZoom(frac, minZ, maxZ)
                        val bucket = (frac * 28f).roundToInt()
                        if (bucket != lastHapticBucket) {
                            lastHapticBucket = bucket
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        dragZoom = z
                        latestOnDrag(z)
                    },
                    onDragEnd = {
                        latestOnCommit(dragZoom)
                        latestExpand(false)
                    },
                    onDragCancel = {
                        latestOnCommit(dragZoom)
                        latestExpand(false)
                    },
                )
            }
            .semantics {
                contentDescription = "Focal length selector ${equivFocalMm}mm. Tap stop or hold and drag horizontally to zoom smoothly."
            },
        radius = 999.dp,
        borderColor = Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(
                    horizontal = if (compact) 4.dp else 5.dp,
                    vertical = 3.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            marks.forEachIndexed { idx, (zoomMark, mm, opticalStop) ->
                val isAct = idx == activeIdx
                val displayedMm = if (isAct && abs(currentZoom - zoomMark) > 0.15f) {
                    "${equivFocalMm}mm"
                } else {
                    "${mm}mm"
                }
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isAct) K1000WarmAmber else Color.Transparent)
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (opticalStop != null) onSelectOpticalStop(opticalStop) else latestOnCommit(zoomMark)
                        }
                        .padding(
                            horizontal = if (isAct) (if (compact) 7.dp else 10.dp) else (if (compact) 5.dp else 7.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = displayedMm,
                        color = if (isAct) K1000OnWarmAmber else K1000MutedInk,
                        fontSize = if (compact) 9.5.sp else 10.5.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = if (isAct) FontWeight.SemiBold else FontWeight.Medium,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * Compact capture-format pill positioned to the left of the zoom selector.
 * Displays the active still format (`JPG`, `RAW`, or `R+J`) and opens a 3-choice popover.
 */
@Composable
fun K1000StillFormatButton(
    selectedFormat: StillCaptureFormat,
    isRawSupported: Boolean,
    onSelectFormat: (StillCaptureFormat) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var expanded by remember { mutableStateOf(false) }
    val effectiveFormat = if (isRawSupported) selectedFormat else StillCaptureFormat.JPEG
    val highlighted = expanded || effectiveFormat != StillCaptureFormat.JPEG
    val density = LocalDensity.current
    val popupOffsetY = with(density) { (-168).dp.roundToPx() }

    Box(modifier = modifier) {
        RecessedGaugeWell(
            modifier = Modifier
                .size(38.dp)
                .clickable(role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                }
                .semantics {
                    contentDescription = "Picture format ${effectiveFormat.label}. Tap to choose JPG, RAW, or RAW plus JPG."
                },
            radius = 999.dp,
            borderColor = Color.Transparent,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = effectiveFormat.shortLabel,
                    color = if (highlighted) K1000GoldenYellow else K1000EngravedWhite,
                    fontSize = 9.5.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (expanded) {
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, popupOffsetY),
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    modifier = Modifier
                        .width(210.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xEB101215))
                        .border(1.dp, K1000Outline.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StillCaptureFormat.entries.forEach { format ->
                        val enabled = isRawSupported || format == StillCaptureFormat.JPEG
                        val selected = effectiveFormat == format
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    if (selected) K1000GoldenYellow.copy(alpha = 0.16f) else Color.Transparent,
                                )
                                .clickable(enabled = enabled, role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectFormat(format)
                                    expanded = false
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = format.label,
                                    color = when {
                                        selected -> K1000GoldenYellow
                                        !enabled -> K1000MutedInk.copy(alpha = 0.45f)
                                        else -> K1000EngravedWhite
                                    },
                                    fontSize = 11.sp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = if (!enabled) "RAW sensor required" else format.subtitle,
                                    color = K1000MutedInk.copy(alpha = if (enabled) 0.85f else 0.45f),
                                    fontSize = 9.sp,
                                    fontFamily = JetBrainsMono,
                                    maxLines = 1,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = MFilmIcons.Check,
                                    contentDescription = null,
                                    tint = K1000GoldenYellow,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact video-format button positioned on the left side of the zoom row in Video mode.
 * Displays `MP4` or `DNG` (CinemaDNG) and opens a 2-choice popover.
 */
@Composable
fun K1000VideoFormatButton(
    selectedMode: OutputMode,
    isRawSupported: Boolean,
    enabled: Boolean = true,
    onSelectMode: (OutputMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    var expanded by remember { mutableStateOf(false) }
    val effectiveMode = if (isRawSupported) selectedMode else OutputMode.VIDEO
    val highlighted = expanded || effectiveMode == OutputMode.CINEMA_DNG
    val shortLabel = if (effectiveMode == OutputMode.CINEMA_DNG) "DNG" else "MP4"
    val density = LocalDensity.current
    val popupOffsetY = with(density) { (-124).dp.roundToPx() }
    val options = listOf(
        Triple(OutputMode.VIDEO, "MP4", "Encoded video file"),
        Triple(OutputMode.CINEMA_DNG, "CinemaDNG", "Uncompressed RAW frames"),
    )

    Box(modifier = modifier) {
        RecessedGaugeWell(
            modifier = Modifier
                .size(38.dp)
                .clickable(enabled = enabled, role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    expanded = !expanded
                }
                .semantics {
                    contentDescription = "Video format $shortLabel. Tap to choose MP4 or CinemaDNG."
                },
            radius = 999.dp,
            borderColor = Color.Transparent,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = shortLabel,
                    color = when {
                        !enabled -> K1000MutedInk.copy(alpha = 0.45f)
                        highlighted -> K1000GoldenYellow
                        else -> K1000EngravedWhite
                    },
                    fontSize = 9.5.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (expanded) {
            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, popupOffsetY),
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                Column(
                    modifier = Modifier
                        .width(214.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xEB101215))
                        .border(1.dp, K1000Outline.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .padding(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    options.forEach { (mode, label, subtitle) ->
                        val choiceEnabled = isRawSupported || mode == OutputMode.VIDEO
                        val selected = effectiveMode == mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    if (selected) K1000GoldenYellow.copy(alpha = 0.16f) else Color.Transparent,
                                )
                                .clickable(enabled = choiceEnabled, role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectMode(mode)
                                    expanded = false
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = label,
                                    color = when {
                                        selected -> K1000GoldenYellow
                                        !choiceEnabled -> K1000MutedInk.copy(alpha = 0.45f)
                                        else -> K1000EngravedWhite
                                    },
                                    fontSize = 11.sp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                Text(
                                    text = if (!choiceEnabled) "RAW sensor required" else subtitle,
                                    color = K1000MutedInk.copy(alpha = if (choiceEnabled) 0.85f else 0.45f),
                                    fontSize = 9.sp,
                                    fontFamily = JetBrainsMono,
                                    maxLines = 1,
                                )
                            }
                            if (selected) {
                                Icon(
                                    imageVector = MFilmIcons.Check,
                                    contentDescription = null,
                                    tint = K1000GoldenYellow,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Borderless front/rear camera switch button placed to the right of the zoom selector pill.
 */
@Composable
fun K1000CameraFacingButton(
    isFrontFacing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val tint = when {
        !enabled -> K1000MutedInk.copy(alpha = 0.35f)
        isFrontFacing -> K1000GoldenYellow
        else -> K1000EngravedWhite
    }
    RecessedGaugeWell(
        modifier = modifier
            .size(38.dp)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics {
                contentDescription = if (isFrontFacing) {
                    "Front camera active. Tap to switch to rear camera."
                } else {
                    "Rear camera active. Tap to switch to front camera."
                }
            },
        radius = 999.dp,
        borderColor = Color.Transparent,
    ) {
        Icon(
            imageVector = if (isFrontFacing) MFilmIcons.SelfieCameraLine else MFilmIcons.RearCameraLine,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
    }
}

/**
 * Bottom-Left Thumb-Arc Button (`w-20 h-20`, `rounded-md`, `bg-gunmetal`):
 * Realistic 35mm film canister dynamically dressed with the active stock's emulsion palette & ASA.
 */
@Composable
fun K1000FilmCanisterButton(
    settings: CaptureSettings,
    activeStock: FilmStock?,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 76.dp,
) {
    val isFilm = settings.colorPipelineMode == ColorPipelineMode.FILM_STOCK && activeStock != null
    val canisterBg = if (isFilm) parseHexColor(activeStock!!.badge.bgHex, K1000WarmAmber) else K1000SurfaceContainerHigh
    val canisterBand = if (isFilm) parseHexColor(activeStock!!.badge.bandHex, K1000Obsidian) else K1000Obsidian
    val canisterAccent = if (isFilm) parseHexColor(activeStock!!.badge.accentHex, K1000SafelightRed) else LiveGreen
    val canisterFg = contrastForegroundFor(canisterBg)
    val brandShort = if (isFilm) {
        activeStock!!.brand.uppercase(Locale.US).take(7)
    } else {
        "HALIDE"
    }
    val stockShort = if (isFilm) {
        activeStock!!.name.uppercase(Locale.US)
            .replace("CINESTILL ", "")
            .replace("FUJICHROME ", "")
            .replace("KODAK ", "")
            .replace("ILFORD ", "")
            .replace("AEROCHROME III", "AERO III")
            .take(8)
    } else {
        settings.logProfile.name.take(6)
    }
    val asaText = if (isFilm) "${activeStock!!.boxIso}" else "LOG"
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .size(buttonSize)
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Switch 35mm film stock, current $stockShort ISO $asaText"
            }
            .padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Floating borderless film canister without background well
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                // Sprocketed 35mm leader tongue peeking out on the left
                Box(
                    modifier = Modifier
                        .width(10.dp)
                        .height(32.dp)
                        .clip(RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp))
                        .background(Color(0xFF3E2B1E))
                        .border(0.6.dp, Color(0xFF5D4331), RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp)),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val hole = 2.dp.toPx()
                        drawRect(K1000Obsidian, Offset(2.dp.toPx(), 3.dp.toPx()), Size(hole, hole))
                        drawRect(K1000Obsidian, Offset(2.dp.toPx(), size.height - 5.dp.toPx()), Size(hole, hole))
                        drawRect(K1000Obsidian, Offset(6.dp.toPx(), 3.dp.toPx()), Size(hole, hole))
                        drawRect(K1000Obsidian, Offset(6.dp.toPx(), size.height - 5.dp.toPx()), Size(hole, hole))
                    }
                }

                // 3D cylindrical 35mm cartridge body
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // Protruding top spool spindle
                    Box(
                        modifier = Modifier
                            .size(width = 16.dp, height = 5.dp)
                            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF2B2F36), Color(0xFF6B727D), Color(0xFF1F2228)),
                                ),
                            ),
                    )
                    // Top metallic black crimped cap
                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 4.dp)
                            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF16181C), Color(0xFF474D57), Color(0xFF121418)),
                                ),
                            ),
                    )
                    // Main wrapped emulsion cylinder
                    Box(
                        modifier = Modifier
                            .size(width = 42.dp, height = 44.dp)
                            .background(canisterBg),
                    ) {
                        // Top color band & accent stripe
                        Column(modifier = Modifier.fillMaxSize()) {
                            Box(modifier = Modifier.fillMaxWidth().height(7.dp).background(canisterBand))
                            Box(modifier = Modifier.fillMaxWidth().height(2.5.dp).background(canisterAccent))
                            Spacer(modifier = Modifier.weight(1f))
                            Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(canisterBand.copy(alpha = 0.85f)))
                        }
                        // Cylindrical specular highlight & shadow overlay
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        0.00f to Color.Black.copy(alpha = 0.34f),
                                        0.26f to Color.White.copy(alpha = 0.24f),
                                        0.52f to Color.Transparent,
                                        1.00f to Color.Black.copy(alpha = 0.42f),
                                    ),
                                ),
                        )
                        // Printed cassette label
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 2.dp, vertical = 1.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = brandShort,
                                color = contrastForegroundFor(canisterBand),
                                fontSize = 5.5.sp,
                                fontFamily = BarlowCondensed,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Clip,
                            )
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = stockShort,
                                    color = canisterFg,
                                    fontSize = 8.sp,
                                    fontFamily = BarlowCondensed,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.3.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                )
                                Text(
                                    text = asaText,
                                    color = canisterFg,
                                    fontSize = 10.sp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    style = TextStyle(fontFeatureSettings = "tnum"),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                    }
                    // Bottom metallic crimped cap
                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 4.dp)
                            .clip(RoundedCornerShape(bottomStart = 2.dp, bottomEnd = 2.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF16181C), Color(0xFF474D57), Color(0xFF121418)),
                                ),
                            ),
                    )
                }
            }
        }
    }
}

/**
 * Center Thumb-Arc Button (`w-20 h-20`):
 * Simple Round Brushed Chrome Shutter Release matching Stitch `.shutter-chrome-outer` + `.shutter-chrome-cap`
 * with conic metallic sheen, radial satin-chrome plunger cap, dark threaded cable-release pinhole,
 * and `ring-2 ring-safelight-red` active recording state in Video mode.
 */
@Composable
fun K1000ChromeShutterButton(
    isCine: Boolean,
    isRecording: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 80.dp,
) {
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val outerScale by animateFloatAsState(
        targetValue = if (pressed || busy) 0.94f else 1.0f,
        animationSpec = tween(durationMillis = 120),
        label = "k1000ShutterScale",
    )
    val capScale by animateFloatAsState(
        targetValue = if (pressed || busy) 0.92f else 1.0f,
        animationSpec = tween(durationMillis = 120),
        label = "k1000ShutterCapScale",
    )
    val ringColor by animateColorAsState(
        targetValue = if (isCine && isRecording) K1000SafelightRed else K1000SecondaryChrome.copy(alpha = 0.72f),
        animationSpec = tween(160),
        label = "k1000ShutterRing",
    )

    Box(
        modifier = modifier
            .size(buttonSize)
            .scale(outerScale)
            .shadow(elevation = 10.dp, shape = CircleShape, clip = false)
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
                    "Capture 35mm frame"
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rOuter = size.minDimension * 0.49f
            val center = Offset(size.width * 0.5f, size.height * 0.5f)

            // .shutter-chrome-outer conic metallic chrome collar
            drawCircle(
                brush = Brush.sweepGradient(
                    0.00f to Color(0xFF7B818A),
                    0.15f to Color(0xFFD8DCE2),
                    0.33f to Color(0xFF8E959F),
                    0.56f to Color(0xFFE6E9EE),
                    0.78f to Color(0xFF747A82),
                    0.92f to Color(0xFFCFD4DB),
                    1.00f to Color(0xFF7B818A),
                    center = center,
                ),
                radius = rOuter,
                center = center,
            )
            // Outer rim highlight or Safelight Red recording ring
            drawCircle(
                color = ringColor,
                radius = rOuter - 1.dp.toPx(),
                center = center,
                style = Stroke(width = if (isCine && isRecording) 2.5.dp.toPx() else 1.2.dp.toPx()),
            )
            // Recessed groove around inner plunger
            val rCap = rOuter * 0.77f * capScale
            drawCircle(
                color = Color.Black.copy(alpha = 0.55f),
                radius = rCap + 1.5.dp.toPx(),
                center = center,
            )

            if (isCine && isRecording) {
                // Active recording stop square inside dark chrome well
                drawCircle(color = K1000Obsidian, radius = rCap, center = center)
                val sq = rCap * 0.78f
                drawRoundRect(
                    color = K1000SafelightRed,
                    topLeft = Offset(center.x - sq * 0.5f, center.y - sq * 0.5f),
                    size = Size(sq, sq),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                )
            } else {
                // .shutter-chrome-cap radial satin-chrome plunger cap
                drawCircle(
                    brush = Brush.radialGradient(
                        0.00f to Color(0xFFF4F6F8),
                        0.42f to Color(0xFFCFD4DC),
                        0.82f to Color(0xFF9AA1AB),
                        1.00f to Color(0xFF767C85),
                        center = Offset(center.x - rCap * 0.24f, center.y - rCap * 0.36f),
                        radius = rCap * 1.45f,
                    ),
                    radius = rCap,
                    center = center,
                )
                drawCircle(
                    color = K1000Outline.copy(alpha = 0.65f),
                    radius = rCap,
                    center = center,
                    style = Stroke(width = 1.dp.toPx()),
                )
                // Center threaded cable-release pinhole (or Safelight Red tally dot in VIDEO standby)
                val pinR = if (isCine) rCap * 0.24f else rCap * 0.16f
                drawCircle(
                    color = if (isCine) K1000SafelightRed else K1000Obsidian.copy(alpha = 0.82f),
                    radius = pinR,
                    center = center,
                )
                drawCircle(
                    color = K1000Outline.copy(alpha = 0.55f),
                    radius = pinR,
                    center = center,
                    style = Stroke(width = 0.9.dp.toPx()),
                )
            }
        }
    }
}

/**
 * Bottom-Right Thumb-Arc Button (`w-20 h-20`):
 * 3D Stacked Last 3 Frames Gallery Button matching Stitch Universal Gallery Muscle Memory
 * (`-2` back frame +8°, `-1` middle frame +4°, front latest frame -2°).
 */
@Composable
fun K1000StackedGalleryButton(
    thumbs: List<Bitmap?>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    buttonSize: Dp = 76.dp,
) {
    val frameSize = buttonSize * 0.72f
    val backBmp = thumbs.getOrNull(2) ?: thumbs.getOrNull(1) ?: thumbs.getOrNull(0)
    val midBmp = thumbs.getOrNull(1) ?: thumbs.getOrNull(0)
    val frontBmp = thumbs.getOrNull(0)

    Box(
        modifier = modifier
            .size(buttonSize)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Open Darkroom Contact Sheet" },
        contentAlignment = Alignment.Center,
    ) {
        // Back Frame (-2)
        StackedFrameCard(
            bitmap = backBmp,
            borderColor = K1000OutlineSubtle,
            frameSize = frameSize,
            modifier = Modifier
                .graphicsLayer {
                    translationX = 7.dp.toPx()
                    translationY = (-7).dp.toPx()
                    rotationZ = 8f
                    rotationY = -12f
                    cameraDistance = 12f * density
                }
                .alpha(0.60f),
        )
        // Middle Frame (-1)
        StackedFrameCard(
            bitmap = midBmp,
            borderColor = K1000Outline,
            frameSize = frameSize,
            modifier = Modifier
                .graphicsLayer {
                    translationX = 3.dp.toPx()
                    translationY = (-3).dp.toPx()
                    rotationZ = 4f
                    rotationY = -7f
                    cameraDistance = 12f * density
                }
                .alpha(0.85f),
        )
        // Front Frame (Latest)
        StackedFrameCard(
            bitmap = frontBmp,
            borderColor = K1000EngravedWhite.copy(alpha = 0.55f),
            frameSize = frameSize,
            showPlaceholderIcon = frontBmp == null,
            modifier = Modifier.graphicsLayer {
                translationX = (-3).dp.toPx()
                translationY = 3.dp.toPx()
                rotationZ = -2f
                rotationY = -3f
                cameraDistance = 12f * density
            },
        )
    }
}

@Composable
private fun StackedFrameCard(
    bitmap: Bitmap?,
    borderColor: Color,
    frameSize: Dp,
    modifier: Modifier = Modifier,
    showPlaceholderIcon: Boolean = false,
) {
    val shape = RoundedCornerShape(3.dp)
    Box(
        modifier = modifier
            .size(frameSize)
            .shadow(elevation = 4.dp, shape = shape, clip = false)
            .clip(shape)
            .background(K1000Obsidian)
            .border(1.dp, borderColor, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (showPlaceholderIcon) {
            Icon(
                imageVector = MFilmIcons.GalleryGrid,
                contentDescription = null,
                tint = K1000MutedInk,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(K1000SurfaceContainer),
            )
        }
    }
}

/**
 * Bottom-Centered Photo / Video Mode Toggle Pill (`recessed-glass`, rounded-full):
 * PHOTO highlights in Warm Amber (`#F5A623`); VIDEO highlights in Safelight Red (`#D9381E`).
 */
@Composable
fun K1000CaptureModePill(
    captureMode: CaptureMode,
    isRecording: Boolean,
    onSelect: (CaptureMode) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val isVideo = captureMode == CaptureMode.VIDEO
    RecessedGaugeWell(
        modifier = modifier.height(if (compact) 34.dp else 38.dp),
        radius = 999.dp,
        borderColor = Color.Transparent,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (!isVideo) K1000WarmAmber else Color.Transparent)
                    .clickable(enabled = !isRecording, role = Role.Tab) { onSelect(CaptureMode.PHOTO) }
                    .padding(horizontal = if (compact) 8.dp else 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "PHOTO",
                    color = if (!isVideo) K1000OnWarmAmber else K1000MutedInk,
                    fontSize = if (compact) 9.sp else 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isVideo) K1000SafelightRed else Color.Transparent)
                    .clickable(enabled = !isRecording, role = Role.Tab) { onSelect(CaptureMode.VIDEO) }
                    .padding(horizontal = if (compact) 8.dp else 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "VIDEO",
                    color = if (isVideo) Color.White else K1000MutedInk,
                    fontSize = if (compact) 9.sp else 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.5.sp,
                )
            }
        }
    }
}

/**
 * 50% Transparent Centered Telemetry Strip directly above the lens/shutter deck:
 *   Photo: `1/250s · f/1.8 · ISO 400 · EV +0.0`
 *   Video: `24 FPS · 180° · ISO 400 · EV +0.0`
 * Hides cleanly during portrait-to-landscape transitions instead of animating mid-air,
 * and stretches the full length of the viewfinder when settled in landscape.
 */
@Composable
fun K1000ViewfinderTelemetryStrip(
    isCine: Boolean,
    isRecording: Boolean,
    timecodeText: String,
    settings: CaptureSettings,
    activeSensor: SensorInfo?,
    liveExposure: LiveExposureReadout,
    modifier: Modifier = Modifier,
    isRawActive: Boolean = activeSensor?.supportsRaw != false,
    deviceOrientationDeg: Int = 0,
    stripLengthDp: Dp = 0.dp,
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

    val primaryMetric = if (isCine) {
        if (isRecording) "REC $timecodeText · ${settings.fps} FPS" else "${settings.fps} FPS · ${settings.exposure.shutterAngle.roundToInt()}°"
    } else {
        buildList {
            add(shutterStr.ifEmpty { "AUTO" })
            if (apertureStr.isNotEmpty()) add(apertureStr)
        }.joinToString(" · ")
    }

    var settledOrientationDeg by remember { mutableIntStateOf(deviceOrientationDeg) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(deviceOrientationDeg) {
        if (deviceOrientationDeg != settledOrientationDeg) {
            visible = false
            delay(180L)
            settledOrientationDeg = deviceOrientationDeg
            visible = true
        }
    }
    val stripAlpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 120),
        label = "telemetryAlpha",
    )
    val isSideways = settledOrientationDeg == 90 || settledOrientationDeg == 270
    val telemetryShadow = remember {
        Shadow(
            color = Color(0xCC000000),
            offset = Offset(0f, 1f),
            blurRadius = 5f,
        )
    }

    Box(
        modifier = modifier
            .then(
                if (isSideways) {
                    Modifier.layout { measurable, constraints ->
                        val maxLen = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.maxWidth
                        val minLen = if (stripLengthDp > 0.dp) {
                            stripLengthDp.roundToPx().coerceAtMost(maxLen)
                        } else {
                            0
                        }
                        val placeable = measurable.measure(
                            Constraints(
                                minWidth = minLen,
                                maxWidth = maxLen,
                                minHeight = 0,
                                maxHeight = constraints.maxWidth,
                            ),
                        )
                        layout(placeable.height, placeable.width) {
                            val x = (placeable.height - placeable.width) / 2
                            val y = (placeable.width - placeable.height) / 2
                            placeable.placeRelativeWithLayer(x, y) {
                                rotationZ = if (settledOrientationDeg == 90) -90f else 90f
                                alpha = stripAlpha
                            }
                        }
                    }
                } else {
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            rotationZ = if (settledOrientationDeg == 180) 180f else 0f
                            alpha = stripAlpha
                        }
                },
            )
            .heightIn(min = 32.dp)
            .background(Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = primaryMetric,
                color = if (isCine && isRecording) K1000SafelightRed else K1000EngravedWhite,
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = if (isCine && isRecording) FontWeight.Bold else FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum", shadow = telemetryShadow),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "·",
                color = K1000MutedInk,
                fontSize = 10.sp,
                style = TextStyle(shadow = telemetryShadow),
            )
            Text(
                text = if (isoVal > 0) "ISO $isoVal" else "ISO AUTO",
                color = K1000WarmAmber,
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum", shadow = telemetryShadow),
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = "·",
                color = K1000MutedInk,
                fontSize = 10.sp,
                style = TextStyle(shadow = telemetryShadow),
            )
            Text(
                text = evStr,
                color = if (abs(settings.filmPushEv) > 0.04f) K1000WarmAmber else K1000EngravedWhite,
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum", shadow = telemetryShadow),
                maxLines = 1,
                softWrap = false,
            )
            if (settings.noiseReductionLevel != com.cinemacamera.domain.NoiseReductionLevel.OFF) {
                Text(
                    text = "·",
                    color = K1000MutedInk,
                    fontSize = 10.sp,
                    style = TextStyle(shadow = telemetryShadow),
                )
                Text(
                    text = "NR ${settings.noiseReductionLevel.label}",
                    color = K1000WarmAmber,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(shadow = telemetryShadow),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (!isRawActive) {
                Text(
                    text = "·",
                    color = K1000MutedInk,
                    fontSize = 10.sp,
                    style = TextStyle(shadow = telemetryShadow),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(K1000SurfaceContainerHigh.copy(alpha = 0.72f))
                        .border(
                            width = 0.75.dp,
                            color = K1000SecondaryChrome.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(4.dp),
                        )
                        .padding(horizontal = 5.dp, vertical = 1.5.dp)
                        .semantics {
                            contentDescription = "Standard YUV camera mode, RAW unavailable"
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "STD",
                        color = K1000SecondaryChrome,
                        fontSize = 9.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * 0.8s Leader-Threading Overlay matching Stitch `#leader-overlay` when switching film stocks.
 */
@Composable
fun K1000LeaderThreadingOverlay(
    stockName: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = !stockName.isNullOrBlank(),
        enter = fadeIn(tween(120)) + slideInHorizontally(tween(260)) { it / 2 },
        exit = fadeOut(tween(220)) + slideOutHorizontally(tween(240)) { -it / 2 },
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(K1000Obsidian.copy(alpha = 0.88f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(K1000WarmAmber))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(K1000SurfaceContainerHigh)
                        .padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "THREADING LEADER...",
                        color = K1000WarmAmber,
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.6.sp,
                    )
                    FilmTitleText(
                        text = (stockName ?: "").uppercase(Locale.US),
                        color = K1000EngravedWhite,
                        size = 16,
                        weight = FontWeight.SemiBold,
                    )
                }
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(K1000WarmAmber))
            }
        }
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
