@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.cinemacamera.app.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import com.cinemacamera.app.CinemaDngExporter
import com.cinemacamera.app.DarkroomMediaCache
import com.cinemacamera.app.DarkroomMediaItem
import com.cinemacamera.app.DarkroomMediaKind
import com.cinemacamera.app.DarkroomMediaLoader
import com.cinemacamera.app.DarkroomTelemetry
import com.cinemacamera.app.DateStampFormatter
import com.cinemacamera.app.DngExportProgress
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

private enum class DarkroomViewMode {
    CONTACT_SHEET,
    FILMSTRIP_VIEWER,
}

@Composable
fun GalleryScreen(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val photoItems by viewModel.galleryItems.collectAsState()
    val rollState by viewModel.rollState.collectAsState()
    val captureSettings by viewModel.engine.settings.collectAsState()

    var clipsRefreshToken by remember { mutableIntStateOf(0) }
    var mediaItems by remember { mutableStateOf<List<DarkroomMediaItem>>(emptyList()) }
    var mediaLoaded by remember { mutableStateOf(false) }

    var viewMode by remember { mutableStateOf(DarkroomViewMode.CONTACT_SHEET) }
    var activeMediaId by remember { mutableStateOf<String?>(null) }
    var showTelemetryOverlay by remember { mutableStateOf(true) }

    var gridSelectionMode by remember { mutableStateOf(false) }
    var selectedGridIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmGridDelete by remember { mutableStateOf(false) }
    var confirmViewerDelete by remember { mutableStateOf(false) }

    var sharePhotoTarget by remember { mutableStateOf<GalleryItem?>(null) }
    var isExporting by remember { mutableStateOf(false) }
    var dngExportProgress by remember { mutableStateOf<DngExportProgress?>(null) }
    var pendingDngExportDirs by remember { mutableStateOf<List<File>>(emptyList()) }

    val gridState = rememberLazyGridState()

    LaunchedEffect(photoItems, clipsRefreshToken) {
        val loaded = withContext(Dispatchers.IO) {
            DarkroomMediaLoader.loadUnifiedFeed(photoItems, viewModel.clipsDirectory())
        }
        mediaItems = loaded
        mediaLoaded = true
        // Keep selection set pruned to live items.
        val validIds = loaded.map { it.id }.toSet()
        if (selectedGridIds.any { it !in validIds }) {
            selectedGridIds = selectedGridIds.filter { it in validIds }.toSet()
            if (selectedGridIds.isEmpty()) gridSelectionMode = false
        }
        if (viewMode == DarkroomViewMode.FILMSTRIP_VIEWER) {
            if (loaded.isEmpty()) {
                viewMode = DarkroomViewMode.CONTACT_SHEET
                activeMediaId = null
            } else if (activeMediaId == null || activeMediaId !in validIds) {
                activeMediaId = loaded.first().id
            }
        }
    }

    fun launchDngSequenceExports(dirs: List<File>, treeUri: Uri) {
        if (dirs.isEmpty() || isExporting) return
        isExporting = true
        scope.launch {
            try {
                for (dir in dirs) {
                    viewModel.exportDngClip(dir, treeUri) { progress ->
                        dngExportProgress = progress
                    }
                }
            } finally {
                dngExportProgress = null
                isExporting = false
            }
        }
    }

    val dngTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        val pending = pendingDngExportDirs
        pendingDngExportDirs = emptyList()
        if (uri == null) {
            if (pending.isNotEmpty()) {
                val label = if (pending.size == 1) pending.first().name else "${pending.size} takes"
                viewModel.uiMessage.value = "Choose a folder to export CinemaDNG ($label)"
            }
            return@rememberLauncherForActivityResult
        }
        if (viewModel.saveDngExportTreeUri(uri) && pending.isNotEmpty()) {
            launchDngSequenceExports(pending, uri)
        }
    }

    fun exportItems(targets: List<DarkroomMediaItem>) {
        if (targets.isEmpty() || isExporting) return
        val dngDirs = targets.mapNotNull { it.dngDir }
        val nonDngTargets = targets.filter { it.kind != DarkroomMediaKind.VIDEO_CDNG }

        if (nonDngTargets.isNotEmpty()) {
            isExporting = true
            scope.launch {
                try {
                    for (item in nonDngTargets) {
                        when (item.kind) {
                            DarkroomMediaKind.PHOTO -> {
                                val photo = item.photoItem
                                if (photo != null && photo.isDeveloped) {
                                    viewModel.exportPhotoToGallery(photo)
                                } else {
                                    viewModel.uiMessage.value = "Develop roll before exporting latent frames"
                                }
                            }
                            DarkroomMediaKind.VIDEO_MP4 -> {
                                item.videoFile?.let { viewModel.exportClipToGallery(it) }
                            }
                            DarkroomMediaKind.VIDEO_CDNG -> Unit
                        }
                    }
                } finally {
                    isExporting = false
                }
                if (dngDirs.isNotEmpty()) {
                    val existingTree = viewModel.validDngExportTreeUri()
                    if (existingTree != null) {
                        launchDngSequenceExports(dngDirs, existingTree)
                    } else {
                        pendingDngExportDirs = dngDirs
                        viewModel.uiMessage.value = "Select destination — saves into CinemaDNG/"
                        dngTreePicker.launch(CinemaDngExporter.initialCinemaDngUri())
                    }
                }
            }
        } else if (dngDirs.isNotEmpty()) {
            val existingTree = viewModel.validDngExportTreeUri()
            if (existingTree != null) {
                launchDngSequenceExports(dngDirs, existingTree)
            } else {
                pendingDngExportDirs = dngDirs
                viewModel.uiMessage.value = "Select destination — saves into CinemaDNG/"
                dngTreePicker.launch(CinemaDngExporter.initialCinemaDngUri())
            }
        }
    }

    fun shareSingleItem(item: DarkroomMediaItem) {
        when (item.kind) {
            DarkroomMediaKind.PHOTO -> {
                val photo = item.photoItem ?: return
                if (!photo.isDeveloped) {
                    viewModel.uiMessage.value = "Develop roll before sharing latent frames"
                } else {
                    sharePhotoTarget = photo
                }
            }
            DarkroomMediaKind.VIDEO_MP4 -> {
                val vf = item.videoFile ?: return
                launchVideoShare(context, vf, item.displayName)
            }
            DarkroomMediaKind.VIDEO_CDNG -> {
                viewModel.uiMessage.value = "Use Export to copy CinemaDNG folder to CinemaDNG/"
            }
        }
    }

    fun deleteItems(targets: List<DarkroomMediaItem>) {
        if (targets.isEmpty()) return
        val currentList = mediaItems
        val deletingActive = targets.any { it.id == activeMediaId }
        val activeIdx = currentList.indexOfFirst { it.id == activeMediaId }

        var touchedClips = false
        for (item in targets) {
            DarkroomMediaCache.evict(item.id)
            when (item.kind) {
                DarkroomMediaKind.PHOTO -> item.photoItem?.let { viewModel.deleteGalleryItem(it) }
                DarkroomMediaKind.VIDEO_MP4 -> {
                    item.videoFile?.let {
                        viewModel.deleteClip(it)
                        touchedClips = true
                    }
                }
                DarkroomMediaKind.VIDEO_CDNG -> {
                    item.dngDir?.let {
                        viewModel.deleteDngClip(it)
                        touchedClips = true
                    }
                }
            }
        }

        val removedIds = targets.map { it.id }.toSet()
        val remaining = currentList.filterNot { it.id in removedIds }
        mediaItems = remaining
        selectedGridIds = emptySet()
        gridSelectionMode = false
        confirmGridDelete = false
        confirmViewerDelete = false

        if (deletingActive) {
            if (remaining.isEmpty()) {
                viewMode = DarkroomViewMode.CONTACT_SHEET
                activeMediaId = null
            } else {
                val nextIdx = activeIdx.coerceIn(0, remaining.lastIndex)
                activeMediaId = remaining[nextIdx].id
            }
        }

        if (touchedClips) {
            clipsRefreshToken++
        }
    }

    val pendingRollCount = remember(photoItems) { photoItems.count { !it.isVideo && !it.isDeveloped } }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(K1000Obsidian),
    ) {
        val isLandscape = maxWidth > maxHeight && maxWidth >= 600.dp

        BackHandler(enabled = sharePhotoTarget != null) {
            sharePhotoTarget = null
        }
        BackHandler(enabled = sharePhotoTarget == null && viewMode == DarkroomViewMode.FILMSTRIP_VIEWER) {
            viewMode = DarkroomViewMode.CONTACT_SHEET
            confirmViewerDelete = false
        }
        BackHandler(enabled = sharePhotoTarget == null && viewMode == DarkroomViewMode.CONTACT_SHEET && gridSelectionMode) {
            gridSelectionMode = false
            selectedGridIds = emptySet()
            confirmGridDelete = false
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            when (viewMode) {
                DarkroomViewMode.CONTACT_SHEET -> {
                    val selectedItems = remember(mediaItems, selectedGridIds) {
                        mediaItems.filter { it.id in selectedGridIds }
                    }
                    val shareableSingle = selectedItems.singleOrNull()?.let {
                        (it.kind == DarkroomMediaKind.PHOTO && it.isDeveloped) ||
                            it.kind == DarkroomMediaKind.VIDEO_MP4
                    } == true

                    DarkroomTopBar(
                        onBack = onDismiss,
                        backContentDescription = "Back to Viewfinder",
                        trailingContent = {
                            val progress = dngExportProgress
                            when {
                                progress != null -> {
                                    MonoText(
                                        text = "EXPORT ${progress.copiedFiles}/${progress.totalFiles}",
                                        color = K1000WarmAmber,
                                        size = 11,
                                        weight = FontWeight.Bold,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                }
                                gridSelectionMode && selectedGridIds.isNotEmpty() -> {
                                    MonoText(
                                        text = "${selectedGridIds.size} SELECTED",
                                        color = K1000WarmAmber,
                                        size = 11,
                                        weight = FontWeight.Bold,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                }
                            }
                        },
                    )

                    if (rollState.enabled || pendingRollCount > 0) {
                        RollDevelopBanner(
                            rollNumber = rollState.rollNumber,
                            frameCount = rollState.frameCount,
                            capacity = rollState.capacity,
                            pendingCount = pendingRollCount,
                            onDevelop = { viewModel.developCurrentRoll() },
                            onNewRoll = { viewModel.startFreshRoll() },
                        )
                    }

                    if (mediaLoaded && mediaItems.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp),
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
                                    modifier = Modifier.size(36.dp),
                                )
                                LabelText("Darkroom roll empty", color = TextPrimary, size = 15, weight = FontWeight.SemiBold)
                                LabelText(
                                    "Captured photos and videos appear together here on your contact sheet.",
                                    color = TextDim,
                                    size = 12,
                                    uppercase = false,
                                )
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            state = gridState,
                            columns = if (isLandscape) GridCells.Adaptive(148.dp) else GridCells.Fixed(3),
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            items(mediaItems, key = { it.id }) { item ->
                                val isSelected = item.id in selectedGridIds
                                UnifiedContactSheetCard(
                                    item = item,
                                    selected = isSelected,
                                    selectionMode = gridSelectionMode,
                                    onClick = {
                                        confirmGridDelete = false
                                        if (gridSelectionMode) {
                                            selectedGridIds = if (isSelected) {
                                                selectedGridIds - item.id
                                            } else {
                                                selectedGridIds + item.id
                                            }
                                            if (selectedGridIds.isEmpty()) {
                                                gridSelectionMode = false
                                            }
                                        } else {
                                            activeMediaId = item.id
                                            confirmViewerDelete = false
                                            viewMode = DarkroomViewMode.FILMSTRIP_VIEWER
                                        }
                                    },
                                    onLongClick = {
                                        confirmGridDelete = false
                                        gridSelectionMode = true
                                        selectedGridIds = if (isSelected) {
                                            selectedGridIds - item.id
                                        } else {
                                            selectedGridIds + item.id
                                        }
                                        if (selectedGridIds.isEmpty()) {
                                            gridSelectionMode = false
                                        }
                                    },
                                )
                            }
                        }
                    }

                    DarkroomActionBar(
                        gridActive = gridSelectionMode,
                        gridContentDescription = if (gridSelectionMode) "Exit Selection" else "Select Items",
                        onGridClick = {
                            confirmGridDelete = false
                            if (gridSelectionMode) {
                                gridSelectionMode = false
                                selectedGridIds = emptySet()
                            } else if (mediaItems.isNotEmpty()) {
                                gridSelectionMode = true
                                selectedGridIds = setOf(mediaItems.first().id)
                            }
                        },
                        actionsEnabled = selectedItems.isNotEmpty(),
                        shareEnabled = shareableSingle,
                        exportBusy = isExporting,
                        confirmDelete = confirmGridDelete,
                        selectionBadge = if (selectedGridIds.isNotEmpty()) "${selectedGridIds.size}" else null,
                        onShare = {
                            confirmGridDelete = false
                            selectedItems.singleOrNull()?.let { shareSingleItem(it) }
                        },
                        onExport = {
                            confirmGridDelete = false
                            exportItems(selectedItems)
                        },
                        onDelete = {
                            if (confirmGridDelete) {
                                deleteItems(selectedItems)
                            } else {
                                confirmGridDelete = true
                            }
                        },
                    )
                }

                DarkroomViewMode.FILMSTRIP_VIEWER -> {
                    val activeIndex = remember(mediaItems, activeMediaId) {
                        mediaItems.indexOfFirst { it.id == activeMediaId }.let { idx ->
                            if (idx >= 0) idx else 0
                        }
                    }
                    val activeItem = mediaItems.getOrNull(activeIndex)

                    LaunchedEffect(activeItem?.id) {
                        confirmViewerDelete = false
                    }

                    val activeStock = remember(activeItem?.stockKey) {
                        activeItem?.stockKey?.takeIf { it.isNotBlank() }?.let { viewModel.filmRepo.findStock(it) }
                    }
                    val activeTelemetry by produceState(
                        initialValue = activeItem?.initialTelemetry ?: DarkroomTelemetry(),
                        activeItem?.id,
                        activeStock,
                    ) {
                        val current = activeItem ?: return@produceState
                        value = current.initialTelemetry
                        if (current.kind == DarkroomMediaKind.PHOTO && current.isDeveloped) {
                            value = withContext(Dispatchers.IO) {
                                DarkroomMediaLoader.loadTelemetry(context, current, activeStock)
                            }
                        }
                    }

                    fun selectIndex(nextIdx: Int) {
                        val target = mediaItems.getOrNull(nextIdx) ?: return
                        activeMediaId = target.id
                        confirmViewerDelete = false
                    }

                    DarkroomTopBar(
                        onBack = {
                            viewMode = DarkroomViewMode.CONTACT_SHEET
                            confirmViewerDelete = false
                        },
                        backContentDescription = "Back to Contact Sheet",
                        trailingContent = {
                            val progress = dngExportProgress
                            if (progress != null) {
                                MonoText(
                                    text = "EXPORT ${progress.copiedFiles}/${progress.totalFiles}",
                                    color = K1000WarmAmber,
                                    size = 11,
                                    weight = FontWeight.Bold,
                                    modifier = Modifier.padding(end = 8.dp),
                                )
                            }
                        },
                    )

                    if (activeItem != null) {
                        val canShare = (activeItem.kind == DarkroomMediaKind.PHOTO && activeItem.isDeveloped) ||
                            activeItem.kind == DarkroomMediaKind.VIDEO_MP4

                        if (isLandscape) {
                            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    ExpandedHeroStage(
                                        item = activeItem,
                                        indexZeroBased = activeIndex,
                                        totalCount = mediaItems.size,
                                        telemetry = activeTelemetry,
                                        showTelemetryOverlay = showTelemetryOverlay,
                                        onToggleOverlay = { showTelemetryOverlay = !showTelemetryOverlay },
                                        onPrev = { if (activeIndex > 0) selectIndex(activeIndex - 1) },
                                        onNext = { if (activeIndex < mediaItems.lastIndex) selectIndex(activeIndex + 1) },
                                        onDevelopRoll = { viewModel.developCurrentRoll() },
                                        modifier = Modifier.weight(1f).fillMaxWidth(),
                                    )
                                    DarkroomActionBar(
                                        gridActive = false,
                                        gridContentDescription = "Contact Sheet Grid",
                                        onGridClick = {
                                            viewMode = DarkroomViewMode.CONTACT_SHEET
                                            confirmViewerDelete = false
                                        },
                                        actionsEnabled = true,
                                        shareEnabled = canShare,
                                        exportBusy = isExporting,
                                        confirmDelete = confirmViewerDelete,
                                        onShare = {
                                            confirmViewerDelete = false
                                            shareSingleItem(activeItem)
                                        },
                                        onExport = {
                                            confirmViewerDelete = false
                                            exportItems(listOf(activeItem))
                                        },
                                        onDelete = {
                                            if (confirmViewerDelete) {
                                                deleteItems(listOf(activeItem))
                                            } else {
                                                confirmViewerDelete = true
                                            }
                                        },
                                    )
                                }
                                Vertical35mmFilmstrip(
                                    items = mediaItems,
                                    activeIndex = activeIndex,
                                    onSelect = { selectIndex(it) },
                                    modifier = Modifier.widthIn(min = 160.dp, max = 205.dp),
                                )
                            }
                        } else {
                            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                ExpandedHeroStage(
                                    item = activeItem,
                                    indexZeroBased = activeIndex,
                                    totalCount = mediaItems.size,
                                    telemetry = activeTelemetry,
                                    showTelemetryOverlay = showTelemetryOverlay,
                                    onToggleOverlay = { showTelemetryOverlay = !showTelemetryOverlay },
                                    onPrev = { if (activeIndex > 0) selectIndex(activeIndex - 1) },
                                    onNext = { if (activeIndex < mediaItems.lastIndex) selectIndex(activeIndex + 1) },
                                    onDevelopRoll = { viewModel.developCurrentRoll() },
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                )
                                DarkroomActionBar(
                                    gridActive = false,
                                    gridContentDescription = "Contact Sheet Grid",
                                    onGridClick = {
                                        viewMode = DarkroomViewMode.CONTACT_SHEET
                                        confirmViewerDelete = false
                                    },
                                    actionsEnabled = true,
                                    shareEnabled = canShare,
                                    exportBusy = isExporting,
                                    confirmDelete = confirmViewerDelete,
                                    onShare = {
                                        confirmViewerDelete = false
                                        shareSingleItem(activeItem)
                                    },
                                    onExport = {
                                        confirmViewerDelete = false
                                        exportItems(listOf(activeItem))
                                    },
                                    onDelete = {
                                        if (confirmViewerDelete) {
                                            deleteItems(listOf(activeItem))
                                        } else {
                                            confirmViewerDelete = true
                                        }
                                    },
                                )
                                Horizontal35mmFilmstrip(
                                    items = mediaItems,
                                    activeIndex = activeIndex,
                                    onSelect = { selectIndex(it) },
                                )
                            }
                        }
                    }
                }
            }
        }

        val targetToShare = sharePhotoTarget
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
                onDismiss = { sharePhotoTarget = null },
            )
        }
    }
}

