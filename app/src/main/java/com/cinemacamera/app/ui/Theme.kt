@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.cinemacamera.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cinemacamera.R

import java.util.Locale

// =====================================================================
// Design System — "Pentax K1000 Classic Chrome" (Halide)
//
// Exact color & material tokens ported from Concept: Pentax K1000 Classic Chrome:
//   • Brushed Gunmetal Chrome Top Bezel (.brushed-chassis):
//       #272B30 -> #3A4048 -> #4A515B -> #363C44 -> #24282D with fine
//       horizontal brushed-metal striations and #8E96A0 outline seam.
//   • Classic Chrome Trim Rail + Pebble Leatherette Deck (.brushed-deck):
//       2dp solid #C8CDD4 satin-chrome rail above deep #16171A leatherette.
//   • Recessed Glass Controls (.recessed-glass):
//       #101214 -> #1C1F24 with #8E96A0 border.
//   • Semantic Accents:
//       - Warm Amber (#F5A623 / on #141619): active pills, telemetry ISO,
//         microprism reticle ring, EV bar, leader-thread highlight.
//       - Safelight / K1000 Vermilion (#D9381E / on #FFFFFF): VIDEO mode,
//         recording ring, tally.
//       - AF-C Phosphor (#3DDC97): Continuous Autofocus indicator.
// =====================================================================

// --- Pentax K1000 Classic Chrome Tokens (from Stitch HTML) --------------

val K1000Obsidian = Color(0xFF141619)
val K1000Surface = Color(0xFF16181B)
val K1000SurfaceContainer = Color(0xFF1E2126)
val K1000SurfaceContainerHigh = Color(0xFF282C32)
val K1000Gunmetal = Color(0xFF2A2E35)
val K1000SecondaryChrome = Color(0xFFC8CDD4)
val K1000Outline = Color(0xFF8E96A0)
val K1000OutlineSubtle = Color(0xFF4B515B)
val K1000WarmAmber = Color(0xFFF5A623)
val K1000GoldenYellow = Color(0xFFFFB800)
val K1000TopBarTranslucent = Color(0xB3000000)
val K1000TopBarHairline = Color(0x28FFFFFF)
val K1000OnWarmAmber = Color(0xFF141619)
val K1000SafelightRed = Color(0xFFD9381E)
val K1000EngravedWhite = Color(0xFFF2F4F7)
val K1000MutedInk = Color(0xFFA7AEB8)
val K1000RecessedTop = Color(0xFF101214)
val K1000RecessedBottom = Color(0xFF1C1F24)
val K1000DeckBase = Color(0xFF16171A)
val K1000WbColdBlue = Color(0xFF60A5FA)

// Brushed chassis horizontal metallic gradient stops (.brushed-chassis)
val K1000ChassisStop0 = Color(0xFF272B30)
val K1000ChassisStop1 = Color(0xFF3A4048)
val K1000ChassisStop2 = Color(0xFF4A515B)
val K1000ChassisStop3 = Color(0xFF363C44)
val K1000ChassisStop4 = Color(0xFF24282D)

// Legacy K1000 aliases kept consistent with Classic Chrome palette
val K1000ChromeTop = Color(0xFFD8DCE2)
val K1000ChromeMid = K1000SecondaryChrome
val K1000ChromeLow = Color(0xFF9AA1AB)
val K1000ChromeHighlight = Color(0xFFF4F6F8)
val K1000ChromeEdge = K1000Outline
val K1000EngravedInk = K1000Obsidian
val K1000EngravedSubtle = K1000OutlineSubtle
val K1000VulcaniteBg = K1000DeckBase
val K1000VulcanitePebbleHi = Color(0xFF22252A)
val K1000VulcanitePebbleLo = Color(0xFF0C0D10)
val K1000Vermilion = K1000SafelightRed
val K1000ShutterSilverHi = Color(0xFFF4F6F8)
val K1000ShutterSilverMid = Color(0xFFCFD4DC)
val K1000ShutterSilverLow = Color(0xFF767C85)

// --- Rangefinder / SLR Hardware & Surface Tokens -----------------------

val ViewfinderGlass = K1000Obsidian
val AnodizedDeckTop = K1000SurfaceContainerHigh
val AnodizedDeckMid = K1000SurfaceContainer
val AnodizedDeckLow = K1000Obsidian
val GaugeWellBg = K1000RecessedTop
val GaugeWellEdge = K1000Outline
val SeamHighlight = K1000Outline
val SeamShadow = Color(0xFF0A0B0D)

val Viewfinder = ViewfinderGlass
val DarkroomSurface = K1000Obsidian
val CardSurface = Color(0xE01E2126)
val ElevatedSurface = Color(0xEB282C32)
val HairlineRule = K1000OutlineSubtle
val HairlineSubtle = Color(0x33F2F4F7)

// --- Accent & Semantic Tokens -----------------------------------------

val BrassHighlight = K1000WarmAmber
val BrassMid = K1000WarmAmber
val BrassDim = Color(0xFF9E6D18)
val ShutterCrimson = K1000SafelightRed
val RecSignalRed = K1000SafelightRed
val GuideHairline = Color(0x33F2F4F7)

