#!/usr/bin/env python3
"""Generate the Lomography LomoChrome Color '92 (ISO 400 C-41) 33^3 Cineon FOL1 3D LUT.

Calibrated from The Darkroom reference scans (thedarkroom.com/film/lomochrome-color-92/)
and aligned to Halide's Cineon log film pipeline (Portra 400 / Pro 400H anchor):
  - Medium exposure latitude C-41 negative curve with soft creamy highlight roll-off
    and velvety lifted shadow toe (never harshly clipped)
  - Signature Color '92 split-tone crossover:
      * Deep shadows: warm olive / yellow-green bias (blue channel rolls off in low exposure)
      * Midtones & daylight: unmistakable cool slate-blue / cyan undertone with slightly
        muted, nostalgic 90s color rendering
      * Highlights: cool icy-blue / cyan daylight cast (B > G > R)
  - Luminance-adaptive vibrance:
      * Darker / low-lit scenes preserve richer, punchier color density (+24% chroma)
      * Bright daylight and flat-lit midtones stay tastefully muted and retro
  - Spectral hue character:
      * Steel-cerulean 90s skies, vintage olive-pine foliage, warm terracotta/copper
        reds & ambers, golden-ochre yellows, and subdued retro magentas

Pure Python (no external dependencies).
"""

import hashlib
import math
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets" / "films"
LUT_OUT = ASSETS_DIR / "luts" / "LOOK69.LUT"

GRID = 33
STOCK_KEY = "lomochrome92"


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
    return (a - b + 180.0) % 360.0 - 180.0


def gauss_hue(h: float, center: float, sigma: float) -> float:
    d = angle_diff_deg(h, center) / sigma
    return math.exp(-0.5 * d * d)


def c41_neg_curve(x: float, slope: float, pivot: float, black: float, white: float) -> float:
    """Medium-latitude C-41 color negative H&D curve calibrated to Halide's Portra/Pro400H scale."""
    xx = math.log2(max(x, 1e-6) / 0.18) - pivot
    k = 4.0 * slope / (white - black)
    return black + (white - black) / (1.0 + math.exp(-k * xx))


