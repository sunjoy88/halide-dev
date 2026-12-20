# Changelog

## v0.2.9 — Spotlight Coach Marks, Video Format Toggle, Dolly Sheet, Landscape Scopes & Documents Backup

### Features Added
- **Spotlight Coach Marks**: Highlighted each introduced UI area (`Top Bar`, `Film Canister`, `Format / Zoom / Camera` row, and `Mode Toggle / Shutter`) using real measured screen bounds with a transparent cutout and warm-amber outline.
- **Video-Mode Format Selector (`MP4 / CinemaDNG`)**: Replaced the still quality picker with a circular `MP4 / DNG` selector when in `VIDEO` mode (disabling `CinemaDNG` on sensors without RAW support).
- **In-Viewfinder Dolly Config Sheet**: Tapping the Dolly gear icon now opens a bottom sheet with start/end zoom, duration, easing curve, **Save**, and **Save & Run**, defaulting to `1.0x → 3.0x` over `6.0s`.
- **AF-Lock Prompt & Multi-Sensor Dolly Zoom**: Prompts to double-tap a subject to lock AF when starting unlocked, preserves locked focus diopters across smooth optical sensor switches, and locks the current sensor while actively recording to protect the encoded stream.
- **Film Stock Explorer `USE FILM` Button**: Added a centered `USE FILM` pill between `FAVORITE` and `DETAILS` (`12dp` spacing) that applies the stock and returns directly to the shutter screen.

### Issues Fixed
- **Preferences Backup Moved to `Documents/Halide/Preferences`**: Android 13+ Scoped Storage blocks writing `application/json` files inside `DCIM/`. Saving now targets `Documents/Halide/Preferences/halide_preferences.json`, with legacy read fallback from `DCIM/Halide/Preferences/`.
- **Telemetry Strip Missing in Landscape**: Kept the telemetry strip horizontal in true landscape (`effectiveOrientationDeg = 0`) and switched portrait-locked sideways rendering to a layout-swapped rotation modifier so it always renders across the full viewfinder width.
- **Dolly Settings Persistence**: Wired `Studio -> Moves` and the viewfinder Dolly sheet through `SettingsStore` so configured parameters persist and run reliably.

### UX Improvements
- **Reordered Bottom Deck & Matching Heights**: Placed format (left), zoom selector (center), and camera toggle (right) on Row 1, with `PHOTO / VIDEO` centered below at the same `38dp` height.
- **Transparent Telemetry & Even Spacing**: Made the telemetry strip transparent with subtle text shadow and balanced breathing room above the deck.
- **Top-Left Side-by-Side Landscape Scopes**: Placed the waveform monitor and audio meter side by side at the top-left corner in landscape.
- **Film Stock Explorer Polish**: Removed the yellow rectangle behind selected stocks and redesigned bottom category tabs into wider `48dp` scrollable pill buttons to prevent mis-taps.
- **Collapsed Release Notes**: Kept Release Notes and Changelog hidden by default inside `Settings -> General`.

## v0.2.8 — Coach Marks, Gradient Deck, Dolly Shortcut, Landscape Scopes & R8 Shrinking

### Features Added
- **First-Launch Coach Marks**: Added a skippable 4-step tour introducing the top bar, Film Stock Explorer, format/mode/camera row, and zoom/shutter controls, with **Replay Camera Guide** in `Settings -> General`.
- **Share Halide**: Added a **Share Halide** row in `Settings -> General` launching the Android Share Sheet with the GitHub Pages link and short description for WhatsApp, Facebook, Instagram, Telegram, and other apps.
- **Video-Mode Dolly Shortcut**: Replaced `A / B / PULL` focus-pull buttons with a single **DOLLY / STOP** toggle plus a small gear icon that opens `Settings -> Studio` (Moves) directly.

### UX Improvements
- **Black-to-Transparent Deck Gradients**: Switched both the main bottom deck below the telemetry strip and the Film Stock Explorer bottom controls to a black-to-completely-transparent vertical gradient.
- **Cleaner Full Film Stock Explorer**: Removed the ambient glowing circle behind selected stocks in favor of a crisp `3px` gold drop shadow, removed the top `LIVE` toggle label, and opened the full explorer directly from the main film canister button.
- **Refined Custom LUT Canister**: Reduced line-icon thickness for custom LUTs, removed the yellow background rectangle, and hid the `Details` button on custom LUT entries.
- **Centered Mode Row & Circular Buttons**: Made the file format picker (`JPG / RAW / R+J`) a circular button matching the front/rear camera toggle, replaced the camera switch icon with distinct selfie and rear-camera line icons, centered both alongside `PHOTO / VIDEO`, and refined zoom pill padding/spacing.
- **Landscape Telemetry & Scopes**: Removed `STAB` and `AF-C` badges from the telemetry strip, eliminated mid-air rotation animation (hiding cleanly during transition), extended the strip to the full viewfinder length in landscape, and placed the landscape-oriented waveform monitor and audio meter on opposite sides of the frame.

