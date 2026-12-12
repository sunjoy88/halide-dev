<p align="left">
  <img src="docs/assets/halide-icon.png" alt="Halide app icon" width="84" height="84">
</p>

# Halide

An open-source Android RAW camera and 35mm cinema studio built with Jetpack Compose, Camera2 `RAW16`, NDK C++17 OpenGL ES 3.0 shaders, and hardware `HEVC` video encoding.

**Project site (GitHub Pages):** [sunjoy88.github.io/halide](https://sunjoy88.github.io/halide/) · **Latest APK:** [`Halide-latest.apk`](https://github.com/sunjoy88/halide/releases/latest/download/Halide-latest.apk) ([Releases](https://github.com/sunjoy88/halide/releases/latest)) · [`docs/index.html`](docs/index.html) (auto-deployed via [`.github/workflows/pages.yml`](.github/workflows/pages.yml)).

## Features

- **Native RAW & Color Pipeline (`:core-camera`)**: Single-pass GPU OpenGL ES 3.0 Bayer CFA debayering (`RGGB`, `BGGR`, `GRBG`, `GBRG`), `33³` Cineon 3D `.cube` film LUTs, halation, chromatic aberrations, and grain synthesis in C++ (`gl_debayer.cpp`, `film_renderer.cpp`), inspired by the **M-film Magic Lantern project by HNGSeries** ([`mfilm-canon-film-simulation`](https://github.com/HNGSeries/mfilm-canon-film-simulation)).
- **68 Film Stocks, Output Previews & Roll Darkroom (`:app`, `:core-domain`)**: Preview each stock's graded look in both the Quick View strip and 68-stock shelf, switch stocks on the fly or load fixed `12`, `24`, or `36`-exposure virtual rolls (`RollRepository.kt`), saving 16-bit DNG negatives to `DCIM/Halide-RAW/` and developed film JPEGs to `Pictures/Halide/`.
- **Single-Handed Brass Rangefinder UI, Expanding Iris Splash & Vivo EV Drag (`:app`, `:core-camera`)**: Opens with an articulated 7-blade titanium shutter splash straight into a sculpted two-tier anodized chassis set in uppercase `Barlow Condensed` (`tnum`), interactive top Auto/ISO dial, live shutter/aperture/ISO bezel, 32-notch knurled shutter plunger, multi-lens physical focal track (`15–100mm+`), single-tap AF metering, double-tap `AF LOCK`, vertical Sun EV compensation drag, smoked translucent auto-dismiss sheets, and optional IRE Waveform / Zebras / Focus Peaking (`DESIGN.md`).
- **Cinema Log & Stabilized Capture (`:core-camera`, `:core-motion`)**: `8-bit` / `10-bit Main10` hardware `AMediaCodec` HEVC encoding paired with 48 kHz LPCM audio and high-rate Gyroflow `.gcsv v1.3` IMU telemetry.
- Offline browser director controller & keyframe sequences (`:core-remote`) + DJI Osmo Mobile BLE/HID shutter trigger (`:core-gimbal`) + resilient Camera2 background/foreground stream recovery.

## Modules

| Module | Purpose |
|---|---|
| `:app` | Adaptive Compose UI, Lucide vector iconography, ViewModel, film/LUT/roll repositories |
| `:core-domain` | Pure Kotlin contracts, automation/timecode models, exposure & optical definitions |
| `:core-camera` | Camera2 multi-camera engine + NDK C++ GLSL debayer, film renderer, DNG & HEVC encoder |
| `:core-motion` | High-rate IMU capture emitting Gyroflow `.gcsv` telemetry (`GcsvMotionCapture.kt`) |
| `:core-gimbal` | HID/BLE gimbal shutter triggers (`HidGimbalLink.kt`) |
| `:core-remote` | Embedded Ktor LAN WebSocket controller and keyframe timeline UI |

## Building & Testing

Requires JDK 17+, Android SDK 35, NDK, and CMake (Gradle Wrapper included).

```bash
# Run JVM unit tests across modules and assemble debug APK
./gradlew testDebugUnitTest assembleDebug

# Install onto a USB-debugging connected Android 13+ device (minSdk 33)
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Launch Halide
adb shell am start -n com.cinemacamera/com.cinemacamera.app.MainActivity
```

Only `arm64-v8a` native binaries are built.

## Documentation & GitHub Pages

- Showcase site source: [`docs/index.html`](docs/index.html)
- System architecture: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)
- Custom LUTs & modding: [`docs/MODDING.md`](docs/MODDING.md)
- Motion & gimbal control: [`docs/MOTION_CONTROL.md`](docs/MOTION_CONTROL.md)
- Post-production DNG & Gyroflow workflow: [`docs/POST_PRODUCTION.md`](docs/POST_PRODUCTION.md)

## Inspiration & Credits

Halide's analog film emulation pipeline and calibrated Cineon stock catalog were inspired by the **M-film Magic Lantern project by HNGSeries** ([`HNGSeries/mfilm-canon-film-simulation`](https://github.com/HNGSeries/mfilm-canon-film-simulation)). See [`app/src/main/assets/films/THIRD_PARTY.md`](app/src/main/assets/films/THIRD_PARTY.md) for bundled LUT attributions (`CC BY-SA 4.0`).

## License

MIT — see [`LICENSE`](LICENSE).
