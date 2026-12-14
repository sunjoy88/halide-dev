package com.cinemacamera.app.ui

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.cinemacamera.app.DarkroomFormatters
import com.cinemacamera.app.DarkroomMediaItem
import com.cinemacamera.app.DarkroomMediaKind
import com.cinemacamera.app.DarkroomMediaLoader
import com.cinemacamera.app.DarkroomTelemetry
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Minimal brushed darkroom top header bar matching the reference screenshots.
 */
@Composable
fun DarkroomTopBar(
    onBack: () -> Unit,
    backContentDescription: String,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val brushedHeader = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color(0xFF1D2026),
                Color(0xFF15171B),
                Color(0xFF111316),
            ),
        )
    }
    Column(modifier = Modifier.fillMaxWidth().background(brushedHeader)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MFilmIcons.ArrowLeft,
                    contentDescription = backContentDescription,
                    tint = K1000EngravedWhite,
                    modifier = Modifier.size(22.dp),
                )
            }
            if (trailingContent != null) {
                trailingContent()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0xFF2B3038)),
        )
    }
}

/**
 * Top-left `FRAME 01 / 09` monospace counter badge matching Screenshots 1 & 2.
 */
@Composable
fun FrameCounterBadge(
    indexZeroBased: Int,
    total: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(Color(0xB80E1013))
            .border(1.dp, Color(0x664B515B), RoundedCornerShape(3.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        MonoText(
            text = DarkroomFormatters.formatFrameCounter(indexZeroBased, total),
            color = K1000EngravedWhite,
            size = 11,
            weight = FontWeight.SemiBold,
        )
    }
}

/**
 * Translucent circular `<` / `>` edge navigation buttons matching Screenshots 1 & 2.
 */
@Composable
fun EdgeNavArrowButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (!enabled) return
    Box(
        modifier = modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(Color(0x88141619))
            .border(1.dp, Color(0x558E96A0), CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = K1000EngravedWhite,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * Tap-to-hide translucent dark scrim overlay rendered directly over the bottom of the displayed
 * image/video showing media icon, uppercase film stock, date + ISO/shutter/fps telemetry,
 * format, and pixel resolution.
 */
@Composable
fun DarkroomTelemetryOverlay(
    visible: Boolean,
    item: DarkroomMediaItem,
    telemetry: DarkroomTelemetry,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        val scrimBrush = remember {
            Brush.verticalGradient(
                colors = listOf(
                    Color.Transparent,
                    Color(0xA6101215),
                    Color(0xDE0E1013),
                ),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(scrimBrush)
                .padding(start = 14.dp, end = 14.dp, top = 22.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (item.isVideo) MFilmIcons.CineCamera else MFilmIcons.StillCamera,
                        contentDescription = if (item.isVideo) "Video" else "Photo",
                        tint = if (item.isVideo) K1000SafelightRed else K1000WarmAmber,
                        modifier = Modifier.size(16.dp),
                    )
                    FilmTitleText(
                        text = item.stockName.uppercase(Locale.US),
                        color = K1000EngravedWhite,
                        size = 16,
                        weight = FontWeight.Bold,
                    )
                    if (item.isVideo && item.durationLabel != null) {
                        MonoText(
                            text = item.durationLabel!!,
                            color = K1000SafelightRed,
                            size = 11,
                            weight = FontWeight.Bold,
                        )
                    }
                }
                MonoText(
                    text = DarkroomFormatters.formatTelemetryLine(
                        dateLabel = item.dateLabel,
                        telemetry = telemetry,
                        isVideo = item.isVideo,
                    ),
                    color = K1000WarmAmber,
                    size = 11,
                    weight = FontWeight.Medium,
                    maxLines = 1,
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MonoText(
                    text = item.expandedFormatLabel,
                    color = K1000EngravedWhite,
                    size = 11,
                    weight = FontWeight.SemiBold,
                )
                MonoText(
                    text = item.resolutionLabel,
                    color = K1000MutedInk,
                    size = 11,
                    weight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * Compact darkroom action icon bar used both:
 *  - at the bottom of the Contact Sheet Grid (Select/Grid, Share, Export, Delete)
 *  - persistently directly below the displayed image/video, just above the 35mm filmstrip.
 */
@Composable
fun DarkroomActionBar(
    gridActive: Boolean,
    gridContentDescription: String,
    onGridClick: () -> Unit,
    actionsEnabled: Boolean,
    shareEnabled: Boolean,
    exportBusy: Boolean,
    confirmDelete: Boolean,
    selectionBadge: String? = null,
    onShare: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF121417)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0xFF262A31)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DarkroomIconAction(
                icon = MFilmIcons.GalleryGrid,
                label = selectionBadge,
                contentDescription = gridContentDescription,
                tint = if (gridActive) K1000WarmAmber else K1000MutedInk,
                enabled = true,
                onClick = onGridClick,
            )
            DarkroomIconAction(
                icon = MFilmIcons.ShareExport,
                label = null,
                contentDescription = "Share",
                tint = if (actionsEnabled && shareEnabled) K1000EngravedWhite else TextFaint,
                enabled = actionsEnabled && shareEnabled,
                onClick = onShare,
            )
            DarkroomIconAction(
                icon = MFilmIcons.Download,
                label = if (exportBusy) "…" else null,
                contentDescription = "Export",
                tint = if (exportBusy) K1000WarmAmber else if (actionsEnabled) K1000EngravedWhite else TextFaint,
                enabled = actionsEnabled && !exportBusy,
                onClick = onExport,
            )
            DarkroomIconAction(
                icon = MFilmIcons.Trash,
                label = if (confirmDelete) "CONFIRM" else null,
                contentDescription = if (confirmDelete) "Confirm Delete" else "Delete",
                tint = when {
                    confirmDelete -> K1000SafelightRed
                    actionsEnabled -> K1000MutedInk
                    else -> TextFaint
                },
                enabled = actionsEnabled,
                highlightedBorder = confirmDelete,
                onClick = onDelete,
            )
        }
    }
}

@Composable
private fun DarkroomIconAction(
    icon: ImageVector,
    label: String?,
    contentDescription: String,
    tint: Color,
    enabled: Boolean,
    highlightedBorder: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 38.dp)
            .clip(shape)
            .then(
                if (highlightedBorder) {
                    Modifier
                        .background(K1000SafelightRed.copy(alpha = 0.16f))
                        .border(1.dp, K1000SafelightRed, shape)
                } else {
                    Modifier
                }
            )
            .alpha(if (enabled) 1f else 0.35f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp),
        )
        if (!label.isNullOrBlank()) {
            MonoText(
                text = label,
                color = tint,
                size = 10,
                weight = FontWeight.Bold,
            )
        }
    }
}