val FilmAmber = K1000WarmAmber
val FilmVermilion = K1000SafelightRed
val SpecRedText = Color(0xFFFF787E)
val LiveGreen = Color(0xFF3DDC97)
val WarnAmber = K1000WarmAmber
val CriticalRed = K1000SafelightRed

// --- Typography Tokens -------------------------------------------------

val InkEngraved = K1000EngravedWhite
val InkMuted = K1000MutedInk

val TextPrimary = InkEngraved
val TextDim = InkMuted
val TextFaint = Color(0xFF8E96A0)

// --- Smoked Instrument Glass ------------------------------------------

val GlassFill = Color(0xD9141619)
val GlassBorder = K1000Outline
val ScrimHud = Color(0xB8141619)
val ScrimDock = Color(0xD9141619)
val ScrimRail = K1000SurfaceContainer
val HairlineScrim = K1000OutlineSubtle
val DeckFill = Color(0xE6141619)
val DeckBorder = K1000Outline

// --- Selection Emphasis ------------------------------------------------

val SelectedFill = ElevatedSurface
val SelectedBorder = K1000WarmAmber

// --- Radius & Spec Constants ------------------------------------------

val SpecCellRadius = 3.dp
val SpecPillRadius = 6.dp
val SheetTopRadius = 12.dp

// --- Type Families -----------------------------------------------------

val Barlow = FontFamily(
    Font(R.font.barlow_medium, weight = FontWeight.Normal),
    Font(R.font.barlow_medium, weight = FontWeight.Medium),
    Font(R.font.barlow_semibold, weight = FontWeight.SemiBold),
    Font(R.font.barlow_bold, weight = FontWeight.Bold),
)

val BarlowCondensed = FontFamily(
    Font(R.font.barlow_condensed_medium, weight = FontWeight.Normal),
    Font(R.font.barlow_condensed_medium, weight = FontWeight.Medium),
    Font(R.font.barlow_condensed_semibold, weight = FontWeight.SemiBold),
    Font(R.font.barlow_condensed_semibold, weight = FontWeight.Bold),
)

val Manrope = BarlowCondensed

val JetBrainsMono = FontFamily(
    Font(
        R.font.jetbrains_mono_variable,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        R.font.jetbrains_mono_variable,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
    Font(
        R.font.jetbrains_mono_variable,
        weight = FontWeight.Bold,
        variationSettings = FontVariation.Settings(FontVariation.weight(700)),
    ),
)

// --- Text Primitives ---------------------------------------------------

/** Tracked uppercase Barlow Condensed typography for UI controls and labels. */
@Composable
fun LabelText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    size: Int = 12,
    weight: FontWeight = FontWeight.Medium,
    maxLines: Int = 2,
    uppercase: Boolean = true,
) {
    Text(
        text = if (uppercase) text.uppercase(Locale.US) else text,
        color = color,
        fontSize = size.sp,
        fontFamily = BarlowCondensed,
        fontWeight = weight,
        letterSpacing = 0.85.sp,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Condensed uppercase typographic badge text styled after vintage 35mm film cassettes. */
@Composable
fun FilmTitleText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    size: Int = 14,
    weight: FontWeight = FontWeight.SemiBold,
    maxLines: Int = 1,
) {
    Text(
        text = text.uppercase(Locale.US),
        color = color,
        fontSize = size.sp,
        fontFamily = BarlowCondensed,
        fontWeight = weight,
        letterSpacing = 1.0.sp,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Tabular uppercase Barlow Condensed text for hardware telemetry, badges & specs. */
@Composable
fun MonoText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = TextPrimary,
    size: Int = 12,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = 1,
    uppercase: Boolean = true,
) {
    Text(
        text = if (uppercase) text.uppercase(Locale.US) else text,
        color = color,
        fontSize = size.sp,
        fontFamily = BarlowCondensed,
        fontWeight = weight,
        letterSpacing = 0.85.sp,
        style = TextStyle(fontFeatureSettings = "tnum"),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Returns high-contrast ink (`#0B0C0E` or `#F4F4F2`) over arbitrary badge colors. */
fun contrastForegroundFor(background: Color): Color =
    if (background.luminance() > 0.179f) Color(0xFF0B0C0E) else Color(0xFFF4F4F2)

// --- Surface & Glass Modifiers ----------------------------------------

/** Hairline darkroom panel surface. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(SpecPillRadius)): Modifier =
    this.clip(shape)
        .background(GlassFill)
        .border(width = 1.dp, color = GlassBorder, shape = shape)

/** Precision instrument cell with 1dp border and configurable corner radius. */
fun Modifier.glassPill(radius: Dp = 999.dp): Modifier = glass(RoundedCornerShape(radius))

/** High-density spec grid cell modifier. */
fun Modifier.specCell(
    bg: Color = CardSurface,
    border: Color = HairlineRule,
    radius: Dp = SpecCellRadius,
): Modifier {
    val shape = RoundedCornerShape(radius)
    return this.clip(shape)
        .background(bg)
        .border(width = 1.dp, color = border, shape = shape)
}

/** Green -> Amber -> Red level gradient for stereo audio telemetry. */
val AudioLevelBrush: Brush = Brush.horizontalGradient(
    0.0f to LiveGreen,
    0.7f to WarnAmber,
    1.0f to CriticalRed,
)
