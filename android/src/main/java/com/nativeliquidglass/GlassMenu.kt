package com.nativeliquidglass

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.facebook.react.bridge.ReactContext
import kotlin.math.max
import kotlin.math.min

/**
 * The iOS 26 glass menu: a glass popover that springs out of its button, with the item's
 * icon on the trailing side and destructive items in red. Press-drag-release selects, like
 * iOS.
 *
 * It is an overlay inside the app's own window (not a popup window), so its glass samples
 * the live screen like every other glass view: content that is still scrolling keeps moving
 * behind it.
 */
object GlassMenu {
  data class Item(val id: String, val title: String, val systemImage: String?, val destructive: Boolean)

  fun show(anchor: View, items: List<Item>, scheme: GlassRenderer.Scheme, onSelect: (String) -> Unit) {
    if (items.isEmpty() || !anchor.isAttachedToWindow) return
    val decor = anchor.rootView as? ViewGroup ?: return
    val context = anchor.context
    val d = context.resources.displayMetrics.density

    // Full-window layer that holds the menu and catches taps outside it. Don't clip
    // children: the menu's soft shadow draws outside its bounds.
    val container = FrameLayout(context).apply {
      clipChildren = false
      isFocusable = true
      isFocusableInTouchMode = true
    }
    val menu = MenuView(context, items, scheme)

    // Place it under the button (or above, if there's no room), aligned to the side of the
    // window the button is on.
    val anchorLoc = IntArray(2)
    anchor.getLocationInWindow(anchorLoc)
    val decorLoc = IntArray(2)
    decor.getLocationInWindow(decorLoc)
    val ax = anchorLoc[0] - decorLoc[0]
    val ay = anchorLoc[1] - decorLoc[1]
    val screenW = decor.width
    val screenH = decor.height
    val menuW = menu.preferredWidth(min(screenW - (32 * d).toInt(), (280 * d).toInt()))
    val menuH = menu.preferredHeight()
    val gap = (8 * d).toInt()
    val margin = (12 * d).toInt()
    val rightSide = ax + anchor.width / 2 > screenW / 2
    var x = if (rightSide) ax + anchor.width - menuW else ax
    x = x.coerceIn(margin, max(margin, screenW - menuW - margin))
    val below = ay + anchor.height + gap + menuH < screenH - margin
    var y = if (below) ay + anchor.height + gap else ay - gap - menuH
    y = y.coerceIn(margin, max(margin, screenH - menuH - margin))

    val lp = FrameLayout.LayoutParams(menuW, menuH)
    lp.gravity = Gravity.TOP or Gravity.START
    lp.leftMargin = x
    lp.topMargin = y
    container.addView(menu, lp)

    var closing = false
    var backCallback: Any? = null
    var backPressed: OnBackPressedCallback? = null
    fun close(selected: String?) {
      if (closing) return
      closing = true
      backPressed?.remove()
      if (Build.VERSION.SDK_INT >= 33) {
        (backCallback as? OnBackInvokedCallback)?.let { container.findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }
      }
      menu.animateOut { decor.removeView(container) }
      if (selected != null) onSelect(selected)
    }
    menu.onSelect = { close(it) }
    @SuppressLint("ClickableViewAccessibility")
    container.setOnTouchListener { _, ev ->
      if (ev.actionMasked == MotionEvent.ACTION_DOWN) close(null)
      true
    }
    // Back closes the menu: predictive back on Android 13+, the Back key before that.
    container.setOnKeyListener { _, keyCode, event ->
      if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
        close(null)
        true
      } else keyCode == KeyEvent.KEYCODE_BACK
    }