def lomochrome92_transform(lr: float, lg: float, lb: float) -> tuple[float, float, float]:
    """Map linear D65 sRGB -> Lomography LomoChrome Color '92 display sRGB [0, 1]."""
    # Perceptual working coordinates for uniform hue & chroma control
    pr = math.pow(max(lr, 0.0), 1.0 / 2.2)
    pg = math.pow(max(lg, 0.0), 1.0 / 2.2)
    pb = math.pow(max(lb, 0.0), 1.0 / 2.2)

    h, s, v = rgb_to_hsv(pr, pg, pb)
    luma = 0.2126 * lr + 0.7152 * lg + 0.0722 * lb

    # Smooth luminance zone weights (18% grey = 0.18 linear)
    w_dark = 1.0 - smoothstep(0.025, 0.19, luma)     # darker / low-lit regions
    w_mid = smoothstep(0.04, 0.16, luma) * (1.0 - smoothstep(0.35, 0.90, luma))
    w_bright = smoothstep(0.22, 0.85, luma)          # bright daylight upper-mid & highlights

    c_gate = smoothstep(0.04, 0.22, s)

    # --- 1. Spectral Hue Character (90s C-41 coupler palette) ---
    w_red = gauss_hue(h, 5.0, 22.0) * c_gate
    w_org = gauss_hue(h, 34.0, 22.0) * c_gate
    w_yel = gauss_hue(h, 64.0, 20.0) * c_gate
    w_grn = gauss_hue(h, 124.0, 32.0) * c_gate
    w_cyn = gauss_hue(h, 192.0, 24.0) * c_gate
    w_blu = gauss_hue(h, 220.0, 28.0) * c_gate
    w_pur = gauss_hue(h, 300.0, 34.0) * c_gate

    hue_shift = (
        +6.0 * w_red                             # reds -> warm vintage terracotta/brick
        +3.5 * w_org                             # oranges -> nostalgic copper-amber
        -4.0 * w_yel                             # yellows -> parchment ochre
        -6.5 * w_grn * (1.0 - 0.55 * w_bright)   # foliage shadows/mids -> olive-pine
        +8.0 * w_grn * w_bright                  # sunlit leaves -> cool muted sage
        +5.0 * w_cyn                             # cyans -> steel-cerulean
        -9.0 * w_blu                             # skies -> iconic 90s cool powder cerulean
        -10.0 * w_pur                            # magentas/purples -> subdued retro slate-rose
    )
    new_h = (h + hue_shift) % 360.0

    # --- 2. Luminance-Adaptive Vibrance ---
    # Darker low-lit scenes yield richer, more vibrant color; daylight & flat light stay
    # authentically muted and nostalgic rather than digitally punchy.
    base_sat_mult = 0.90 + 0.30 * w_dark - 0.11 * w_mid - 0.18 * w_bright
    hue_sat_mod = (
        +0.08 * w_red * (0.4 + 0.6 * w_dark)
        +0.06 * w_org * (0.3 + 0.7 * w_dark)
        -0.06 * w_yel * w_bright
        -0.14 * w_grn * (0.35 + 0.65 * w_bright)
        +0.12 * w_grn * w_dark
        +0.05 * w_blu * (0.4 + 0.6 * w_bright)
        -0.22 * w_pur
    )
    new_s = clamp(s * (base_sat_mult + hue_sat_mod), 0.0, 0.92)

    ev_shift = (
        +0.04 * w_org * w_dark
        -0.08 * w_blu * w_bright
        -0.05 * w_grn * w_dark
    )
    gain_ev = 2.0 ** (ev_shift * (1.0 - 0.55 * smoothstep(0.60, 1.8, luma)))

    tr, tg, tb = hsv_to_rgb(new_h, new_s, v)
    rl = math.pow(max(tr, 0.0), 2.2)
    gl = math.pow(max(tg, 0.0), 2.2)
    bl = math.pow(max(tb, 0.0), 2.2)

    new_luma = 0.2126 * rl + 0.7152 * gl + 0.0722 * bl
    if new_luma > 1e-7 and luma > 1e-7:
        luma_scale = (luma * gain_ev) / new_luma
        scale = 0.72 * luma_scale + 0.28 * gain_ev
        rl *= scale
        gl *= scale
        bl *= scale
    else:
        rl *= gain_ev
        gl *= gain_ev
        bl *= gain_ev

    # --- 3. Signature Split-Tone Emulsion Balance ---
    # Daylight midtones & highlights carry a pronounced cool slate-blue/cyan cast,
    # while deep shadows pull gently warm olive-yellow (blue suppressed in low exposure).
    cool_day = smoothstep(0.06, 0.50, luma)
    warm_toe = 1.0 - smoothstep(0.012, 0.14, luma)
    flat_muted_warm = w_mid * (1.0 - smoothstep(0.16, 0.48, s))

    rl *= 1.0 - 0.115 * cool_day + 0.065 * warm_toe + 0.025 * flat_muted_warm
    gl *= 1.0 + 0.010 * cool_day + 0.075 * warm_toe + 0.015 * flat_muted_warm
    bl *= 1.0 + 0.140 * cool_day - 0.280 * warm_toe - 0.020 * flat_muted_warm

    # --- 4. Medium-Latitude C-41 Characteristic Curve (Aligned to Halide's Portra/Pro400H Anchor) ---
    # 18% grey lands around ~138-146 (cool slate), shadows lift gently in warm olive,
    # and bright daylight highlights roll off smoothly in cool cyan-blue.
    out_r = c41_neg_curve(rl, slope=0.194, pivot=-0.32, black=0.024, white=0.922)
    out_g = c41_neg_curve(gl, slope=0.192, pivot=-0.36, black=0.028, white=0.942)
    out_b = c41_neg_curve(bl, slope=0.206, pivot=-0.40, black=0.014, white=0.964)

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
                r, g, b = lomochrome92_transform(lr, lg, lb)
                payload[pos] = int(r * 255.0 + 0.5)
                payload[pos + 1] = int(g * 255.0 + 0.5)
                payload[pos + 2] = int(b * 255.0 + 0.5)
                pos += 3

    digest = hashlib.sha256(b"halide-lomochrome92-v1:" + bytes(payload)).digest()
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
