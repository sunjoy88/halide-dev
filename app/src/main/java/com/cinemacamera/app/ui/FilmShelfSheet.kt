package com.cinemacamera.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.camera.TapFocusMapper
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmCategory
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.LogProfile
import java.util.Locale
import kotlinx.coroutines.launch

fun parseHexColor(hex: String, fallback: Color): Color = runCatching {
    val clean = hex.trim().removePrefix("#")
    val parsed = clean.toLong(16)
    when (clean.length) {
        6 -> Color(0xFF000000L or parsed)
        8 -> Color(parsed)
        else -> fallback
    }
}.getOrDefault(fallback)

@Composable
fun FilmBadgePill(
    stock: FilmStock,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = parseHexColor(stock.badge.bgHex, CardSurface)
    val band = parseHexColor(stock.badge.bandHex, ElevatedSurface)
    val accent = parseHexColor(stock.badge.accentHex, FilmAmber)
    val numBg = parseHexColor(stock.badge.numHex, FilmAmber)
    val fg = contrastForegroundFor(bg)
    val numFg = contrastForegroundFor(numBg)
    val shape = RoundedCornerShape(SpecCellRadius)

    Column(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, accent.copy(alpha = 0.85f), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Active film stock ${stock.fullName}" },
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(band))
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilmTitleText(
                text = stock.name.uppercase(),
                color = fg,
                size = 12,
                weight = FontWeight.Bold,
                modifier = Modifier.weight(1f, fill = false),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(numBg)
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                MonoText(
                    text = stock.badge.numText.ifBlank { stock.boxIso.toString() },
                    color = numFg,
                    size = 9,
                    weight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
fun FilmBadgeCard(
    stock: FilmStock,
    selected: Boolean,
    favorite: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    previewLoader: (suspend (FilmStock) -> Bitmap?)? = null,
    modifier: Modifier = Modifier,
) {
    val bg = parseHexColor(stock.badge.bgHex, CardSurface)
    val band = parseHexColor(stock.badge.bandHex, ElevatedSurface)
    val accent = parseHexColor(stock.badge.accentHex, FilmAmber)
    val numBg = parseHexColor(stock.badge.numHex, accent)
    val fg = contrastForegroundFor(bg)
    val numFg = contrastForegroundFor(numBg)
    val shape = RoundedCornerShape(SpecPillRadius)
    val previewBmp by produceState<Bitmap?>(initialValue = null, key1 = stock.key) {
        value = previewLoader?.invoke(stock)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardSurface)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) accent else HairlineRule,
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onSelect),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(bg)
                .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                MonoText(
                    text = stock.brand.uppercase(),
                    color = fg.copy(alpha = 0.8f),
                    size = 9,
                    weight = FontWeight.Medium,
                )
                FilmTitleText(
                    text = stock.name.uppercase(),
                    color = fg,
                    size = 15,
                    weight = FontWeight.Bold,
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(SpecCellRadius))
                    .clickable(role = Role.Button, onClick = onToggleFavorite)
                    .semantics {
                        contentDescription = if (favorite) "Unfavorite ${stock.name}" else "Favorite ${stock.name}"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (favorite) MFilmIcons.StarFilled else MFilmIcons.StarOutline,
                    contentDescription = null,
                    tint = if (favorite) FilmAmber else fg.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(band))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .background(bg.copy(alpha = 0.4f)),
        ) {
            previewBmp?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "${stock.name} output preview",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xB30D0E11))
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                MonoText(
                    text = if (stock.mono) "MONO" else stock.group.uppercase(),
                    color = TextPrimary,
                    size = 8,
                    weight = FontWeight.Bold,
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (stock.desc.isNotBlank()) {
                LabelText(
                    text = stock.desc,
                    color = TextDim,
                    size = 11,
                    maxLines = 1,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(2.dp))
                            .background(numBg)
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    ) {
                        MonoText(
                            text = stock.badge.numText.ifBlank { "ISO ${stock.boxIso}" },
                            color = numFg,
                            size = 9,
                            weight = FontWeight.Bold,
                        )
                    }
                    MonoText(text = stock.process, color = TextDim, size = 9)
                }

                MonoText(text = "${stock.balanceKelvin}K", color = TextFaint, size = 9)
            }
        }
    }
}

private sealed class ShelfEntry(val id: String) {
    data class Stock(val stock: FilmStock) : ShelfEntry("stock:${stock.key}")
    data class VideoLut(val profile: LogProfile) : ShelfEntry("vlog:${profile.name}")
    data class CustomLut(val name: String) : ShelfEntry("clut:$name")
}

private val SHELF_TABS = listOf(
    FilmCategory.ALL,
    FilmCategory.FAVORITES,
    FilmCategory.COLOUR,
    FilmCategory.CINE,
    FilmCategory.SLIDE,
    FilmCategory.BW,
    FilmCategory.VIDEO_LUT,
    FilmCategory.SPEC,
)

