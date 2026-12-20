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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.cinemacamera.domain.SensorInfo
import com.cinemacamera.domain.StillCaptureFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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
            modifier = Modifier.padding(horizontal = if (compact) 7.dp else 11.dp, vertical = 5.dp),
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
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isAct) K1000WarmAmber else Color.Transparent)
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (opticalStop != null) onSelectOpticalStop(opticalStop) else latestOnCommit(zoomMark)
                        }
                        .padding(
                            horizontal = if (isAct) (if (compact) 6.dp else 9.dp) else (if (compact) 4.dp else 6.dp),
                            vertical = 4.dp,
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
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = effectiveFormat.shortLabel,
                    color = if (highlighted) K1000GoldenYellow else K1000EngravedWhite,
                    fontSize = 10.5.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
                Icon(
                    imageVector = MFilmIcons.ChevronUp,
                    contentDescription = null,
                    tint = if (highlighted) K1000GoldenYellow else K1000MutedInk,
                    modifier = Modifier.size(12.dp),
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
    val rotation by animateFloatAsState(
        targetValue = if (isFrontFacing) 180f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "cameraFacingSpin",
    )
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
            imageVector = MFilmIcons.SwapLens,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(18.dp)
                .graphicsLayer { rotationZ = rotation },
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
        modifier = modifier,
        radius = 999.dp,
        borderColor = Color.Transparent,
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (!isVideo) K1000WarmAmber else Color.Transparent)
                    .clickable(enabled = !isRecording, role = Role.Tab) { onSelect(CaptureMode.PHOTO) }
                    .padding(horizontal = if (compact) 8.dp else 13.dp, vertical = 4.dp),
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
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isVideo) K1000SafelightRed else Color.Transparent)
                    .clickable(enabled = !isRecording, role = Role.Tab) { onSelect(CaptureMode.VIDEO) }
                    .padding(horizontal = if (compact) 8.dp else 13.dp, vertical = 4.dp),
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
 *   Photo: `1/250s · f/1.8 · ISO 400 · EV +0.0 · [● AF-C]`
 *   Video: `24 FPS · 180° · ISO 400 · EV +0.0 · [● AF-C]`
 * Always displays Continuous Autofocus (`AF-C` / `AF-L` / `MF`) right above the shutter button;
 * tapping `AF-L` or `MF` restores `AF-C` immediately.
 */
