package com.nativeliquidglass

import android.os.Handler
import android.os.Looper

/**
 * Every number that shapes the glass, in one place, so it can be tuned against iOS screenshots
 * at runtime (from JS: `setGlassTuning`) instead of by editing the shader and rebuilding.
 *
 * Lengths are in dp; the renderers convert them. Changing a value redraws all live glass.
 */
object GlassTuning {
  /** How far the backdrop bends inward at the rim. */
  @JvmStatic var refractionDp = 10f
  /** Width of the curved band at the edge; the middle is flat and undistorted. */
  @JvmStatic var bevelDp = 14f
  /**
   * Limits on the bend and the band for small shapes, as fractions of the shape's half short
   * side, and the band's profile (2 = circular, steep at the edge; lower bulges further in).
   */
  @JvmStatic var refractionCap = 0.45f
  @JvmStatic var bevelCap = 0.6f
  @JvmStatic var lensShape = 2f
  /** Blur at the rim, fading to none where the edge band meets the flat middle. */
  @JvmStatic var edgeBlurDp = 0f
  /** Red / blue split at the rim, as a fraction of the refraction. */
  @JvmStatic var chroma = 0.12f
  /** Width of the specular rim line. */
  @JvmStatic var rimWidthDp = 2.5f
  /** How far around the shape the surrounding colour is sampled from. */
  @JvmStatic var ambientDp = 12f
  /** How much of the surrounding average replaces the per-pixel backdrop (0..1). */
  @JvmStatic var ambientMix = 0.3f
  /** Colour boost after the lift (1 = none). */
  @JvmStatic var saturation = 1.5f
  /** Lift of the darks in light glass (0 = none). */
  @JvmStatic var lift = 0.22f
  /** Strength of the thin darker line right at the edge. */
  @JvmStatic var edgeDarken = 0.22f
  /** Inner shadow over the bevel on the side away from the light (the glass's thickness). */
  @JvmStatic var innerShadow = 0.12f
  /** Brightness of the rim highlight in light / dark glass. */
  @JvmStatic var highlightLight = 1f
  @JvmStatic var highlightDark = 0.75f
  /** Strength of the dimmer highlight on the side away from the light. */
  @JvmStatic var backLight = 0.55f

  /**
   * Light from a finger on interactive glass: glow strength, how far it spreads (x the
   * shape's short side) and how much it lights up the rim near the finger.
   */
  @JvmStatic var touchLight = 0.22f
  @JvmStatic var touchSpread = 0.9f
  @JvmStatic var touchRim = 0.6f

  /** Frost (haze towards white / black) for regular and clear glass. */
  @JvmStatic var frostLight = 0.04f
  @JvmStatic var frostDark = 0.18f
  @JvmStatic var clearFrostLight = 0.02f
  @JvmStatic var clearFrostDark = 0.08f

  /** The soft shadow under the glass: opacity in light / dark mode, blur and drop. */
  @JvmStatic var shadowLight = 0.063f
  @JvmStatic var shadowDark = 0.275f
  @JvmStatic var shadowBlurDp = 8f
  @JvmStatic var shadowOffsetDp = 2f

  /**
   * Blur of the shared backdrop under regular glass. Below [SHARP_BELOW] the glass samples the
   * full-resolution backdrop with no blur at all (clear, like iOS) instead of the shared
   * half-resolution blurred copy.
   */
  @JvmStatic var blurDp = 1f
  const val SHARP_BELOW = 0.5f

  /** Whether regular glass samples the sharp, full-resolution backdrop. */
  @JvmStatic
  val sharp: Boolean
    get() = blurDp < SHARP_BELOW

  /**
   * Continuous ("squircle") corners like UIKit's. The curve starts [cornerExtent] x radius from
   * the corner and is a superellipse of exponent [cornerExponent] (2 = a plain circular arc).
   * Shapes that are (nearly) capsules blend back to circular ends, as iOS draws them.
   */
  @JvmStatic var cornerExtent = 1.528f
  @JvmStatic var cornerExponent = 3.2f

  /**
   * Glass with a `system` colour scheme turns light or dark from the brightness of what's
   * behind it, as iOS regular glass does. 0 turns that off; the band is the backdrop
   * luminance over which it crosses from dark to light.
   *
   * Off by default: the controls drawn on the glass pick their label and icon colours from
   * the colour scheme (GlassRenderer.isDark), and can't yet follow what the shader decides,
   * so dark glass would get dark icons.
   */
  @JvmStatic var adaptive = 0f
  @JvmStatic var adaptiveLow = 0.35f
  @JvmStatic var adaptiveHigh = 0.6f

  /** Direction the light comes from (screen space, pointing towards the light). */
  @JvmStatic var lightX = -0.53f
  @JvmStatic var lightY = -0.85f
  /** Tilting the phone swings the light, like iOS 26 highlights. 0 turns it off. */
  @JvmStatic var motionLight = 1f

  /** Bumped on every change, so caches keyed on the tuning know to refresh. */
  @Volatile
  @JvmStatic
  var version = 0
    private set

  private val defaults: Map<String, Float> = snapshot()