private fun shelfTabLabel(cat: FilmCategory): String = when (cat) {
    FilmCategory.ALL -> "ALL"
    FilmCategory.FAVORITES -> "FAVS"
    FilmCategory.COLOUR -> "COLOR"
    FilmCategory.CINE -> "CINE"
    FilmCategory.SLIDE -> "SLIDE"
    FilmCategory.BW -> "B&W"
    FilmCategory.VIDEO_LUT -> "VIDEO LUTS"
    FilmCategory.SPEC -> "CUSTOM"
}

private fun ShelfEntry.displayTitle(): String = when (this) {
    is ShelfEntry.Stock -> stock.fullName.uppercase(Locale.US)
    is ShelfEntry.VideoLut -> when (profile) {
        LogProfile.CINE_FLAT -> "CINE FLAT LOG"
        LogProfile.CINE_STD -> "CINE STANDARD"
        LogProfile.REC709 -> "REC.709 BROADCAST"
        LogProfile.ACES_CCT -> "ACES CCT"
    }
    is ShelfEntry.CustomLut -> name.substringBeforeLast('.').uppercase(Locale.US)
}

private fun ShelfEntry.displaySubtitle(): String = when (this) {
    is ShelfEntry.Stock -> "ISO ${stock.boxIso} · ${stock.process.uppercase(Locale.US)}"
    is ShelfEntry.VideoLut -> "VIDEO LUT · ${profile.name.replace('_', ' ')}"
    is ShelfEntry.CustomLut -> "CUSTOM LUT · .CUBE"
}

private fun ShelfEntry.resolveMetadata(): FilmEmulsionMetadata = when (this) {
    is ShelfEntry.Stock -> resolveFilmMetadata(stock)
    is ShelfEntry.VideoLut -> resolveVideoLutMetadata(profile)
    is ShelfEntry.CustomLut -> resolveCustomLutMetadata(name)
}

