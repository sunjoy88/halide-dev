package com.cinemacamera.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.cinemacamera.app.DateStampFormatter
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.app.WatermarkFormatter
import com.cinemacamera.app.WatermarkPhotoMetadata
import com.cinemacamera.app.WatermarkRenderer
import com.cinemacamera.domain.DateStampFormat
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.GalleryItem
import com.cinemacamera.domain.WatermarkSettings
import com.cinemacamera.domain.WatermarkTheme
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class GalleryTab(val label: String) {
    PHOTOS("STILLS"),
    CLIPS("CLIPS"),
}

@Composable
fun GalleryScreen(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val items by viewModel.galleryItems.collectAsState()
    val rollState by viewModel.rollState.collectAsState()
    val captureSettings by viewModel.engine.settings.collectAsState()
    var activeTab by remember { mutableStateOf(GalleryTab.PHOTOS) }
    var inspectedItem by remember { mutableStateOf<GalleryItem?>(null) }
    var shareTarget by remember { mutableStateOf<GalleryItem?>(null) }

    val photoItems = remember(items) { items.filter { !it.isVideo } }
    val pendingCount = remember(photoItems) { photoItems.count { !it.isDeveloped } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Viewfinder),
    ) {
        val isWideLandscape = maxWidth > maxHeight && maxWidth >= 680.dp

        BackHandler(enabled = shareTarget != null) {
            shareTarget = null
        }

        BackHandler(enabled = shareTarget == null && !isWideLandscape && inspectedItem != null && activeTab == GalleryTab.PHOTOS) {
            inspectedItem = null
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DarkroomSurface)
                    .border(1.dp, HairlineRule)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(RoundedCornerShape(SpecPillRadius))
                        .background(CardSurface)
                        .border(1.dp, HairlineRule, RoundedCornerShape(SpecPillRadius))
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = MFilmIcons.ChevronLeft,
                        contentDescription = null,
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    LabelText("VIEWFINDER", color = TextPrimary, size = 12, weight = FontWeight.SemiBold)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MicroTab(
                        icon = MFilmIcons.GalleryGrid,
                        label = "STILLS (${photoItems.size})",
                        selected = activeTab == GalleryTab.PHOTOS,
                        onClick = { activeTab = GalleryTab.PHOTOS },
                    )
                    MicroTab(
                        icon = MFilmIcons.CineCamera,
                        label = "CLIPS",
                        selected = activeTab == GalleryTab.CLIPS,
                        onClick = { activeTab = GalleryTab.CLIPS },
                    )
                }
            }

            if (activeTab == GalleryTab.CLIPS) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp)) {
                    ClipsDeck(viewModel = viewModel)
                }
            } else {
                if (rollState.enabled || pendingCount > 0) {
                    RollDevelopBanner(
                        rollNumber = rollState.rollNumber,
                        frameCount = rollState.frameCount,
                        capacity = rollState.capacity,
                        pendingCount = pendingCount,
                        onDevelop = { viewModel.developCurrentRoll() },
                        onNewRoll = { viewModel.startFreshRoll() },
                    )
                }

                if (photoItems.isEmpty()) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = MFilmIcons.FilmRoll,
                                contentDescription = null,
                                tint = TextFaint,
                                modifier = Modifier.size(34.dp),
                            )
                            LabelText("Light table empty", color = TextPrimary, size = 16, weight = FontWeight.SemiBold)
                            LabelText(
                                "Exposed frames from STILL capture appear here on the 35mm contact sheet.",
                                color = TextDim,
                                size = 13,
                            )
                        }
                    }
                } else if (isWideLandscape) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(132.dp),
                            modifier = Modifier.weight(1f).fillMaxHeight().padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(photoItems, key = { it.id }) { item ->
                                ContactSheetFrame(
                                    item = item,
                                    blindLocked = !item.isDeveloped,
                                    selected = inspectedItem?.id == item.id,
                                    onClick = { inspectedItem = item },
                                )
                            }
                        }

                        val preview = inspectedItem ?: photoItems.first()
                        LightTableInspectorPane(
                            item = preview,
                            blindLocked = !preview.isDeveloped,
                            onShare = { if (preview.isDeveloped) shareTarget = preview },
                            onDelete = {
                                viewModel.deleteGalleryItem(preview)
                                inspectedItem = null
                            },
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(340.dp)
                                .background(DarkroomSurface)
                                .border(1.dp, HairlineRule)
                                .padding(12.dp),
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(photoItems, key = { it.id }) { item ->
                            ContactSheetFrame(
                                item = item,
                                blindLocked = !item.isDeveloped,
                                selected = inspectedItem?.id == item.id,
                                onClick = { inspectedItem = item },
                            )
                        }
                    }
                }
            }
        }

        if (!isWideLandscape && inspectedItem != null && activeTab == GalleryTab.PHOTOS) {
            val selected = inspectedItem!!
            LightTableModal(
                item = selected,
                blindLocked = !selected.isDeveloped,
                onShare = { if (selected.isDeveloped) shareTarget = selected },
                onDelete = {
                    viewModel.deleteGalleryItem(selected)
                    inspectedItem = null
                },
                onClose = { inspectedItem = null },
            )
        }

        val targetToShare = shareTarget
        if (targetToShare != null) {
            val stock = remember(targetToShare.stockKey) {
                viewModel.filmRepo.findStock(targetToShare.stockKey)
            }
            DarkroomShareModal(
                item = targetToShare,
                stock = stock,
                defaultWatermark = captureSettings.watermark,
                defaultDateStampEnabled = captureSettings.dateImprintEnabled,
                dateStampFormat = captureSettings.dateStampFormat,
                onDismiss = { shareTarget = null },
            )
        }
    }
}

