#!/usr/bin/env python3
"""Build & verify all 69 M-Film + Aerochrome film stocks and LOOK00..LOOK68 LUT assets for Android.

Usage:
    python tools/build_films.py --mfilm-src <path-to-mfilm-repo>
    python tools/build_films.py --verify

Generates into app/src/main/assets/films/:
  - catalog.json                  69 stock definitions + look & badge metadata
  - luts/LOOK00.LUT..LOOK68.LUT   FOL1 33x33x33 sRGB 3D LUTs over Cineon log
  - THIRD_PARTY.md                CC BY-SA 4.0 & MIT attributions
  - SPEKTRAFILM_LICENSE.txt
  - SPEKTRAFILM_CHANGELOG.txt
"""

import argparse
import hashlib
import json
import math
import shutil
import struct
import subprocess
import sys
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
ASSETS_DIR = ROOT / "app" / "src" / "main" / "assets" / "films"
LUTS_OUT = ASSETS_DIR / "luts"

GRID = 33
LOOK_MODEL = 1
LUT_SIZE_BYTES = 8 + (GRID ** 3) * 3

# Exact color ramps from ml-dev/filmos/fos_gfx.c for canister badge UI colors.
RAMP_DEFS = [
    (0x040303, None,     0xFFFCF6,   0),  # 0 GRAY
    (0x050608, 0x878F98, 0xF4F7FA, 150),  # 1 METAL
    (0x080402, 0xF4A81C, 0xFFF2D2, 185),  # 2 AMBER
    (0x080202, 0xDF262D, 0xFFD8D4, 150),  # 3 RED
    (0x080302, 0xEA5D1E, 0xFFDEC9, 160),  # 4 ORANGE
    (0x060102, 0x9C1320, 0xF6C4C8, 120),  # 5 CRIMSON
    (0x020604, 0x13894B, 0xD0F5DF, 140),  # 6 GREEN
    (0x040208, 0x5A2D8A, 0xE9DCF7, 120),  # 7 VIOLET
    (0x020508, 0x1E77C6, 0xD5EBFF, 150),  # 8 BLUE
]

# Built-in 8 canisters from ml-dev/filmos/fos_film.c paint_label()
BUILTIN_BADGES = {
    "portra400":     dict(bg=(0, 226), band=(2, 188), accent=(4, 160), text=(0, 22),  num=(0, 22),  num_s="400"),
    "cinestill800t": dict(bg=(0, 20),  band=(0, 20),  accent=(3, 150), text=(0, 238), num=(0, 238), num_s="800T"),
    "ektar100":      dict(bg=(5, 128), band=(5, 128), accent=(2, 188), text=(0, 240), num=(2, 188), num_s="100"),
    "gold200":       dict(bg=(2, 190), band=(3, 148), accent=(3, 148), text=(0, 240), num=(0, 22),  num_s="200"),
    "superia400":    dict(bg=(6, 140), band=(6, 70),  accent=(3, 150), text=(0, 240), num=(0, 240), num_s="400"),
    "velvia50":      dict(bg=(7, 118), band=(7, 118), accent=(7, 225), text=(0, 240), num=(7, 225), num_s="50"),
    "hp5":           dict(bg=(0, 236), band=(0, 20),  accent=(8, 160), text=(0, 20),  num=(0, 236), num_s="400"),
    "trix400":       dict(bg=(0, 18),  band=(2, 190), accent=(3, 150), text=(0, 238), num=(0, 238), num_s="400"),
}

LUMA = np.array([0.2126, 0.7152, 0.0722], dtype=np.float64)
REF_HUES = np.array([
    [1.0, 0.0, 0.0],
    [1.0, 0.5, 0.0],
    [1.0, 1.0, 0.0],
    [0.0, 1.0, 0.0],
    [0.0, 1.0, 1.0],
    [0.0, 0.0, 1.0],
    [1.0, 0.0, 1.0],
], dtype=np.float64)
HUE_NAMES = ["red", "orange", "yellow", "green", "cyan", "blue", "magenta"]


def ramp_hex(ramp_idx: int, level: int) -> str:
    lo, mid, hi, mid_at = RAMP_DEFS[ramp_idx]
    lv = max(0, min(255, int(level)))
    if not mid_at:
        a, b, t, tmax = lo, hi, lv, 255
    elif lv <= mid_at:
        a, b, t, tmax = lo, mid, lv, mid_at
    else:
        a, b, t, tmax = mid, hi, lv - mid_at, 255 - mid_at
    rgb = []
    for s in (16, 8, 0):
        ca = (a >> s) & 0xFF
        cb = (b >> s) & 0xFF
        v = ca + (cb - ca) * t // tmax
        rgb.append(max(0, min(255, v)))
    return f"#{rgb[0]:02X}{rgb[1]:02X}{rgb[2]:02X}"


