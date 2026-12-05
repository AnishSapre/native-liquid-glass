# native-liquid-glass

[![npm](https://img.shields.io/npm/v/native-liquid-glass.svg)](https://www.npmjs.com/package/native-liquid-glass) [![license](https://img.shields.io/npm/l/native-liquid-glass.svg)](https://github.com/AnishSapre/native-liquid-glass/blob/main/LICENSE)

**npm:** [native-liquid-glass](https://www.npmjs.com/package/native-liquid-glass) · **GitHub:** [AnishSapre/native-liquid-glass](https://github.com/AnishSapre/native-liquid-glass)

iOS 26 **liquid glass** for React Native's New Architecture, on both platforms:

- **iOS:** Apple's own glass (`UIGlassEffect` in a `UIVisualEffectView`). Before iOS 26, a
  system material blur.
- **Android:** a hand-built glass engine that copies it: a clear lens that bends the backdrop
  at its rim, the lifted, more vivid colour of Apple's glass, the light it spreads from
  bright content, continuous ("squircle") corners, a specular rim that follows the phone's
  tilt, and a press response. Its numbers are measured from iOS screenshots (see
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

## Full and efficient glass (Android)

On iOS the glass is drawn by the system, outside your app. On Android the engine has to
re-read what is behind the glass and run a shader over it inside the app whenever anything
moves, so it has a real per-frame cost. There are two levels:

```ts
import { setGlassQuality } from 'native-liquid-glass'

setGlassQuality('efficient') // or 'full', the default
```

- **`full`:** everything, including the light the glass spreads from bright content under
  it and the highlight that follows the phone's tilt.
- **`efficient`:** the same lens, colour and rim, without those two. It reads the backdrop
  once per frame instead of twice and doesn't redraw while the phone is only being held.
  On a mid-range phone (Galaxy M33) it took about a third off the render work per frame
  while scrolling under a screen full of glass.

It applies to every glass view in the app and can be switched live; the example app's top
bar has a button for it. Glass that isn't moving and has nothing moving behind it costs
nothing in either mode.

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

The defaults come from measuring iOS 26 directly rather than from fitting by eye. The
Calibrate tab has probe pages (`capture.py --page b` to `h`, and `--no-glass` for the bare
backdrop) whose scenes each isolate one property:

- **The lens.** Triangle-wave backdrops read back where each glass pixel was sampled from.
  iOS bends the backdrop inward over a band about half the shape's short side deep, by up
  to almost that whole half side at the edge, so the rim shows a mirrored, squeezed copy of
  the far side. The middle is undistorted and not blurred.
- **The colour.** Light glass is `lift + gain x colour` with the colour made about 1.76x
  more vivid (black becomes mid grey, near-white clips to white). Dark glass follows a curve
  that lifts black a little and holds white down to light grey.
- **The light it spreads.** The backdrop under each shape, under a very wide blur, is mixed
  in per colour channel, but only where it brightens light glass or darkens dark glass.
  Dark content next to bright content washes out, while bright content stays crisp.
- **The rim.** A bright line about 1dp wide (strongest at the top, weaker at the bottom,
  faint at the sides), a soft glow a few dp deep, a hairline dark outline that shows at the
  sides, and a very faint shadow below.

On the calibration canvas the mean difference from iOS over the glass is about 6.6 of 255,
most of it text and fold lines landing a fraction of a dp apart.

Two things can only be approximated: iOS softens the backdrop very slightly (a fraction of
a dp, which Android leaves sharp), and when iOS glass flips between light and dark over
changing content.
Adaptive light/dark is in the engine (`adaptive`), but off by default, because the controls
drawn on the glass can't yet follow it with their label colours.

## How it works

- **iOS:** a Fabric component wraps a `UIVisualEffectView` with `UIGlassEffect`; children
  go in its `contentView`, so the glass treats them as its content.
- **Android:** Android has no backdrop sampling, so the engine records the window's view tree
  (minus the glass) into a `RenderNode` once per frame and shades every glass shape in the
  window in one AGSL pass, reading the sharp backdrop plus a small, widely blurred copy of
  what is under each shape. The shader does the refraction, colour, rim light and touch
  light; `GlassTuning.kt` holds its numbers.

## License

MIT © Anish Sapre. The Android icons are Material Symbols by Google (Apache 2.0); see NOTICE.
