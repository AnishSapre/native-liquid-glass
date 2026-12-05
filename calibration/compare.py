#!/usr/bin/env python3
"""Compare an Android screenshot of the calibration canvas against an iOS one.

Both screenshots are cropped to the canvas (found from its four magenta corner markers) and
resampled to the same pixels-per-dp, so devices of any size and density line up. The error
is measured only where there is glass (each shape's box, a little enlarged to take in the
rim and shadow), per shape and per scene, as the mean absolute difference in 0..255 units.

    python3 compare.py ios.png android.png [--diff out/diff.png] [--json]
"""
import argparse
import json
import os
import sys

import numpy as np
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
SCALE = 3  # pixels per dp after resampling
SHAPE_PAD_DP = 6  # around each shape: rim, shadow, antialiasing (shapes are 12dp+ apart)


def load_layout():
    with open(os.path.join(HERE, "layout.json")) as f:
        return json.load(f)


def to_srgb(img):
    """RGB in sRGB. Simulator screenshots usually carry a Display P3 profile and Android ones
    are sRGB; comparing raw values would read the gamut difference as a colour error."""
    icc = img.info.get("icc_profile")
    img = img.convert("RGB")
    if icc:
        from io import BytesIO

        from PIL import ImageCms

        src = ImageCms.ImageCmsProfile(BytesIO(icc))
        img = ImageCms.profileToProfile(img, src, ImageCms.createProfile("sRGB"), outputMode="RGB")
    return img


def find_markers(rgb):
    """Centres (x, y) of the four magenta markers: top-left, top-right, bottom-left, bottom-right.

    Each marker is taken as the magenta pixels closest to its corner of the screen. The scenes
    contain near-magenta colours too (the spectrum), but always inside the canvas, so they are
    never the outermost magenta in any direction.
    """
    r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
    mask = (r > 225) & (g < 40) & (b > 225)
    ys, xs = np.nonzero(mask)
    if len(xs) < 16:
        raise ValueError("no magenta markers found: is the Calibrate tab on screen?")
    xs = xs.astype(np.float64)
    ys = ys.astype(np.float64)
    reach = max(rgb.shape[:2]) * 0.02  # a marker is ~10dp; this is comfortably more
    out = []
    for key in (xs + ys, -xs + ys, xs - ys, -xs - ys):  # tl, tr, bl, br: minimise
        i = int(np.argmin(key))
        near = (np.abs(xs - xs[i]) < reach) & (np.abs(ys - ys[i]) < reach)
        out.append((xs[near].mean(), ys[near].mean()))
    return out


def canvas_image(path, layout):
    """The canvas region of a screenshot, resampled to SCALE px per dp (float32 RGB 0..255)."""
    img = to_srgb(Image.open(path))
    rgb = np.asarray(img, dtype=np.float32)
    m = find_markers(rgb)
    W, H = layout["canvas"]["width"], layout["canvas"]["height"]
    half = layout["markerSize"] / 2
    # Marker centres sit at (half, half) and (W - half, H - half) in dp: solve px = a + s * dp
    # per axis from the averaged left/right and top/bottom pairs.
    x_left, x_right = (m[0][0] + m[2][0]) / 2, (m[1][0] + m[3][0]) / 2
    y_top, y_bottom = (m[0][1] + m[1][1]) / 2, (m[2][1] + m[3][1]) / 2
    sx = (x_right - x_left) / (W - 2 * half)
    sy = (y_bottom - y_top) / (H - 2 * half)
    x0, y0 = x_left - half * sx, y_top - half * sy
    box = (x0, y0, x0 + W * sx, y0 + H * sy)
    out = img.resize((W * SCALE, H * SCALE), Image.LANCZOS, box=box)
    return np.asarray(out, dtype=np.float32), (sx + sy) / 2


def regions(layout):
    """(scene, shape, weight, y0, y1, x0, x1) in resampled pixels, for every glass shape."""
    pad = SHAPE_PAD_DP
    for cell in layout["cells"]:
        for shape in layout["shapes"]:
            x0 = cell["left"] + shape["left"] - pad
            y0 = cell["top"] + shape["top"] - pad
            x1 = x0 + shape["width"] + 2 * pad
            y1 = y0 + shape["height"] + 2 * pad
            yield cell["scene"], shape["name"], cell.get("weight", 1.0), int(y0 * SCALE), int(y1 * SCALE), int(x0 * SCALE), int(x1 * SCALE)


def compare(ios_path, android_path, layout=None):
    """{'score': weighted mean error, 'scenes': {scene: {shape: err, 'mean': err}}, ...}."""
    layout = layout or load_layout()
    a, a_density = canvas_image(ios_path, layout)
    b, b_density = canvas_image(android_path, layout)
    diff = np.abs(a - b).mean(axis=2)
    scenes = {}
    total = weights = 0.0
    for scene, shape, weight, y0, y1, x0, x1 in regions(layout):
        err = float(diff[y0:y1, x0:x1].mean())
        scenes.setdefault(scene, {})[shape] = round(err, 2)
        total += err * weight
        weights += weight
    for s in scenes.values():
        s["mean"] = round(sum(v for k, v in s.items()) / len(s), 2)
    return {
        "score": round(total / weights, 3),
        "scenes": scenes,
        "density": {"ios": round(a_density, 2), "android": round(b_density, 2)},
        "_diff": diff,
        "_ios": a,
        "_android": b,
    }


def save_diff(result, path):
    """iOS | Android | difference (amplified), side by side."""
    d = np.clip(result["_diff"] * 4, 0, 255)
    heat = np.stack([d, d * 0.35, 255 - d], axis=2) * (d[..., None] > 2) + (d[..., None] <= 2) * 255
    strip = np.concatenate([result["_ios"], result["_android"], heat], axis=1)
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    Image.fromarray(strip.clip(0, 255).astype(np.uint8)).save(path)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("ios")
    p.add_argument("android")
    p.add_argument("--diff", help="write iOS | Android | difference to this PNG")
    p.add_argument("--json", action="store_true", help="print JSON instead of a table")
    args = p.parse_args()
    try:
        r = compare(args.ios, args.android)
    except ValueError as e:
        sys.exit(f"compare: {e}")
    if args.diff:
        save_diff(r, args.diff)
    public = {k: v for k, v in r.items() if not k.startswith("_")}
    if args.json:
        print(json.dumps(public, indent=2))
        return
    shapes = [s["name"] for s in load_layout()["shapes"]]
    print(f"{'scene':<10}" + "".join(f"{s:>10}" for s in shapes) + f"{'mean':>10}")
    for scene, errs in r["scenes"].items():
        print(f"{scene:<10}" + "".join(f"{errs[s]:>10.2f}" for s in shapes) + f"{errs['mean']:>10.2f}")
    print(f"\nscore {r['score']} (mean abs difference over glass, 0..255; lower is closer)")


if __name__ == "__main__":
    main()