def _hue_angles() -> np.ndarray:
    y = REF_HUES @ LUMA
    return np.arctan2((REF_HUES[:, 0] - y) / 1.5748, (REF_HUES[:, 2] - y) / 1.8556)


_ANGLES = _hue_angles()


def _wrap(a: np.ndarray) -> np.ndarray:
    return (a + math.pi) % (2.0 * math.pi) - math.pi


def _curve(x: np.ndarray, slope: float, pivot: float, black: float, white: float) -> np.ndarray:
    xx = np.log2(np.maximum(x, 1e-6) / 0.18) - pivot
    k = 4.0 * slope / (white - black)
    return black + (white - black) / (1.0 + np.exp(-k * xx))


def film_color_model(f: dict, lin_grid: np.ndarray) -> np.ndarray:
    """Analytical film model matching fos_dev.c fos_film_color()."""
    lin = np.asarray(lin_grid, dtype=np.float64)
    mono = f.get("mono")
    if mono:
        mix = np.array(mono, dtype=np.float64)
        luma = lin @ mix
        v = _curve(luma, f["contrast"][0], f["pivot"][0], f["black"][0], f["white"][0])
        return np.repeat(v[..., None], 3, axis=-1)

    sat = float(f.get("sat", 1.0))
    y = (lin @ LUMA)[..., None]
    adj = np.maximum(y + (lin - y) * sat, 0.0)
    out = np.empty_like(adj)
    for c in range(3):
        out[..., c] = _curve(adj[..., c], f["contrast"][c], f["pivot"][c], f["black"][c], f["white"][c])

    hues = f.get("hues") or []
    if hues:
        y2 = out @ LUMA
        cb = (out[..., 2] - y2) / 1.8556
        cr = (out[..., 0] - y2) / 1.5748
        h = np.arctan2(cr, cb)
        c = np.sqrt(cb * cb + cr * cr)
        gate = np.minimum(1.0, c / 0.04)
        dh = np.zeros_like(h)
        cm = np.ones_like(c)
        sigma = 35.0 * math.pi / 180.0
        for h_from, h_to, amt, ch_mult in hues[:4]:
            i_from = HUE_NAMES.index(h_from)
            i_to = HUE_NAMES.index(h_to)
            hs = _ANGLES[i_from]
            d = _wrap(h - hs) / sigma
            w = np.exp(-0.5 * d * d) * gate
            if i_from != i_to:
                dh += w * amt * _wrap(_ANGLES[i_to] - hs)
            cm *= 1.0 + w * (ch_mult - 1.0)
        h += dh
        c *= cm
        cb = c * np.cos(h)
        cr = c * np.sin(h)
        r = y2 + 1.5748 * cr
        b = y2 + 1.8556 * cb
        g = (y2 - LUMA[0] * r - LUMA[2] * b) / LUMA[1]
        out = np.stack([r, g, b], axis=-1)
    return np.clip(out, 0.0, 1.0)


