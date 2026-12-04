#!/usr/bin/env python3
"""Screenshot the calibration canvas.

    python3 capture.py android out/android-light.png [--dark] [--tuning '{"lift": 0.2}']
    python3 capture.py ios out/ios-light.png

Android: opens the canvas with a deep link (and applies tuning, if given) on the one device
adb sees, waits for it to settle and takes a screenshot.

iOS: takes a screenshot of the booted simulator. Open the example's Calibrate tab first (and
switch to dark mode with the back arrow on the first tab when capturing dark).
"""
import argparse
import json
import os
import subprocess
import sys
import time
import urllib.parse

PACKAGE = "com.liquidglassexample"


def open_canvas(dark=None, tuning=None):
    """Opens (or updates) the canvas on the Android device."""
    q = {}
    if dark is not None:
        q["dark"] = "1" if dark else "0"
    if tuning:
        q["tuning"] = json.dumps(tuning, separators=(",", ":"))
    url = "liquidglass://calibrate" + ("?" + urllib.parse.urlencode(q, quote_via=urllib.parse.quote) if q else "")
    # adb shell joins its arguments into one remote command line: single-quote the URL so the
    # device shell doesn't split it at '&'.
    subprocess.run(
        ["adb", "shell", f"am start -W -a android.intent.action.VIEW -d '{url}' {PACKAGE}"],
        check=True,
        capture_output=True,
    )


def screenshot_android(path):
    png = subprocess.run(["adb", "exec-out", "screencap", "-p"], check=True, capture_output=True).stdout
    _write(path, png)


def screenshot_ios(path):
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    subprocess.run(["xcrun", "simctl", "io", "booted", "screenshot", "--type=png", path], check=True, capture_output=True)


def _write(path, data):
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)


def capture_android(path, dark=None, tuning=None, settle=1.2):
    open_canvas(dark, tuning)
    time.sleep(settle)
    screenshot_android(path)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("platform", choices=["android", "ios"])
    p.add_argument("out")
    p.add_argument("--dark", action="store_true")
    p.add_argument("--tuning", help="JSON object of glass tuning values (Android)")
    p.add_argument("--settle", type=float, default=1.2, help="seconds to wait before the screenshot")
    args = p.parse_args()
    if args.platform == "ios":
        screenshot_ios(args.out)
    else:
        tuning = json.loads(args.tuning) if args.tuning else None
        try:
            capture_android(args.out, args.dark, tuning, args.settle)
        except subprocess.CalledProcessError as e:
            sys.exit(f"capture: {' '.join(e.cmd)} failed: {e.stderr.decode(errors='replace').strip()}")
    print(args.out)


if __name__ == "__main__":
    main()
