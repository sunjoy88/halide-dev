package com.cinemacamera.app

/**
 * Structured in-app release notes synchronized with `CHANGELOG.md` and
 * surfaced directly inside Settings -> General -> Application Overview.
 */
data class ReleaseNoteEntry(
    val version: String,
    val title: String,
    val sections: List<ReleaseNoteSection>,
)

data class ReleaseNoteSection(
    val heading: String,
    val items: List<String>,
)

object ReleaseNotesRegistry {
    val entries: List<ReleaseNoteEntry> = listOf(
        ReleaseNoteEntry(
            version = "v0.2.7",
            title = "Top-Aligned Viewfinder, Borderless Deck, Preferences Backup & Direct Overview",
            sections = listOf(
                ReleaseNoteSection(
                    heading = "Features Added",
                    items = listOf(
                        "Front/rear camera switch button added to the right of the zoom selector pill.",
                        "Automatic preferences and favorite film stock backup/restore under DCIM/Halide/Preferences/halide_preferences.json with manual Restore / Retry Restore control.",
                        "Still capture format popover (JPG default, RAW, RAW+JPG) synced with DNG capture settings.",
                        "White balance quick strip with Kelvin preset pills and Cold-to-Warm gradient slider replacing Exposure in the top bar.",
                    ),
                ),
                ReleaseNoteSection(
                    heading = "Issues Fixed",
                    items = listOf(
                        "Consistent top-aligned live camera preview and aspect-ratio frame box anchored directly below the top bar across both the camera viewfinder and full film stock explorer.",
                        "Synchronized OpenGL preview viewport, framing guide overlay, and tap-to-focus coordinate mapping for top-aligned aspect ratios.",
                        "Gallery now scans DCIM/Halide via MediaStore so photos captured by older app versions remain visible after upgrades.",
                    ),
                ),
                ReleaseNoteSection(
                    heading = "UX Improvements",
                    items = listOf(
                        "Portrait-locked UI with tilt-rotating borderless telemetry strip, translucent black bottom deck, and PHOTO/VIDEO toggle above the shutter.",
                        "Removed borders around JPG format toggle, PHOTO/VIDEO toggle, zoom selector, and film canister selector; left-aligned JPG toggle.",
                        "Top bar Grain label changed from STK to GRAIN (Halation to HALATION) and redundant labels/captions removed from expanded Grain and Halation strips.",
                        "Settings General tab now opens directly to Application Overview with embedded release notes, Preferences Backup & Restore, Software Updates, and Support.",
                    ),
                ),
            ),
        ),
        ReleaseNoteEntry(
            version = "v0.1.8",
            title = "Live EV Compensation Fix, Centered Controls, Photo Zoom & Noise Reduction",
            sections = listOf(
                ReleaseNoteSection(
                    heading = "Highlights",
                    items = listOf(
                        "Working real-time EV compensation synchronized across viewfinder drags and top-bezel adjustments.",
                        "Multi-level edge-preserving noise reduction (OFF / LOW / MED / HIGH) in native OpenGL ES.",
                        "Smooth pinch-to-zoom (1x..6x) and double-tap zoom inside the photo viewer.",
                    ),
                ),
            ),
        ),
        ReleaseNoteEntry(
            version = "v0.1.7",
            title = "Pentax K1000 Classic Chrome UI & Default Continuous AF (AF-C)",
            sections = listOf(
                ReleaseNoteSection(
                    heading = "Highlights",
                    items = listOf(
                        "Continuous autofocus (AF-C) enabled by default across PHOTO and VIDEO modes.",
                        "Centered transparent telemetry strip with live AF-C/AF-L/MF indicator above the deck.",
                    ),
                ),
            ),
        ),
    )
}