def build_from_mfilm(mfilm_src: Path, fetch_luts: bool) -> None:
    ml_films = mfilm_src / "ml-dev" / "films"
    ml_tools = mfilm_src / "ml-dev" / "filmos" / "tools"
    sys.path.insert(0, str(ml_films))
    sys.path.insert(0, str(ml_tools))

    import films as mf_films
    import filmluts as mf_luts
    import genfilms as mf_gen
    import lut as mf_lut
    import spektra as mf_spektra
    import catalog as mf_cat

    # Ensure Film-Luts .cube files are present and SHA-256 verified
    luts_dir = mf_lut.LUT_DIR / mf_luts.DIR
    if not luts_dir.is_dir() or len(mf_luts.fetched(luts_dir)) < len(mf_luts.wanted()):
        if not fetch_luts:
            sys.exit(f"Missing Film-Luts in {luts_dir}. Re-run without --no-fetch or run {ml_films / 'getluts.py'}")
        subprocess.run([sys.executable, str(ml_films / "getluts.py")], check=True)

    changed = mf_luts.not_pinned(mf_luts.fetched(luts_dir))
    if changed:
        sys.exit("Film-Luts SHA-256 mismatch:\n  " + "\n  ".join(changed))

    spektra_bad = mf_spektra.problems()
    if spektra_bad:
        sys.exit("spektrafilm table mismatch:\n  " + "\n  ".join(spektra_bad))

    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    LUTS_OUT.mkdir(parents=True, exist_ok=True)
    for old in LUTS_OUT.glob("LOOK*.LUT"):
        old.unlink()

    built_keys = mf_gen.builtin_keys()
    shelf_keys = built_keys + [k for k in mf_films.FILMS if k not in built_keys]
    assert len(shelf_keys) == 68, f"Expected 68 stocks, got {len(shelf_keys)}"

    # Cineon 33x33x33 grid (red changes fastest, matching M-Film LOOKnn.LUT)
    g = np.arange(GRID, dtype=np.float32) / (GRID - 1)
    b_g, g_g, r_g = np.meshgrid(g, g, g, indexing="ij")
    lin_grid = mf_lut.decode(np.stack([r_g, g_g, b_g], axis=-1).reshape(-1, 3), "cineon")

    # Descriptions for the 8 built-in stocks from fos_film.c
    builtin_meta = {
        "portra400":     ("KODAK", "Portra 400", "C-41", "Soft warm skin, gentle highlights", "COLOUR"),
        "cinestill800t": ("CINESTILL", "800T", "C-41", "Tungsten cine film, night goes blue", "CINE"),
        "ektar100":      ("KODAK", "Ektar 100", "C-41", "Punchy colour, ultra fine grain", "COLOUR"),
        "gold200":       ("KODAK", "Gold 200", "C-41", "Golden hour, all day long", "COLOUR"),
        "superia400":    ("FUJIFILM", "Superia 400", "C-41", "Green shadows, everyday snaps", "COLOUR"),
        "velvia50":      ("FUJICHROME", "Velvia 50", "E-6", "Vivid slide film, hard contrast", "SLIDE"),
        "hp5":           ("ILFORD", "HP5 Plus", "B&W", "Classic B&W, forgiving latitude", "B&W"),
        "trix400":       ("KODAK", "Tri-X 400", "B&W", "Gritty contrast, street classic", "B&W"),
    }
    group_map = {"neg": "COLOUR", "slide": "SLIDE", "xpro": "SLIDE", "bw": "B&W", "cine": "CINE"}

    catalog_entries = []
    for idx, key in enumerate(shelf_keys):
        f = mf_films.FILMS[key]
        look_bytes = mf_gen.look_bytes(f)
        lhash = mf_gen.look_hash(key, look_bytes)
        header = b"FOL1" + struct.pack("<I", lhash)

        # Resolve color table source using exact M-Film precedence:
        # 1. spektrafilm (9 stocks) -> 2. Film-Luts .cube (53 stocks) -> 3. analytical look model (6 stocks)
        cube_path = mf_lut.find(key) if idx >= len(built_keys) else None
        if key in mf_spektra.KEYS:
            rgb_bytes = mf_spektra.body(key)
            source = "spektrafilm"
        elif cube_path is not None:
            table = mf_lut.load(str(cube_path), f.get("lut_space") if cube_path.name.split(".")[0] != key else None)
            rgb = np.clip(table.apply(lin_grid), 0.0, 1.0)
            rgb_bytes = (rgb * 255.0 + 0.5).astype(np.uint8).tobytes()
            source = "lut"
        else:
            rgb = film_color_model(f, lin_grid)
            rgb_bytes = (rgb * 255.0 + 0.5).astype(np.uint8).tobytes()
            source = "look"

        assert len(rgb_bytes) == (GRID ** 3) * 3
        lut_rel = f"luts/LOOK{idx:02d}.LUT"
        (ASSETS_DIR / lut_rel).write_bytes(header + rgb_bytes)

        kind = f["kind"]
        if key in builtin_meta:
            brand, name, process, desc, group = builtin_meta[key]
            badge_raw = BUILTIN_BADGES[key]
        else:
            brand, name = f["name"].split(" ", 1)
            brand = brand.upper()
            process = {"neg": "C-41", "slide": "E-6", "xpro": "X-PRO", "bw": "B&W", "cine": "C-41"}[kind]
            if key.startswith("kodachrome"):
                process = "K-14"
            elif key in ("xp2", "bw400cn"):
                process = "C-41"
            desc = mf_cat.DESC[key]
            group = group_map[kind]
            badge_raw = mf_cat.LABELS[key]

        state = "own" if key in mf_films.OWN else "impression" if key in mf_films.IMPRESSION else "style"
        mono_mix = list(f["mono"]) if f.get("mono") else [0.0, 0.0, 0.0]
        hal_tint = list(f.get("hal_tint", (1.0, 0.28, 0.06)))

        catalog_entries.append({
            "index": idx,
            "key": key,
            "brand": brand,
            "name": name,
            "fullName": f["name"],
            "process": process,
            "kind": kind,
            "group": group,
            "desc": desc,
            "boxIso": int(f["iso"]),
            "balanceKelvin": int(f.get("balance", 5500)),
            "slide": bool(f.get("slide", False)),
            "ev": float(f.get("ev", 0.0)),
            "halation": float(f.get("halation", 0.0)),
            "halThr": float(f.get("hal_thr", 0.75)),
            "halTint": [float(x) for x in hal_tint],
            "grain": float(f.get("grain", 0.0)),
            "grainSize": float(f.get("grain_size", 1.0)),
            "mono": bool(f.get("mono")),
            "monoMix": [float(x) for x in mono_mix],
            "source": source,
            "state": state,
            "lookHash": lhash,
            "lutFile": lut_rel,
            "badge": {
                "bg": ramp_hex(*badge_raw["bg"]),
                "band": ramp_hex(*badge_raw["band"]),
                "accent": ramp_hex(*badge_raw["accent"]),
                "text": ramp_hex(*badge_raw["text"]),
                "num": ramp_hex(*badge_raw["num"]),
                "numText": badge_raw["num_s"],
            },
        })

    catalog_payload = {
        "version": 1,
        "gridSize": GRID,
        "count": len(catalog_entries),
        "stocks": catalog_entries,
    }
    (ASSETS_DIR / "catalog.json").write_text(json.dumps(catalog_payload, indent=2), encoding="utf-8")

    # Copy CC BY-SA 4.0 and third-party license notices alongside LUT assets
    shutil.copyfile(mfilm_src / "THIRD_PARTY.md", ASSETS_DIR / "THIRD_PARTY.md")
    shutil.copyfile(ml_films / "spektra" / "SPEKTRAFILM_LICENSE.txt", ASSETS_DIR / "SPEKTRAFILM_LICENSE.txt")
    shutil.copyfile(ml_films / "spektra" / "CHANGELOG.txt", ASSETS_DIR / "SPEKTRAFILM_CHANGELOG.txt")

    print(f"Generated {len(catalog_entries)} film stocks into {ASSETS_DIR}")


