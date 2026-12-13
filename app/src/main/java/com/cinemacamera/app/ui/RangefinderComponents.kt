package com.cinemacamera.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemacamera.app.OpticalZoomMapper
import com.cinemacamera.domain.AfPointStatus
import com.cinemacamera.domain.CaptureMode
import com.cinemacamera.domain.CaptureSettings
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmCategory
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.FocusPointState
import com.cinemacamera.domain.LiveExposureReadout
import com.cinemacamera.domain.RollState
import com.cinemacamera.domain.SensorInfo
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
            .border(1.dp, borderColor, shape),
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
    onExpandVernier: (Boolean) -> Unit,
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
    var lastHapticIdx by remember { mutableIntStateOf(-1) }
    val latestOnDrag by rememberUpdatedState(onZoomDrag)
    val latestOnCommit by rememberUpdatedState(onZoomCommit)
    val latestExpand by rememberUpdatedState(onExpandVernier)
    val hPadPx = with(LocalDensity.current) { 8.dp.toPx() }

    RecessedGaugeWell(
        modifier = modifier
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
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
        radius = 999.dp,
        borderColor = K1000Outline,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = if (compact) 6.dp else 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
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
                            vertical = 3.dp,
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
 * Bottom-Left Thumb-Arc Button (`w-20 h-20`, `rounded-md`, `bg-gunmetal`):
 * Realistic 35mm film canister dynamically dressed with the active stock's emulsion palette & ASA.
 */
@Composable
fun K1000FilmCanisterButton(
    settings: CaptureSettings,
    activeStock: FilmStock?,
    rollState: RollState,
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
            .shadow(elevation = 8.dp, shape = shape, clip = false)
            .clip(shape)
            .background(K1000Gunmetal)
            .border(
                width = if (expanded) 1.5.dp else 1.dp,
                color = if (expanded) K1000WarmAmber else K1000EngravedWhite.copy(alpha = 0.22f),
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = "Switch 35mm film stock, current $stockShort ISO $asaText"
            }
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Dark studio backdrop inside the canister well
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(5.dp))
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF282C34), Color(0xFF101216)),
                    ),
                ),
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

            // Optional roll counter pip in top-right when Roll Mode is active
            if (rollState.enabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(2.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(K1000Obsidian.copy(alpha = 0.88f))
                        .border(0.75.dp, K1000WarmAmber, RoundedCornerShape(3.dp))
                        .padding(horizontal = 3.dp, vertical = 0.5.dp),
                ) {
                    Text(
                        text = String.format(Locale.US, "%02d", rollState.frameCount),
                        color = K1000WarmAmber,
                        fontSize = 7.5.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = "tnum"),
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
    rollState: RollState,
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

        if (rollState.enabled && rollState.frameCount > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(K1000Obsidian.copy(alpha = 0.90f))
                    .border(0.75.dp, K1000WarmAmber, RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    text = String.format(Locale.US, "%02d", rollState.frameCount),
                    color = K1000WarmAmber,
                    fontSize = 8.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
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
        borderColor = K1000Outline,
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(K1000Obsidian.copy(alpha = 0.56f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(K1000OutlineSubtle),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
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
    FilmCategory.FAVORITES,
    FilmCategory.ALL,
    FilmCategory.COLOUR,
    FilmCategory.CINE,
    FilmCategory.SLIDE,
    FilmCategory.BW,
    FilmCategory.SPEC,
)

private fun quickDrawerCategoryLabel(cat: FilmCategory): String = when (cat) {
    FilmCategory.FAVORITES -> "FAVOURITES"
    FilmCategory.ALL -> "ALL"
    FilmCategory.COLOUR -> "COLOR"
    FilmCategory.CINE -> "CINE"
    FilmCategory.SLIDE -> "SLIDE"
    FilmCategory.BW -> "B&W"
    FilmCategory.SPEC -> "SPECIAL"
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
    return cleaned.take(9)
}

/**
 * Redesigned Inline Quick Film Selector — horizontal snap-scrolling carousel matching
 * the Halide horizontal film stock gallery reference:
 *   - `#141414` rounded-top deck (`12.dp`) with `#313030` top hairline border
 *   - Category chips starting with `FAVOURITES` (default), `ALL`, `COLOR`, `CINE`, `SLIDE`, `B&W`, `SPECIAL`
 *   - Monospace count status (`SLIDE TO BROWSE · N STOCKS`) + `VIEW MORE` explorer button
 *   - Snap-scrolling `76.dp` film cards with `80.dp` GPU-emulated preview, `4.dp` brand color bar,
 *     interactive `20.dp` top-right star favorite toggle, and 2-line mono footer (short name + `ISO xxx`).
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
) {
    val filteredStocks = remember(allStocks, favorites, selectedCategory) {
        when (selectedCategory) {
            FilmCategory.ALL -> allStocks
            FilmCategory.FAVORITES -> allStocks.filter { it.key in favorites }.ifEmpty { allStocks.take(8) }
            else -> allStocks.filter { it.group.equals(selectedCategory.id, ignoreCase = true) }
        }
    }

    val listState = rememberLazyListState()
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(selectedCategory) {
        listState.scrollToItem(0)
    }

    val sheetShape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    val deckSurface = Color(0xFF141414)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(sheetShape)
            .background(deckSurface)
            .border(width = 1.dp, color = K1000Outline, shape = sheetShape)
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = {},
            )
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Row 1: Category Filter Chips (FAVOURITES default first)
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(QUICK_FILM_DRAWER_CATEGORIES) { cat ->
                val active = cat == selectedCategory
                val chipShape = RoundedCornerShape(4.dp)
                Box(
                    modifier = Modifier
                        .clip(chipShape)
                        .background(K1000SurfaceContainerHigh)
                        .border(
                            width = 1.dp,
                            color = if (active) K1000WarmAmber else K1000Outline,
                            shape = chipShape,
                        )
                        .clickable(role = Role.Tab) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectCategory(cat)
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = quickDrawerCategoryLabel(cat),
                        color = if (active) K1000EngravedWhite else K1000MutedInk,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        // Row 2: Stock Count + VIEW MORE button + Horizontal Snap Carousel
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val stockCountLabel = "SLIDE TO BROWSE · ${filteredStocks.size} ${if (filteredStocks.size == 1) "STOCK" else "STOCKS"}"
                Text(
                    text = stockCountLabel,
                    color = K1000MutedInk,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    softWrap = false,
                )

                val viewMoreShape = RoundedCornerShape(2.dp)
                Box(
                    modifier = Modifier
                        .clip(viewMoreShape)
                        .background(K1000SurfaceContainerHigh)
                        .border(1.dp, K1000Outline, viewMoreShape)
                        .clickable(role = Role.Button, onClick = onOpenFullShelf)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .semantics { contentDescription = "Expand full film stock explorer" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "VIEW MORE",
                        color = K1000EngravedWhite,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            LazyRow(
                state = listState,
                flingBehavior = snapFling,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(end = 6.dp),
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
                    val brandBandColor = remember(stock.badge.bgHex, stock.badge.accentHex, stock.badge.bandHex) {
                        parseHexColor(
                            stock.badge.bgHex.ifBlank { stock.badge.accentHex },
                            parseHexColor(stock.badge.bandHex, K1000WarmAmber),
                        )
                    }

                    val cardShape = RoundedCornerShape(4.dp)
                    Column(
                        modifier = Modifier
                            .width(76.dp)
                            .clip(cardShape)
                            .background(K1000SurfaceContainerHigh)
                            .border(
                                width = 1.dp,
                                color = if (selected) K1000WarmAmber else K1000Outline,
                                shape = cardShape,
                            )
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectStock(stock)
                            },
                    ) {
                        // Top 80dp emulsion preview + 4dp bottom brand band + 20dp top-right star button
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                                .background(K1000Obsidian),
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
                                        .background(brandBandColor.copy(alpha = 0.25f)),
                                )
                            }

                            // 4dp bottom emulsion brand bar
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .background(brandBandColor),
                            )

                            // Interactive 20dp top-right star favorite toggle
                            val starShape = RoundedCornerShape(2.dp)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 6.dp, end = 6.dp)
                                    .size(20.dp)
                                    .clip(starShape)
                                    .background(K1000Obsidian.copy(alpha = 0.78f))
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
                                    tint = if (isFav) K1000WarmAmber else K1000MutedInk,
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }

                        // Compact 2-line mono footer: Stock short name + tabular ISO
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(K1000SurfaceContainerHigh)
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = shortName,
                                color = K1000EngravedWhite,
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "ISO ${stock.boxIso}",
                                color = if (selected) K1000WarmAmber else K1000MutedInk,
                                fontSize = 10.sp,
                                fontFamily = JetBrainsMono,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = 0.4.sp,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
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