/**
 * Hardware-accelerated inline MP4 video player using Android's native [MediaPlayer] + [TextureView]
 * with play/pause, timeline scrubber, elapsed/total readout, and mute toggle.
 */
@Composable
fun DarkroomInlineVideoPlayer(
    videoFile: File,
    aspectRatioHint: Float,
    controlsVisible: Boolean,
    onToggleOverlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var mediaPlayer by remember(videoFile.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(videoFile.absolutePath) { mutableStateOf(false) }
    var isPlaying by remember(videoFile.absolutePath) { mutableStateOf(false) }
    var isMuted by remember(videoFile.absolutePath) { mutableStateOf(false) }
    var durationMs by remember(videoFile.absolutePath) { mutableLongStateOf(0L) }
    var positionMs by remember(videoFile.absolutePath) { mutableLongStateOf(0L) }
    var isScrubbing by remember(videoFile.absolutePath) { mutableStateOf(false) }
    var scrubFraction by remember(videoFile.absolutePath) { mutableFloatStateOf(0f) }
    var wasPlayingBeforeScrub by remember(videoFile.absolutePath) { mutableStateOf(false) }
    var aspectRatio by remember(videoFile.absolutePath) {
        mutableFloatStateOf(if (aspectRatioHint > 0.1f) aspectRatioHint else 16f / 9f)
    }

    // Pause cleanly if the Activity goes to background.
    DisposableEffect(lifecycleOwner, mediaPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                runCatching {
                    if (mediaPlayer?.isPlaying == true) {
                        mediaPlayer?.pause()
                        isPlaying = false
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Release MediaPlayer whenever switching to another frame or leaving viewer.
    DisposableEffect(videoFile.absolutePath) {
        onDispose {
            runCatching {
                mediaPlayer?.stop()
                mediaPlayer?.release()
            }
            mediaPlayer = null
        }
    }

    // Smooth playback position polling while playing.
    LaunchedEffect(mediaPlayer, isPlaying, isScrubbing) {
        while (isPlaying && !isScrubbing) {
            val mp = mediaPlayer ?: break
            val cur = runCatching { mp.currentPosition.toLong() }.getOrDefault(positionMs)
            positionMs = cur.coerceIn(0L, durationMs.coerceAtLeast(1L))
            delay(50)
        }
    }

    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (!isPrepared) return
        runCatching {
            if (mp.isPlaying) {
                mp.pause()
                isPlaying = false
            } else {
                if (durationMs > 0L && positionMs >= durationMs - 150L) {
                    mp.seekTo(0)
                    positionMs = 0L
                }
                mp.start()
                isPlaying = true
            }
        }
    }

    fun toggleMute() {
        val next = !isMuted
        isMuted = next
        val vol = if (next) 0f else 1f
        runCatching { mediaPlayer?.setVolume(vol, vol) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0A0B0D))
            .clickable(onClick = onToggleOverlay),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(aspectRatio.coerceIn(0.4f, 2.6f)),
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var boundSurface: Surface? = null

                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                            val surface = Surface(st)
                            boundSurface = surface
                            runCatching {
                                val mp = MediaPlayer().apply {
                                    setDataSource(videoFile.absolutePath)
                                    setSurface(surface)
                                    setOnVideoSizeChangedListener { _, vw, vh ->
                                        if (aspectRatioHint <= 0.1f && vw > 0 && vh > 0) {
                                            aspectRatio = vw.toFloat() / vh.toFloat()
                                        }
                                    }
                                    setOnPreparedListener { prepared ->
                                        durationMs = prepared.duration.toLong().coerceAtLeast(0L)
                                        isPrepared = true
                                        val vol = if (isMuted) 0f else 1f
                                        prepared.setVolume(vol, vol)
                                        // Render first frame crisply right away.
                                        prepared.seekTo(1)
                                        positionMs = 0L
                                    }
                                    setOnCompletionListener {
                                        isPlaying = false
                                        positionMs = durationMs
                                    }
                                    prepareAsync()
                                }
                                mediaPlayer = mp
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) = Unit

                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            runCatching {
                                mediaPlayer?.setSurface(null)
                                mediaPlayer?.release()
                            }
                            mediaPlayer = null
                            boundSurface?.release()
                            boundSurface = null
                            return true
                        }

                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
        )

        // Centered Play button whenever video is paused (clean darkroom circle).
        if (!isPlaying) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(Color(0xB8141619))
                    .border(1.5.dp, K1000WarmAmber, CircleShape)
                    .clickable(role = Role.Button, onClick = { togglePlayPause() }),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MFilmIcons.Play,
                    contentDescription = "Play video",
                    tint = K1000EngravedWhite,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Inline transport & scrubber bar docked neatly above the bottom telemetry overlay.
        AnimatedVisibility(
            visible = controlsVisible || !isPlaying,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    bottom = if (controlsVisible) 66.dp else 14.dp,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xCC111316))
                    .border(1.dp, Color(0x554B515B), RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = { togglePlayPause() }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) MFilmIcons.Pause else MFilmIcons.Play,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = if (isPlaying) K1000WarmAmber else K1000EngravedWhite,
                        modifier = Modifier.size(16.dp),
                    )
                }

                val shownPosition = if (isScrubbing) {
                    (scrubFraction * durationMs).toLong()
                } else {
                    positionMs
                }
                MonoText(
                    text = DarkroomFormatters.formatDurationShort(shownPosition),
                    color = K1000EngravedWhite,
                    size = 10,
                    weight = FontWeight.Medium,
                )

                val sliderValue = if (isScrubbing) {
                    scrubFraction
                } else if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                Slider(
                    value = sliderValue,
                    onValueChange = { fraction ->
                        if (!isScrubbing) {
                            isScrubbing = true
                            wasPlayingBeforeScrub = isPlaying
                            if (isPlaying) {
                                runCatching { mediaPlayer?.pause() }
                                isPlaying = false
                            }
                        }
                        scrubFraction = fraction.coerceIn(0f, 1f)
                        val targetMs = (scrubFraction * durationMs).toLong()
                        positionMs = targetMs
                        runCatching {
                            val mp = mediaPlayer
                            if (mp != null && isPrepared) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    mp.seekTo(targetMs, MediaPlayer.SEEK_CLOSEST)
                                } else {
                                    mp.seekTo(targetMs.toInt())
                                }
                            }
                        }
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        if (wasPlayingBeforeScrub) {
                            runCatching {
                                mediaPlayer?.start()
                                isPlaying = true
                            }
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = K1000WarmAmber,
                        activeTrackColor = K1000WarmAmber,
                        inactiveTrackColor = Color(0x558E96A0),
                    ),
                    modifier = Modifier.weight(1f).height(26.dp),
                )

                MonoText(
                    text = DarkroomFormatters.formatDurationShort(durationMs),
                    color = K1000MutedInk,
                    size = 10,
                    weight = FontWeight.Normal,
                )

                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = { toggleMute() }),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isMuted) MFilmIcons.VolumeOff else MFilmIcons.VolumeOn,
                        contentDescription = if (isMuted) "Unmute" else "Mute",
                        tint = if (isMuted) K1000SafelightRed else K1000MutedInk,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * Horizontal 35mm filmstrip with authentic top & bottom sprocket perforations (Portrait viewer).
 */
