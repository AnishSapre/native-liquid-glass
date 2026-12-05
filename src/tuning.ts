import NativeLiquidGlassTuning from './NativeLiquidGlassTuning'

/**
 * The Android glass engine's tuning values. Lengths are in dp. Every value is optional in
 * `setGlassTuning`; see `GlassTuning.kt` for what each one does.
 */
export type GlassTuning = {
  refraction: number
  bevel: number
  refractionCap: number
  bevelCap: number
  lensShape: number
  edgeBlur: number
  chroma: number
  rimWidth: number
  ambient: number
  ambientMix: number
  ambientMixDark: number
  gain: number
  darkLift: number
  darkGain: number
  darkCurve: number
  darkSaturation: number
  saturation: number
  lift: number
  edgeDarken: number
  innerShadow: number
  highlightLight: number
  highlightDark: number
  backLight: number
  glow: number
  touchLight: number
  touchSpread: number
  touchRim: number
  frostLight: number
  frostDark: number
  clearFrostLight: number
  clearFrostDark: number
  shadowLight: number
  shadowDark: number
  shadowBlur: number
  shadowOffset: number
  blur: number
  cornerExtent: number
  cornerExponent: number
  adaptive: number
  adaptiveLow: number
  adaptiveHigh: number
  lightX: number
  lightY: number
  motionLight: number
  /** 1 = efficient glass (see `setGlassQuality`), 0 = full. */
  efficient: number
}

/**
 * Changes how the Android glass looks, live, for every glass view in the app. Meant for
 * matching the glass to iOS (see `calibration/` in the repo); ship the values you settle on
 * by calling this once at startup. Does nothing on iOS, where the glass is Apple's.
 */
export function setGlassTuning(values: Partial<GlassTuning>): void {
  NativeLiquidGlassTuning?.setTuning(values)
}

/** Back to the built-in values (Android). */
export function resetGlassTuning(): void {
  NativeLiquidGlassTuning?.resetTuning()
}

/** The current values (Android), or null where there is no tuning (iOS). */
export function getGlassTuning(): GlassTuning | null {
  return (NativeLiquidGlassTuning?.getTuning() as GlassTuning | undefined) ?? null
}

/**
 * How much the Android glass does:
 *
 * - `'full'` (the default): everything, including the light the glass spreads from bright
 *   content under it and the highlight that follows the phone's tilt.
 * - `'efficient'`: the same lens, colour and rim, without those two. It reads what is behind
 *   the glass once per frame instead of twice, which takes roughly a third off the cost of
 *   every frame, and it stops redrawing while the phone is only being held.
 *
 * Applies to every glass view in the app, live. Does nothing on iOS, where the glass is
 * Apple's and is drawn by the system.
 */
export type GlassQuality = 'full' | 'efficient'

export function setGlassQuality(quality: GlassQuality): void {
  NativeLiquidGlassTuning?.setTuning({ efficient: quality === 'efficient' ? 1 : 0 })
}

/** The current quality (Android), or null where it does not apply (iOS). */
export function getGlassQuality(): GlassQuality | null {
  const t = getGlassTuning()
  return t ? (t.efficient >= 0.5 ? 'efficient' : 'full') : null
}