### Size & Performance
- **Dead Code Cleanup & R8 Shrinking**: Removed the unused inline film drawer (`K1000InlineFilmDrawer`) and legacy focus-pull button components, and enabled `isMinifyEnabled = true` and `isShrinkResources = true` with tailored ProGuard rules in `app/proguard-rules.pro`.

## v0.2.7 — Top-Aligned Viewfinder, Borderless Deck, Preferences Backup & Direct Overview

### Features Added
- **Front/Rear Camera Switcher**: Added a borderless swap-lens toggle to the right of the zoom selector pill for quick switching between primary rear and front sensors.
- **Preferences & Favorite Film Stock Backup (`DCIM/Halide/Preferences`)**: Automatically saves user preferences, slate info, and favorite/recent film stocks to `DCIM/Halide/Preferences/halide_preferences.json`, auto-restores on fresh install or upgrade, and includes a manual **Restore / Retry Restore** setting (with document-picker fallback for Android 11+ scoped storage) plus **Save Now** inside `Settings -> General`.
- **Still Capture Format Selector (`JPG` / `RAW` / `RAW+JPG`)**: Added a compact left-aligned format popover (defaulting to high-resolution `JPG`) synced with DNG capture settings.
- **White Balance Top-Bar Control**: Replaced Exposure in the top bar with a White Balance quick strip featuring Kelvin preset pills and a Cold-to-Warm gradient slider.

### Issues Fixed
- **Top-Aligned Live Camera & Aspect-Ratio Framing**: Anchored the OpenGL preview viewport (`vy = sh - vh`), shared `TapFocusMapper` viewport math (`vy = 0f`), framing guide box, and tap-to-focus coordinate mapping flush beneath the top bar across `FULL`, `16:9`, `4:3`, and `1:1` aspect ratios.
- **Consistent Film Stock Explorer Alignment**: Aligned the full-screen film stock explorer live feed, top bar height (`54dp`), sample preview, and rule-of-thirds overlay to match the main camera viewfinder without vertical shifting.
- **Legacy Gallery Photo Recovery**: Reconciled `DCIM/Halide` via MediaStore so photos captured by older app versions remain visible after upgrading.

### UX Improvements
- **Portrait-Locked UI with Tilt-Rotating Telemetry Strip**: Kept the interface locked to portrait while smoothly rotating only the borderless, taller telemetry strip to follow phone orientation.
- **Borderless Bottom Deck & Translucent Styling**: Removed borders around the `JPG` format toggle (now left-aligned), `PHOTO / VIDEO` toggle (moved above the shutter), zoom selector pill (taller, wider-spaced, direct smooth drag without popup card), and film canister selector, set over a translucent black bottom deck.
- **Cleaner Grain & Halation Controls**: Changed the top-bar Grain label from `STK` to `GRAIN` (Halation to `HALATION`) and removed redundant side labels and footer captions from the expanded Grain and Halation strips.
- **Direct General Tab Application Overview**: Flattened `Settings -> General` to display Application Overview, embedded Release Notes & Changelog, Preferences Backup & Restore, Support & Feedback, Software Updates, and Open-Source Licenses immediately without an extra navigation tap.

## v0.1.8 — Live EV Compensation Fix, Centered Controls, Photo Zoom & Noise Reduction