def verify_assets() -> None:
    cat_path = ASSETS_DIR / "catalog.json"
    if not cat_path.is_file():
        sys.exit(f"Missing {cat_path}")
    data = json.loads(cat_path.read_text(encoding="utf-8"))
    stocks = data.get("stocks", [])
    if len(stocks) != 70:
        sys.exit(f"Expected 70 stocks in catalog.json, found {len(stocks)}")

    seen_keys = set()
    sources = {}
    for i, s in enumerate(stocks):
        if s["index"] != i:
            sys.exit(f"Index mismatch at {i}: {s}")
        if s["key"] in seen_keys:
            sys.exit(f"Duplicate stock key: {s['key']}")
        seen_keys.add(s["key"])
        lut_path = ASSETS_DIR / s["lutFile"]
        if not lut_path.is_file():
            sys.exit(f"Missing LUT file {lut_path}")
        raw = lut_path.read_bytes()
        if len(raw) != LUT_SIZE_BYTES or raw[:4] != b"FOL1":
            sys.exit(f"Invalid FOL1 LUT {lut_path}: {len(raw)} bytes")
        lhash = struct.unpack_from("<I", raw, 4)[0]
        if lhash != s["lookHash"]:
            sys.exit(f"Hash mismatch for {s['key']}: {lhash} != {s['lookHash']}")
        sources[s["source"]] = sources.get(s["source"], 0) + 1

    for doc in ("THIRD_PARTY.md", "SPEKTRAFILM_LICENSE.txt", "SPEKTRAFILM_CHANGELOG.txt"):
        if not (ASSETS_DIR / doc).is_file():
            sys.exit(f"Missing license/notice asset {doc}")

    print(f"Verified 70 film stocks & LOOK00..LOOK69 LUTs: {sources}")


def main() -> None:
    ap = argparse.ArgumentParser(description="Generate & verify 70-stock Android film assets.")
    ap.add_argument("--mfilm-src", type=Path, help="Path to mfilm-canon-film-simulation checkout")
    ap.add_argument("--no-fetch", action="store_true", help="Do not download Film-Luts if missing")
    ap.add_argument("--verify", action="store_true", help="Verify generated catalog.json and LOOKnn.LUT assets")
    a = ap.parse_args()

    if a.mfilm_src:
        build_from_mfilm(a.mfilm_src.resolve(), fetch_luts=not a.no_fetch)
    if a.verify or not a.mfilm_src:
        verify_assets()


if __name__ == "__main__":
    main()