@Composable
private fun UnifiedContactSheetCard(
    item: DarkroomMediaItem,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(initialValue = null, item.id, item.isDeveloped) {
        value = withContext(Dispatchers.IO) {
            DarkroomMediaLoader.loadBitmap(context, item, maxDim = 420, useCache = true)
        }
    }
    val shape = RoundedCornerShape(4.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xFF1A1D22))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) K1000WarmAmber else Color(0xFF2D323A),
                shape = shape,
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(5.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(2.dp))
                .background(Color(0xFF0E1013)),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.isDeveloped) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = MFilmIcons.FilmRoll,
                        contentDescription = "Undeveloped frame",
                        tint = K1000WarmAmber,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    MonoText("LATENT", color = K1000WarmAmber, size = 9, weight = FontWeight.Bold)
                }
            } else if (bmp != null) {
                Image(
                    bitmap = bmp!!.asImageBitmap(),
                    contentDescription = item.stockName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (item.kind == DarkroomMediaKind.VIDEO_CDNG) MFilmIcons.FilmRoll else MFilmIcons.CineCamera,
                        contentDescription = item.stockName,
                        tint = if (item.isVideo) K1000SafelightRed.copy(alpha = 0.75f) else TextFaint,
                        modifier = Modifier.size(24.dp),
                    )
                    if (item.kind == DarkroomMediaKind.VIDEO_CDNG) {
                        Spacer(modifier = Modifier.height(3.dp))
                        MonoText(
                            text = "${item.initialTelemetry.frameCount} FR",
                            color = K1000MutedInk,
                            size = 9,
                            weight = FontWeight.Bold,
                        )
                    }
                }
            }

            if (selectionMode) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(if (selected) K1000WarmAmber else Color(0x99111316))
                        .border(1.dp, if (selected) K1000WarmAmber else K1000EngravedWhite, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            imageVector = MFilmIcons.Check,
                            contentDescription = "Selected",
                            tint = K1000Obsidian,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(5.dp))

        // Line 1: Film stock name + Amber Camera (still) OR Red duration + Red Video Camera (video)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilmTitleText(
                text = item.stockName.uppercase(Locale.US),
                color = K1000EngravedWhite,
                size = 11,
                weight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(end = 4.dp),
            )
            if (item.isVideo) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    item.durationLabel?.let { dur ->
                        MonoText(
                            text = dur,
                            color = K1000SafelightRed,
                            size = 9,
                            weight = FontWeight.Bold,
                        )
                    }
                    Icon(
                        imageVector = MFilmIcons.CineCamera,
                        contentDescription = "Video",
                        tint = K1000SafelightRed,
                        modifier = Modifier.size(12.dp),
                    )
                }
            } else {
                Icon(
                    imageVector = MFilmIcons.StillCamera,
                    contentDescription = "Photo",
                    tint = K1000WarmAmber,
                    modifier = Modifier.size(12.dp),
                )
            }
        }

        // Line 2: Warm amber monospace capture date & time (`DEC 13 · 11:14`)
        MonoText(
            text = item.dateLabel,
            color = K1000WarmAmber,
            size = 9,
            weight = FontWeight.Medium,
        )

        // Line 3: Dim monospace Format (left) + Resolution (right)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = item.formatLabel,
                color = TextFaint,
                size = 9,
                weight = FontWeight.Normal,
                modifier = Modifier.padding(end = 4.dp),
            )
            MonoText(
                text = item.resolutionLabel,
                color = K1000MutedInk,
                size = 9,
                weight = FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun ExpandedHeroStage(
    item: DarkroomMediaItem,
    indexZeroBased: Int,
    totalCount: Int,
    telemetry: DarkroomTelemetry,
    showTelemetryOverlay: Boolean,
    onToggleOverlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onDevelopRoll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    Box(
        modifier = modifier
            .background(Color(0xFF0A0B0D))
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        when (item.kind) {
            DarkroomMediaKind.PHOTO -> {
                if (!item.isDeveloped) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(onClick = onToggleOverlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = MFilmIcons.FilmRoll,
                                contentDescription = null,
                                tint = K1000WarmAmber,
                                modifier = Modifier.size(34.dp),
                            )
                            LabelText("Latent exposure pending development", color = K1000WarmAmber, size = 13, weight = FontWeight.SemiBold)
                            MicroTab(
                                icon = MFilmIcons.Check,
                                label = "DEVELOP ROLL",
                                selected = true,
                                accent = K1000WarmAmber,
                                onClick = onDevelopRoll,
                            )
                        }
                    }
                } else {
                    val fullBmp by produceState<Bitmap?>(initialValue = null, item.id) {
                        value = withContext(Dispatchers.IO) {
                            DarkroomMediaLoader.loadBitmap(context, item, maxDim = 2560, useCache = false)
                        }
                    }
                    if (fullBmp != null) {
                        ZoomablePhotoViewer(
                            itemKey = item.id,
                            bitmap = fullBmp!!,
                            contentDescription = item.stockName,
                            onTap = onToggleOverlay,
                            onSwipeLeft = onNext,
                            onSwipeRight = onPrev,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        MonoText("LOADING FRAME...", color = TextFaint, size = 11)
                    }
                }
            }

            DarkroomMediaKind.VIDEO_MP4 -> {
                val videoFile = item.videoFile
                if (videoFile != null && videoFile.exists()) {
                    val ratioHint = if (item.width > 0 && item.height > 0) {
                        item.width.toFloat() / item.height.toFloat()
                    } else {
                        16f / 9f
                    }
                    DarkroomInlineVideoPlayer(
                        videoFile = videoFile,
                        aspectRatioHint = ratioHint,
                        controlsVisible = showTelemetryOverlay,
                        onToggleOverlay = onToggleOverlay,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    MonoText("VIDEO FILE UNAVAILABLE", color = K1000SafelightRed, size = 11)
                }
            }

            DarkroomMediaKind.VIDEO_CDNG -> {
                val previewBmp by produceState<Bitmap?>(initialValue = null, item.id) {
                    value = withContext(Dispatchers.IO) {
                        DarkroomMediaLoader.loadBitmap(context, item, maxDim = 1920, useCache = true)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onToggleOverlay)
                        .pointerInput(item.id) {
                            var dragSum = 0f
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    if (dragSum < -90f) onNext() else if (dragSum > 90f) onPrev()
                                    dragSum = 0f
                                },
                                onHorizontalDrag = { _, delta -> dragSum += delta },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (previewBmp != null) {
                        Image(
                            bitmap = previewBmp!!.asImageBitmap(),
                            contentDescription = item.stockName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xCC111316))
                            .border(1.dp, Color(0x664B515B), RoundedCornerShape(4.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = MFilmIcons.FilmRoll,
                            contentDescription = "CinemaDNG Sequence",
                            tint = K1000SafelightRed,
                            modifier = Modifier.size(28.dp),
                        )
                        MonoText("CINEMADNG RAW SEQUENCE", color = K1000EngravedWhite, size = 11, weight = FontWeight.Bold)
                        val imuSuffix = if (telemetry.imuSamples > 0L) " · ${telemetry.imuSamples} GYRO" else ""
                        MonoText(
                            text = "${telemetry.frameCount} DNG FRAMES$imuSuffix",
                            color = K1000WarmAmber,
                            size = 10,
                            weight = FontWeight.Medium,
                        )
                        MonoText(
                            text = "TAP EXPORT TO COPY TO CINEMADNG/",
                            color = K1000MutedInk,
                            size = 9,
                        )
                    }
                }
            }
        }

        // Top-left `FRAME 01 / 09` counter badge
        FrameCounterBadge(
            indexZeroBased = indexZeroBased,
            total = totalCount,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
        )

        // Left & Right translucent circular `<` / `>` edge navigation buttons
        EdgeNavArrowButton(
            icon = MFilmIcons.ChevronLeft,
            contentDescription = "Previous frame",
            enabled = indexZeroBased > 0,
            onClick = onPrev,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 10.dp),
        )
        EdgeNavArrowButton(
            icon = MFilmIcons.ChevronRight,
            contentDescription = "Next frame",
            enabled = indexZeroBased < totalCount - 1,
            onClick = onNext,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 10.dp),
        )

        // Tap-to-hide translucent bottom telemetry overlay directly over the bottom of the frame
        DarkroomTelemetryOverlay(
            visible = showTelemetryOverlay,
            item = item,
            telemetry = telemetry,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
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
            .background(Color(0xFF181B20))
            .border(1.dp, HairlineRule)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            MonoText("ANALOG ROLL #$rollNumber", color = K1000WarmAmber, size = 10, weight = FontWeight.Bold)
            MonoText("$frameCount/$capacity EXPOSED · $pendingCount UNDEVELOPED", color = TextDim, size = 11)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pendingCount > 0) {
                MicroTab(
                    icon = MFilmIcons.Check,
                    label = "DEVELOP",
                    selected = true,
                    accent = K1000WarmAmber,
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

/**
 * Interactive Light Table photo viewer supporting tap-to-hide overlay, pinch-to-zoom (1×..6×),
 * bounded panning, double-tap toggle zoom (1× <-> 2.5×), and horizontal swipe at 1× magnification.
 */
@Composable
private fun ZoomablePhotoViewer(
    itemKey: String,
    bitmap: Bitmap,
    contentDescription: String,
    onTap: () -> Unit,
    onSwipeLeft: () -> Unit,
    onSwipeRight: () -> Unit,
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
                    onTap = { onTap() },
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
                var swipeAccum = 0f
                var swiped = false
                detectTransformGestures { centroid, pan, zoom, _ ->
                    if (scale <= 1.02f && zoom in 0.98f..1.02f) {
                        swipeAccum += pan.x
                        if (!swiped && swipeAccum < -140f) {
                            swiped = true
                            swipeAccum = 0f
                            onSwipeLeft()
                        } else if (!swiped && swipeAccum > 140f) {
                            swiped = true
                            swipeAccum = 0f
                            onSwipeRight()
                        }
                        return@detectTransformGestures
                    }
                    swipeAccum = 0f
                    swiped = false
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
                    .align(Alignment.TopEnd)
                    .padding(12.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xD9111215))
                    .border(1.dp, K1000WarmAmber.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
                    .clickable(role = Role.Button) {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                MonoText(
                    text = String.format(Locale.US, "%.1f× · RESET", scale),
                    color = K1000WarmAmber,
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
            DarkroomMediaLoader.decodeSampledPhoto(context, item, 1440)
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
                accent = K1000WarmAmber,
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

private fun launchVideoShare(context: Context, videoFile: File, title: String) {
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", videoFile)
    }.getOrNull() ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

private fun resolveShareUri(context: Context, item: GalleryItem): Uri? {
    if (item.uri.isNotBlank()) return Uri.parse(item.uri)
    val f = item.filePath?.let(::File)?.takeIf { it.exists() } ?: return null
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
}
