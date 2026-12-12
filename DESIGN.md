---
name: "Halide Camera"
description: "Brass & Anodized Obsidian Rangefinder dual-mode analog film camera and cinema telemetry interface for Android RAW hardware."
world: "tactile-optical-rangefinder"
colors:
  brass-highlight: "#E9CA8C"
  brass-mid: "#D4AC63"
  brass-dim: "#8E6E36"
  shutter-crimson: "#A92D2E"
  rec-signal-red: "#DF4243"
  spec-red-text: "#FF787E"
  wfm-phosphor: "#3DDC97"
  guide-hairline: "rgba(234, 232, 225, 0.38)"
  viewfinder-glass: "#050506"
  anodized-deck-top: "#1C1D20"
  anodized-deck-mid: "#151619"
  anodized-deck-low: "#0F1012"
  gauge-well-bg: "#08090B"
  gauge-well-edge: "#2D3139"
  seam-highlight: "#2E3138"
  seam-shadow: "#07080A"
  card-surface: "rgba(21, 23, 26, 0.84)"
  elevated-surface: "rgba(33, 36, 41, 0.89)"
  glass-fill: "rgba(13, 14, 16, 0.75)"
  deck-fill: "rgba(13, 14, 16, 0.75)"
  ink-engraved: "#EFECE6"
  ink-muted: "#9BA1AB"
  text-faint: "#8B929D"
  badge-ink-dark: "#0B0C0E"
typography:
  headline:
    fontFamily: "Barlow Condensed, sans-serif"
    fontSize: "16px"
    fontWeight: 600
    letterSpacing: "0.7px"
    textTransform: "uppercase"
  film-title:
    fontFamily: "Barlow Condensed, sans-serif"
    fontSize: "15px"
    fontWeight: 600
    letterSpacing: "0.9px"
    textTransform: "uppercase"
  body:
    fontFamily: "Barlow Condensed, sans-serif"
    fontSize: "13px"
    fontWeight: 500
    letterSpacing: "0.6px"
    textTransform: "uppercase"
  label:
    fontFamily: "Barlow Condensed, sans-serif"
    fontSize: "12px"
    fontWeight: 500
    letterSpacing: "0.7px"
    textTransform: "uppercase"
  mono-value:
    fontFamily: "Barlow Condensed, sans-serif"
    fontSize: "13px"
    fontWeight: 600
    letterSpacing: "0.7px"
    textTransform: "uppercase"
    fontFeature: "tnum"
  mono-micro:
    fontFamily: "Barlow Condensed, sans-serif"
    fontSize: "11px"
    fontWeight: 600
    letterSpacing: "0.8px"
    textTransform: "uppercase"
    fontFeature: "tnum"
rounded:
  spec-cell: "3px"
  spec-pill: "6px"
  gauge-well: "7px"
  sheet-top: "12px"
  full: "999px"
spacing:
  seam: "2px"
  hairline: "1px"
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  touch-min: "48px"
  shutter: "80px"
components:
  brass-iso-ruler-dial:
    minWidth: "152px"
    height: "44px"
    touchMinHeight: "48px"
    backgroundColor: "{colors.gauge-well-bg}"
    borderColor: "{colors.gauge-well-edge}"
    accentColor: "{colors.brass-highlight}"
  knurled-shutter-button:
    portraitSize: "80px"
    landscapeSize: "68px"
    collarColor: "{colors.shutter-crimson}"
    plungerColor: "{colors.brass-mid}"
    recordingColor: "{colors.rec-signal-red}"
  film-canister-button:
    width: "86px"
    height: "78px"
    backgroundColor: "{colors.gauge-well-bg}"
    accentColor: "{colors.brass-highlight}"
  focal-track-window:
    minWidth: "116px"
    windowHeight: "38px"
    touchMinHeight: "52px"
    backgroundColor: "{colors.gauge-well-bg}"
    accentColor: "{colors.brass-highlight}"
  mechanical-mode-toggle:
    width: "72px"
    pillHeight: "34px"
    touchMinHeight: "48px"
    stillAccent: "{colors.brass-mid}"
    cineAccent: "{colors.rec-signal-red}"
  darkroom-slide-thumb:
    width: "74px"
    height: "54px"
    backgroundColor: "{colors.gauge-well-bg}"
  viewfinder-telemetry-bezel:
    height: "26px"
    backgroundColor: "{colors.gauge-well-bg}"
    typography: "{typography.mono-value}"
---

# Design System: Halide Camera Rangefinder

## Overview

**Creative North Star: "Machined Brass & Anodized Obsidian Rangefinder"**

Halide frames the live GPU-debayered `RAW_SENSOR` optical glass inside a sculpted anodized aluminum rangefinder body (`#1C1D20 -> #151619 -> #0F1012`) partitioned by engraved horizontal and vertical seams (`MachinedSeamDivider`), recessed smoked instrument wells (`RecessedGaugeWell`), warm brushed brass mechanical controls (`#E9CA8C` / `#D4AC63`), and crimson soft-release accents (`#A92D2E` / `#DF4243`).

