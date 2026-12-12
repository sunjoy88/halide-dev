# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Mobile photographers and independent filmmakers shooting on RAW-capable Android devices (reference target: Vivo X100 Pro / X200 Pro, Android 13+, `arm64-v8a`) who want authentic analog film color science in stills alongside uncompromising manual cinema controls for video. They shoot across two distinct contexts: quick, one-handed street/travel photography in portrait or landscape, and deliberate two-handed rigged filmmaking requiring live technical telemetry.

## Product Purpose

Android M-Film pairs a zero-OEM-ISP Camera2 `RAW_SENSOR` GPU (`GLES3`) pipeline with 68 verified film stock simulations (Cineon 3D LUTs, scanner auto-key exposure, non-self-blooming highlight halation, and correlated multi-tap grain), hardware-locked CFR MP4/CinemaDNG recording, `.gcsv` Gyroflow IMU capture, and a browser-based Director remote. Success means the photographer gets immediate, unobstructed framing and tactile stock switching in `STILL` mode, while the filmmaker gets instant, live exposure/audio/timecode telemetry in `CINE` mode—without modal sheets obscuring the live viewfinder or redundant controls scattered across nested menus.

## Positioning

True GPU-debayered `RAW_SENSOR` color science (68 film stocks + Pro Log / ACES AP1) with dual-mode hardware ergonomics: a dedicated photographic film-camera interface in `STILL` mode and a telemetry-forward cinema interface in `CINE` mode, built natively for Android RAW hardware rather than wrapping OEM ISP JPEG filters.

## Operating Context

- **Still photography (`STILL`):** Portrait and landscape shooting; rapid film stock switching while watching the live processed viewfinder; EV push/pull, WB warmth, lens switching, framing aspect guides, optional paired `.dng` capture, optional 90s quartz date imprint, and optional Analog Roll Mode (12/24/36 exposures, Shoot Blind, batch Develop to `Pictures/M-Film`).
- **Cinema capture (`CINE`):** Landscape/rigged filming; live waveform/histogram, manual ISO, shutter angle, focus distance in meters/diopters, audio VU meters, SMPTE timecode, baked film vs Pro Log / CinemaDNG recording, automated A-to-B focus pulls / exposure & zoom ramps / sequences, and LAN Ktor remote pairing (`:8080` + 6-digit PIN).
- **Darkroom review & setup:** In-app Gallery (`Contact Sheet` for stills/pending rolls and `Video & CinemaDNG` takes with EXIF/sidecar metadata, share, export, delete) and Studio Settings (Roll Mode, Codec/Log, Scopes, Moves/Sequences, Remote, Third-Party CC BY-SA 4.0 Credits).

## Capabilities and Constraints

- **Platform & build:** Native Kotlin + Jetpack Compose (`minSdk = 33`, `targetSdk = 35`), Hilt DI, `arm64-v8a` NDK C++20 (`libcinemapipeline.so` with GLES3 `FilmRenderer` + `AMediaCodec`/`AMediaMuxer`).
- **Live telemetry & scopes:** Real-time `WaveformData` grid (`getWaveform`), GLES3 scopes (`falseColor`, `zebras`, `focusPeaking`), `StreamStats` (`fps`, dropped/encoded frames), stereo audio peak VU levels, `DeviceHealth` (battery, thermal status, storage GB), and SMPTE `Timecode`.
- **Distinct dual-mode & telemetry requirement (confirmed):** `STILL` and `CINE` must use dedicated layouts that adapt when switching modes; **both `STILL` and `CINE` are fully portrait + landscape adaptive**; the compact corner `WFM` stays visible by default in `STILL`; and full waveform/histogram, manual ISO/shutter/focus values, and audio meters (in `CINE`) remain visible on the main viewfinder alongside film stocks rather than hidden inside deep menus.
- **Redesign scope before implementation (confirmed):** Deliver a UX research synthesis, redesign plan, and interactive/visual mockups in FigCraft covering the full mobile app flow—Main Viewfinder (Portrait + Landscape `STILL` & `CINE`), Live Film Stock Picker, Quick Exposure/Optics HUD, Contact Sheet Gallery, and Studio Settings—before editing Kotlin/Compose code.
- **Licensing boundary:** Application source is MIT; 53 Pat David Film-Luts and 9 `spektrafilm` `.tab`/LUT tables are CC BY-SA 4.0 data assets stored externally under `app/src/main/assets/films/` with bundled notices (`THIRD_PARTY.md`, `SPEKTRAFILM_LICENSE.txt`, `SPEKTRAFILM_CHANGELOG.txt`, `BARLOW_OFL.txt`).

## Brand Commitments

- **Product name & identity:** M-Film Camera (`com.cinemacamera`), preserving open-source film-simulation naming and third-party attribution.
- **Bundled typography assets already in project (available, replaceable if redesign chooses):** `Barlow`, `Barlow Condensed`, and `JetBrains Mono` (plus `Manrope`).
- **No unverified claims:** No fabricated benchmarks, user testimonials, or capabilities absent from the engine (`CinemaEngine`, `MotionCapture`, `GimbalLink`, `RemoteServer`).

## Evidence on Hand

- Live verified build running on Vivo `V2309` (`Android 17`, physical `RAW_SENSOR` ID `2`, `4096×3072` @ `30.0 fps` steady).
- Existing Compose implementation across `app/src/main/java/com/cinemacamera/app/ui/` (`CameraScreen.kt`, `FilmShelfSheet.kt`, `QuickControlsSheet.kt`, `GalleryScreen.kt`, `StudioSettingsSheet.kt`, `SettingsPanel.kt`, `ProMovesPanel.kt`, `PresetsPanel.kt`, `ClipsPanel.kt`, `ScopesOverlay.kt`, `Theme.kt`, `UiCommon.kt`).
- 68 verified `.LUT` stocks (`LOOK00.LUT`–`LOOK67.LUT`) and `catalog.json` with canister palette metadata and descriptions.

## Product Principles

1. **Unobstructed Subject First:** Stock browsing, exposure tweaks, and telemetry must coexist with the live processed frame without modal sheets blinding 85–90% of the viewfinder.
2. **Mode-Honest Ergonomics:** `STILL` honors one-handed portrait & landscape reach; `CINE` surfaces broadcast-grade telemetry, timecode, audio, and focus/exposure controls without forcing stills users through rig clutter.
3. **Telemetry Without Noise:** Live waveform, exposure triangle, focus, and audio readouts stay legible at a glance with tabular alignment and calm visual hierarchy.
4. **Native Android Craft:** Respect `48×48 dp` minimum touch targets, `8 dp` spacing, edge-to-edge display-cutout insets, predictive Back dismissal, and system font scaling (`sp`).
5. **Single Source of Truth for Controls:** Eliminate duplicate/split settings across drawers so every parameter has one clear, memorable home.

## Accessibility & Inclusion

- Meet Android `48×48 dp` minimum touch targets with `8 dp` separation for all interactive controls, `sp`-scaled typography supporting `font_scale 1.3`, and clear contrast over bright or dark live video feeds.
