#!/usr/bin/env python3
"""Screenshot the calibration canvas.

    python3 capture.py android out/android-light.png [--dark] [--tuning '{"lift": 0.2}']
    python3 capture.py ios out/ios-light.png [--dark] [--device <udid or name>]

Android: opens the canvas with a deep link (and applies tuning, if given) on the one device
adb sees, waits for it to settle and takes a screenshot.

iOS: with --device, a real iPhone (USB or Wi-Fi, paired with Xcode): relaunches the example
with the deep link and takes the screenshot with `xcrun devicectl` (Xcode 26+). Without it,
the booted simulator, also opened with the deep link.
"""
import argparse
import json
import os
import subprocess
import sys
import time
import urllib.parse

PACKAGE = "com.liquidglassexample"
# The example's bundle id when built for a device with your own team (see the README).
IOS_BUNDLE = os.environ.get("LIQUIDGLASS_IOS_BUNDLE", "com.anishsapre.liquidglassexample")
SIM_BUNDLE = "org.reactjs.native.example.LiquidGlassExample"


def canvas_url(dark=None, tuning=None, page=None, glass=True):
    q = {}
    if page:
        q["page"] = page
    if not glass:
        q["glass"] = "0"
    if dark is not None:
        q["dark"] = "1" if dark else "0"
    if tuning:
        q["tuning"] = json.dumps(tuning, separators=(",", ":"))
    return "liquidglass://calibrate" + ("?" + urllib.parse.urlencode(q, quote_via=urllib.parse.quote) if q else "")


def open_canvas(dark=None, tuning=None, page=None, glass=True):
    """Opens (or updates) the canvas on the Android device."""
    url = canvas_url(dark, tuning, page, glass)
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


def capture_ios(path, dark=None, device=None, settle=6.0, page=None, glass=True):
    """Opens the canvas on an iPhone (device) or the booted simulator and screenshots it."""
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    url = canvas_url(dark, None, page, glass)
    if device:
        launch = ["xcrun", "devicectl", "device", "process", "launch", "--device", device,
                  "--terminate-existing", "--payload-url", url, IOS_BUNDLE]
        # A relaunch right after the old process exits sometimes loses track of the new one.
        if subprocess.run(launch, capture_output=True).returncode != 0:
            time.sleep(2)
            subprocess.run(launch, check=True, capture_output=True)
        time.sleep(settle)
        subprocess.run(
            ["xcrun", "devicectl", "device", "capture", "screenshot", "--device", device, "--destination", os.path.abspath(path)],
            check=True, capture_output=True,
        )
    else:
        subprocess.run(["xcrun", "simctl", "openurl", "booted", url], check=True, capture_output=True)
        time.sleep(settle)
        subprocess.run(["xcrun", "simctl", "io", "booted", "screenshot", "--type=png", path], check=True, capture_output=True)


def _write(path, data):
    os.makedirs(os.path.dirname(os.path.abspath(path)), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)


def capture_android(path, dark=None, tuning=None, settle=1.2, page=None, glass=True):
    # Keep the screen on between captures (a long fit outlasts the screen timeout).
    subprocess.run(["adb", "shell", "input keyevent KEYCODE_WAKEUP"], capture_output=True)
    open_canvas(dark, tuning, page, glass)
    time.sleep(settle)
    screenshot_android(path)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("platform", choices=["android", "ios"])
    p.add_argument("out")
    p.add_argument("--dark", action="store_true")
    p.add_argument("--tuning", help="JSON object of glass tuning values (Android)")
    p.add_argument("--device", help="iOS: a real iPhone's UDID or name (default: the booted simulator)")
    p.add_argument("--page", choices=list("abcdefgh"), help="probe page (default: a, the scenes)")
    p.add_argument("--no-glass", action="store_true", help="the bare backdrops, without the glass")
    p.add_argument("--settle", type=float, help="seconds to wait before the screenshot")
    args = p.parse_args()
    try:
        if args.platform == "ios":
            capture_ios(args.out, args.dark, args.device, args.settle or 6.0, args.page, not args.no_glass)
            print(args.out)
            return
    except subprocess.CalledProcessError as e:
        sys.exit(f"capture: {' '.join(e.cmd)} failed: {e.stderr.decode(errors='replace').strip()}")
    else:
        tuning = json.loads(args.tuning) if args.tuning else None
        try:
            capture_android(args.out, args.dark, tuning, args.settle or 1.2, args.page, not args.no_glass)
        except subprocess.CalledProcessError as e:
            sys.exit(f"capture: {' '.join(e.cmd)} failed: {e.stderr.decode(errors='replace').strip()}")
    print(args.out)


if __name__ == "__main__":
    main()
