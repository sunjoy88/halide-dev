#!/usr/bin/env python3
"""Generate the Kodak Aerochrome III 1443 (Color Infrared) 33^3 Cineon FOL1 3D LUT.

Simulates classic Kodak Aerochrome III Infrared Film 1443 shot with a Wratten #15
orange/yellow filter on a visible-spectrum camera:
  - Chlorophyll foliage greens & yellow-greens -> luminous infrared crimson / ruby-pink
    (with Wood-effect IR luminance lift)
  - Blue skies & water -> deep, dramatic cobalt-cyan (optical yellow/orange filter cut)
  - Saturated reds -> warm golden-amber / ochre (Red -> Green dye layer shift)
  - Neutrals, clouds & architecture -> clean neutral greys/whites with authentic Kodak E-6
    reversal slide contrast and subtle cool-slate shadows.

Pure Python (no external dependencies).
"""

import hashlib
import math
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets" / "films"
LUT_OUT = ASSETS_DIR / "luts" / "LOOK68.LUT"

GRID = 33
STOCK_KEY = "aerochrome"


def clamp(x: float, lo: float = 0.0, hi: float = 1.0) -> float:
    return lo if x < lo else (hi if x > hi else x)


def smoothstep(e0: float, e1: float, x: float) -> float:
    t = clamp((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)


def cineon_decode(c: float) -> float:
    """Inverse of film_renderer.cpp Cineon log encode."""
    return max(0.0, (10.0 ** ((c * 1023.0 - 685.0) / 300.0) - 0.0108) / 0.9892)


def rgb_to_hsv(r: float, g: float, b: float) -> tuple[float, float, float]:
    mx = max(r, g, b)
    mn = min(r, g, b)
    d = mx - mn
    v = mx
    if mx <= 1e-9 or d <= 1e-9:
        return 0.0, 0.0, v
    s = d / mx
    if mx == r:
        h = ((g - b) / d) % 6.0
    elif mx == g:
        h = (b - r) / d + 2.0
    else:
        h = (r - g) / d + 4.0
    return (h * 60.0) % 360.0, s, v


def hsv_to_rgb(h: float, s: float, v: float) -> tuple[float, float, float]:
    h = h % 360.0
    s = clamp(s, 0.0, 1.0)
    c = v * s
    x = c * (1.0 - abs(((h / 60.0) % 2.0) - 1.0))
    m = v - c
    if h < 60.0:
        r, g, b = c, x, 0.0
    elif h < 120.0:
        r, g, b = x, c, 0.0
    elif h < 180.0:
        r, g, b = 0.0, c, x
    elif h < 240.0:
        r, g, b = 0.0, x, c
    elif h < 300.0:
        r, g, b = x, 0.0, c
    else:
        r, g, b = c, 0.0, x
    return r + m, g + m, b + m


def angle_diff_deg(a: float, b: float) -> float:
    """Shortest signed angular distance (a - b) in [-180, 180]."""
    d = (a - b + 180.0) % 360.0 - 180.0
    return d


def gauss_hue(h: float, center: float, sigma: float) -> float:
    d = angle_diff_deg(h, center) / sigma
    return math.exp(-0.5 * d * d)


def e6_slide_curve(x: float, slope: float, pivot: float, black: float, white: float) -> float:
    xx = math.log2(max(x, 1e-6) / 0.18) - pivot
    k = 4.0 * slope / (white - black)
    return black + (white - black) / (1.0 + math.exp(-k * xx))


def aerochrome_transform(lr: float, lg: float, lb: float) -> tuple[float, float, float]:
    """Map linear D65 sRGB -> Kodak Aerochrome III 1443 display sRGB [0, 1]."""
    # Compute perceptual HSV in a gentle log-compressed working domain so chroma
    # detection stays uniform across shadows, midtones, and bright foliage.
    pr = math.pow(max(lr, 0.0), 1.0 / 2.2)
    pg = math.pow(max(lg, 0.0), 1.0 / 2.2)
    pb = math.pow(max(lb, 0.0), 1.0 / 2.2)

    h, s, v = rgb_to_hsv(pr, pg, pb)
    luma = 0.2126 * lr + 0.7152 * lg + 0.0722 * lb

    # Smooth chroma gate keeps neutrals, clouds, and grey pavement strictly clean.
    c_gate = smoothstep(0.06, 0.26, s)

    # --- 1. Spectral Hue & Wood-Effect Remapping ---
    # Foliage band: yellow-greens (72..105 deg) -> luminous crimson-scarlet (~352 deg)
    #               emerald/forest greens (105..158 deg) -> deep ruby-magenta (~342 deg)
    w_yg = gauss_hue(h, 88.0, 22.0) * c_gate
    w_gr = gauss_hue(h, 128.0, 26.0) * c_gate
    w_fg = gauss_hue(h, 158.0, 16.0) * c_gate
    w_foliage = clamp(w_yg + w_gr + 0.75 * w_fg, 0.0, 1.0)

    # Sky & water band (192..248 deg) -> deep Wratten-filtered cobalt-cyan (~212 deg)
    w_sky = gauss_hue(h, 214.0, 28.0) * c_gate

    # Vivid reds (345..22 deg, higher saturation so warm sandstone/skin stay natural)
    # -> warm golden-amber / ochre (~44 deg) matching Aerochrome Red -> Green dye layer.
    red_sat_gate = smoothstep(0.30, 0.68, s)
    w_red = gauss_hue(h, 4.0, 20.0) * red_sat_gate

    # Magenta flowers / violet (275..330 deg) -> subtle shift toward warm coral/amber-rose
    # or cool slate-indigo depending on side so bougainvillea harmonizes with IR foliage.
    w_mag = gauss_hue(h, 316.0, 22.0) * smoothstep(0.28, 0.65, s)

    # Compute target hue using smooth circular blending
    # Start from original hue vector (cos h, sin h)
    # Foliage target: sunlit yellow-green -> 353 deg (crimson-coral), deep green -> 342 deg (ruby-magenta)
    fol_target_deg = 353.0 if (w_yg + w_gr) < 1e-6 else (
        (353.0 * w_yg + 344.0 * w_gr + 336.0 * w_fg) / (w_yg + w_gr + w_fg)
    )

    new_h = h
    # Blend toward foliage infrared crimson
    if w_foliage > 1e-4:
        # Smooth pull toward fol_target_deg
        new_h = (new_h + w_foliage * angle_diff_deg(fol_target_deg, new_h)) % 360.0

    # Blend toward deep cobalt-cyan sky
    if w_sky > 1e-4:
        new_h = (new_h + (0.72 * w_sky) * angle_diff_deg(216.0, new_h)) % 360.0

    # Blend vivid reds toward golden amber/ochre
    if w_red > 1e-4:
        new_h = (new_h + (0.78 * w_red) * angle_diff_deg(44.0, new_h)) % 360.0

    # Blend vivid magentas slightly toward warm amber-coral so they separate from crimson foliage
    if w_mag > 1e-4:
        new_h = (new_h + (0.52 * w_mag) * angle_diff_deg(26.0, new_h)) % 360.0

    # --- 2. Saturation & Wood-Effect Exposure Modulation ---
    # Foliage gets rich infrared saturation & luminous Wood-effect glow (+0.28..+0.42 EV)
    # Skies darken (-0.48 EV) and deepen in cobalt saturation like a Wratten #15 filter
    # Narrow green-to-cyan transition around 174 deg softens slightly to avoid banding
    w_seam = gauss_hue(h, 174.0, 9.0) * c_gate

    sat_mult = (
        1.04
        + 0.30 * w_foliage
        + 0.28 * w_sky
        + 0.08 * w_red
        - 0.22 * w_seam
    )
    new_s = clamp(s * sat_mult, 0.0, 0.96)

    ev_shift = (
        0.38 * w_yg
        + 0.24 * w_gr
        - 0.48 * w_sky
        + 0.10 * w_red
    )
    # Keep highlights from blowing out under Wood-effect lift
    hi_damp = 1.0 - 0.65 * smoothstep(0.60, 1.6, luma)
    gain_ev = 2.0 ** (ev_shift * hi_damp)

    # Reconstruct perceptual RGB, return to linear light, and preserve smooth luminance continuity
    tr, tg, tb = hsv_to_rgb(new_h, new_s, v)
    rl = math.pow(max(tr, 0.0), 2.2)
    gl = math.pow(max(tg, 0.0), 2.2)
    bl = math.pow(max(tb, 0.0), 2.2)

    # Match original linear luminance times Wood-effect/filter exposure modulation
    new_luma = 0.2126 * rl + 0.7152 * gl + 0.0722 * bl
    if new_luma > 1e-7 and luma > 1e-7:
        luma_scale = (luma * gain_ev) / new_luma
        # Gentle blend keeps perceptual chroma intact while anchoring exposure smoothly
        scale = 0.65 * luma_scale + 0.35 * gain_ev
        rl *= scale
        gl *= scale
        bl *= scale
    else:
        rl *= gain_ev
        gl *= gain_ev
        bl *= gain_ev

    # --- 3. Kodak E-6 Reversal Slide Characteristic Curve ---
    # Calibrated to match Velvia/Ektachrome shadow detail & highlight latitude in Halide
    # with subtle cool-cyan shadow depth and crisp neutral whites.
    out_r = e6_slide_curve(rl, slope=0.272, pivot=-0.54, black=0.011, white=0.980)
    out_g = e6_slide_curve(gl, slope=0.275, pivot=-0.54, black=0.014, white=0.979)
    out_b = e6_slide_curve(bl, slope=0.278, pivot=-0.54, black=0.020, white=0.978)

    return clamp(out_r), clamp(out_g), clamp(out_b)


def build_lut() -> tuple[bytes, int]:
    """Generate 33^3 RGB8 payload and deterministic uint32 lookHash."""
    payload = bytearray(GRID * GRID * GRID * 3)
    pos = 0
    for bi in range(GRID):
        lb = cineon_decode(bi / (GRID - 1))
        for gi in range(GRID):
            lg = cineon_decode(gi / (GRID - 1))
            for ri in range(GRID):
                lr = cineon_decode(ri / (GRID - 1))
                r, g, b = aerochrome_transform(lr, lg, lb)
                payload[pos] = int(r * 255.0 + 0.5)
                payload[pos + 1] = int(g * 255.0 + 0.5)
                payload[pos + 2] = int(b * 255.0 + 0.5)
                pos += 3

    digest = hashlib.sha256(b"halide-aerochrome-v1:" + bytes(payload)).digest()
    look_hash = struct.unpack_from("<I", digest, 0)[0]
    header = b"FOL1" + struct.pack("<I", look_hash)
    return header + bytes(payload), look_hash


def main() -> None:
    lut_bytes, look_hash = build_lut()
    LUT_OUT.parent.mkdir(parents=True, exist_ok=True)
    LUT_OUT.write_bytes(lut_bytes)
    print(f"Wrote {LUT_OUT} ({len(lut_bytes)} bytes), lookHash={look_hash}")


if __name__ == "__main__":
    main()