@Composable
private fun RollDevelopBanner(
    rollNumber: Int,
    frameCount: Int,
    capacity: Int,
    pendingCount: Int,
    onDevelop: () -> Unit,
    onNewRoll: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardSurface)
            .border(1.dp, HairlineRule)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            MonoText("ANALOG ROLL #$rollNumber", color = FilmAmber, size = 10, weight = FontWeight.Bold)
            MonoText("$frameCount/$capacity EXPOSED · $pendingCount UNDEVELOPED", color = TextDim, size = 11)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pendingCount > 0) {
                MicroTab(
                    icon = MFilmIcons.Check,
                    label = "DEVELOP",
                    selected = true,
                    accent = FilmAmber,
                    onClick = onDevelop,
                )
            }
            MicroTab(
                icon = MFilmIcons.FilmRoll,
                label = "NEW ROLL",
                selected = false,
                onClick = onNewRoll,
            )
        }
    }
}

@Composable
private fun ContactSheetFrame(
    item: GalleryItem,
    blindLocked: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(initialValue = null, item.id, item.uri, item.filePath, blindLocked) {
        value = if (blindLocked) null else withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, item, 420)
        }
    }
    val shape = RoundedCornerShape(SpecCellRadius)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardSurface)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) FilmAmber else HairlineRule,
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .background(Viewfinder),
            contentAlignment = Alignment.Center,
        ) {
            if (blindLocked) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = MFilmIcons.FilmRoll,
                        contentDescription = null,
                        tint = FilmAmber,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    MonoText("LATENT", color = FilmAmber, size = 9, weight = FontWeight.Bold)
                }
            } else if (bmp != null) {
                Image(
                    bitmap = bmp!!.asImageBitmap(),
                    contentDescription = item.stockName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = MFilmIcons.GalleryGrid,
                    contentDescription = null,
                    tint = TextFaint,
                    modifier = Modifier.size(20.dp),
                )
            }

            if (item.dngPath != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color(0xCC0D0E10))
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = MFilmIcons.Layers,
                        contentDescription = "RAW DNG included",
                        tint = FilmAmber,
                        modifier = Modifier.size(10.dp),
                    )
                    MonoText("DNG", color = FilmAmber, size = 8, weight = FontWeight.Bold)
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
            FilmTitleText(
                text = item.stockName.uppercase(),
                color = TextPrimary,
                size = 11,
                weight = FontWeight.Bold,
            )
            MonoText(
                text = item.frameNumber?.let { "#%02d · %dx%d".format(it, item.width, item.height) }
                    ?: "${item.width}x${item.height}",
                color = TextFaint,
                size = 9,
            )
        }
    }
}

