package com.nativeliquidglass

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.view.animation.LinearInterpolator

/**
 * The iOS activity indicator: 8 rounded spokes whose brightness steps around the circle.
 * Drawn by its host; call [start] / [stop] with the host's visibility.
 */
class ActivitySpinner(private val host: View) {
  private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeCap = Paint.Cap.ROUND
  }
  private var phase = 0
  private val animator =
      ValueAnimator.ofInt(0, SPOKES).apply {
        duration = 800
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
          val p = it.animatedValue as Int
          if (p != phase) {
            phase = p
            host.invalidate()
          }
        }
      }

  fun start() {
    if (!animator.isStarted) animator.start()
  }

  fun stop() {
    animator.cancel()
  }

  fun draw(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
    paint.strokeWidth = size * 0.11f
    val inner = size * 0.24f
    val outer = size * 0.46f
    for (i in 0 until SPOKES) {
      val age = (phase - i + SPOKES) % SPOKES
      val a = 1f - age / SPOKES.toFloat() * 0.75f
      paint.color = Color.argb((Color.alpha(color) * a).toInt(), Color.red(color), Color.green(color), Color.blue(color))
      val save = canvas.save()
      canvas.rotate(i * 360f / SPOKES, cx, cy)
      canvas.drawLine(cx, cy - inner, cx, cy - outer, paint)
      canvas.restoreToCount(save)
    }
  }

  private companion object {
    const val SPOKES = 8
  }
}