- **Working Real-Time Exposure Compensation (`EV`)**: Fixed live film-shader `evOffset` synchronization during viewfinder vertical drags and top-bezel EV slider adjustments, widened Auto-Key tracking range so hardware AE and film push/pull never cancel each other out, disengaged Auto-Key in Manual Exposure mode, and stopped tap-to-focus/unlock from resetting the active EV bias.
- **Centered Bottom Deck Toggles**: Fixed `RecessedGaugeWell` width expansion so the Prime Lens focal selector pill, the `PHOTO / VIDEO` mode toggle, and the top-bezel `AUTO EXP / MANUAL` pill wrap tightly and stay centered.
- **Pinch-to-Zoom & Double-Tap Photo Viewer**: Added smooth pinch-to-zoom (`1×..6×`), bounded panning, double-tap zoom (`1× ↔ 2.5×`), higher-resolution inspection decode, and a tap-to-reset magnification chip to both the portrait Light Table modal and landscape inspector pane.
- **Multi-Level Edge-Preserving Noise Reduction (`OFF / LOW / MED / HIGH`)**: Added a joint luma/chroma bilateral noise-reduction filter in the native OpenGL ES pipeline (paired with Camera2 `NOISE_REDUCTION_MODE`), accessible from both the expandable top EV/WB strip and the Preferences sheet with a live telemetry indicator.

## v0.1.7 — Pentax K1000 Classic Chrome UI & Default Continuous AF (AF-C)

- **Continuous Autofocus (`AF-C`) Enabled by Default**: Launches with continuous autofocus active (`CONTROL_AF_MODE_CONTINUOUS_PICTURE` in `PHOTO` mode, `CONTROL_AF_MODE_CONTINUOUS_VIDEO` in `VIDEO` mode) and resets persisted focus locks on restart.
- **50% Transparent Centered Telemetry Strip with Live `AF-C`**: Displays live shutter/aperture (or FPS/shutter angle), warm-amber ISO, EV trim, and a tappable `● AF-C` / `AF-L` / `MF` indicator right above the prime lens selector and shutter release.
- **Pentax K1000 Classic Chrome Layout**:
  - Brushed gunmetal-chrome top bezel with 5 borderless icon controls and expandable strips for **Aspect Ratio** (`FULL`, `4:3`, `1:1`, `16:9`), **Flash Mode** (`AUTO`, `ON`, `ALWAYS ON` torch, `OFF`), and **EV & Cold-to-Warm White Balance** (`AUTO EXP`/`MANUAL` + EV slider + gradient WB slider).
  - Direct-manipulation viewfinder with tap-to-focus microprism dot-grid reticle + discoverable vertical EV bar, hairline rule-of-thirds grid, 120ms mechanical mirror-slap blackout, and 0.8s `THREADING LEADER...` overlay on stock switch.
  - Pebble-grain black leatherette thumb-arc control deck framed by a `2dp` satin-chrome trim rail, featuring the recessed-glass prime lens detent pill, sculpted 35mm film canister selector with inline category-tabbed 5-across film drawer, brushed-chrome round shutter release, 3D stacked last-3-frames gallery button, and `PHOTO`/`VIDEO` pill toggle.

## v0.1.6 — Deep Overexposed Highlight Purple-Tint Fix

- **Automatic Hardware RAW Clip-Ceiling Detector**: Detects per-channel RAW16 saturation plateaus below the HAL's reported `SENSOR_INFO_WHITE_LEVEL` (including lower headroom ceilings and bit-depth container mismatches) and locks highlight reconstruction and saved DNG white levels to the sensor's real clip rail.
- **2-Layer Highlight Reconstruction & Post-Matrix Magenta Safety Net**: Upgraded Bayer highlight recovery to quadratic unclipped-channel weighting with multi-channel convergence (`0.72..0.90` soft knee) plus a post-IDT highlight magenta guard that absorbs CMOS analog soft knees without affecting skin tones, warm lamps, blue skies, or real magenta subjects.
- **Authoritative RAW White Balance Priority**: Prefers `SENSOR_NEUTRAL_COLOR_POINT` (`AsShotNeutral`) over ISP-space `COLOR_CORRECTION_GAINS` so RAW buffers receive true sensor-space white balance gains.
- **CFA-Safe Spatial Denoising**: Fixed cross-channel Bayer bleeding in the film debayer denoise path so Green pixels no longer leak into Red/Blue channels when noise reduction is enabled.

## v0.1.5 — Kodak Aerochrome III 1443 Color Infrared LUT & Overexposed Highlight Fix

