package com.cinemacamera.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Clean minimal vector iconography mirroring the official Lucide (`lucide-react`)
 * 24×24 stroke geometry with uniform 1.85dp optical weight, round caps & joins.
 */
object MFilmIcons {

    private inline fun strokeIcon(
        name: String,
        block: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(block).build()

    private inline fun ImageVector.Builder.strokePath(
        strokeWidth: Float = 1.85f,
        pathData: PathBuilder.() -> Unit,
    ) {
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = pathData,
        )
    }

    private inline fun ImageVector.Builder.fillPath(
        pathData: PathBuilder.() -> Unit,
    ) {
        path(
            fill = SolidColor(Color.White),
            stroke = null,
            pathBuilder = pathData,
        )
    }

    private fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, true, true, cx - r, cy)
        arcTo(r, r, 0f, true, true, cx + r, cy)
    }

    private fun PathBuilder.roundedRect(x: Float, y: Float, w: Float, h: Float, r: Float) {
        val rr = r.coerceAtMost(minOf(w, h) * 0.5f)
        moveTo(x + rr, y)
        lineTo(x + w - rr, y)
        arcTo(rr, rr, 0f, false, true, x + w, y + rr)
        lineTo(x + w, y + h - rr)
        arcTo(rr, rr, 0f, false, true, x + w - rr, y + h)
        lineTo(x + rr, y + h)
        arcTo(rr, rr, 0f, false, true, x, y + h - rr)
        lineTo(x, y + rr)
        arcTo(rr, rr, 0f, false, true, x + rr, y)
        close()
    }

    /** Lucide `<Search />` */
    val Search: ImageVector by lazy {
        strokeIcon("Search") {
            strokePath {
                circle(11f, 11f, 8f)
                moveTo(21f, 21f)
                lineTo(16.66f, 16.66f)
            }
        }
    }

    private fun PathBuilder.starOutlinePath() {
        moveTo(12f, 2f)
        lineTo(14.9f, 8.26f)
        lineTo(21.8f, 9.27f)
        lineTo(16.9f, 14.04f)
        lineTo(18.06f, 20.9f)
        lineTo(12f, 17.7f)
        lineTo(5.94f, 20.9f)
        lineTo(7.1f, 14.04f)
        lineTo(2.2f, 9.27f)
        lineTo(9.1f, 8.26f)
        close()
    }

    /** Lucide `<Star />` outline */
    val StarOutline: ImageVector by lazy {
        strokeIcon("StarOutline") {
            strokePath { starOutlinePath() }
        }
    }

    /** Lucide `<Star />` filled */
    val StarFilled: ImageVector by lazy {
        strokeIcon("StarFilled") {
            fillPath { starOutlinePath() }
        }
    }

    /** Lucide `<X />` */
    val Close: ImageVector by lazy {
        strokeIcon("Close") {
            strokePath {
                moveTo(18f, 6f)
                lineTo(6f, 18f)
                moveTo(6f, 6f)
                lineTo(18f, 18f)
            }
        }
    }

    /** Lucide `<ChevronLeft />` */
    val ChevronLeft: ImageVector by lazy {
        strokeIcon("ChevronLeft") {
            strokePath {
                moveTo(15f, 18f)
                lineTo(9f, 12f)
                lineTo(15f, 6f)
            }
        }
    }

    /** Lucide `<ChevronRight />` */
    val ChevronRight: ImageVector by lazy {
        strokeIcon("ChevronRight") {
            strokePath {
                moveTo(9f, 18f)
                lineTo(15f, 12f)
                lineTo(9f, 6f)
            }
        }
    }

    /** Lucide `<ChevronUp />` */
    val ChevronUp: ImageVector by lazy {
        strokeIcon("ChevronUp") {
            strokePath {
                moveTo(18f, 15f)
                lineTo(12f, 9f)
                lineTo(6f, 15f)
            }
        }
    }

    /** Lucide `<Minus />` */
    val Minus: ImageVector by lazy {
        strokeIcon("Minus") {
            strokePath {
                moveTo(5f, 12f)
                lineTo(19f, 12f)
            }
        }
    }

    /** Lucide `<Plus />` */
    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            strokePath {
                moveTo(5f, 12f)
                lineTo(19f, 12f)
                moveTo(12f, 5f)
                lineTo(12f, 19f)
            }
        }
    }

    /** Lucide `<Play />` */
    val Play: ImageVector by lazy {
        strokeIcon("Play") {
            fillPath {
                moveTo(6f, 4f)
                lineTo(20f, 12f)
                lineTo(6f, 20f)
                close()
            }
        }
    }

    /** Lucide `<Square />` stop glyph */
    val StopSquare: ImageVector by lazy {
        strokeIcon("StopSquare") {
            fillPath {
                roundedRect(5f, 5f, 14f, 14f, 2f)
            }
        }
    }

    /** Lucide `<Check />` */
    val Check: ImageVector by lazy {
        strokeIcon("Check") {
            strokePath {
                moveTo(20f, 6f)
                lineTo(9f, 17f)
                lineTo(4f, 12f)
            }
        }
    }

    /** Lucide `<Film />` */
    val FilmRoll: ImageVector by lazy {
        strokeIcon("FilmRoll") {
            strokePath {
                roundedRect(2f, 2f, 20f, 20f, 2.18f)
                moveTo(7f, 2f)
                lineTo(7f, 22f)
                moveTo(17f, 2f)
                lineTo(17f, 22f)
                moveTo(2f, 12f)
                lineTo(22f, 12f)
                moveTo(2f, 7f)
                lineTo(7f, 7f)
                moveTo(2f, 17f)
                lineTo(7f, 17f)
                moveTo(17f, 17f)
                lineTo(22f, 17f)
                moveTo(17f, 7f)
                lineTo(22f, 7f)
            }
        }
    }

    /** Lucide `<SlidersHorizontal />` */
    val Sliders: ImageVector by lazy {
        strokeIcon("Sliders") {
            strokePath {
                moveTo(10f, 5f)
                lineTo(3f, 5f)
                moveTo(14f, 5f)
                lineTo(21f, 5f)
                moveTo(14f, 3f)
                lineTo(14f, 7f)
                moveTo(8f, 12f)
                lineTo(3f, 12f)
                moveTo(12f, 12f)
                lineTo(21f, 12f)
                moveTo(8f, 10f)
                lineTo(8f, 14f)
                moveTo(12f, 19f)
                lineTo(3f, 19f)
                moveTo(16f, 19f)
                lineTo(21f, 19f)
                moveTo(16f, 17f)
                lineTo(16f, 21f)
            }
        }
    }

    /** Lucide `<Settings />` */
    val StudioGrid: ImageVector by lazy {
        strokeIcon("StudioSettings") {
            strokePath {
                moveTo(12.22f, 2.00f)
                lineTo(11.78f, 2.00f)
                arcTo(2.00f, 2.00f, 0f, false, false, 9.78f, 4.00f)
                lineTo(9.78f, 4.18f)
                arcTo(2.00f, 2.00f, 0f, false, true, 8.78f, 5.91f)
                lineTo(8.35f, 6.16f)
                arcTo(2.00f, 2.00f, 0f, false, true, 6.35f, 6.16f)
                lineTo(6.20f, 6.08f)
                arcTo(2.00f, 2.00f, 0f, false, false, 3.47f, 6.81f)
                lineTo(3.25f, 7.19f)
                arcTo(2.00f, 2.00f, 0f, false, false, 3.98f, 9.92f)
                lineTo(4.13f, 10.02f)
                arcTo(2.00f, 2.00f, 0f, false, true, 5.13f, 11.74f)
                lineTo(5.13f, 12.25f)
                arcTo(2.00f, 2.00f, 0f, false, true, 4.13f, 13.99f)
                lineTo(3.98f, 14.08f)
                arcTo(2.00f, 2.00f, 0f, false, false, 3.25f, 16.81f)
                lineTo(3.47f, 17.19f)
                arcTo(2.00f, 2.00f, 0f, false, false, 6.20f, 17.92f)
                lineTo(6.35f, 17.84f)
                arcTo(2.00f, 2.00f, 0f, false, true, 8.35f, 17.84f)
                lineTo(8.78f, 18.09f)
                arcTo(2.00f, 2.00f, 0f, false, true, 9.78f, 19.82f)
                lineTo(9.78f, 20.00f)
                arcTo(2.00f, 2.00f, 0f, false, false, 11.78f, 22.00f)
                lineTo(12.22f, 22.00f)
                arcTo(2.00f, 2.00f, 0f, false, false, 14.22f, 20.00f)
                lineTo(14.22f, 19.82f)
                arcTo(2.00f, 2.00f, 0f, false, true, 15.22f, 18.09f)
                lineTo(15.65f, 17.84f)
                arcTo(2.00f, 2.00f, 0f, false, true, 17.65f, 17.84f)
                lineTo(17.80f, 17.92f)
                arcTo(2.00f, 2.00f, 0f, false, false, 20.53f, 17.19f)
                lineTo(20.75f, 16.80f)
                arcTo(2.00f, 2.00f, 0f, false, false, 20.02f, 14.07f)
                lineTo(19.87f, 13.99f)
                arcTo(2.00f, 2.00f, 0f, false, true, 18.87f, 12.25f)
                lineTo(18.87f, 11.75f)
                arcTo(2.00f, 2.00f, 0f, false, true, 19.87f, 10.01f)
                lineTo(20.02f, 9.92f)
                arcTo(2.00f, 2.00f, 0f, false, false, 20.75f, 7.19f)
                lineTo(20.53f, 6.81f)
                arcTo(2.00f, 2.00f, 0f, false, false, 17.80f, 6.08f)
                lineTo(17.65f, 6.16f)
                arcTo(2.00f, 2.00f, 0f, false, true, 15.65f, 6.16f)
                lineTo(15.22f, 5.91f)
                arcTo(2.00f, 2.00f, 0f, false, true, 14.22f, 4.18f)
                lineTo(14.22f, 4.00f)
                arcTo(2.00f, 2.00f, 0f, false, false, 12.22f, 2.00f)
                close()
                circle(12f, 12f, 3f)
            }
        }
    }

    val Settings: ImageVector get() = StudioGrid

    /** Lucide `<Activity />` */
    val Waveform: ImageVector by lazy {
        strokeIcon("Waveform") {
            strokePath {
                moveTo(22f, 12f)
                lineTo(18f, 12f)
                lineTo(15f, 21f)
                lineTo(9f, 3f)
                lineTo(6f, 12f)
                lineTo(2f, 12f)
            }
        }
    }

    /** Lucide `<Camera />` — icon-only STILL capture mode indicator */
    val StillCamera: ImageVector by lazy {
        strokeIcon("StillCamera") {
            strokePath {
                moveTo(14.5f, 4f)
                lineTo(9.5f, 4f)
                lineTo(7f, 7f)
                lineTo(4f, 7f)
                arcTo(2f, 2f, 0f, false, false, 2f, 9f)
                lineTo(2f, 18f)
                arcTo(2f, 2f, 0f, false, false, 4f, 20f)
                lineTo(20f, 20f)
                arcTo(2f, 2f, 0f, false, false, 22f, 18f)
                lineTo(22f, 9f)
                arcTo(2f, 2f, 0f, false, false, 20f, 7f)
                lineTo(17f, 7f)
                close()
                circle(12f, 13f, 3f)
            }
        }
    }

    /** Lucide `<Video />` — icon-only CINE capture mode indicator */
    val CineCamera: ImageVector by lazy {
        strokeIcon("CineCamera") {
            strokePath {
                roundedRect(2f, 6f, 14f, 12f, 2f)
                moveTo(16f, 13f)
                lineTo(21.22f, 16.48f)
                arcTo(0.5f, 0.5f, 0f, false, false, 22f, 16.07f)
                lineTo(22f, 7.93f)
                arcTo(0.5f, 0.5f, 0f, false, false, 21.22f, 7.52f)
                lineTo(16f, 11f)
            }
        }
    }

    /** Lucide `<LayoutGrid />` */
    val GalleryGrid: ImageVector by lazy {
        strokeIcon("GalleryGrid") {
            strokePath {
                roundedRect(3f, 3f, 7f, 7f, 1f)
                roundedRect(14f, 3f, 7f, 7f, 1f)
                roundedRect(14f, 14f, 7f, 7f, 1f)
                roundedRect(3f, 14f, 7f, 7f, 1f)
            }
        }
    }

    /** Lucide `<Aperture />` */
    val Optics: ImageVector by lazy {
        strokeIcon("Optics") {
            strokePath {
                circle(12f, 12f, 10f)
                moveTo(14.31f, 8f)
                lineTo(20.05f, 17.94f)
                moveTo(9.69f, 8f)
                lineTo(21.17f, 8f)
                moveTo(7.38f, 12f)
                lineTo(13.12f, 2.06f)
                moveTo(9.69f, 16f)
                lineTo(3.95f, 6.06f)
                moveTo(14.31f, 16f)
                lineTo(2.83f, 16f)
                moveTo(16.62f, 12f)
                lineTo(10.88f, 21.94f)
            }
        }
    }

    /** Lucide `<Share />` */
    val ShareExport: ImageVector by lazy {
        strokeIcon("ShareExport") {
            strokePath {
                moveTo(4f, 12f)
                lineTo(4f, 20f)
                arcTo(2f, 2f, 0f, false, false, 6f, 22f)
                lineTo(18f, 22f)
                arcTo(2f, 2f, 0f, false, false, 20f, 20f)
                lineTo(20f, 12f)
                moveTo(16f, 6f)
                lineTo(12f, 2f)
                lineTo(8f, 6f)
                moveTo(12f, 2f)
                lineTo(12f, 15f)
            }
        }
    }

    /** Lucide `<Trash2 />` */
    val Trash: ImageVector by lazy {
        strokeIcon("Trash") {
            strokePath {
                moveTo(3f, 6f)
                lineTo(21f, 6f)
                moveTo(19f, 6f)
                lineTo(19f, 20f)
                arcTo(2f, 2f, 0f, false, true, 17f, 22f)
                lineTo(7f, 22f)
                arcTo(2f, 2f, 0f, false, true, 5f, 20f)
                lineTo(5f, 6f)
                moveTo(8f, 6f)
                lineTo(8f, 4f)
                arcTo(2f, 2f, 0f, false, true, 10f, 2f)
                lineTo(14f, 2f)
                arcTo(2f, 2f, 0f, false, true, 16f, 4f)
                lineTo(16f, 6f)
                moveTo(10f, 11f)
                lineTo(10f, 17f)
                moveTo(14f, 11f)
                lineTo(14f, 17f)
            }
        }
    }

    /** Lucide `<Wifi />` */
    val WifiRemote: ImageVector by lazy {
        strokeIcon("WifiRemote") {
            strokePath {
                moveTo(12f, 20f)
                lineTo(12.01f, 20f)
                moveTo(2f, 8.82f)
                arcTo(15f, 15f, 0f, false, true, 22f, 8.82f)
                moveTo(5f, 12.86f)
                arcTo(10f, 10f, 0f, false, true, 19f, 12.86f)
                moveTo(8.5f, 16.43f)
                arcTo(5f, 5f, 0f, false, true, 15.5f, 16.43f)
            }
        }
    }

    /** Lucide `<Layers />` */
    val Layers: ImageVector by lazy {
        strokeIcon("Layers") {
            strokePath {
                moveTo(12f, 2f)
                lineTo(2f, 7f)
                lineTo(12f, 12f)
                lineTo(22f, 7f)
                close()
                moveTo(2f, 17f)
                lineTo(12f, 22f)
                lineTo(22f, 17f)
                moveTo(2f, 12f)
                lineTo(12f, 17f)
                lineTo(22f, 12f)
            }
        }
    }

    /** Lucide `<ArrowLeftRight />` */
    val SwapLens: ImageVector by lazy {
        strokeIcon("SwapLens") {
            strokePath {
                moveTo(8f, 3f)
                lineTo(4f, 7f)
                lineTo(8f, 11f)
                moveTo(4f, 7f)
                lineTo(20f, 7f)
                moveTo(16f, 21f)
                lineTo(20f, 17f)
                lineTo(16f, 13f)
                moveTo(20f, 17f)
                lineTo(4f, 17f)
            }
        }
    }

    /** Lucide `<Lock />` */
    val Lock: ImageVector by lazy {
        strokeIcon("Lock") {
            strokePath {
                roundedRect(3f, 11f, 18f, 11f, 2f)
                moveTo(7f, 11f)
                lineTo(7f, 7f)
                arcTo(5f, 5f, 0f, false, true, 17f, 7f)
                lineTo(17f, 11f)
            }
        }
    }

    /** Lucide `<RefreshCw />` */
    val Refresh: ImageVector by lazy {
        strokeIcon("Refresh") {
            strokePath {
                moveTo(21f, 12f)
                arcTo(9f, 9f, 0f, false, true, 9f, 20.49f)
                moveTo(3f, 12f)
                arcTo(9f, 9f, 0f, false, true, 15f, 3.51f)
                moveTo(21f, 3f)
                lineTo(21f, 8f)
                lineTo(16f, 8f)
                moveTo(3f, 21f)
                lineTo(3f, 16f)
                lineTo(8f, 16f)
            }
        }
    }

    /** Lucide `<Sun />` */
    val Sun: ImageVector by lazy {
        strokeIcon("Sun") {
            strokePath {
                circle(12f, 12f, 4f)
                moveTo(12f, 2f); lineTo(12f, 4f)
                moveTo(12f, 20f); lineTo(12f, 22f)
                moveTo(4.93f, 4.93f); lineTo(6.34f, 6.34f)
                moveTo(17.66f, 17.66f); lineTo(19.07f, 19.07f)
                moveTo(2f, 12f); lineTo(4f, 12f)
                moveTo(20f, 12f); lineTo(22f, 12f)
                moveTo(6.34f, 17.66f); lineTo(4.93f, 19.07f)
                moveTo(19.07f, 4.93f); lineTo(17.66f, 6.34f)
            }
        }
    }

    /** 3x3 Grid icon (`grid_on`) for aspect ratio selector */
    val GridOn: ImageVector by lazy {
        strokeIcon("GridOn") {
            strokePath {
                roundedRect(3f, 3f, 18f, 18f, 2f)
                moveTo(9f, 3f); lineTo(9f, 21f)
                moveTo(15f, 3f); lineTo(15f, 21f)
                moveTo(3f, 9f); lineTo(21f, 9f)
                moveTo(3f, 15f); lineTo(21f, 15f)
            }
        }
    }

    /** Flash On (`flash_on`) */
    val FlashOn: ImageVector by lazy {
        strokeIcon("FlashOn") {
            strokePath {
                moveTo(13f, 2f)
                lineTo(4.5f, 13.5f)
                lineTo(11.5f, 13.5f)
                lineTo(11f, 22f)
                lineTo(19.5f, 10.5f)
                lineTo(12.5f, 10.5f)
                close()
            }
        }
    }

    /** Flash Off (`flash_off`) */
    val FlashOff: ImageVector by lazy {
        strokeIcon("FlashOff") {
            strokePath {
                moveTo(13f, 2f)
                lineTo(10.5f, 5.5f)
                moveTo(12.5f, 10.5f)
                lineTo(19.5f, 10.5f)
                lineTo(16.5f, 14.5f)
                moveTo(11f, 22f)
                lineTo(11.5f, 13.5f)
                lineTo(4.5f, 13.5f)
                lineTo(8.2f, 8.5f)
                moveTo(3f, 3f)
                lineTo(21f, 21f)
            }
        }
    }

    /** Flash Auto (`flash_auto`) */
    val FlashAuto: ImageVector by lazy {
        strokeIcon("FlashAuto") {
            strokePath {
                moveTo(11f, 2f)
                lineTo(3.5f, 13f)
                lineTo(9.5f, 13f)
                lineTo(9f, 21f)
                lineTo(16.5f, 10f)
                lineTo(10.5f, 10f)
                close()
                // Small 'A' badge in bottom-right
                moveTo(16.2f, 21f)
                lineTo(18.5f, 15f)
                lineTo(20.8f, 21f)
                moveTo(17f, 19.2f)
                lineTo(20f, 19.2f)
            }
        }
    }

    /** Continuous Torch (`flashlight_on`) */
    val FlashlightOn: ImageVector by lazy {
        strokeIcon("FlashlightOn") {
            strokePath {
                moveTo(18f, 6f)
                curveTo(18f, 8f, 16f, 9f, 16f, 11f)
                lineTo(16f, 20f)
                arcTo(2f, 2f, 0f, false, true, 14f, 22f)
                lineTo(10f, 22f)
                arcTo(2f, 2f, 0f, false, true, 8f, 20f)
                lineTo(8f, 11f)
                curveTo(8f, 9f, 6f, 8f, 6f, 6f)
                lineTo(6f, 4f)
                lineTo(18f, 4f)
                close()
                moveTo(6f, 7f)
                lineTo(18f, 7f)
                moveTo(12f, 12f)
                lineTo(12f, 14f)
            }
        }
    }

    /** Exposure +/- (`exposure`) */
    val ExposurePlusMinus: ImageVector by lazy {
        strokeIcon("ExposurePlusMinus") {
            strokePath {
                roundedRect(3f, 3f, 18f, 18f, 2.5f)
                moveTo(19.5f, 4.5f)
                lineTo(4.5f, 19.5f)
                // '+' top-left
                moveTo(6.5f, 8.5f); lineTo(10.5f, 8.5f)
                moveTo(8.5f, 6.5f); lineTo(8.5f, 10.5f)
                // '-' bottom-right
                moveTo(13.5f, 16f); lineTo(17.5f, 16f)
            }
        }
    }

    /** Lucide `<ArrowLeft />` — minimal back arrow matching darkroom top bar */
    val ArrowLeft: ImageVector by lazy {
        strokeIcon("ArrowLeft") {
            strokePath {
                moveTo(19f, 12f)
                lineTo(5f, 12f)
                moveTo(12f, 19f)
                lineTo(5f, 12f)
                lineTo(12f, 5f)
            }
        }
    }

    /** Lucide `<Pause />` — inline video player pause glyph */
    val Pause: ImageVector by lazy {
        strokeIcon("Pause") {
            fillPath {
                roundedRect(6f, 4f, 4f, 16f, 1f)
                roundedRect(14f, 4f, 4f, 16f, 1f)
            }
        }
    }

    /** Lucide `<Download />` — export to DCIM/Halide or CinemaDNG */
    val Download: ImageVector by lazy {
        strokeIcon("Download") {
            strokePath {
                moveTo(21f, 15f)
                lineTo(21f, 19f)
                arcTo(2f, 2f, 0f, false, true, 19f, 21f)
                lineTo(5f, 21f)
                arcTo(2f, 2f, 0f, false, true, 3f, 19f)
                lineTo(3f, 15f)
                moveTo(7f, 10f)
                lineTo(12f, 15f)
                lineTo(17f, 10f)
                moveTo(12f, 15f)
                lineTo(12f, 3f)
            }
        }
    }

    /** Lucide `<Volume2 />` */
    val VolumeOn: ImageVector by lazy {
        strokeIcon("VolumeOn") {
            strokePath {
                moveTo(11f, 5f)
                lineTo(6f, 9f)
                lineTo(2f, 9f)
                lineTo(2f, 15f)
                lineTo(6f, 15f)
                lineTo(11f, 19f)
                close()
                moveTo(15.54f, 8.46f)
                arcTo(5f, 5f, 0f, false, true, 15.54f, 15.54f)
                moveTo(19.07f, 4.93f)
                arcTo(10f, 10f, 0f, false, true, 19.07f, 19.07f)
            }
        }
    }

    /** Lucide `<VolumeX />` */
    val VolumeOff: ImageVector by lazy {
        strokeIcon("VolumeOff") {
            strokePath {
                moveTo(11f, 5f)
                lineTo(6f, 9f)
                lineTo(2f, 9f)
                lineTo(2f, 15f)
                lineTo(6f, 15f)
                lineTo(11f, 19f)
                close()
                moveTo(22f, 9f)
                lineTo(16f, 15f)
                moveTo(16f, 9f)
                lineTo(22f, 15f)
            }
        }
    }

    /** Lucide `<Mail />` */
    val Mail: ImageVector by lazy {
        strokeIcon("Mail") {
            strokePath {
                roundedRect(2f, 4f, 20f, 16f, 2f)
                moveTo(22f, 7f)
                lineTo(13.03f, 12.7f)
                arcTo(1.94f, 1.94f, 0f, false, true, 10.97f, 12.7f)
                lineTo(2f, 7f)
            }
        }
    }

    /** Lucide `<Info />` */
    val Info: ImageVector by lazy {
        strokeIcon("Info") {
            strokePath {
                circle(12f, 12f, 10f)
                moveTo(12f, 16f)
                lineTo(12f, 12f)
                moveTo(12f, 8f)
                lineTo(12.01f, 8f)
            }
        }
    }

    /** Lucide `<AlertTriangle />` for Bug Reports */
    val AlertTriangle: ImageVector by lazy {
        strokeIcon("AlertTriangle") {
            strokePath {
                moveTo(10.29f, 3.86f)
                lineTo(1.82f, 18f)
                arcTo(2f, 2f, 0f, false, false, 3.53f, 21f)
                lineTo(20.47f, 21f)
                arcTo(2f, 2f, 0f, false, false, 22.18f, 18f)
                lineTo(13.71f, 3.86f)
                arcTo(2f, 2f, 0f, false, false, 10.29f, 3.86f)
                close()
                moveTo(12f, 9f)
                lineTo(12f, 13f)
                moveTo(12f, 17f)
                lineTo(12.01f, 17f)
            }
        }
    }

    /** Lucide `<ExternalLink />` */
    val ExternalLink: ImageVector by lazy {
        strokeIcon("ExternalLink") {
            strokePath {
                moveTo(15f, 3f)
                lineTo(21f, 3f)
                lineTo(21f, 9f)
                moveTo(10f, 14f)
                lineTo(21f, 3f)
                moveTo(18f, 13f)
                lineTo(18f, 19f)
                arcTo(2f, 2f, 0f, false, true, 16f, 21f)
                lineTo(5f, 21f)
                arcTo(2f, 2f, 0f, false, true, 3f, 19f)
                lineTo(3f, 8f)
                arcTo(2f, 2f, 0f, false, true, 5f, 6f)
                lineTo(11f, 6f)
            }
        }
    }

    /** Lucide `<FilePlus2 />` — IMPORT pill icon matching the film shelf header */
    val FilePlus: ImageVector by lazy {
        strokeIcon("FilePlus") {
            strokePath {
                moveTo(14f, 2f)
                lineTo(6f, 2f)
                arcTo(2f, 2f, 0f, false, false, 4f, 4f)
                lineTo(4f, 20f)
                arcTo(2f, 2f, 0f, false, false, 6f, 22f)
                lineTo(18f, 22f)
                arcTo(2f, 2f, 0f, false, false, 20f, 20f)
                lineTo(20f, 8f)
                close()
                moveTo(14f, 2f)
                lineTo(14f, 8f)
                lineTo(20f, 8f)
                moveTo(12f, 18f)
                lineTo(12f, 12f)
                moveTo(9f, 15f)
                lineTo(15f, 15f)
            }
        }
    }

    /** Lucide `<BookOpen />` — READ MORE button icon in the Film Details sheet */
    val BookOpen: ImageVector by lazy {
        strokeIcon("BookOpen") {
            strokePath {
                moveTo(2f, 4f)
                lineTo(8f, 4f)
                arcTo(4f, 4f, 0f, false, true, 12f, 8f)
                lineTo(12f, 20f)
                arcTo(3f, 3f, 0f, false, false, 9f, 17f)
                lineTo(2f, 17f)
                close()
                moveTo(22f, 4f)
                lineTo(16f, 4f)
                arcTo(4f, 4f, 0f, false, false, 12f, 8f)
                lineTo(12f, 20f)
                arcTo(3f, 3f, 0f, false, true, 15f, 17f)
                lineTo(22f, 17f)
                close()
            }
        }
    }

    /** Minimalist 35mm film canister line icon for generic/stock/custom LUT entries */
    val FilmCanisterOutline: ImageVector by lazy {
        strokeIcon("FilmCanisterOutline") {
            strokePath {
                // Top center spool spindle knob
                roundedRect(9.5f, 2f, 5f, 2.2f, 0.8f)
                // Main cylindrical canister body
                roundedRect(5f, 4.2f, 11.5f, 17.3f, 1.4f)
                // Top and bottom crimp cap lines
                moveTo(5f, 7.2f)
                lineTo(16.5f, 7.2f)
                moveTo(5f, 18.6f)
                lineTo(16.5f, 18.6f)
                // Right-side velvet slot & emerging film leader tongue
                moveTo(16.5f, 9f)
                lineTo(20.5f, 9f)
                lineTo(20.5f, 14.5f)
                lineTo(18.5f, 16.5f)
                lineTo(16.5f, 16.5f)
                // Subtle label lines inside canister
                moveTo(8f, 11f)
                lineTo(13.5f, 11f)
                moveTo(8f, 14f)
                lineTo(12f, 14f)
            }
        }
    }

    /** Stippled analog film grain inside a clean rounded 35mm frame */
    val FilmGrain: ImageVector by lazy {
        strokeIcon("FilmGrain") {
            strokePath {
                roundedRect(3.5f, 3.5f, 17f, 17f, 3.2f)
            }
            fillPath {
                circle(8.2f, 8.3f, 1.05f)
                circle(12.3f, 7.8f, 0.85f)
                circle(15.8f, 9.2f, 1.0f)
                circle(10.1f, 12.1f, 1.15f)
                circle(14.6f, 12.7f, 0.9f)
                circle(7.9f, 15.6f, 0.95f)
                circle(11.9f, 16.0f, 1.05f)
                circle(15.9f, 15.7f, 0.85f)
            }
        }
    }

    /** Bright highlight core with radiating broken halo ring for halation control */
    val HalationGlow: ImageVector by lazy {
        strokeIcon("HalationGlow") {
            strokePath {
                circle(12f, 12f, 3.8f)
                // Broken outer halo arcs mimicking red-orange emulsion scatter
                moveTo(12f, 4f)
                arcTo(8f, 8f, 0f, false, true, 19.1f, 8.4f)
                moveTo(19.9f, 13.2f)
                arcTo(8f, 8f, 0f, false, true, 14.8f, 19.5f)
                moveTo(9.2f, 19.5f)
                arcTo(8f, 8f, 0f, false, true, 4.1f, 13.2f)
                moveTo(4.9f, 8.4f)
                arcTo(8f, 8f, 0f, false, true, 9.2f, 4.5f)
            }
        }
    }

    /** Smooth multi-band wave transitioning from clean curve to damped signal for noise reduction */
    val NoiseReduction: ImageVector by lazy {
        strokeIcon("NoiseReduction") {
            strokePath {
                // Top clean wave
                moveTo(3f, 8.5f)
                curveTo(6f, 5.2f, 9f, 5.2f, 12f, 8.5f)
                curveTo(15f, 11.8f, 18f, 11.8f, 21f, 8.5f)
                // Bottom smoothed/denoised wave
                moveTo(3f, 15.5f)
                curveTo(6f, 13.3f, 9f, 13.3f, 12f, 15.5f)
                curveTo(15f, 17.7f, 18f, 17.7f, 21f, 15.5f)
            }
            fillPath {
                circle(6.2f, 11.8f, 0.75f)
                circle(17.8f, 12.2f, 0.75f)
            }
        }
    }

    /** Clean white-balance thermometer / color-temperature icon for the top bar WB control */
    val WhiteBalance: ImageVector by lazy {
        strokeIcon("WhiteBalance") {
            strokePath {
                moveTo(14f, 4f)
                arcTo(2f, 2f, 0f, false, false, 10f, 4f)
                lineTo(10f, 13.6f)
                arcTo(4f, 4f, 0f, true, false, 14f, 13.6f)
                close()
                moveTo(12f, 10.5f)
                lineTo(12f, 16.5f)
                moveTo(17.5f, 6.5f)
                lineTo(20f, 6.5f)
                moveTo(17.5f, 10f)
                lineTo(19.3f, 10f)
            }
            fillPath {
                circle(12f, 16.8f, 1.3f)
            }
        }
    }

    /** Thin-line 35mm film canister icon for custom .cube LUT entries */
    val FilmCanisterThin: ImageVector by lazy {
        strokeIcon("FilmCanisterThin") {
            strokePath(strokeWidth = 0.9f) {
                // Top center spool spindle knob
                roundedRect(9.5f, 2f, 5f, 2.2f, 0.8f)
                // Main cylindrical canister body
                roundedRect(5f, 4.2f, 11.5f, 17.3f, 1.4f)
                // Top and bottom crimp cap lines
                moveTo(5f, 7.2f)
                lineTo(16.5f, 7.2f)
                moveTo(5f, 18.6f)
                lineTo(16.5f, 18.6f)
                // Right-side velvet slot & emerging film leader tongue
                moveTo(16.5f, 9f)
                lineTo(20.5f, 9f)
                lineTo(20.5f, 14.5f)
                lineTo(18.5f, 16.5f)
                lineTo(16.5f, 16.5f)
                // Subtle label lines inside canister
                moveTo(8f, 11f)
                lineTo(13.5f, 11f)
                moveTo(8f, 14f)
                lineTo(12f, 14f)
            }
        }
    }

    /** Minimal selfie portrait line icon indicating the front-facing camera */
    val SelfieCameraLine: ImageVector by lazy {
        strokeIcon("SelfieCameraLine") {
            strokePath(strokeWidth = 1.65f) {
                // Outer frame / rounded viewfinder corners
                roundedRect(4f, 3.5f, 16f, 17f, 3.5f)
                // Portrait head
                circle(12f, 10f, 2.8f)
                // Shoulders arc
                moveTo(7.3f, 17.8f)
                arcTo(5.2f, 4.6f, 0f, false, true, 16.7f, 17.8f)
            }
        }
    }

    /** Minimal classic camera body line icon indicating the rear-facing camera */
    val RearCameraLine: ImageVector by lazy {
        strokeIcon("RearCameraLine") {
            strokePath(strokeWidth = 1.65f) {
                moveTo(3.5f, 8.2f)
                arcTo(2f, 2f, 0f, false, true, 5.5f, 6.2f)
                lineTo(8.1f, 6.2f)
                lineTo(9.6f, 4.2f)
                lineTo(14.4f, 4.2f)
                lineTo(15.9f, 6.2f)
                lineTo(18.5f, 6.2f)
                arcTo(2f, 2f, 0f, false, true, 20.5f, 8.2f)
                lineTo(20.5f, 17.5f)
                arcTo(2f, 2f, 0f, false, true, 18.5f, 19.5f)
                lineTo(5.5f, 19.5f)
                arcTo(2f, 2f, 0f, false, true, 3.5f, 17.5f)
                close()
                // Center lens element
                circle(12f, 12.8f, 3.5f)
            }
        }
    }
}
