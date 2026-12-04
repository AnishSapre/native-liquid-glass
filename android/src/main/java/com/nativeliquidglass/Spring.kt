package com.nativeliquidglass

import android.view.Choreographer
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A damped spring driven by Choreographer, for the iOS-style "squishy" responses (press
 * grow, slider thumb lift, tab lens slide). Semi-implicit Euler with fixed sub-steps, so
 * it stays stable for stiff springs and long frames.
 */
class Spring(
    var stiffness: Float = 420f,
    var dampingRatio: Float = 0.72f,
    private val onUpdate: (Float) -> Unit,
) : Choreographer.FrameCallback {
  var value = 0f
    private set
  var velocity = 0f
    private set
  var target = 0f
    private set

  private var running = false
  private var lastFrameNanos = 0L

  fun animateTo(target: Float, initialVelocity: Float? = null) {
    this.target = target
    if (initialVelocity != null) velocity = initialVelocity
    if (!running) {
      running = true
      lastFrameNanos = 0L
      Choreographer.getInstance().postFrameCallback(this)
    }
  }

  fun snapTo(value: Float) {
    stop()
    this.value = value
    target = value
    velocity = 0f
    onUpdate(value)
  }

  fun stop() {
    if (running) {
      running = false
      Choreographer.getInstance().removeFrameCallback(this)
    }
  }

  override fun doFrame(frameTimeNanos: Long) {
    if (!running) return
    val dt =
        if (lastFrameNanos == 0L) 1f / 60f
        else ((frameTimeNanos - lastFrameNanos) / 1e9f).coerceIn(0f, 1f / 20f)
    lastFrameNanos = frameTimeNanos

    val omega = sqrt(stiffness)
    val steps = 4
    val h = dt / steps
    repeat(steps) {
      val accel = -stiffness * (value - target) - 2f * dampingRatio * omega * velocity
      velocity += accel * h
      value += velocity * h
    }

    if (abs(value - target) < 0.0005f && abs(velocity) < 0.005f) {
      value = target
      velocity = 0f
      running = false
      onUpdate(value)
      return
    }
    onUpdate(value)
    Choreographer.getInstance().postFrameCallback(this)
  }
}