- **Kodak Aerochrome III 1443 Film Stock (69 Stocks Total)**: Added a custom 33×33×33 Cineon 3D LUT (`LOOK68.LUT`) simulating Kodak Aerochrome III E-6 color infrared film with a Wratten #15 filter — transforming healthy foliage into luminous crimson/ruby-pink, shifting reds to golden-amber, deepening skies to cobalt-cyan, and keeping neutrals clean.
- **Overexposed Highlight Reconstruction (Purple Tint Fix)**: Added per-frame dynamic sensor black/white level tracking (`SENSOR_DYNAMIC_BLACK_LEVEL` / `SENSOR_DYNAMIC_WHITE_LEVEL`) and clipped-channel highlight reconstruction in the native OpenGL ES debayer & film shaders to eliminate purple/magenta tinting in blown highlights.
- **CI Release Pipeline Fix**: Automatically restores `debug.keystore` from `debug.keystore.base64` during clean GitHub Actions builds and publishes workflow APK artifacts alongside GitHub Releases.

## v0.1.4 — Titanium Shutter Identity, Barlow Condensed UI & Expanding Iris Splash

- **Titanium 7-Blade Shutter Brand Identity**: Replaced the adaptive launcher icon, legacy/round mipmaps, and GitHub Pages hero/share artwork with the machined brushed-titanium 7-blade shutter iris mark and `HALIDE` tracked calibration lockup.
- **Mechanical Expanding Iris Launch Splash (`ShutterSplashOverlay`)**: Added a native dark splash transition that settles briefly on the `HALIDE` lockup, then expands and twists its 7 articulated titanium blades smoothly outward to reveal the live illuminated Camera2 viewfinder (`MainViewModel.splashCompleted`, `ANIMATOR_DURATION_SCALE` compliant).
- **Barlow Condensed Uppercase Instrument Typography**: Unified rangefinder labels, canister stamps, optical telemetry (`tnum` `1/100S F/1.8 ISO 200 EV +2.0`), focal ladder (`15 [23] 46 100`), dials, and sheet controls on `Barlow Condensed` uppercase while keeping markdown body text readable.

## v0.1.3 — Brass & Anodized Obsidian Rangefinder Overhaul

- **Machined Brass & Anodized Rangefinder UI**: Replaced flat chrome with sculpted two-tier anodized hardware decks (`#1C1D20` -> `#151619` -> `#0F1012`), engraved `2dp` plate seams, recessed smoked gauge wells, radial 32-notch knurled shutter button, 35mm `FILM` canister with sprocketed leader, and beveled `DARKROOM` slide frame.
- **Top ISO / Auto (`A`) Dial & Live Camera2 Telemetry**: Direct horizontal ISO dial (`A` + hardware ISO ladder) paired with real-time aperture (`f/1.8` / `f/2.0`), shutter speed (`1/100s`), ISO (`ISO 200`), and `EV` readout bezel.
- **Real Optical Focal Window**: Displays each device's physical 35mm-equivalent lenses (`15 · [24] · 50 · 100mm`) with mechanical slider lugs and drag-triggered Vernier continuous zoom.
- **Clean `STILL` Finder vs `CINE` Monitoring**: Hides IRE waveform (`WFM`) by default in `STILL` for open viewfinder framing (toggleable inside Sliders), while enabling `WFM` + `48K L/R` VU meters + `A/B` focus pulls automatically in `CINE`.
- **Vivo-Style Tap AF + Vertical Sun EV Drag & Translucent Sheets**: Split-circle optical reticle with double-tap `AF LOCK`, vertical drag EV compensation (`-2.0 .. +2.0 EV`), live LUT sample thumbnails in both Quick Strip and 68-stock Shelf, and smoked translucent drawers that auto-dismiss on outside tap.
- **Landscape Right-Hand Grip Chassis**: Symmetrical vertical machined grip (`FILM`, focal dial, knurled shutter, mode rocker, Darkroom slide) preserving full-height wide preview real estate.

## v0.1.2 — GitHub Issues Error Reporter & Crash Guard

- Added in-app sanitized bug & feedback reporting (`FeedbackSheet`) opening structured GitHub Issues (`sunjoy88/halide`) and uncaught-crash recovery banner (`CrashRecorder`, `DiagnosticsSanitizer`).
- Added translucent smoked-glass overlay menus with automatic outside-tap dismissal.

## v0.1.1 — Tap-to-Focus AF Lock, LUT Previews & Stream Lifecycle Fix

- Added single-tap AF metering, double-tap lens focus lock (`AF LOCK`), and `unlockFocus()` control.
- Added GPU-graded thumbnail previews across all 68 film stocks in the Quick Strip and Film Shelf.
- Fixed Camera Error 3 on app switching via deterministic foreground/background lifecycle serialization (`CameraLifecyclePolicy`).
- Credited `HNGSeries/mfilm-canon-film-simulation` inspiration across docs and GitHub Pages.
