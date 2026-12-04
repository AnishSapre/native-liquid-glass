package com.nativeliquidglass

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View

/**
 * The iOS 26 "solid at rest, glass while touched" capsule: the slider thumb, the selected
 * segment of a segmented control. At rest it is an opaque pill ([restColor]) with a soft
 * shadow; while [setActive] it springs larger and turns into clear liquid glass that
 * magnifies what is under it.
 */
@SuppressLint("ViewConstructor")
open class MorphingPill(context: Context) : View(context), GlassHost {
  override val glassRenderer =
      GlassRenderer(this).apply {
        shadow = false
        visible = false
      }

  /** Fill at rest (fades out as the pill turns to glass). */
  var restColor = Color.WHITE
    set(v) { field = v; invalidate() }

  /** Soft shadow under the solid pill at rest. */
  var restShadow = true

  /** How much larger the pill gets while active (0.3 = 30%). */
  var grow = 0.3f

  /** Draws on top of the pill (e.g. the selected segment's label), inside its scale. */
  var contentDrawer: ((canvas: Canvas, w: Float, h: Float, active: Float) -> Unit)? = null

  /** 0 at rest, 1 fully glass. */
  var active = 0f
    private set

  private val d = resources.displayMetrics.density
  private val spring = Spring(stiffness = 520f, dampingRatio = 0.72f) { v -> applyActive(v) }
  private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
  private val shadow =
      Paint(Paint.ANTI_ALIAS_FLAG).apply { maskFilter = BlurMaskFilter(6f * resources.displayMetrics.density, BlurMaskFilter.Blur.NORMAL) }
  private val rect = RectF()

  fun setActive(on: Boolean) = spring.animateTo(if (on) 1f else 0f)

  fun snapActive(on: Boolean) = spring.snapTo(if (on) 1f else 0f)

  private fun applyActive(v: Float) {
    active = v
    glassRenderer.scale = 1f + grow * v
    glassRenderer.zoom = 1f + 0.22f * v
    glassRenderer.visible = v > 0.01f
    invalidate()
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    glassRenderer.attach()
  }

  override fun onDetachedFromWindow() {
    glassRenderer.detach()
    spring.stop()
    super.onDetachedFromWindow()
  }

  override fun onDraw(canvas: Canvas) {
    val w = width.toFloat()
    val h = height.toFloat()
    if (w <= 0f || h <= 0f) return
    val s = 1f + grow * active
    val r = glassRenderer.radiusFor(w, h)
    val rest = 1f - active.coerceIn(0f, 1f)

    // Soft shadow under the solid pill (fades with it).
    if (rest > 0f && restShadow) {
      val save = canvas.save()
      canvas.scale(s, s, w / 2f, h / 2f)
      shadow.color = Color.argb((38 * rest).toInt(), 0, 0, 0)
      rect.set(0f, 2f * d, w, h + 2f * d)
      canvas.drawRoundRect(rect, r, r, shadow)
      canvas.restoreToCount(save)
    }

    glassRenderer.draw(canvas, w, h)

    val save = canvas.save()
    canvas.scale(s, s, w / 2f, h / 2f)
    if (rest > 0f) {
      fill.color = IosColors.fade(restColor, rest)
      rect.set(0f, 0f, w, h)
      canvas.drawRoundRect(rect, r, r, fill)
    }
    contentDrawer?.invoke(canvas, w, h, active)
    canvas.restoreToCount(save)
  }
}