    // Grow out of the corner nearest the button.
    menu.pivotX = if (rightSide) menuW.toFloat() else 0f
    menu.pivotY = if (below) 0f else menuH.toFloat()
    decor.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    container.requestFocus()
    // Back closes the menu. React Native (and any AndroidX activity) routes back through
    // OnBackPressedDispatcher, where the newest callback wins; otherwise use the window's
    // dispatcher on Android 13+, or the Back key listener above.
    val activity = context.findActivity()
    if (activity is ComponentActivity) {
      backPressed = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() = close(null)
      }.also { activity.onBackPressedDispatcher.addCallback(it) }
    } else if (Build.VERSION.SDK_INT >= 33) {
      val cb = OnBackInvokedCallback { close(null) }
      container.findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb)
      backCallback = cb
    }
    anchor.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    menu.animateIn()
  }

  private fun Context.findActivity(): Activity? {
    (this as? ReactContext)?.currentActivity?.let { return it }
    var c: Context? = this
    while (c is ContextWrapper) {
      if (c is Activity) return c
      c = c.baseContext
    }
    return null
  }

  @SuppressLint("ViewConstructor")
  private class MenuView(context: Context, private val items: List<Item>, scheme: GlassRenderer.Scheme) :
      View(context), GlassHost {
    override val glassRenderer = GlassRenderer(this).apply {
      cornerRadius = 26f * context.resources.displayMetrics.density
      this.scheme = scheme
      // iOS menus are much more frosted than buttons, so text stays legible over anything.
      blurDpOverride = 24f
      frostOverride = if (isDark) 0.5f else 0.55f
    }
    var onSelect: ((String) -> Unit)? = null

    private val d = context.resources.displayMetrics.density
    private val rowH = 46f * d
    private val padV = 8f * d
    private val padH = 18f * d
    private val iconSize = 22f * d
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      textSize = 17f * context.resources.displayMetrics.scaledDensity
      typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 400, false) else Typeface.DEFAULT
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var highlighted = -1

    private val appear = Spring(stiffness = 380f, dampingRatio = 0.78f) { v ->
      scaleX = 0.35f + 0.65f * v
      scaleY = 0.35f + 0.65f * v
      alpha = v.coerceIn(0f, 1f)
    }
    private var afterOut: (() -> Unit)? = null

    init {
      importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
      contentDescription = items.joinToString(", ") { it.title }
    }

    fun preferredWidth(maxW: Int): Int {
      val text = items.maxOf { textPaint.measureText(it.title) }
      val icon = if (items.any { Symbols.has(it.systemImage) }) iconSize + 14f * d else 0f
      return min(maxW, max((200 * d).toInt(), (padH * 2 + text + icon).toInt() + 1))
    }

    fun preferredHeight(): Int = (padV * 2 + rowH * items.size).toInt()

    fun animateIn() {
      appear.snapTo(0f)
      appear.animateTo(1f)
    }

    fun animateOut(done: () -> Unit) {
      afterOut = done
      val out = Spring(stiffness = 600f, dampingRatio = 1f) { v ->
        scaleX = 0.6f + 0.4f * v
        scaleY = 0.6f + 0.4f * v
        alpha = v
        if (v <= 0.02f) {
          afterOut?.invoke()
          afterOut = null
        }
      }
      out.snapTo(alpha)
      out.animateTo(0f)
    }

    override fun onAttachedToWindow() {
      super.onAttachedToWindow()
      glassRenderer.attach()
    }

    override fun onDetachedFromWindow() {
      glassRenderer.detach()
      super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
      val w = width.toFloat()
      glassRenderer.draw(canvas, w, height.toFloat())
      val dark = glassRenderer.isDark
      val label = if (dark) Color.WHITE else Color.argb(255, 28, 28, 30)
      val red = if (dark) Color.rgb(255, 69, 58) else Color.rgb(255, 59, 48)
      items.forEachIndexed { i, item ->
        val top = padV + i * rowH
        if (i == highlighted) {
          highlightPaint.color = if (dark) Color.argb(46, 255, 255, 255) else Color.argb(26, 0, 0, 0)
          val inset = 6f * d
          canvas.drawRoundRect(inset, top, w - inset, top + rowH, 14f * d, 14f * d, highlightPaint)
        }
        val color = if (item.destructive) red else label
        textPaint.color = color
        val iconW = if (Symbols.has(item.systemImage)) iconSize + 14f * d else 0f
        val text = TextUtils.ellipsize(item.title, textPaint, w - padH * 2 - iconW, TextUtils.TruncateAt.END).toString()
        val baseline = top + rowH / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, padH, baseline, textPaint)
        item.systemImage?.let {
          iconPaint.color = color
          Symbols.draw(canvas, it, w - padH - iconSize / 2f, top + rowH / 2f, iconSize, iconPaint)
        }
        if (i < items.size - 1 && i != highlighted && i + 1 != highlighted) {
          highlightPaint.color = if (dark) Color.argb(30, 255, 255, 255) else Color.argb(22, 0, 0, 0)
          canvas.drawRect(padH, top + rowH - 0.5f * d, w - padH, top + rowH, highlightPaint)
        }
      }
    }

    private fun rowAt(y: Float): Int {
      val i = ((y - padV) / rowH).toInt()
      return if (y >= padV && i in items.indices) i else -1
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
          val row = if (event.x in 0f..width.toFloat()) rowAt(event.y) else -1
          if (row != highlighted) {
            if (row >= 0 && event.actionMasked == MotionEvent.ACTION_MOVE) {
              performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            highlighted = row
            invalidate()
          }
        }
        MotionEvent.ACTION_UP -> {
          val row = highlighted
          highlighted = -1
          invalidate()
          if (row >= 0) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED)
            onSelect?.invoke(items[row].id)
          }
        }
        MotionEvent.ACTION_CANCEL -> {
          highlighted = -1
          invalidate()
        }
      }
      return true
    }
  }
}
