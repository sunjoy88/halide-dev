package com.cinemacamera.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cinemacamera.app.MainViewModel
import com.cinemacamera.domain.ColorPipelineMode
import com.cinemacamera.domain.FilmCategory
import com.cinemacamera.domain.FilmStock
import com.cinemacamera.domain.GrainLevel
import com.cinemacamera.domain.HalationLevel
import com.cinemacamera.domain.LogProfile
import java.util.Locale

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

@Composable
fun FilmShelfSheet(
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isLandscape: Boolean = false,
) {
    val settings by viewModel.engine.settings.collectAsState()
    val favorites by viewModel.filmFavorites.collectAsState()
    val recentKeys by viewModel.recentFilmKeys.collectAsState()

    var selectedCategory by remember { mutableStateOf(FilmCategory.ALL) }
    var searchQuery by remember { mutableStateOf("") }

    val filteredStocks = remember(selectedCategory, searchQuery, favorites, recentKeys) {
        val q = searchQuery.trim().lowercase()
        val recentRank = recentKeys.withIndex().associate { it.value to it.index }
        viewModel.filmStocks.filter { stock ->
            val catOk = when (selectedCategory) {
                FilmCategory.ALL -> true
                FilmCategory.FAVORITES -> stock.key in favorites
                FilmCategory.COLOUR -> stock.group.equals("COLOUR", ignoreCase = true)
                FilmCategory.CINE -> stock.group.equals("CINE", ignoreCase = true)
                FilmCategory.SLIDE -> stock.group.equals("SLIDE", ignoreCase = true)
                FilmCategory.BW -> stock.group.equals("B&W", ignoreCase = true)
                FilmCategory.SPEC -> stock.group.equals("SPEC", ignoreCase = true)
            }
            val queryOk = q.isEmpty() ||
                stock.name.lowercase().contains(q) ||
                stock.brand.lowercase().contains(q) ||
                stock.process.lowercase().contains(q) ||
                stock.boxIso.toString().contains(q)
            catOk && queryOk
        }.sortedWith(
            compareByDescending<FilmStock> { it.key in favorites }
                .thenBy { recentRank[it.key] ?: Int.MAX_VALUE }
                .thenBy { it.index },
        )
    }

    val shape = if (isLandscape) {
        RoundedCornerShape(topStart = SheetTopRadius, bottomStart = SheetTopRadius)
    } else {
        RoundedCornerShape(topStart = SheetTopRadius, topEnd = SheetTopRadius)
    }
    val insetSides = if (isLandscape) {
        WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom
    } else {
        WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(DeckFill)
            .border(1.dp, DeckBorder, shape)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(insetSides))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonoText(
                text = "HALIDE ${viewModel.filmStocks.size} FILM STOCKS",
                color = BrassHighlight,
                size = 12,
                weight = FontWeight.Bold,
            )
            IconSquareButton(
                icon = MFilmIcons.Close,
                contentDescription = "Close Film Shelf",
                onClick = onDismiss,
                size = 48.dp,
            )
        }

        MachinedSeamDivider(modifier = Modifier.padding(vertical = 6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MicroTab(
                icon = MFilmIcons.FilmRoll,
                label = "HALIDE (${viewModel.filmStocks.size})",
                selected = settings.colorPipelineMode == ColorPipelineMode.FILM_STOCK,
                onClick = {
                    viewModel.updateSettings { it.copy(colorPipelineMode = ColorPipelineMode.FILM_STOCK) }
                },
                modifier = Modifier.weight(1f),
            )
            MicroTab(
                icon = MFilmIcons.Optics,
                label = "PRO LOG",
                selected = settings.colorPipelineMode == ColorPipelineMode.PRO_LOG,
                accent = LiveGreen,
                onClick = {
                    viewModel.updateSettings { it.copy(colorPipelineMode = ColorPipelineMode.PRO_LOG) }
                },
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        if (settings.colorPipelineMode == ColorPipelineMode.PRO_LOG) {
            SectionLabel("Differential Log Transfer Curve")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LogProfile.entries.forEach { profile ->
                    Chip(
                        text = profile.name,
                        selected = settings.logProfile == profile,
                        accent = LiveGreen,
                        onClick = { viewModel.updateSettings { it.copy(logProfile = profile) } },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            SwitchRow(
                label = "Sensor AP1 ACES Input Transform (IDT)",
                checked = settings.acesIdt,
                onCheckedChange = { on -> viewModel.updateSettings { it.copy(acesIdt = on) } },
            )
            Spacer(modifier = Modifier.weight(1f))
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = "Search stock, ISO, process...",
                    leadingIcon = MFilmIcons.Search,
                    modifier = Modifier.weight(1f),
                )
                if (searchQuery.isNotEmpty()) {
                    IconSquareButton(
                        icon = MFilmIcons.Close,
                        contentDescription = "Clear Search",
                        onClick = { searchQuery = "" },
                        size = 48.dp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(FilmCategory.entries) { cat ->
                    Chip(
                        text = cat.label,
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(filteredStocks, key = { it.key }) { stock ->
                    FilmBadgeCard(
                        stock = stock,
                        selected = stock.key == settings.filmStockKey,
                        favorite = stock.key in favorites,
                        onSelect = { viewModel.selectFilmStock(stock.key) },
                        onToggleFavorite = { viewModel.toggleFavoriteFilm(stock.key) },
                        previewLoader = { viewModel.loadFilmPreviewBitmap(it) },
                    )
                }
            }

            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(HairlineRule))
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val grainNext = GrainLevel.entries[(GrainLevel.entries.indexOf(settings.grainLevel) + 1) % GrainLevel.entries.size]
                val halNext = HalationLevel.entries[(HalationLevel.entries.indexOf(settings.halationLevel) + 1) % HalationLevel.entries.size]
                val nextPush = when {
                    settings.filmPushEv < -0.25f -> 0.0f
                    settings.filmPushEv < 0.25f -> 0.5f
                    settings.filmPushEv < 0.75f -> 1.0f
                    else -> -0.5f
                }

                RuledTelemetryCell(
                    label = "GRAIN",
                    value = settings.grainLevel.label.uppercase(),
                    selected = settings.grainLevel != GrainLevel.OFF,
                    onClick = { viewModel.updateSettings { it.copy(grainLevel = grainNext) } },
                    modifier = Modifier.weight(1f),
                )
                RuledTelemetryCell(
                    label = "HALATION",
                    value = settings.halationLevel.label.uppercase(),
                    selected = settings.halationLevel != HalationLevel.OFF,
                    onClick = { viewModel.updateSettings { it.copy(halationLevel = halNext) } },
                    modifier = Modifier.weight(1f),
                )
                RuledTelemetryCell(
                    label = "PUSH EV",
                    value = if (settings.filmPushEv == 0f) "STD" else String.format(Locale.US, "%+.1f", settings.filmPushEv),
                    valueColor = if (settings.filmPushEv != 0f) FilmAmber else TextDim,
                    selected = settings.filmPushEv != 0f,
                    onClick = { viewModel.updateSettings { it.copy(filmPushEv = nextPush) } },
                    modifier = Modifier.weight(0.95f),
                )
                RuledTelemetryCell(
                    label = "DATE",
                    value = if (settings.dateImprintEnabled) "'90s" else "OFF",
                    valueColor = if (settings.dateImprintEnabled) FilmAmber else TextDim,
                    selected = settings.dateImprintEnabled,
                    onClick = { viewModel.updateSettings { it.copy(dateImprintEnabled = !it.dateImprintEnabled) } },
                    modifier = Modifier.weight(0.8f),
                )
            }
        }
    }
}
