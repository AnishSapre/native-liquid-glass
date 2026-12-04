package com.nativeliquidglass

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * UIKit-style continuous corners as a Path, matching the shader's `cornerShape` / `sdShape`:
 * each corner is a superellipse quadrant that starts `cornerExtent` x radius from the corner,
 * and near-capsules blend back to circular ends. Used where the glass is drawn without the
 * shader (shadow, older Android) so every tier has the same outline.
 */
internal object ContinuousCorners {
  private const val STEPS = 12

  fun addTo(path: Path, left: Float, top: Float, right: Float, bottom: Float, radius: Float) {
    val w = right - left
    val h = bottom - top
    if (w <= 0f || h <= 0f) return
    val minHalf = min(w, h) / 2f
    val r = radius.coerceIn(0f, minHalf)
    if (r <= 0f) {
      path.addRect(left, top, right, bottom, Path.Direction.CW)
      return
    }
    val cap = smoothstep(0.75f, 1f, r / minHalf)
    val ext = min(lerp(r * GlassTuning.cornerExtent, r, cap), minHalf)
    val n = lerp(GlassTuning.cornerExponent, 2f, cap)
    val e = 2f / n

    // Corner centres, clockwise from top-left, and the quadrant each one draws.
    val cx = floatArrayOf(left + ext, right - ext, right - ext, left + ext)
    val cy = floatArrayOf(top + ext, top + ext, bottom - ext, bottom - ext)
    val sx = floatArrayOf(-1f, 1f, 1f, -1f)
    val sy = floatArrayOf(-1f, -1f, 1f, 1f)
    for (c in 0 until 4) {
      for (i in 0..STEPS) {
        // th = 0 is the point on the vertical side, pi/2 the one on the horizontal side.
        // Top-left and bottom-right go vertical -> horizontal, the other two the other way
        // round, so the outline runs clockwise.
        val a = (i.toFloat() / STEPS) * (PI.toFloat() / 2f)
        val th = if (c % 2 == 0) a else PI.toFloat() / 2f - a
        val px = cx[c] + sx[c] * ext * abs(cos(th)).pow(e)
        val py = cy[c] + sy[c] * ext * abs(sin(th)).pow(e)
        if (c == 0 && i == 0) path.moveTo(px, py) else path.lineTo(px, py)
      }
    }
    path.close()
  }

  private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

  private fun smoothstep(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
  }
}