@Composable
private fun LightTableInspectorPane(
    item: GalleryItem,
    blindLocked: Boolean,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    val bmp by produceState<Bitmap?>(initialValue = null, item.id, item.uri, item.filePath, blindLocked) {
        value = if (blindLocked) null else withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, item, 2400)
        }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.weight(1f)) {
            FilmTitleText(item.stockName.uppercase(), color = FilmAmber, size = 16, weight = FontWeight.Bold)
            MonoText("${item.width}x${item.height}${if (item.dngPath != null) " · DNG+JPG" else " · JPG"}", color = TextDim, size = 10)
            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(SpecCellRadius))
                    .background(Viewfinder)
                    .border(1.dp, HairlineRule, RoundedCornerShape(SpecCellRadius)),
                contentAlignment = Alignment.Center,
            ) {
                if (blindLocked) {
                    LabelText("Undeveloped frame — tap DEVELOP on Roll Banner", color = FilmAmber, size = 12)
                } else if (bmp != null) {
                    ZoomablePhotoViewer(
                        itemKey = item.id,
                        bitmap = bmp!!,
                        contentDescription = item.stockName,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MicroTab(
                icon = MFilmIcons.ShareExport,
                label = "EXPORT",
                selected = true,
                onClick = onShare,
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.Trash,
                label = if (confirmDelete) "CONFIRM?" else "DELETE",
                selected = confirmDelete,
                accent = SpecRedText,
                onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LightTableModal(
    item: GalleryItem,
    blindLocked: Boolean,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var confirmDelete by remember(item.id) { mutableStateOf(false) }
    val bmp by produceState<Bitmap?>(initialValue = null, item.id, item.uri, item.filePath, blindLocked) {
        value = if (blindLocked) null else withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, item, 3072)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFA060606))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                FilmTitleText(item.stockName.uppercase(), color = FilmAmber, size = 16, weight = FontWeight.Bold)
                MonoText("${item.width}x${item.height}${if (item.dngPath != null) " · RAW+JPG" else ""}", color = TextDim, size = 10)
            }
            IconSquareButton(
                icon = MFilmIcons.Close,
                contentDescription = "Close Light Table",
                onClick = onClose,
                size = 48.dp,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (blindLocked) {
                LabelText("Roll pending development", color = FilmAmber, size = 14)
            } else if (bmp != null) {
                ZoomablePhotoViewer(
                    itemKey = item.id,
                    bitmap = bmp!!,
                    contentDescription = item.stockName,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MicroTab(
                icon = MFilmIcons.ShareExport,
                label = "SHARE",
                selected = true,
                onClick = onShare,
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.Trash,
                label = if (confirmDelete) "CONFIRM?" else "DELETE",
                selected = confirmDelete,
                accent = SpecRedText,
                onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Interactive Light Table photo viewer supporting pinch-to-zoom (1×..6×), bounded panning,
 * double-tap toggle zoom (1× <-> 2.5×), and a tap-to-reset magnification indicator.
 */
@Composable
private fun ZoomablePhotoViewer(
    itemKey: String,
    bitmap: Bitmap,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    var scale by remember(itemKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(itemKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(itemKey) { mutableFloatStateOf(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    fun clampOffsets(targetScale: Float, rawX: Float, rawY: Float): Pair<Float, Float> {
        if (targetScale <= 1.001f || containerSize.width <= 0 || containerSize.height <= 0) {
            return 0f to 0f
        }
        val maxX = (containerSize.width * (targetScale - 1f)) * 0.5f
        val maxY = (containerSize.height * (targetScale - 1f)) * 0.5f
        return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { containerSize = it }
            .pointerInput(itemKey, containerSize) {
                detectTapGestures(
                    onDoubleTap = { tapPos ->
                        if (scale > 1.15f) {
                            scale = 1f
                            offsetX = 0f
                            offsetY = 0f
                        } else {
                            val targetScale = 2.5f
                            val cx = containerSize.width * 0.5f
                            val cy = containerSize.height * 0.5f
                            val rawX = (cx - tapPos.x) * (targetScale - 1f)
                            val rawY = (cy - tapPos.y) * (targetScale - 1f)
                            val (clampedX, clampedY) = clampOffsets(targetScale, rawX, rawY)
                            scale = targetScale
                            offsetX = clampedX
                            offsetY = clampedY
                        }
                    },
                )
            }
            .pointerInput(itemKey, containerSize) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 6f)
                    if (nextScale <= 1.001f) {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    } else {
                        val scaleFactor = nextScale / scale
                        val cx = containerSize.width * 0.5f
                        val cy = containerSize.height * 0.5f
                        val rawX = (offsetX + pan.x) * scaleFactor + (cx - centroid.x) * (scaleFactor - 1f)
                        val rawY = (offsetY + pan.y) * scaleFactor + (cy - centroid.y) * (scaleFactor - 1f)
                        val (clampedX, clampedY) = clampOffsets(nextScale, rawX, rawY)
                        scale = nextScale
                        offsetX = clampedX
                        offsetY = clampedY
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                    translationY = offsetY
                },
        )

        if (scale > 1.02f) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xD9111215))
                    .border(1.dp, FilmAmber.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button) {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(
                    text = String.format(Locale.US, "%.1f× · RESET", scale),
                    color = FilmAmber,
                    size = 10,
                    weight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun DarkroomShareModal(
    item: GalleryItem,
    stock: FilmStock?,
    defaultWatermark: WatermarkSettings,
    defaultDateStampEnabled: Boolean,
    dateStampFormat: DateStampFormat,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var includeWatermark by remember(item.id) { mutableStateOf(defaultWatermark.enabled) }
    var watermarkTheme by remember(item.id) { mutableStateOf(defaultWatermark.theme) }
    var showTelemetry by remember(item.id) { mutableStateOf(defaultWatermark.showTelemetry) }
    var showFilmStock by remember(item.id) { mutableStateOf(defaultWatermark.showFilmStock) }
    var showSignature by remember(item.id) {
        mutableStateOf(defaultWatermark.showCustomSignature && defaultWatermark.customSignature.isNotBlank())
    }
    var includeDateStamp by remember(item.id) { mutableStateOf(defaultDateStampEnabled) }
    var isExporting by remember(item.id) { mutableStateOf(false) }

    val effectiveWatermark = WatermarkSettings(
        enabled = includeWatermark,
        theme = watermarkTheme,
        showCustomSignature = showSignature && defaultWatermark.customSignature.isNotBlank(),
        customSignature = defaultWatermark.customSignature,
        showTelemetry = showTelemetry,
        showFilmStock = showFilmStock,
    )

    val captureTimestampMs by produceState(
        initialValue = item.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
        item.id,
        item.uri,
        item.filePath,
    ) {
        value = withContext(Dispatchers.IO) {
            WatermarkRenderer.readCaptureTimestampMs(context, item)
        }
    }

    val activeDateStampText = remember(includeDateStamp, captureTimestampMs, dateStampFormat) {
        if (includeDateStamp) {
            DateStampFormatter.format(captureTimestampMs, dateStampFormat)
        } else {
            null
        }
    }

    val baseBitmap by produceState<Bitmap?>(initialValue = null, item.id, item.uri, item.filePath) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, item, 1440)
        }
    }

    val metadata by produceState(
        initialValue = WatermarkPhotoMetadata(
            stockKey = item.stockKey,
            stockName = item.stockName,
            stock = stock,
        ),
        item.id,
        item.uri,
        item.filePath,
        stock,
    ) {
        value = withContext(Dispatchers.IO) {
            WatermarkRenderer.readPhotoMetadata(context, item, stock)
        }
    }

    val previewBitmap by produceState<Bitmap?>(
        initialValue = null,
        baseBitmap,
        metadata,
        effectiveWatermark,
        activeDateStampText,
    ) {
        val src = baseBitmap
        value = when {
            src == null -> null
            !effectiveWatermark.enabled && activeDateStampText.isNullOrBlank() -> src
            else -> withContext(Dispatchers.Default) {
                WatermarkRenderer.renderWatermarkedBitmap(
                    context = context,
                    source = src,
                    metadata = metadata,
                    settings = effectiveWatermark,
                    dateStampText = activeDateStampText,
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF708090B))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                MonoText("SHARE FROM DARKROOM", color = BrassHighlight, size = 11, weight = FontWeight.Bold)
                val telemetrySummary = WatermarkFormatter.formatTelemetryLine(metadata)
                MonoText(
                    text = buildString {
                        append(item.stockName.uppercase(Locale.US))
                        if (telemetrySummary.isNotBlank()) {
                            append(" · ")
                            append(telemetrySummary)
                        }
                    },
                    color = TextDim,
                    size = 10,
                )
            }
            IconSquareButton(
                icon = MFilmIcons.Close,
                contentDescription = "Close Share Preview",
                onClick = { if (!isExporting) onDismiss() },
                size = 48.dp,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(SpecCellRadius))
                .background(Viewfinder)
                .border(1.dp, HairlineRule, RoundedCornerShape(SpecCellRadius))
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap!!.asImageBitmap(),
                    contentDescription = "Share preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                MonoText("LOADING FRAME...", color = TextFaint, size = 11)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(SpecCellRadius))
                .background(DarkroomSurface)
                .border(1.dp, HairlineRule, RoundedCornerShape(SpecCellRadius))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SwitchRow(
                label = "Quartz LED Date Stamp (${DateStampFormatter.format(captureTimestampMs, dateStampFormat)})",
                checked = includeDateStamp,
                onCheckedChange = { includeDateStamp = it },
            )

            SwitchRow(
                label = "Show Watermark Strip",
                checked = includeWatermark,
                onCheckedChange = { includeWatermark = it },
            )

            if (includeWatermark) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WatermarkTheme.entries.forEach { theme ->
                        Chip(
                            text = "${theme.label.uppercase(Locale.US)} STRIP",
                            selected = watermarkTheme == theme,
                            onClick = { watermarkTheme = theme },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip(
                        text = "TELEMETRY",
                        selected = showTelemetry,
                        onClick = { showTelemetry = !showTelemetry },
                        modifier = Modifier.weight(1f),
                    )
                    Chip(
                        text = "FILM STOCK",
                        selected = showFilmStock,
                        onClick = { showFilmStock = !showFilmStock },
                        modifier = Modifier.weight(1f),
                    )
                    if (defaultWatermark.customSignature.isNotBlank()) {
                        Chip(
                            text = "SIGNATURE",
                            selected = showSignature,
                            onClick = { showSignature = !showSignature },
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
            MicroTab(
                icon = MFilmIcons.Close,
                label = "CANCEL",
                selected = false,
                onClick = { if (!isExporting) onDismiss() },
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.ShareExport,
                label = if (isExporting) "PREPARING..." else "SHARE PHOTO",
                selected = true,
                accent = FilmAmber,
                onClick = {
                    if (isExporting) return@MicroTab
                    isExporting = true
                    scope.launch {
                        val needsComposite = includeWatermark || !activeDateStampText.isNullOrBlank()
                        val shareUri = if (needsComposite) {
                            withContext(Dispatchers.IO) {
                                WatermarkRenderer.exportWatermarkedJpeg(
                                    context = context,
                                    item = item,
                                    stock = stock,
                                    settings = effectiveWatermark,
                                    dateStampText = activeDateStampText,
                                )
                            }
                        } else {
                            resolveShareUri(context, item)
                        }
                        isExporting = false
                        if (shareUri != null) {
                            launchImageShare(context, shareUri, item.displayName)
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier.weight(1.4f),
            )
        }
    }
}

private fun launchImageShare(context: Context, shareUri: Uri, title: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, shareUri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

private fun decodeSampledBitmap(context: Context, item: GalleryItem, maxDim: Int): Bitmap? = runCatching {
    val optsBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openItemStream(context, item)?.use { BitmapFactory.decodeStream(it, null, optsBounds) }
    val scale = maxOf(1, maxOf(optsBounds.outWidth, optsBounds.outHeight) / maxDim)
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = scale }
    openItemStream(context, item)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
}.getOrNull()

private fun openItemStream(context: Context, item: GalleryItem) = runCatching {
    val path = item.filePath
    if (path != null && File(path).exists()) {
        File(path).inputStream()
    } else if (item.uri.isNotBlank()) {
        context.contentResolver.openInputStream(Uri.parse(item.uri))
    } else {
        null
    }
}.getOrNull()

private fun resolveShareUri(context: Context, item: GalleryItem): Uri? {
    if (item.uri.isNotBlank()) return Uri.parse(item.uri)
    val f = item.filePath?.let(::File)?.takeIf { it.exists() } ?: return null
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
}