@Composable
fun Horizontal35mmFilmstrip(
    items: List<DarkroomMediaItem>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex, items.size) {
        if (activeIndex in items.indices) {
            runCatching {
                listState.animateScrollToItem(
                    index = (activeIndex - 1).coerceAtLeast(0),
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0D0F12)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Color(0xFF262A31)),
        )
        SprocketPerforationRail(isHorizontal = true, modifier = Modifier.fillMaxWidth().height(16.dp))
        LazyRow(
            state = listState,
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp),
        ) {
            itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                FilmstripThumbTile(
                    item = item,
                    selected = index == activeIndex,
                    onClick = { onSelect(index) },
                    modifier = Modifier.width(108.dp).fillMaxHeight(),
                )
            }
        }
        SprocketPerforationRail(isHorizontal = true, modifier = Modifier.fillMaxWidth().height(16.dp))
    }
}

/**
 * Vertical 35mm filmstrip with authentic left & right sprocket perforations (Landscape viewer).
 */
@Composable
fun Vertical35mmFilmstrip(
    items: List<DarkroomMediaItem>,
    activeIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex, items.size) {
        if (activeIndex in items.indices) {
            runCatching {
                listState.animateScrollToItem(
                    index = (activeIndex - 1).coerceAtLeast(0),
                )
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxHeight()
            .background(Color(0xFF0D0F12)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(Color(0xFF262A31)),
        )
        SprocketPerforationRail(isHorizontal = false, modifier = Modifier.fillMaxHeight().width(16.dp))
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                FilmstripThumbTile(
                    item = item,
                    selected = index == activeIndex,
                    onClick = { onSelect(index) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 10f),
                )
            }
        }
        SprocketPerforationRail(isHorizontal = false, modifier = Modifier.fillMaxHeight().width(16.dp))
    }
}