  /** All values by name (dp lengths keep their dp names). */
  @JvmStatic
  fun snapshot(): Map<String, Float> =
      linkedMapOf(
          "refraction" to refractionDp,
          "bevel" to bevelDp,
          "refractionCap" to refractionCap,
          "bevelCap" to bevelCap,
          "lensShape" to lensShape,
          "edgeBlur" to edgeBlurDp,
          "chroma" to chroma,
          "rimWidth" to rimWidthDp,
          "ambient" to ambientDp,
          "ambientMix" to ambientMix,
          "saturation" to saturation,
          "lift" to lift,
          "edgeDarken" to edgeDarken,
          "innerShadow" to innerShadow,
          "highlightLight" to highlightLight,
          "highlightDark" to highlightDark,
          "backLight" to backLight,
          "touchLight" to touchLight,
          "touchSpread" to touchSpread,
          "touchRim" to touchRim,
          "frostLight" to frostLight,
          "frostDark" to frostDark,
          "clearFrostLight" to clearFrostLight,
          "clearFrostDark" to clearFrostDark,
          "shadowLight" to shadowLight,
          "shadowDark" to shadowDark,
          "shadowBlur" to shadowBlurDp,
          "shadowOffset" to shadowOffsetDp,
          "blur" to blurDp,
          "cornerExtent" to cornerExtent,
          "cornerExponent" to cornerExponent,
          "adaptive" to adaptive,
          "adaptiveLow" to adaptiveLow,
          "adaptiveHigh" to adaptiveHigh,
          "lightX" to lightX,
          "lightY" to lightY,
          "motionLight" to motionLight,
      )

  /** Sets the named values (unknown names are ignored) and redraws. */
  @JvmStatic
  fun apply(values: Map<String, Float>) {
    for ((k, v) in values) set(k, v)
    changed()
  }

  @JvmStatic
  fun reset() {
    apply(defaults)
  }

  private fun set(name: String, v: Float) {
    if (v.isNaN() || v.isInfinite()) return
    when (name) {
      "refraction" -> refractionDp = v.coerceAtLeast(0f)
      "bevel" -> bevelDp = v.coerceAtLeast(1f)
      "refractionCap" -> refractionCap = v.coerceIn(0f, 2f)
      "bevelCap" -> bevelCap = v.coerceIn(0.1f, 1f)
      "lensShape" -> lensShape = v.coerceIn(0.5f, 4f)
      "edgeBlur" -> edgeBlurDp = v.coerceIn(0f, 30f)
      "chroma" -> chroma = v
      "rimWidth" -> rimWidthDp = v.coerceAtLeast(0.1f)
      "ambient" -> ambientDp = v.coerceAtLeast(0f)
      "ambientMix" -> ambientMix = v.coerceIn(0f, 1f)
      "saturation" -> saturation = v.coerceAtLeast(0f)
      "lift" -> lift = v.coerceIn(0f, 1f)
      "edgeDarken" -> edgeDarken = v.coerceIn(0f, 1f)
      "innerShadow" -> innerShadow = v.coerceIn(0f, 1f)
      "highlightLight" -> highlightLight = v.coerceAtLeast(0f)
      "highlightDark" -> highlightDark = v.coerceAtLeast(0f)
      "backLight" -> backLight = v.coerceAtLeast(0f)
      "touchLight" -> touchLight = v.coerceIn(0f, 1f)
      "touchSpread" -> touchSpread = v.coerceIn(0.1f, 4f)
      "touchRim" -> touchRim = v.coerceIn(0f, 2f)
      "frostLight" -> frostLight = v.coerceIn(0f, 1f)
      "frostDark" -> frostDark = v.coerceIn(0f, 1f)
      "clearFrostLight" -> clearFrostLight = v.coerceIn(0f, 1f)
      "clearFrostDark" -> clearFrostDark = v.coerceIn(0f, 1f)
      "shadowLight" -> shadowLight = v.coerceIn(0f, 1f)
      "shadowDark" -> shadowDark = v.coerceIn(0f, 1f)
      "shadowBlur" -> shadowBlurDp = v.coerceIn(0f, 40f)
      "shadowOffset" -> shadowOffsetDp = v.coerceIn(-20f, 20f)
      "blur" -> blurDp = v.coerceAtLeast(0f)
      "cornerExtent" -> cornerExtent = v.coerceIn(1f, 2f)
      "cornerExponent" -> cornerExponent = v.coerceIn(2f, 8f)
      "adaptive" -> adaptive = v.coerceIn(0f, 1f)
      "adaptiveLow" -> adaptiveLow = v.coerceIn(0f, 1f)
      "adaptiveHigh" -> adaptiveHigh = v.coerceIn(0f, 1f)
      "lightX" -> lightX = v
      "lightY" -> lightY = v
      "motionLight" -> motionLight = v.coerceIn(0f, 2f)
    }
  }

  private val main = Handler(Looper.getMainLooper())

  private fun changed() {
    version++
    main.post {
      if (android.os.Build.VERSION.SDK_INT >= 31) BackdropCapture.invalidateAll()
    }
  }
}