@Composable
fun K1000ViewfinderTelemetryStrip(
    isCine: Boolean,
    isRecording: Boolean,
    timecodeText: String,
    settings: CaptureSettings,
    activeSensor: SensorInfo?,
    liveExposure: LiveExposureReadout,
    focusState: FocusPointState,
    onTapAfBadge: () -> Unit,
    modifier: Modifier = Modifier,
    isRawActive: Boolean = activeSensor?.supportsRaw != false,
    deviceOrientationDeg: Int = 0,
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

    val isManualFocus = settings.focusDiopters >= 0f && !focusState.locked
    val isAfLocked = focusState.locked
    val isAfContinuous = !isManualFocus && !isAfLocked
    val afLabel = when {
        isAfLocked -> "AF-L"
        isManualFocus -> "MF"
        else -> "AF-C"
    }
    val afColor = when {
        isAfLocked -> K1000WarmAmber
        isManualFocus -> K1000SecondaryChrome
        focusState.status == AfPointStatus.SEARCHING -> K1000WarmAmber
        else -> LiveGreen
    }

    val primaryMetric = if (isCine) {
        if (isRecording) "REC $timecodeText · ${settings.fps} FPS" else "${settings.fps} FPS · ${settings.exposure.shutterAngle.roundToInt()}°"
    } else {
        buildList {
            add(shutterStr.ifEmpty { "AUTO" })
            if (apertureStr.isNotEmpty()) add(apertureStr)
        }.joinToString(" · ")
    }

    // Shortest-arc rotation keeping telemetry upright with physical device orientation
    val targetRotation = when (deviceOrientationDeg) {
        90 -> -90f
        180 -> 180f
        270 -> 90f
        else -> 0f
    }
    var accumulatedRotation by remember { mutableFloatStateOf(targetRotation) }
    LaunchedEffect(targetRotation) {
        var delta = (targetRotation - accumulatedRotation) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        accumulatedRotation += delta
    }
    val animatedRotation by animateFloatAsState(
        targetValue = accumulatedRotation,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "telemetryTiltRotation",
    )
    val isSideways = deviceOrientationDeg == 90 || deviceOrientationDeg == 270
    var barSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val edgeShiftPx = if (isSideways && barSize.width > barSize.height) {
        val halfDiff = (barSize.width - barSize.height) / 2f
        if (deviceOrientationDeg == 90) halfDiff else -halfDiff
    } else {
        0f
    }

    Box(
        modifier = modifier
            .then(
                if (isSideways) {
                    Modifier.wrapContentWidth(unbounded = true)
                } else {
                    Modifier.fillMaxWidth()
                },
            )
            .onSizeChanged { barSize = it }
            .graphicsLayer {
                rotationZ = animatedRotation
                translationX = edgeShiftPx
            }
            .heightIn(min = 40.dp)
            .background(Color(0x94000000)),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .then(if (isSideways) Modifier else Modifier.fillMaxWidth())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = primaryMetric,
                color = if (isCine && isRecording) K1000SafelightRed else K1000EngravedWhite,
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = if (isCine && isRecording) FontWeight.Bold else FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
            Text(text = "·", color = K1000MutedInk, fontSize = 10.sp)
            Text(
                text = if (isoVal > 0) "ISO $isoVal" else "ISO AUTO",
                color = K1000WarmAmber,
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
            Text(text = "·", color = K1000MutedInk, fontSize = 10.sp)
            Text(
                text = evStr,
                color = if (abs(settings.filmPushEv) > 0.04f) K1000WarmAmber else K1000EngravedWhite,
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
            if (settings.noiseReductionLevel != com.cinemacamera.domain.NoiseReductionLevel.OFF) {
                Text(text = "·", color = K1000MutedInk, fontSize = 10.sp)
                Text(
                    text = "NR ${settings.noiseReductionLevel.label}",
                    color = K1000WarmAmber,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (settings.stabilizationMode.badge.isNotEmpty()) {
                Text(text = "·", color = K1000MutedInk, fontSize = 10.sp)
                Text(
                    text = settings.stabilizationMode.badge,
                    color = K1000EngravedWhite,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Text(text = "·", color = K1000MutedInk, fontSize = 10.sp)
            // Continuous Autofocus status pill (`● AF-C` / `AF-L` / `MF`) right above the shutter
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (isAfContinuous) LiveGreen.copy(alpha = 0.14f) else K1000SurfaceContainerHigh.copy(alpha = 0.85f))
                    .border(
                        width = 0.85.dp,
                        color = afColor.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(999.dp),
                    )
                    .clickable(role = Role.Button, onClick = onTapAfBadge)
                    .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    .semantics {
                        contentDescription = when {
                            isAfLocked -> "Autofocus locked, tap to resume Continuous Autofocus"
                            isManualFocus -> "Manual focus active, tap to resume Continuous Autofocus"
                            else -> "Continuous Autofocus active"
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(4.5.dp)
                        .clip(CircleShape)
                        .background(afColor),
                )
                Text(
                    text = afLabel,
                    color = afColor,
                    fontSize = 9.5.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (!isRawActive) {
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

private val QUICK_FILM_DRAWER_CATEGORIES = listOf(
    FilmCategory.ALL,
    FilmCategory.FAVORITES,
    FilmCategory.COLOUR,
    FilmCategory.CINE,
    FilmCategory.SLIDE,
    FilmCategory.BW,
    FilmCategory.VIDEO_LUT,
    FilmCategory.SPEC,
)

private fun quickDrawerCategoryLabel(cat: FilmCategory): String = when (cat) {
    FilmCategory.ALL -> "ALL"
    FilmCategory.FAVORITES -> "FAVS"
    FilmCategory.COLOUR -> "COLOR"
    FilmCategory.CINE -> "CINE"
    FilmCategory.SLIDE -> "SLIDE"
    FilmCategory.BW -> "B&W"
    FilmCategory.VIDEO_LUT -> "VIDEO LUTS"
    FilmCategory.SPEC -> "CUSTOM"
}

private fun quickDrawerShortStockName(stock: FilmStock): String {
    val cleaned = stock.name.uppercase(Locale.US)
        .replace("CINESTILL ", "")
        .replace("FUJICHROME ", "")
        .replace("FUJIFILM ", "")
        .replace("FUJICOLOR ", "")
        .replace("KODAK ", "")
        .replace("ILFORD ", "")
        .replace("LOMOGRAPHY ", "")
        .replace("AEROCHROME III", "AERO")
        .replace("X-PRO SLIDE 200", "X-PRO")
        .replace("HP5 PLUS 400", "HP5")
        .replace("HP5 PLUS", "HP5")
        .replace("SUPERIA 400", "SUPERIA")
        .replace("PORTRA 400", "PORTRA")
        .replace("VELVIA 50", "VELVIA")
        .trim()
    return cleaned.take(10)
}

private fun matchesFilmQuery(stock: FilmStock, query: String): Boolean {
    val q = query.trim().lowercase(Locale.US)
    if (q.isEmpty()) return true
    return stock.name.lowercase(Locale.US).contains(q) ||
        stock.fullName.lowercase(Locale.US).contains(q) ||
        stock.brand.lowercase(Locale.US).contains(q) ||
        stock.group.lowercase(Locale.US).contains(q) ||
        stock.desc.lowercase(Locale.US).contains(q) ||
        stock.boxIso.toString().contains(q)
}

/**
 * Revamped Inline Film Stock Picker:
 *   - Matte `#141414` rounded-top panel (`12.dp`) with subtle dark hairline border
 *   - Centered upward chevron + `MORE` handle (tap or swipe up to open the full shelf)
 *   - Horizontal snap-scrolling `90.dp` cards: edge-to-edge preview (no brand band),
 *     dark translucent top-right favorite star toggle, crisp golden-yellow active border & ISO,
 *     and 2-line mono footer (short name + `ISO xxx`)
 *   - Bottom flat text-only underlined tab bar (`ALL | FAVS | COLOR | CINE | SLIDE | B&W | CUSTOM STOCK`)
 *     plus right-pinned Search icon expanding an inline search input.
 */
@Composable
fun K1000InlineFilmDrawer(
    allStocks: List<FilmStock>,
    favorites: Set<String>,
    activeStockKey: String,
    isFilmPipeline: Boolean,
    selectedCategory: FilmCategory,
    onSelectCategory: (FilmCategory) -> Unit,
    previewLoader: suspend (FilmStock) -> Bitmap?,
    onSelectStock: (FilmStock) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenFullShelf: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    customLutNames: List<String> = emptyList(),
    activeLutName: String? = null,
    onSelectLut: (String?) -> Unit = {},
    onImportCustomLut: () -> Unit = {},
    isProLogMode: Boolean = false,
    activeLogProfile: LogProfile = LogProfile.CINE_FLAT,
    onSelectLogProfile: (LogProfile) -> Unit = {},
    insetSides: WindowInsetsSides = WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal,
) {
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }

    val isSearching = searchOpen && searchQuery.isNotBlank()
    val filteredStocks = remember(allStocks, favorites, selectedCategory, searchQuery, searchOpen) {
        if (searchOpen && searchQuery.isNotBlank()) {
            allStocks.filter { matchesFilmQuery(it, searchQuery) }
        } else {
            when (selectedCategory) {
                FilmCategory.ALL -> allStocks
                FilmCategory.FAVORITES -> allStocks.filter { it.key in favorites }.ifEmpty { allStocks.take(8) }
                FilmCategory.SPEC -> allStocks.filter { it.group.equals(FilmCategory.SPEC.id, ignoreCase = true) }
                FilmCategory.VIDEO_LUT -> emptyList()
                else -> allStocks.filter { it.group.equals(selectedCategory.id, ignoreCase = true) }
            }
        }
    }

    val filteredVideoLuts = remember(selectedCategory, searchQuery, searchOpen) {
        when {
            searchOpen && searchQuery.isNotBlank() -> {
                val q = searchQuery.trim().lowercase(Locale.US)
                LogProfile.entries.filter {
                    it.name.lowercase(Locale.US).contains(q) || "video".contains(q) || "log".contains(q) || "lut".contains(q)
                }
            }
            selectedCategory == FilmCategory.VIDEO_LUT -> LogProfile.entries
            else -> emptyList()
        }
    }

    val filteredCustomLuts = remember(customLutNames, selectedCategory, searchQuery, searchOpen) {
        when {
            searchOpen && searchQuery.isNotBlank() -> {
                val q = searchQuery.trim().lowercase(Locale.US)
                customLutNames.filter { it.lowercase(Locale.US).contains(q) }
            }
            selectedCategory == FilmCategory.SPEC -> customLutNames
            else -> emptyList()
        }
    }

    val listState = rememberLazyListState()
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    val haptics = LocalHapticFeedback.current
    var dragAccum by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(selectedCategory, isSearching) {
        listState.scrollToItem(0)
    }

    LaunchedEffect(searchOpen) {
        if (searchOpen) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    val sheetShape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    val deckSurface = Color(0xFF141414)
    val deckBorder = Color(0xFF2B2F36)
    val cardSurface = Color(0xFF17191C)
    val cardBorderInactive = Color(0xFF2E3238)
    val tabDivider = Color(0xFF262A30)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(sheetShape)
            .background(deckSurface)
            .border(width = 1.dp, color = deckBorder, shape = sheetShape)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {},
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides)),
    ) {
        // Top Centered Expand Handle (`^` / `MORE`) or Inline Search Bar
        if (searchOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 8.dp)
                    .height(34.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xFF1E2024))
                    .border(1.dp, K1000GoldenYellow.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = MFilmIcons.Search,
                    contentDescription = null,
                    tint = K1000GoldenYellow,
                    modifier = Modifier.size(15.dp),
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search film stocks or ISO...",
                            color = K1000MutedInk.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMono,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontFamily = JetBrainsMono,
                        ),
                        cursorBrush = SolidColor(K1000GoldenYellow),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {}),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(searchFocusRequester),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) {
                            if (searchQuery.isNotEmpty()) {
                                searchQuery = ""
                            } else {
                                searchOpen = false
                            }
                        }
                        .semantics { contentDescription = "Clear or close search" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MFilmIcons.Close,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { dragAccum = 0f },
                            onVerticalDrag = { _, dragAmount -> dragAccum += dragAmount },
                            onDragEnd = {
                                if (dragAccum < -42f) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenFullShelf()
                                } else if (dragAccum > 56f) {
                                    onClose()
                                }
                                dragAccum = 0f
                            },
                            onDragCancel = { dragAccum = 0f },
                        )
                    }
                    .clickable(
                        indication = null,
                        interactionSource = remember { MutableInteractionSource() },
                        role = Role.Button,
                    ) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenFullShelf()
                    }
                    .padding(top = 8.dp, bottom = 8.dp)
                    .semantics { contentDescription = "Expand full film stock explorer" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Icon(
                    imageVector = MFilmIcons.ChevronUp,
                    contentDescription = null,
                    tint = Color(0xFFD0D4DA),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "MORE",
                    color = Color(0xFFA0A5AE),
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.4.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // Horizontal Snap Carousel
        val showCustomImportCard = !isSearching && selectedCategory == FilmCategory.SPEC
        if (filteredStocks.isEmpty() && filteredCustomLuts.isEmpty() && !showCustomImportCard) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(132.dp)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No matching stocks",
                    color = Color(0xFFA0A5AE),
                    fontSize = 11.sp,
                    fontFamily = JetBrainsMono,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyRow(
                state = listState,
                flingBehavior = snapFling,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                items(filteredStocks, key = { it.key }) { stock ->
                    val selected = isFilmPipeline && stock.key == activeStockKey
                    val isFav = stock.key in favorites
                    val previewBmp by produceState<Bitmap?>(initialValue = null, key1 = stock.key) {
                        value = previewLoader(stock)
                    }
                    val shortName = remember(stock.key, stock.name) {
                        quickDrawerShortStockName(stock)
                    }
                    val fallbackTint = remember(stock.badge.bgHex, stock.badge.accentHex, stock.badge.bandHex) {
                        parseHexColor(
                            stock.badge.bgHex.ifBlank { stock.badge.accentHex },
                            parseHexColor(stock.badge.bandHex, K1000GoldenYellow),
                        )
                    }

                    val cardShape = RoundedCornerShape(4.dp)
                    Column(
                        modifier = Modifier
                            .width(90.dp)
                            .clip(cardShape)
                            .background(cardSurface)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) K1000GoldenYellow else cardBorderInactive,
                                shape = cardShape,
                            )
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectStock(stock)
                            },
                    ) {
                        // Clean square emulsion preview (no colored brand band) + top-right star
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(90.dp)
                                .background(Color(0xFF101215)),
                        ) {
                            if (previewBmp != null) {
                                Image(
                                    bitmap = previewBmp!!.asImageBitmap(),
                                    contentDescription = "${stock.fullName} preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(fallbackTint.copy(alpha = 0.2f)),
                                )
                            }

                            val starShape = RoundedCornerShape(4.dp)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(24.dp)
                                    .clip(starShape)
                                    .background(Color(0xBA0E1013))
                                    .clickable(role = Role.Button) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleFavorite(stock.key)
                                    }
                                    .semantics {
                                        contentDescription = if (isFav) {
                                            "Remove ${stock.name} from favourites"
                                        } else {
                                            "Add ${stock.name} to favourites"
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (isFav) MFilmIcons.StarFilled else MFilmIcons.StarOutline,
                                    contentDescription = null,
                                    tint = if (isFav) K1000GoldenYellow else Color(0xFFD0D4DA),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }

                        // Compact 2-line mono footer
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(cardSurface)
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = shortName,
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "ISO ${stock.boxIso}",
                                color = if (selected) K1000GoldenYellow else Color(0xFFA5ABB4),
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                letterSpacing = 0.4.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Video LUT log profiles in VIDEO LUTS tab (or search matches)
                items(filteredVideoLuts, key = { "vlog:${it.name}" }) { profile ->
                    val selected = isProLogMode && activeLogProfile == profile
                    val cardShape = RoundedCornerShape(4.dp)
                    val title = remember(profile) {
                        when (profile) {
                            LogProfile.CINE_FLAT -> "CINE FLAT"
                            LogProfile.CINE_STD -> "CINE STD"
                            LogProfile.REC709 -> "REC.709"
                            LogProfile.ACES_CCT -> "ACES CCT"
                        }
                    }
                    Column(
                        modifier = Modifier
                            .width(90.dp)
                            .clip(cardShape)
                            .background(cardSurface)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) K1000GoldenYellow else cardBorderInactive,
                                shape = cardShape,
                            )
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectLogProfile(profile)
                            },
                    ) {
                        StockFilmCanisterIcon(
                            selectedGlow = selected,
                            tint = if (selected) K1000GoldenYellow else Color(0xFFBDC2CA),
                            iconSize = 40.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(90.dp)
                                .background(Color(0xFF131519)),
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(cardSurface)
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (selected) "ACTIVE LOG" else "VIDEO LUT",
                                color = if (selected) K1000GoldenYellow else Color(0xFFA5ABB4),
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Imported custom .cube LUTs in CUSTOM tab (or search matches)
                items(filteredCustomLuts, key = { "lut:$it" }) { lutName ->
                    val selected = activeLutName == lutName
                    val cardShape = RoundedCornerShape(4.dp)
                    val displayName = remember(lutName) {
                        lutName.substringBeforeLast('.').uppercase(Locale.US).take(10)
                    }
                    Column(
                        modifier = Modifier
                            .width(90.dp)
                            .clip(cardShape)
                            .background(cardSurface)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) K1000GoldenYellow else cardBorderInactive,
                                shape = cardShape,
                            )
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectLut(if (selected) null else lutName)
                            },
                    ) {
                        StockFilmCanisterIcon(
                            selectedGlow = selected,
                            tint = if (selected) K1000GoldenYellow else Color(0xFFBDC2CA),
                            iconSize = 40.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(90.dp)
                                .background(Color(0xFF131519)),
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(cardSurface)
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = displayName,
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (selected) "ACTIVE LUT" else "CUBE LUT",
                                color = if (selected) K1000GoldenYellow else Color(0xFFA5ABB4),
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // Import action card in CUSTOM STOCK tab
                if (showCustomImportCard) {
                    item(key = "custom-import-lut") {
                        val cardShape = RoundedCornerShape(4.dp)
                        Column(
                            modifier = Modifier
                                .width(90.dp)
                                .clip(cardShape)
                                .background(cardSurface)
                                .border(1.dp, cardBorderInactive, cardShape)
                                .clickable(role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onImportCustomLut()
                                }
                                .semantics { contentDescription = "Import custom .cube LUT stock" },
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(90.dp)
                                    .background(Color(0xFF1A1C20)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = MFilmIcons.Plus,
                                    contentDescription = null,
                                    tint = K1000GoldenYellow,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(cardSurface)
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "IMPORT",
                                    color = Color.White,
                                    fontSize = 10.5.sp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.4.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Text(
                                    text = ".CUBE LUT",
                                    color = Color(0xFFA5ABB4),
                                    fontSize = 10.sp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Medium,
                                    letterSpacing = 0.4.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Thin hairline separator above bottom tab row
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(tabDivider),
        )

        // Bottom Flat Text-Only Category Tabs + Search Icon
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                items(QUICK_FILM_DRAWER_CATEGORIES) { cat ->
                    val active = !isSearching && cat == selectedCategory
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .clickable(
                                indication = null,
                                interactionSource = remember { MutableInteractionSource() },
                                role = Role.Tab,
                            ) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (searchOpen) {
                                    searchQuery = ""
                                    searchOpen = false
                                }
                                onSelectCategory(cat)
                            }
                            .padding(top = 11.dp, bottom = 9.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = quickDrawerCategoryLabel(cat),
                            color = if (active) K1000GoldenYellow else Color(0xFFA0A5AE),
                            fontSize = 10.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            letterSpacing = 0.6.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (active) K1000GoldenYellow else Color.Transparent),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        if (searchOpen) {
                            searchQuery = ""
                            searchOpen = false
                        } else {
                            searchOpen = true
                        }
                    }
                    .semantics {
                        contentDescription = if (searchOpen) "Close film stock search" else "Search film stocks"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MFilmIcons.Search,
                    contentDescription = null,
                    tint = if (searchOpen) K1000GoldenYellow else Color.White,
                    modifier = Modifier.size(18.dp),
                )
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