@Composable
private fun SprocketPerforationRail(
    isHorizontal: Boolean,
    modifier: Modifier = Modifier,
) {
    val holeColor = Color(0xFF23272E)
    val holeEdge = Color(0xFF2E333C)
    Canvas(modifier = modifier) {
        val holeLong = 7.dp.toPx()
        val holeShort = 5.dp.toPx()
        val pitch = 19.dp.toPx()
        val corner = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx())
        if (isHorizontal) {
            val y = (size.height - holeShort) * 0.5f
            var x = 8.dp.toPx()
            while (x + holeLong < size.width - 4.dp.toPx()) {
                drawRoundRect(
                    color = holeColor,
                    topLeft = Offset(x, y),
                    size = Size(holeLong, holeShort),
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = holeEdge,
                    topLeft = Offset(x, y),
                    size = Size(holeLong, 0.8.dp.toPx()),
                    cornerRadius = corner,
                )
                x += pitch
            }
        } else {
            val x = (size.width - holeShort) * 0.5f
            var y = 10.dp.toPx()
            while (y + holeLong < size.height - 4.dp.toPx()) {
                drawRoundRect(
                    color = holeColor,
                    topLeft = Offset(x, y),
                    size = Size(holeShort, holeLong),
                    cornerRadius = corner,
                )
                y += pitch
            }
        }
    }
}

@Composable
private fun FilmstripThumbTile(
    item: DarkroomMediaItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(initialValue = null, item.id, item.isDeveloped) {
        value = withContext(Dispatchers.IO) {
            DarkroomMediaLoader.loadBitmap(context, item, maxDim = 320, useCache = true)
        }
    }
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF171A1E))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) K1000WarmAmber else Color(0xFF2D323A),
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (!item.isDeveloped) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = MFilmIcons.FilmRoll,
                    contentDescription = "Undeveloped latent frame",
                    tint = K1000WarmAmber,
                    modifier = Modifier.size(18.dp),
                )
                MonoText("LATENT", color = K1000WarmAmber, size = 8, weight = FontWeight.Bold)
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
                imageVector = if (item.kind == DarkroomMediaKind.VIDEO_CDNG) MFilmIcons.FilmRoll else MFilmIcons.CineCamera,
                contentDescription = item.stockName,
                tint = if (item.isVideo) K1000SafelightRed.copy(alpha = 0.7f) else TextFaint,
                modifier = Modifier.size(20.dp),
            )
        }

        // Bottom dark scrim inside filmstrip thumbnail matching Screenshots 1 & 2.
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color.Transparent, Color(0xDD0B0C0F)),
                    ),
                )
                .padding(horizontal = 5.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilmTitleText(
                text = item.stockName.uppercase(Locale.US),
                color = K1000EngravedWhite,
                size = 9,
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
                            size = 8,
                            weight = FontWeight.Bold,
                        )
                    }
                    Icon(
                        imageVector = MFilmIcons.CineCamera,
                        contentDescription = "Video",
                        tint = K1000SafelightRed,
                        modifier = Modifier.size(11.dp),
                    )
                }
            } else {
                Icon(
                    imageVector = MFilmIcons.StillCamera,
                    contentDescription = "Photo",
                    tint = K1000WarmAmber,
                    modifier = Modifier.size(11.dp),
                )
            }
        }
    }
}
