# native-liquid-glass

[![npm](https://img.shields.io/npm/v/native-liquid-glass.svg)](https://www.npmjs.com/package/native-liquid-glass) [![license](https://img.shields.io/npm/l/native-liquid-glass.svg)](https://github.com/AnishSapre/native-liquid-glass/blob/main/LICENSE)

**npm:** [native-liquid-glass](https://www.npmjs.com/package/native-liquid-glass) · **GitHub:** [AnishSapre/native-liquid-glass](https://github.com/AnishSapre/native-liquid-glass)

iOS 26 **liquid glass** for React Native's New Architecture, on both platforms:

- **iOS:** Apple's own glass (`UIGlassEffect` in a `UIVisualEffectView`). Before iOS 26, a
  system material blur.
- **Android:** a hand-built glass engine that copies it: a live backdrop blur, refraction
  and chromatic dispersion at the rim, continuous ("squircle") corners, a specular rim that
  follows the phone's tilt, and a press response. It is tuned against iOS screenshots (see
  [Calibration](#calibration)).

It is also the Android engine behind [native-glass-button](https://github.com/AnishSapre/native-glass-button),
[native-slider](https://github.com/AnishSapre/native-slider),
[native-segmented-control](https://github.com/AnishSapre/native-segmented-control) and
[native-tab-bar](https://github.com/AnishSapre/native-tab-bar).

## Requirements

- React Native 0.76+ with the **New Architecture** (Fabric). There is no old-architecture
  (Paper) implementation.
- **Android:** the full glass needs Android 13+ (API 33, for AGSL shaders). Android 12 gets
  the live blur without refraction, older versions a frosted fill. `glassTier` tells you which.
- **iOS:** liquid glass needs iOS 26+ (built with the iOS 26 SDK or later).

## Install

```sh
npm install native-liquid-glass
cd ios && pod install
```

Then rebuild the app (a Metro reload is not enough for new native code).

## Usage

```tsx
import { GlassView } from 'native-liquid-glass'

<GlassView cornerRadius={24} interactive style={{ padding: 16 }}>
  <Text>On glass</Text>
</GlassView>
```

| Prop | Type | |
|---|---|---|
| `cornerRadius` | `number` | In dp. Leave unset for a capsule |
| `variant` | `'regular' \| 'clear'` | `clear` barely blurs. Default `regular` |
| `tintColor` | colour | Mixed into the glass; its alpha is how strongly |
| `colorScheme` | `'light' \| 'dark' \| 'system'` | Default `system` |
| `interactive` | `boolean` | Grows, magnifies and lights up under the finger while touched |
| `shadow` | `boolean` | The soft shadow under the glass (Android). Default `true` |
| ...`ViewProps` | | Everything a `View` takes |

Also exported: `glassTier` (`'system' | 'material' | 'full' | 'blur' | 'frosted' | 'none'`),
`isAvailable`, `hasNativeLiquidGlass`, and the tuning functions below.

## Calibration

The Android glass can't be Apple's (that is closed and lives in Apple's frameworks), so it
is matched to it by measurement. Every number that shapes it is a tuning value you can change
live from JS:

```ts
import { setGlassTuning, getGlassTuning, resetGlassTuning } from 'native-liquid-glass'

setGlassTuning({ saturation: 1.4, lift: 0.18, cornerExponent: 3.4 })
```

The `calibration/` folder fits those values automatically. The example app's **Calibrate**
tab draws the same fixed scenes (stripes, a colour spectrum, a checkerboard, text, colour
blobs, a dark gradient) under a capsule, a circle and a rounded rect, at the same size in dp
on both platforms:

```sh
cd calibration
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt

# iOS reference: open the Calibrate tab in the simulator, then
.venv/bin/python capture.py ios out/ios-light.png

# How far Android is from it, per scene and shape, plus a side-by-side diff image
.venv/bin/python capture.py android out/android-light.png
.venv/bin/python compare.py out/ios-light.png out/android-light.png --diff out/diff-light.png

# Fit the values on the connected Android device (a few minutes)
.venv/bin/python fit.py out/ios-light.png --dark-ref out/ios-dark.png
```

`fit.py` writes the best values to `out/best-tuning.json`. Ship them with `setGlassTuning`
at startup, or fold them into the defaults in `GlassTuning.kt`.

Two things can only be approximated: the blur (iOS blurs in its compositor, Android with a
`RenderEffect`), and when iOS glass flips between light and dark over changing content.
Adaptive light/dark is in the engine (`adaptive`), but off by default, because the controls
drawn on the glass can't yet follow it with their label colours.

## How it works

- **iOS:** a Fabric component wraps a `UIVisualEffectView` with `UIGlassEffect`; children
  go in its `contentView`, so the glass treats them as its content.
- **Android:** Android has no backdrop sampling, so the engine records the window's view tree
  (minus the glass) into a `RenderNode` once per frame, blurs it once at half resolution, and
  shades every glass shape in the window in one AGSL pass. The shader does the refraction,
  dispersion, colour, rim light and touch light; `GlassTuning.kt` holds its numbers.

## License

MIT © Anish Sapre. The Android icons are Material Symbols by Google (Apache 2.0); see NOTICE.