@Composable
fun FilmShelfSheet(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
    isCameraLive: Boolean = false,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val triggerSelectionHaptic: () -> Unit = remember(view, context) {
        {
            val handled = runCatching {
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            }.getOrDefault(false)
            if (!handled) {
                runCatching {
                    val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        context.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                    } else {
                        @Suppress("DEPRECATION")
                        context.getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                    }
                    if (vibrator?.hasVibrator() == true) {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                            vibrator.vibrate(android.os.VibrationEffect.createOneShot(12L, 90))
                        } else {
                            @Suppress("DEPRECATION")
                            vibrator.vibrate(12L)
                        }
                    }
                }
            }
        }
    }
    val showLive = isCameraLive
    val settings by viewModel.engine.settings.collectAsState()
    val engineState by viewModel.engine.state.collectAsState()
    val previewRotDeg by viewModel.previewRotationDeg.collectAsState()
    val favorites by viewModel.filmFavorites.collectAsState()
    val lutNames by viewModel.lutNames.collectAsState()
    var rootHeightPx by remember { mutableStateOf(0) }
    var topBarHeightPx by remember { mutableStateOf(0) }

    val importLutLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let {
            val name = queryDisplayName(context, it) ?: "CustomLUT.cube"
            viewModel.importLut(it, name)
        }
    }

    var selectedCategory by remember {
        mutableStateOf(
            when {
                settings.colorPipelineMode == ColorPipelineMode.PRO_LOG -> FilmCategory.VIDEO_LUT
                settings.filmStockKey in favorites -> FilmCategory.FAVORITES
                else -> FilmCategory.ALL
            },
        )
    }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var detailsEntry by remember { mutableStateOf<ShelfEntry?>(null) }
    val searchFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }

    val baseSampleBitmap by produceState<Bitmap?>(initialValue = null) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                context.assets.open("films/preview_sample.jpg").use {
                    android.graphics.BitmapFactory.decodeStream(it)
                }
            }.getOrNull()
        }
    }

    val entries = remember(selectedCategory, searchQuery, searchOpen, favorites, lutNames, viewModel.filmStocks) {
        val q = searchQuery.trim().lowercase(Locale.US)
        val searching = searchOpen && q.isNotEmpty()
        val stockEntries = viewModel.filmStocks
            .filter { stock ->
                if (searching) {
                    stock.fullName.lowercase(Locale.US).contains(q) ||
                        stock.name.lowercase(Locale.US).contains(q) ||
                        stock.brand.lowercase(Locale.US).contains(q) ||
                        stock.process.lowercase(Locale.US).contains(q) ||
                        stock.boxIso.toString().contains(q)
                } else {
                    when (selectedCategory) {
                        FilmCategory.ALL -> true
                        FilmCategory.FAVORITES -> stock.key in favorites
                        FilmCategory.COLOUR -> stock.group.equals("COLOUR", ignoreCase = true)
                        FilmCategory.CINE -> stock.group.equals("CINE", ignoreCase = true)
                        FilmCategory.SLIDE -> stock.group.equals("SLIDE", ignoreCase = true)
                        FilmCategory.BW -> stock.group.equals("B&W", ignoreCase = true)
                        FilmCategory.SPEC -> stock.group.equals("SPEC", ignoreCase = true)
                        FilmCategory.VIDEO_LUT -> false
                    }
                }
            }
            .map { ShelfEntry.Stock(it) }

        val videoEntries = if (searching || selectedCategory == FilmCategory.VIDEO_LUT || selectedCategory == FilmCategory.ALL) {
            LogProfile.entries
                .filter { profile ->
                    !searching || profile.name.lowercase(Locale.US).contains(q) || "video".contains(q) || "log".contains(q) || "lut".contains(q)
                }
                .map { ShelfEntry.VideoLut(it) }
        } else {
            emptyList()
        }

        val customEntries = if (searching || selectedCategory == FilmCategory.SPEC || selectedCategory == FilmCategory.ALL) {
            lutNames
                .filter { !searching || it.lowercase(Locale.US).contains(q) || "custom".contains(q) || "lut".contains(q) }
                .map { ShelfEntry.CustomLut(it) }
        } else {
            emptyList()
        }

        when {
            searching -> stockEntries + videoEntries + customEntries
            selectedCategory == FilmCategory.VIDEO_LUT -> videoEntries
            selectedCategory == FilmCategory.SPEC -> stockEntries + customEntries
            selectedCategory == FilmCategory.FAVORITES -> {
                stockEntries.ifEmpty { viewModel.filmStocks.take(8).map { ShelfEntry.Stock(it) } }
            }
            selectedCategory == FilmCategory.ALL -> stockEntries + videoEntries + customEntries
            else -> stockEntries
        }
    }

    // Track focused/centered entry in the canister carousel
    var activeEntryId by remember {
        mutableStateOf(
            when {
                settings.colorPipelineMode == ColorPipelineMode.PRO_LOG -> "vlog:${settings.logProfile.name}"
                else -> "stock:${settings.filmStockKey}"
            },
        )
    }
    var lastHapticEntryId by remember { mutableStateOf(activeEntryId) }

    val activeIndex = remember(entries, activeEntryId) {
        entries.indexOfFirst { it.id == activeEntryId }.takeIf { it >= 0 } ?: 0
    }
    val activeEntry = entries.getOrNull(activeIndex)

    // Keep activeEntryId valid when category changes
    androidx.compose.runtime.LaunchedEffect(entries) {
        if (entries.isNotEmpty() && entries.none { it.id == activeEntryId }) {
            activeEntryId = entries.first().id
        }
    }

    androidx.compose.runtime.LaunchedEffect(searchOpen) {
        if (searchOpen) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    // Apply entry to camera pipeline immediately when user selects/focuses it
    val applyEntry: (ShelfEntry) -> Unit = { entry ->
        activeEntryId = entry.id
        when (entry) {
            is ShelfEntry.Stock -> {
                viewModel.selectFilmStock(entry.stock.key)
            }
            is ShelfEntry.VideoLut -> {
                viewModel.updateSettings {
                    it.copy(
                        colorPipelineMode = ColorPipelineMode.PRO_LOG,
                        logProfile = entry.profile,
                    )
                }
            }
            is ShelfEntry.CustomLut -> {
                viewModel.selectLut(entry.name)
            }
        }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val snapFling = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(lazyListState = listState)
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()

    // Scroll carousel when active index changes from category switch or swipe on preview
    androidx.compose.runtime.LaunchedEffect(selectedCategory, searchQuery) {
        val targetIdx = entries.indexOfFirst { it.id == activeEntryId }.coerceAtLeast(0)
        if (entries.isNotEmpty()) {
            runCatching { listState.scrollToItem(targetIdx) }
        }
    }

    // Resolve centered preview bitmap for active stock or fallback plate for LUTs
    val activePreviewBmp by produceState<Bitmap?>(initialValue = baseSampleBitmap, key1 = activeEntry?.id, key2 = baseSampleBitmap) {
        value = when (val e = activeEntry) {
            is ShelfEntry.Stock -> viewModel.loadFilmPreviewBitmap(e.stock) ?: baseSampleBitmap
            is ShelfEntry.VideoLut, is ShelfEntry.CustomLut -> baseSampleBitmap
            null -> baseSampleBitmap
        }
    }

    // Sync snapped carousel center back to activeEntry while scrolling
    val centeredIndex by remember {
        androidx.compose.runtime.derivedStateOf {
            val info = listState.layoutInfo
            val viewportCenter = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { item ->
                kotlin.math.abs((item.offset + item.size / 2) - viewportCenter)
            }?.index ?: activeIndex
        }
    }
    androidx.compose.runtime.LaunchedEffect(listState.isScrollInProgress, centeredIndex) {
        if (!listState.isScrollInProgress && entries.isNotEmpty()) {
            val entry = entries.getOrNull(centeredIndex)
            if (entry != null && entry.id != activeEntryId) {
                if (entry.id != lastHapticEntryId) {
                    lastHapticEntryId = entry.id
                    triggerSelectionHaptic()
                }
                applyEntry(entry)
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = true) {
        when {
            detailsEntry != null -> detailsEntry = null
            searchOpen -> {
                searchQuery = ""
                searchOpen = false
            }
            else -> onDismiss()
        }
    }

    val surfaceDark = Color(0xFF0C0D0F)
    val topBarBg = Color(0xFF141517)
    val hairline = Color(0xFF262A30)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (showLive) Color.Transparent else surfaceDark)
            .onSizeChanged { sz ->
                if (sz.height > 0) rootHeightPx = sz.height
            },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // TOP BAR: Back Arrow | LIVE/SAMPLE Toggle | Golden-Outlined IMPORT Pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(topBarBg)
                    .onSizeChanged { sz ->
                        if (sz.height > 0) topBarHeightPx = sz.height
                    }
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                    )
                    .height(54.dp)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            onDismiss()
                        }
                        .semantics { contentDescription = "Back to camera" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MFilmIcons.ArrowLeft,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }

                val pillShape = RoundedCornerShape(999.dp)
                // IMPORT pill launching Android system file picker for .cube LUTs
                Row(
                    modifier = Modifier
                            .height(34.dp)
                            .clip(pillShape)
                            .background(Color(0xFF1A1B1E))
                            .border(1.dp, K1000GoldenYellow, pillShape)
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                importLutLauncher.launch(arrayOf("*/*"))
                            }
                            .padding(horizontal = 14.dp)
                            .semantics { contentDescription = "Import custom LUT file" },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = MFilmIcons.FilePlus,
                            contentDescription = null,
                            tint = K1000GoldenYellow,
                            modifier = Modifier.size(15.dp),
                        )
                        androidx.compose.material3.Text(
                            text = "IMPORT",
                            color = K1000GoldenYellow,
                            fontSize = 11.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                }
            }
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(hairline))

            // MAIN PREVIEW STAGE aligned flush below the top bar to match the camera viewfinder
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(if (showLive) Color.Transparent else Color(0xFF0E0F12)),
            ) {
                if (!showLive) {
                    activePreviewBmp?.let { bmp ->
                        val lutColorFilter = remember(activeEntry) {
                            when (val e = activeEntry) {
                                is ShelfEntry.VideoLut -> when (e.profile) {
                                    LogProfile.CINE_FLAT -> androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                                        androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0.55f) },
                                    )
                                    LogProfile.CINE_STD -> androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                                        androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0.88f) },
                                    )
                                    LogProfile.ACES_CCT -> androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                                        androidx.compose.ui.graphics.ColorMatrix().apply { setToSaturation(0.68f) },
                                    )
                                    LogProfile.REC709 -> null
                                }
                                else -> null
                            }
                        }
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = activeEntry?.displayTitle() ?: "Film stock preview",
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            colorFilter = lutColorFilter,
                            modifier = Modifier.matchParentSize(),
                        )
                    }
                }

                // Subtle edge vignette matching mockup framing
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to Color(0x28000000),
                                0.15f to Color.Transparent,
                                0.82f to Color.Transparent,
                                1f to Color(0x4A000000),
                            ),
                        ),
                )

                // Rule-of-thirds 3x3 grid + centered golden-yellow reticle ring & dot, top-aligned to match camera frame
                androidx.compose.foundation.Canvas(modifier = Modifier.matchParentSize()) {
                    val vp = if (showLive) {
                        val refH = (rootHeightPx - topBarHeightPx).takeIf { it > 0 } ?: size.height.toInt()
                        TapFocusMapper.computePreviewViewport(
                            surfaceW = size.width.toInt().coerceAtLeast(1),
                            surfaceH = refH.coerceAtLeast(1),
                            rawW = engineState.rawWidth.takeIf { it > 0 } ?: 4096,
                            rawH = engineState.rawHeight.takeIf { it > 0 } ?: 3072,
                            previewRotDeg = previewRotDeg,
                            cropAspect = settings.guideAspect,
                        )
                    } else {
                        TapFocusMapper.ViewportRect(0f, 0f, size.width, size.height)
                    }
                    val rectLeft = vp.x
                    val rectTop = vp.y
                    val gw = vp.width.coerceAtLeast(1f)
                    val gh = vp.height.coerceAtMost((size.height - rectTop).coerceAtLeast(1f))
                    val gridColor = Color(0x36FFFFFF)
                    val sw = 0.75.dp.toPx()

                    drawRect(
                        color = Color(0x22FFFFFF),
                        topLeft = androidx.compose.ui.geometry.Offset(rectLeft, rectTop),
                        size = androidx.compose.ui.geometry.Size(gw, gh),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw),
                    )
                    for (i in 1..2) {
                        val x = rectLeft + gw * (i / 3f)
                        val y = rectTop + gh * (i / 3f)
                        drawLine(
                            color = gridColor,
                            start = androidx.compose.ui.geometry.Offset(x, rectTop),
                            end = androidx.compose.ui.geometry.Offset(x, rectTop + gh),
                            strokeWidth = sw,
                        )
                        drawLine(
                            color = gridColor,
                            start = androidx.compose.ui.geometry.Offset(rectLeft, y),
                            end = androidx.compose.ui.geometry.Offset(rectLeft + gw, y),
                            strokeWidth = sw,
                        )
                    }

                    // Centered golden metering reticle ring + dot anchored inside the visible top-aligned frame
                    val center = androidx.compose.ui.geometry.Offset(rectLeft + gw * 0.5f, rectTop + gh * 0.5f)
                    drawCircle(
                        color = K1000GoldenYellow.copy(alpha = 0.85f),
                        radius = 22.dp.toPx(),
                        center = center,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                    )
                    drawCircle(
                        color = K1000GoldenYellow,
                        radius = 3.dp.toPx(),
                        center = center,
                    )
                }

                // Subtle badge for non-baked custom/video LUT previews
                if (activeEntry is ShelfEntry.VideoLut || activeEntry is ShelfEntry.CustomLut) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xB80B0C0E))
                            .border(1.dp, K1000GoldenYellow.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        androidx.compose.material3.Text(
                            text = if (activeEntry is ShelfEntry.VideoLut) "VIDEO LOG CURVE" else "3D .CUBE LUT",
                            color = K1000GoldenYellow,
                            fontSize = 9.5.sp,
                            fontFamily = JetBrainsMono,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.7.sp,
                        )
                    }
                }
            }

            // BOTTOM DECK: Black-to-transparent gradient (black at bottom, completely transparent at top)
            androidx.compose.foundation.layout.Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.38f to Color(0xB8000000),
                            1f to Color.Black,
                        ),
                    )
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Canister carousel with 3dp gold glow behind selected canister
                val itemWidth = 104.dp
                androidx.compose.foundation.layout.BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (isLandscape) 104.dp else 132.dp),
                ) {
                    val sidePad = ((maxWidth - itemWidth) / 2f).coerceAtLeast(16.dp)

                    // Subtle shelf reflection line directly beneath canisters
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 14.dp)
                            .fillMaxWidth(0.84f)
                            .height(1.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.horizontalGradient(
                                    0f to Color.Transparent,
                                    0.25f to Color(0x28FFFFFF),
                                    0.5f to Color(0x40FFFFFF),
                                    0.75f to Color(0x28FFFFFF),
                                    1f to Color.Transparent,
                                ),
                            ),
                    )

                    if (entries.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            androidx.compose.material3.Text(
                                text = if (selectedCategory == FilmCategory.SPEC) {
                                    "No custom LUTs yet — tap IMPORT above"
                                } else {
                                    "No matching stocks"
                                },
                                color = Color(0xFFA0A5AE),
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMono,
                            )
                        }
                    } else {
                        LazyRow(
                            state = listState,
                            flingBehavior = snapFling,
                            contentPadding = PaddingValues(horizontal = sidePad),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.align(Alignment.Center),
                        ) {
                            items(
                                count = entries.size,
                                key = { idx -> entries[idx].id },
                            ) { idx ->
                                val entry = entries[idx]
                                val isCentered = idx == activeIndex
                                val scale by androidx.compose.animation.core.animateFloatAsState(
                                    targetValue = if (isCentered) 1.0f else 0.78f,
                                    animationSpec = androidx.compose.animation.core.tween(180),
                                    label = "canisterScale",
                                )
                                val alpha by androidx.compose.animation.core.animateFloatAsState(
                                    targetValue = if (isCentered) 1.0f else 0.56f,
                                    animationSpec = androidx.compose.animation.core.tween(180),
                                    label = "canisterAlpha",
                                )
                                Box(
                                    modifier = Modifier
                                        .width(itemWidth)
                                        .height(if (isLandscape) 92.dp else 116.dp)
                                        .clickable(
                                            indication = null,
                                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                            role = Role.Button,
                                        ) {
                                            if (entry.id != lastHapticEntryId) {
                                                lastHapticEntryId = entry.id
                                                triggerSelectionHaptic()
                                            }
                                            applyEntry(entry)
                                            coroutineScope.launch {
                                                listState.animateScrollToItem(idx)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(
                                                width = 96.dp,
                                                height = if (isLandscape) 86.dp else 108.dp,
                                            )
                                            .graphicsLayer {
                                                scaleX = scale
                                                scaleY = scale
                                                this.alpha = alpha
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        when (entry) {
                                            is ShelfEntry.Stock -> FilmCanisterArtwork(
                                                stock = entry.stock,
                                                selectedGlow = isCentered,
                                                showLeader = true,
                                                modifier = Modifier.fillMaxWidth().height(if (isLandscape) 84.dp else 104.dp),
                                            )
                                            is ShelfEntry.VideoLut, is ShelfEntry.CustomLut -> StockFilmCanisterIcon(
                                                selectedGlow = isCentered,
                                                tint = if (isCentered) K1000GoldenYellow else Color(0xFFBDC2CA),
                                                iconSize = if (isLandscape) 48.dp else 58.dp,
                                                isCustomLut = entry is ShelfEntry.CustomLut,
                                                modifier = Modifier.fillMaxWidth().height(if (isLandscape) 84.dp else 104.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Dynamic pagination dot indicator (max 7 dots, active pill golden yellow)
                if (entries.isNotEmpty()) {
                    val total = entries.size
                    val dotCount = minOf(total, 6)
                    val activeDot = if (total <= dotCount) {
                        activeIndex
                    } else {
                        ((activeIndex.toFloat() / (total - 1).coerceAtLeast(1)) * (dotCount - 1)).toInt().coerceIn(0, dotCount - 1)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                    ) {
                        for (i in 0 until dotCount) {
                            val isAct = i == activeDot
                            Box(
                                modifier = Modifier
                                    .width(if (isAct) 16.dp else 4.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (isAct) K1000GoldenYellow else Color(0xFF4B4F56)),
                            )
                        }
                    }
                }

                // Active Film Name + Tabular ISO/Process Subtitle
                if (activeEntry != null) {
                    androidx.compose.material3.Text(
                        text = activeEntry.displayTitle(),
                        color = Color.White,
                        fontSize = 20.sp,
                        fontFamily = BarlowCondensed,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.0.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    androidx.compose.material3.Text(
                        text = activeEntry.displaySubtitle(),
                        color = Color(0xFFA0A5AE),
                        fontSize = 11.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.8.sp,
                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    // Action Pills: FAVORITE | USE FILM | DETAILS ^ (centered with 12dp spacing)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val actionShape = RoundedCornerShape(999.dp)
                        when (activeEntry) {
                            is ShelfEntry.Stock -> {
                                val isFav = activeEntry.stock.key in favorites
                                Row(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(actionShape)
                                        .background(Color(0xFF141518))
                                        .border(1.dp, K1000GoldenYellow, actionShape)
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                            viewModel.toggleFavoriteFilm(activeEntry.stock.key)
                                        }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isFav) MFilmIcons.StarFilled else MFilmIcons.StarOutline,
                                        contentDescription = null,
                                        tint = K1000GoldenYellow,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    androidx.compose.material3.Text(
                                        text = if (isFav) "FAVORITED" else "FAVORITE",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.5.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }

                                // USE FILM pill button between FAVORITE and DETAILS: applies stock and returns to shutter
                                Row(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(actionShape)
                                        .background(K1000GoldenYellow)
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                            applyEntry(activeEntry)
                                            onDismiss()
                                        }
                                        .padding(horizontal = 12.dp)
                                        .semantics { contentDescription = "Use ${activeEntry.displayTitle()} and return to camera" },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        imageVector = MFilmIcons.Check,
                                        contentDescription = null,
                                        tint = K1000OnWarmAmber,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    androidx.compose.material3.Text(
                                        text = "USE FILM",
                                        color = K1000OnWarmAmber,
                                        fontSize = 10.sp,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.6.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            is ShelfEntry.VideoLut -> {
                                val isActive = settings.colorPipelineMode == ColorPipelineMode.PRO_LOG &&
                                    settings.logProfile == activeEntry.profile
                                Row(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(actionShape)
                                        .background(if (isActive) K1000GoldenYellow else Color(0xFF141518))
                                        .border(1.dp, K1000GoldenYellow, actionShape)
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                            applyEntry(activeEntry)
                                        }
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (isActive) {
                                        Icon(
                                            imageVector = MFilmIcons.Check,
                                            contentDescription = null,
                                            tint = K1000OnWarmAmber,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    androidx.compose.material3.Text(
                                        text = if (isActive) "ACTIVE" else "USE LUT",
                                        color = if (isActive) K1000OnWarmAmber else Color.White,
                                        fontSize = 10.5.sp,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.7.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            is ShelfEntry.CustomLut -> {
                                val isActive = settings.previewLutName == activeEntry.name
                                Row(
                                    modifier = Modifier
                                        .height(36.dp)
                                        .clip(actionShape)
                                        .background(if (isActive) K1000GoldenYellow else Color(0xFF141518))
                                        .border(1.dp, K1000GoldenYellow, actionShape)
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                            viewModel.selectLut(if (isActive) null else activeEntry.name)
                                        }
                                        .padding(horizontal = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (isActive) {
                                        Icon(
                                            imageVector = MFilmIcons.Check,
                                            contentDescription = null,
                                            tint = K1000OnWarmAmber,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    androidx.compose.material3.Text(
                                        text = if (isActive) "ACTIVE" else "USE LUT",
                                        color = if (isActive) K1000OnWarmAmber else Color.White,
                                        fontSize = 10.5.sp,
                                        fontFamily = JetBrainsMono,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.7.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }

                        // DETAILS ^ pill button (hidden for Custom LUT entries)
                        if (activeEntry !is ShelfEntry.CustomLut) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(actionShape)
                                    .background(Color(0xFF141518))
                                    .border(1.dp, K1000GoldenYellow, actionShape)
                                    .clickable(role = Role.Button) {
                                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        detailsEntry = activeEntry
                                    }
                                    .padding(horizontal = 12.dp)
                                    .semantics { contentDescription = "Open film details" },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                androidx.compose.material3.Text(
                                    text = "DETAILS",
                                    color = K1000GoldenYellow,
                                    fontSize = 10.sp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.5.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                Icon(
                                    imageVector = MFilmIcons.ChevronUp,
                                    contentDescription = null,
                                    tint = K1000GoldenYellow,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(hairline))

                // Optional Inline Search Row above tabs when magnifying glass tapped
                androidx.compose.animation.AnimatedVisibility(visible = searchOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 2.dp)
                            .height(34.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFF1A1C20))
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
                                androidx.compose.material3.Text(
                                    text = "Search film stocks, video LUTs, ISO...",
                                    color = Color(0xFF8E96A0),
                                    fontSize = 11.sp,
                                    fontFamily = JetBrainsMono,
                                    maxLines = 1,
                                )
                            }
                            androidx.compose.foundation.text.BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = androidx.compose.ui.text.TextStyle(
                                    color = Color.White,
                                    fontSize = 11.5.sp,
                                    fontFamily = JetBrainsMono,
                                ),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(K1000GoldenYellow),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusRequester),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .clickable(role = Role.Button) {
                                    if (searchQuery.isNotEmpty()) searchQuery = "" else searchOpen = false
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MFilmIcons.Close,
                                contentDescription = "Clear search",
                                tint = Color.White,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }

                // Bottom Wider 48dp Scrollable Pill Category Tabs + Search Icon
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        items(SHELF_TABS) { cat ->
                            val isAct = !(searchOpen && searchQuery.isNotBlank()) && selectedCategory == cat
                            val pillShape = RoundedCornerShape(999.dp)
                            Box(
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(pillShape)
                                    .background(
                                        if (isAct) K1000GoldenYellow else Color(0xFF1A1C21),
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isAct) K1000GoldenYellow else Color(0xFF32363E),
                                        shape = pillShape,
                                    )
                                    .clickable(role = Role.Tab) {
                                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                        if (searchOpen) {
                                            searchQuery = ""
                                            searchOpen = false
                                        }
                                        selectedCategory = cat
                                    }
                                    .padding(horizontal = 18.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                androidx.compose.material3.Text(
                                    text = shelfTabLabel(cat),
                                    color = if (isAct) K1000OnWarmAmber else Color(0xFFD5D9DF),
                                    fontSize = 11.sp,
                                    fontFamily = JetBrainsMono,
                                    fontWeight = if (isAct) FontWeight.Bold else FontWeight.Medium,
                                    letterSpacing = 0.6.sp,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(Color(0xFF1A1C21))
                            .border(
                                width = 1.dp,
                                color = if (searchOpen) K1000GoldenYellow else Color(0xFF32363E),
                                shape = androidx.compose.foundation.shape.CircleShape,
                            )
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                                if (searchOpen) {
                                    searchQuery = ""
                                    searchOpen = false
                                } else {
                                    searchOpen = true
                                }
                            }
                            .semantics { contentDescription = "Search film stocks" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = MFilmIcons.Search,
                            contentDescription = null,
                            tint = if (searchOpen) K1000GoldenYellow else Color.White,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }

        // FILM DETAILS BOTTOM SHEET (1:1 recreation of FIlm_Details_1d9904ee.png)
        AnimatedVisibility(
            visible = detailsEntry != null,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.matchParentSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xA6000000))
                    .clickable(
                        indication = null,
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        onClick = { detailsEntry = null },
                    ),
                contentAlignment = Alignment.BottomCenter,
            ) {
                detailsEntry?.let { entry ->
                    AnimatedVisibility(
                        visible = true,
                        enter = slideInVertically(tween(220)) { it / 2 },
                        exit = slideOutVertically(tween(180)) { it / 2 },
                    ) {
                        FilmDetailsBottomSheet(
                            entry = entry,
                            onDismiss = { detailsEntry = null },
                            onReadMore = { url ->
                                runCatching {
                                    val intent = android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(url),
                                    ).apply {
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilmDetailsBottomSheet(
    entry: ShelfEntry,
    onDismiss: () -> Unit,
    onReadMore: (String) -> Unit,
) {
    val meta = remember(entry.id) { entry.resolveMetadata() }
    val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val sheetBg = Color(0xFF141518)
    val dividerColor = Color(0xFF262930)
    var dragAccum by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }

    androidx.compose.foundation.layout.Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(sheetShape)
            .background(sheetBg)
            .border(1.dp, Color(0xFF2B2E35), sheetShape)
            .clickable(
                indication = null,
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = {},
            )
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { dragAccum = 0f },
                    onVerticalDrag = { _, dragAmount -> dragAccum += dragAmount },
                    onDragEnd = {
                        if (dragAccum > 80f) onDismiss()
                        dragAccum = 0f
                    },
                    onDragCancel = { dragAccum = 0f },
                )
            }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        // Centered drag handle pill
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .width(34.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xFF4A4E56)),
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Header: Mini canister + Title/ISO + Close X
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (entry) {
                is ShelfEntry.Stock -> FilmCanisterArtwork(
                    stock = entry.stock,
                    selectedGlow = false,
                    showLeader = true,
                    modifier = Modifier.size(width = 40.dp, height = 46.dp),
                )
                is ShelfEntry.VideoLut, is ShelfEntry.CustomLut -> StockFilmCanisterIcon(
                    selectedGlow = false,
                    tint = K1000GoldenYellow,
                    iconSize = 30.dp,
                    isCustomLut = entry is ShelfEntry.CustomLut,
                    modifier = Modifier.size(width = 40.dp, height = 46.dp),
                )
            }

            androidx.compose.foundation.layout.Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                androidx.compose.material3.Text(
                    text = meta.title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontFamily = BarlowCondensed,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                androidx.compose.material3.Text(
                    text = meta.subtitle,
                    color = K1000GoldenYellow,
                    fontSize = 10.5.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                )
            }

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .clickable(role = Role.Button, onClick = onDismiss)
                    .semantics { contentDescription = "Close film details" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MFilmIcons.Close,
                    contentDescription = null,
                    tint = Color(0xFFB5BAC2),
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
        Spacer(modifier = Modifier.height(14.dp))

        // 2-Column Technical Metadata Grid (matching FIlm_Details_1d9904ee.png)
        androidx.compose.foundation.layout.Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DetailMetaRow(
                leftLabel = "MANUFACTURER",
                leftValue = meta.manufacturer,
                rightLabel = "COLOR PROFILE",
                rightValue = meta.colorProfile,
            )
            DetailMetaRow(
                leftLabel = "GRAIN",
                leftValue = meta.grain,
                rightLabel = "HALATION",
                rightValue = meta.halation,
            )
            DetailMetaRow(
                leftLabel = "FILM CONTRAST",
                leftValue = meta.contrast,
                rightLabel = "CHEMICAL PROCESS",
                rightValue = meta.chemicalProcess,
            )
            DetailMetaRow(
                leftLabel = "YEAR OF RELEASE",
                leftValue = meta.yearOfRelease,
                rightLabel = "COUNTRY OF ORIGIN",
                rightValue = meta.countryOfOrigin,
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(dividerColor))
        Spacer(modifier = Modifier.height(16.dp))

        // BEST LIGHTING & SETTING with crisp golden vertical accent bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(androidx.compose.foundation.layout.IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(K1000GoldenYellow),
            )
            androidx.compose.foundation.layout.Column(
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                androidx.compose.material3.Text(
                    text = "BEST LIGHTING & SETTING",
                    color = K1000GoldenYellow,
                    fontSize = 10.sp,
                    fontFamily = JetBrainsMono,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.7.sp,
                )
                androidx.compose.material3.Text(
                    text = meta.bestLighting,
                    color = Color(0xFFE6E8EC),
                    fontSize = 13.sp,
                    fontFamily = Barlow,
                    lineHeight = 18.sp,
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // EMULSION NOTES
        androidx.compose.foundation.layout.Column(
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            androidx.compose.material3.Text(
                text = "EMULSION NOTES",
                color = Color(0xFF9EA4AD),
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.7.sp,
            )
            androidx.compose.material3.Text(
                text = meta.emulsionNotes,
                color = Color(0xFFE6E8EC),
                fontSize = 13.sp,
                fontFamily = Barlow,
                lineHeight = 18.sp,
            )
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Full-width Solid Golden-Yellow READ MORE Pill Button
        val ctaShape = RoundedCornerShape(999.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(ctaShape)
                .background(K1000GoldenYellow)
                .clickable(role = Role.Button) { onReadMore(meta.readMoreUrl) }
                .semantics { contentDescription = "Read more about ${meta.title}" },
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Text(
                text = "READ MORE",
                color = K1000OnWarmAmber,
                fontSize = 11.5.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
            )
            Icon(
                imageVector = MFilmIcons.BookOpen,
                contentDescription = null,
                tint = K1000OnWarmAmber,
                modifier = Modifier.size(15.dp),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@Composable
private fun DetailMetaRow(
    leftLabel: String,
    leftValue: String,
    rightLabel: String,
    rightValue: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            androidx.compose.material3.Text(
                text = leftLabel,
                color = Color(0xFF9EA4AD),
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.6.sp,
            )
            androidx.compose.material3.Text(
                text = leftValue,
                color = Color.White,
                fontSize = 11.5.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            androidx.compose.material3.Text(
                text = rightLabel,
                color = Color(0xFF9EA4AD),
                fontSize = 10.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.6.sp,
            )
            androidx.compose.material3.Text(
                text = rightValue,
                color = Color.White,
                fontSize = 11.5.sp,
                fontFamily = JetBrainsMono,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.4.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}
