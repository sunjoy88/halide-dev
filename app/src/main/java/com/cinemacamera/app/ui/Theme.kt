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
// Design System — "Machined Brass & Anodized Obsidian Rangefinder" (Halide)
//
// Core principles:
//   • Edge-to-edge optical glass (#050506) framed in sculpted two-tier
//     anodized aluminum chassis (#1C1D20 -> #151619 -> #0F1012).
//   • Recessed smoked instrument gauge wells (#08090B) bounded by engraved
//     horizontal/vertical seams (#07080A shadow + #2E3138 highlight).
//   • Semantic restraint:
//       - Brass (#E9CA8C / #D4AC63 / #8E6E36): active indices, sliders,
//         focus lock, gear/optics triggers, center shutter plunger.
//       - Crimson (#DF4243 / #A92D2E): shutter collar & CINE recording state.
//       - IRE Phosphor (#3DDC97): CINE / optional STILL waveform & VU.
//   • Translucent smoked glass sheets (~75% deck, ~84% cell) keep the live
//     viewfinder visible while preserving contrast >= 4.5:1 on all labels.
// =====================================================================

// --- Rangefinder Hardware & Surface Tokens ----------------------------

val ViewfinderGlass = Color(0xFF050506)
val AnodizedDeckTop = Color(0xFF1C1D20)
val AnodizedDeckMid = Color(0xFF151619)
val AnodizedDeckLow = Color(0xFF0F1012)
val GaugeWellBg = Color(0xFF08090B)
val GaugeWellEdge = Color(0xFF2D3139)
val SeamHighlight = Color(0xFF2E3138)
val SeamShadow = Color(0xFF07080A)

val Viewfinder = ViewfinderGlass
val DarkroomSurface = Color(0xFF0D0E10)
val CardSurface = Color(0xD615171A)
val ElevatedSurface = Color(0xE2212429)
val HairlineRule = GaugeWellEdge
val HairlineSubtle = Color(0x26EAE8E1)

// --- Accent & Semantic Tokens -----------------------------------------

val BrassHighlight = Color(0xFFE9CA8C)
val BrassMid = Color(0xFFD4AC63)
val BrassDim = Color(0xFF8E6E36)
val ShutterCrimson = Color(0xFFA92D2E)
val RecSignalRed = Color(0xFFDF4243)
val GuideHairline = Color(0x62EAE8E1)

val FilmAmber = BrassMid
val FilmVermilion = RecSignalRed
val SpecRedText = Color(0xFFFF787E)
val LiveGreen = Color(0xFF3DDC97)
val WarnAmber = BrassMid
val CriticalRed = RecSignalRed

// --- Typography Tokens -------------------------------------------------

val InkEngraved = Color(0xFFEFECE6)
val InkMuted = Color(0xFF9BA1AB)

val TextPrimary = InkEngraved
val TextDim = InkMuted
val TextFaint = Color(0xFF8B929D)

// --- Smoked Instrument Glass ------------------------------------------

val GlassFill = Color(0xCC0D0E10)
val GlassBorder = SeamHighlight
val ScrimHud = Color(0xB808090B)
val ScrimDock = Color(0xCC0D0E10)
val ScrimRail = AnodizedDeckMid
val HairlineScrim = Color(0xFF424957)
val DeckFill = Color(0xD40D0E10)
val DeckBorder = SeamHighlight

// --- Selection Emphasis ------------------------------------------------

val SelectedFill = ElevatedSurface
val SelectedBorder = BrassHighlight.copy(alpha = 0.85f)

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
