#!/usr/bin/env python3
"""Fit the Android glass to iOS: adjusts tuning values on the connected Android device until
its calibration canvas matches an iOS reference screenshot as closely as it can.

    python3 fit.py out/ios-light.png [--dark-ref out/ios-dark.png] [--params lift,saturation]

It is a coordinate descent: for each value in turn, try a step up and a step down, keep
whichever lowers the error, and halve the steps once a full pass finds nothing better. Each
try is one deep link and one screenshot (about 1.5 s), so a full fit takes a few minutes.
The best values so far are written to out/best-tuning.json after every improvement; ship
them with setGlassTuning(...) at app startup, or fold them into GlassTuning.kt's defaults.
"""
import argparse
import json
import os
import sys
import time

from capture import capture_android
from compare import compare, load_layout, save_diff

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")

# Values worth fitting, with starting step sizes. Corner shape first: it changes every edge.
STEPS = {
    "cornerExponent": 0.4,
    "cornerExtent": 0.1,
    "refraction": 3.0,
    "refractionCap": 0.1,
    "bevel": 3.0,
    "bevelCap": 0.08,
    "lensShape": 0.3,
    "edgeBlur": 1.0,
    "chroma": 0.03,
    "ambient": 3.0,
    "ambientMix": 0.1,
    "ambientMixDark": 0.1,
    "saturation": 0.15,
    "lift": 0.03,
    "gain": 0.04,
    "darkLift": 0.03,
    "darkGain": 0.05,
    "darkCurve": 0.2,
    "darkSaturation": 0.1,
    "frostLight": 0.03,
    "frostDark": 0.05,
    "rimWidth": 0.3,
    "edgeDarken": 0.1,
    "highlightLight": 0.2,
    "highlightDark": 0.2,
    "backLight": 0.15,
    "glow": 0.3,
    "blur": 0.75,
    "shadowLight": 0.01,
    "shadowDark": 0.01,
    "shadowBlur": 1.0,
    "shadowOffset": 1.0,
}
# Values that only matter in dark mode are skipped without a dark reference.
DARK_ONLY = {"frostDark", "highlightDark", "shadowDark", "ambientMixDark", "darkLift", "darkGain", "darkCurve", "darkSaturation"}


class Fitter:
    def __init__(self, refs, layout, settle):
        self.refs = refs  # [(dark, ios_path)]
        self.layout = layout
        self.settle = settle
        self.tries = 0

    def score(self, tuning):
        # The device keeps values between tries, so always send the full set: a rejected
        # trial must not linger. The light stays still (motionLight 0) for repeatable shots.
        full = {**defaults(), **tuning, "motionLight": 0}
        total = 0.0
        for dark, ref in self.refs:
            shot = os.path.join(OUT, f"fit-android-{'dark' if dark else 'light'}.png")
            for attempt in range(3):
                capture_android(shot, dark, full, self.settle)
                try:
                    total += compare(ref, shot, self.layout)["score"]
                    break
                except ValueError:
                    # Something covered the canvas (a notification, the screen dimming): retry.
                    if attempt == 2:
                        raise
                    time.sleep(2)
        self.tries += 1
        return total / len(self.refs)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("light_ref", help="iOS screenshot of the canvas in light mode")
    p.add_argument("--dark-ref", help="iOS screenshot of the canvas in dark mode")
    p.add_argument("--params", help="comma-separated subset of: " + ", ".join(STEPS))
    p.add_argument("--start", help="JSON file of starting values (default: the app's current ones)")
    p.add_argument("--rounds", type=int, default=4, help="times the steps are halved before stopping")
    p.add_argument("--settle", type=float, default=1.2)
    args = p.parse_args()

    names = args.params.split(",") if args.params else list(STEPS)
    unknown = [n for n in names if n not in STEPS]
    if unknown:
        sys.exit(f"fit: unknown values: {', '.join(unknown)}")
    if not args.dark_ref:
        names = [n for n in names if n not in DARK_ONLY]

    refs = [(False, args.light_ref)] + ([(True, args.dark_ref)] if args.dark_ref else [])
    fitter = Fitter(refs, load_layout(), args.settle)
    os.makedirs(OUT, exist_ok=True)

    tuning = {}
    if args.start:
        with open(args.start) as f:
            tuning = json.load(f)
    best = fitter.score(tuning)
    print(f"start: {best:.3f}")
    steps = {n: STEPS[n] for n in names}
    started = time.time()

    for round_no in range(args.rounds + 1):
        improved = False
        for n in names:
            for sign in (1, -1):
                current = tuning.get(n)
                if current is None:
                    current = defaults().get(n)
                    if current is None:
                        continue
                trial = {**tuning, n: round(current + sign * steps[n], 4)}
                s = fitter.score(trial)
                if s < best - 0.01:
                    best, tuning, improved = s, trial, True
                    print(f"  {n} -> {trial[n]}: {best:.3f}")
                    save(tuning, best)
                    break
        if not improved:
            if round_no == args.rounds:
                break
            steps = {n: v / 2 for n, v in steps.items()}
            print(f"round {round_no + 1}: halving steps")

    save(tuning, best)
    # Leave the device showing the best fit, and save its comparison.
    for dark, ref in refs:
        shot = os.path.join(OUT, f"best-android-{'dark' if dark else 'light'}.png")
        capture_android(shot, dark, {**defaults(), **tuning, "motionLight": 0}, args.settle)
        save_diff(compare(ref, shot, fitter.layout), os.path.join(OUT, f"best-diff-{'dark' if dark else 'light'}.png"))
    print(f"\nbest {best:.3f} after {fitter.tries} tries in {time.time() - started:.0f}s")
    print(json.dumps(tuning, indent=2))
    print(f"saved to {os.path.join(OUT, 'best-tuning.json')}")


_defaults = None


def defaults():
    """GlassTuning.kt's built-in values (parsed from the source, so they never drift)."""
    global _defaults
    if _defaults is None:
        import re

        src = open(os.path.join(HERE, "..", "android", "src", "main", "java", "com", "nativeliquidglass", "GlassTuning.kt")).read()
        fields = dict(re.findall(r"var (\w+) = (-?[\d.]+)f", src))
        names = dict(re.findall(r'"(\w+)" to (\w+),', src))
        _defaults = {k: float(fields[v]) for k, v in names.items() if v in fields}
    return _defaults


def save(tuning, score):
    with open(os.path.join(OUT, "best-tuning.json"), "w") as f:
        json.dump(tuning, f, indent=2)
    with open(os.path.join(OUT, "best-score.txt"), "w") as f:
        f.write(f"{score:.3f}\n")


if __name__ == "__main__":
    main()