Every control on the camera chassis corresponds directly to real Camera2 hardware and LUT film simulation pipelines:
- **Uncluttered `STILL` Glass:** Luminance waveform monitoring (`WFM`) stays hidden by default in `STILL` so the optical viewfinder stays completely open; toggling `WFM` inside the Top-Left **Sliders** drawer (`QuickControlsSheet`) reveals it anytime, while `CINE` automatically activates `WFM` + `48K L/R` stereo `VuMeter` monitoring.
- **Top Rangefinder Deck:** House left **Sliders** (`QuickControlsSheet`), center interactive **ISO / Auto (`A`) Ruler Dial** (`BrassIsoRulerDial`), and right **Gear** (`StudioSettingsSheet`) over clean `48dp` targets.
- **Vivo-Style Tap AF & EV Track:** Single tap runs Camera2 metering/AF on the subject with an animated split-circle reticle; double-tap engages `AF LOCK`; vertical swipe anywhere on the viewfinder slides a calibrated brass **Sun** rail for combined hardware AE + film push compensation (`-2.0 .. +2.0 EV`).
- **Two-Tier Lower Chassis (Portrait) / Vertical Machined Grip (Landscape):** Groups the dynamic **35mm `FILM` Canister** (with roll tag + leader sprockets, expanding smoked **Quick Film Strip** with live LUT preview cards), central **32-notch Knurled Shutter / CINE Stop Plunger** spanning the seam, real detected physical **Focal Window** (`15 · [24] · 50 · 100mm` scaled from `OpticalZoomMapper`), **STILL / CINE Mechanical Rocker**, and **Darkroom 35mm Slide Mount**.

## Colors

- **Anodized Chassis Ramp:** `AnodizedDeckTop` (`#1C1D20`) -> `AnodizedDeckMid` (`#151619`) -> `AnodizedDeckLow` (`#0F1012`), separated by `MachinedSeamDivider` (`1dp` `SeamShadow` `#07080A` + `1dp` `SeamHighlight` `#2E3138`).
- **Recessed Instrument Well (`GaugeWellBg` `#08090B` / `GaugeWellEdge` `#2D3139`):** Inset dark housing with top inner shadow gradient (`4dp`) behind dials, canister, focal window, slide mount, and telemetry bezel strip.
- **Brushed Brass (`BrassHighlight` `#E9CA8C`, `BrassMid` `#D4AC63`, `BrassDim` `#8E6E36`):** Active ruler brackets (`[200]`, `[24]`), brass triangle pointer, top triggers, slider lugs, focus lock badges, EV rail, and plunger disk.
- **Crimson / Signal (`ShutterCrimson` `#A92D2E`, `RecSignalRed` `#DF4243`, `SpecRedText` `#FF787E`):** Concave shutter collar ring, CINE recording square, tally dot, and contrast-safe red labels (`>= 4.5:1`).
- **Smoked Translucent Glass (`DeckFill` ~75%, `CardSurface` ~84%):** Allows the open live viewfinder to remain visible behind open `QuickControlsSheet`, `FilmShelfSheet`, `StudioSettingsSheet`, `FeedbackSheet`, and the floating `QuickFilmStrip`, all dismissing automatically when tapping outside over the viewfinder.

## Typography & Layout

- **Brand Mark & Launch Sequence:** Machined 7-blade brushed titanium shutter logo paired with an expanding mechanical iris launch splash (`ShutterSplashOverlay`) that reveals the live illuminated viewfinder.
- **Condensed Uppercase Instrument Type (`tnum`):** `Barlow Condensed` uppercase across display headers, labels, 35mm film cartridge stamps, shutter speed (`1/250S`), aperture (`F/1.8`), ISO (`ISO 200`), EV bias (`EV +0.0`), focal stops, SMPTE timecode, and Darkroom counters (`fontFeatureSettings = "tnum"`).
- **Adaptive Orientation:** Portrait (`maxHeight >= maxWidth`) stacks `RangefinderTopDeck` -> weighted optical viewfinder -> `ViewfinderTelemetryBezel` -> two-tier `PortraitRangefinderChassis` (with dynamically clamped widths so controls never touch the `80dp` centered shutter down to `360dp` width). Landscape (`maxWidth > maxHeight`) pairs `LandscapeTopDeck` + viewfinder + telemetry bezel on the left beside a vertical `MachinedSeamDivider` and `128dp` `LandscapeRangefinderGrip` on the right (`WindowInsets.safeDrawing` compliant throughout).

## Verified Architecture Invariants

- All touch targets enforce `>= 48dp` minimum hit boxes.
- `contrastForegroundFor()` guarantees `>= 4.5:1` label ink dynamically across all 68 film stock canister colors.
- Focal stops reflect only the active handset's detected optical lenses and computed zooms from `OpticalZoomMapper`.
- Pre-measure layout math guards every `coerceIn` bound safely (`coerceAtLeast`) across Portrait and Landscape transitions.
