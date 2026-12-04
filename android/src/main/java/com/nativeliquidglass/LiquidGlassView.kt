package com.nativeliquidglass

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import com.facebook.react.views.view.ReactViewGroup

/**
 * <GlassView>: a React Native view whose background is liquid glass. Children draw on top.
 * With `interactive`, it responds to touch like iOS interactive glass: it grows slightly,
 * magnifies what's behind it and lights up under the finger.
 */
class LiquidGlassView(context: Context) : ReactViewGroup(context), GlassHost {
  override val glassRenderer = GlassRenderer(this)

  var interactive = false

  private val press =
      Spring(stiffness = 520f, dampingRatio = 0.62f) { v ->
        glassRenderer.scale = 1f + 0.06f * v
        glassRenderer.zoom = 1f + 0.05f * v
        glassRenderer.setTouch(glassRenderer.touchX, glassRenderer.touchY, v.coerceIn(0f, 1f))
        invalidate()
      }

  init {
    setWillNotDraw(false)
    clipChildren = false
  }

  override fun onAttachedToWindow() {
    super.onAttachedToWindow()
    glassRenderer.attach()
  }

  override fun onDetachedFromWindow() {
    glassRenderer.detach()
    press.stop()
    super.onDetachedFromWindow()
  }

  override fun dispatchDraw(canvas: Canvas) {
    glassRenderer.draw(canvas, width.toFloat(), height.toFloat())
    val s = glassRenderer.scale
    if (s != 1f) {
      val save = canvas.save()
      canvas.scale(s, s, width / 2f, height / 2f)
      super.dispatchDraw(canvas)
      canvas.restoreToCount(save)
    } else {
      super.dispatchDraw(canvas)
    }
  }

  override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
    if (interactive) {
      when (ev.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          glassRenderer.touchX = ev.x
          glassRenderer.touchY = ev.y
          press.animateTo(1f)
        }
        MotionEvent.ACTION_MOVE -> {
          glassRenderer.touchX = ev.x
          glassRenderer.touchY = ev.y
          invalidate()
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> press.animateTo(0f)
      }
    }
    return super.dispatchTouchEvent(ev)
  }
}
