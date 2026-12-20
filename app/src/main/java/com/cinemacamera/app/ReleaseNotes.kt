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
            version = "v0.2.9",
            title = "Spotlight Coach Marks, Video Format Toggle, Dolly Sheet, Landscape Scopes & Documents Backup",
            sections = listOf(
                ReleaseNoteSection(
                    heading = "Features Added",
                    items = listOf(
                        "Spotlight coach marks now cut out and highlight the exact UI element being introduced (top bar, film canister, format/zoom/camera row, and mode/shutter controls) with a warm-amber frame.",
                        "Video mode now replaces the still picture quality picker with a circular MP4 / CinemaDNG format selector.",
                        "Video-mode Dolly gear icon opens an in-viewfinder configuration bottom sheet with start/end zoom, duration, ease curve, Save, and Save & Run (defaulting to 1.0x -> 3.0x over 6.0s).",
                        "Dolly Zoom prompts you to double-tap a subject to lock AF when unlocked and smoothly hands off across optical sensors while keeping the locked focus distance (stays on the active sensor while recording).",
                        "Film Stock Explorer adds a centered USE FILM pill between FAVORITE and DETAILS (12dp spacing) that applies the selected stock and returns straight to the shutter screen.",
                    ),
                ),
                ReleaseNoteSection(
                    heading = "Issues Fixed",
                    items = listOf(
                        "Moved automatic preferences backup and restore from DCIM/Halide/Preferences to Documents/Halide/Preferences (with legacy read fallback) so Android 13+ Scoped Storage allows saving halide_preferences.json reliably.",
                        "Fixed missing telemetry strip in true landscape mode by keeping horizontal orientation instead of applying sideways rotation, and replaced offscreen translation with layout-swapped rotation when portrait-locked.",
                        "Fixed Dolly Zoom parameter persistence from Studio Moves settings so saved values survive app restarts and run reliably from the viewfinder shortcut.",
                    ),
                ),
                ReleaseNoteSection(
                    heading = "UX Improvements",
                    items = listOf(
                        "Reordered bottom deck so Row 1 holds left-aligned format, centered zoom selector, and right-aligned camera switch, with centered PHOTO/VIDEO directly below at the same 38dp height.",
                        "Made the telemetry strip background transparent with subtle text shadow and even spacing above the control deck.",
                        "Positioned the waveform monitor and audio meter side by side in the top-left corner in landscape.",
                        "Removed the yellow background rectangle behind selected film stocks in Film Stock Explorer and redesigned bottom category tabs as wider 48dp scrollable rounded pills.",
                        "Release notes and changelog are now collapsed by default inside Settings -> General.",
                    ),
                ),
            ),
        ),
        ReleaseNoteEntry(
            version = "v0.2.8",
            title = "Coach Marks, Gradient Deck, Dolly Shortcut, Landscape Scopes & R8 Shrinking",
            sections = listOf(
                ReleaseNoteSection(
                    heading = "Features Added",
                    items = listOf(
                        "First-launch 4-step interactive coach marks tour with Skip on every step and Replay Camera Guide inside Settings -> General.",
                        "Share Halide action in Settings -> General using the Android Share Sheet to share the GitHub page and short app overview via WhatsApp, Facebook, Instagram, Telegram, and more.",
                        "Single video-mode Dolly toggle (starts/stops the active move) paired with a gear icon that opens Settings -> Studio Moves directly.",
                    ),
                ),
                ReleaseNoteSection(
                    heading = "UX Improvements",
                    items = listOf(
                        "Black-to-transparent vertical gradients on the main camera bottom deck and full Film Stock Explorer bottom controls.",
                        "Film canister button now opens the full Film Stock Explorer directly; removed the LIVE label and replaced the glowing halo behind selected stocks with a crisp 3px gold drop shadow.",
                        "Custom LUT film canister icon uses a thinner line stroke with no yellow background rectangle, and hides the Details button.",
                        "Circular JPG/RAW/RAW+JPG format picker and circular selfie/rear line-icon camera switch centered on the same row as PHOTO/VIDEO, with tighter outer padding and wider spacing on zoom stops.",
                        "Removed STAB and AF-C labels from the telemetry strip, replaced mid-air rotation animation with a clean hide/show transition, and stretched the strip across the full viewfinder length in landscape.",
                        "Oriented the waveform monitor and audio meter to landscape and placed them on opposite sides of the frame instead of stacking them.",
                    ),
                ),
                ReleaseNoteSection(
                    heading = "Size & Performance",
                    items = listOf(
                        "Removed unused quick film drawer and legacy focus-pull button components (700+ lines of dead UI code) and enabled R8 minification & resource shrinking for release builds.",
                    ),
                ),
            ),
        ),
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
