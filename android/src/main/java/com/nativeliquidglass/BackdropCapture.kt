package com.nativeliquidglass

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import androidx.annotation.RequiresApi
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.util.WeakHashMap

/** A view that draws glass. The backdrop capture leaves these (and their subtrees) out. */
interface GlassHost {
  val glassRenderer: GlassRenderer
}

/**
 * Records everything under the glass of one window into a RenderNode, once per frame
 * (Android 12+).
 *
 * Android has no backdrop sampling, so this walks the view tree itself just before each
 * draw: views that contain no glass are drawn whole (which mostly re-uses their cached
 * display lists, so it is cheap), and the ancestors of glass views are walked into so the
 * glass views themselves can be skipped. That keeps the glass from ever sampling its own
 * output, which would be a render loop.
 *
 * Glass views draw this node by reference, so when content behind them changes the glass
 * updates without being invalidated. They are only invalidated when they move relative to
 * the backdrop (scrolling, animation), which can't loop.
 */
@RequiresApi(31)
internal class BackdropCapture private constructor(val root: View) :
    ViewTreeObserver.OnPreDrawListener {

  /**
   * The sharp backdrop. When glass outside the sheet samples it directly (clear glass, or
   * Android 12), it is rendered once into its own offscreen layer so those views share one
   * texture instead of each replaying the screen's drawing commands. When only the sheet
   * needs it, it is drawn straight into the (half-resolution) blurred layer instead.
   */
  val node = RenderNode("liquid-glass-backdrop")
  private var sharpLayer = false
  /**
   * The backdrop blurred once per frame at half resolution, shared by every regular-glass
   * view (so N glass views cost one blur, not N). Drawn at [BLUR_DOWNSCALE] of screen size.
   */
  val blurredNode = RenderNode("liquid-glass-backdrop-blurred")
  private val density = root.resources.displayMetrics.density

  /** All live regular glass in one shader pass (Android 13+). */
  val sheet: GlassSheet? = if (android.os.Build.VERSION.SDK_INT >= 33) GlassSheet(density) else null
  private val clients = LinkedHashSet<GlassRenderer>()
  private val ancestors = HashSet<View>()
  private var observer: ViewTreeObserver? = null

  fun add(client: GlassRenderer) {
    clients.add(client)
    if (observer == null) {
      observer = root.viewTreeObserver.also { it.addOnPreDrawListener(this) }
      watchLifecycle()
    }
    record()
  }

  // --- motion light: only while this window's activity is started --------------------------

  private var lifecycle: Lifecycle? = null
  private val lifecycleObserver = LifecycleEventObserver { _, event ->
    when (event) {
      Lifecycle.Event.ON_START -> MotionLight.start(this, root)
      Lifecycle.Event.ON_STOP -> MotionLight.stop(this)
      else -> Unit
    }
  }

  private fun watchLifecycle() {
    var ctx: Context? = root.context
    while (ctx != null && ctx !is LifecycleOwner) ctx = (ctx as? ContextWrapper)?.baseContext
    // Adding the observer replays ON_START if the activity is already started.
    lifecycle = (ctx as? LifecycleOwner)?.lifecycle?.also { it.addObserver(lifecycleObserver) }
  }

  private fun unwatchLifecycle() {
    lifecycle?.removeObserver(lifecycleObserver)
    lifecycle = null
    MotionLight.stop(this)
  }

  fun remove(client: GlassRenderer) {
    clients.remove(client)
    if (clients.isEmpty()) {
      observer?.let { if (it.isAlive) it.removeOnPreDrawListener(this) }
      if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnPreDrawListener(this)
      observer = null
      unwatchLifecycle()
      node.discardDisplayList()
      captures.remove(root)
    }
  }

  override fun onPreDraw(): Boolean {
    if (recording) return true
    record()
    if (android.os.Build.VERSION.SDK_INT >= 33) sheet?.update(this, clients)
    val needSharp = clients.any { !it.usesSheet }
    if (needSharp != sharpLayer) {
      sharpLayer = needSharp
      node.setUseCompositingLayer(needSharp, null)
    }
    for (client in clients.toList()) client.onBackdropFrame()
    return true
  }

  fun record() {
    val w = root.width
    val h = root.height
    if (w <= 0 || h <= 0) return
    ancestors.clear()
    for (client in clients) {
      var p = client.host.parent
      while (p is View) {
        ancestors.add(p)
        p = p.parent
      }
    }
    node.setPosition(0, 0, w, h)
    val canvas = node.beginRecording(w, h)
    recording = true
    try {
      drawView(canvas, root)
    } finally {
      recording = false
      node.endRecording()
    }

    val bw = (w * BLUR_DOWNSCALE).toInt().coerceAtLeast(1)
    val bh = (h * BLUR_DOWNSCALE).toInt().coerceAtLeast(1)
    blurredNode.setPosition(0, 0, bw, bh)
    val bc = blurredNode.beginRecording(bw, bh)
    bc.scale(BLUR_DOWNSCALE, BLUR_DOWNSCALE)
    bc.drawRenderNode(node)
    blurredNode.endRecording()
    val radius = (GlassTuning.blurDp * density * BLUR_DOWNSCALE).coerceAtLeast(0.01f)
    if (radius != blurRadius) {
      blurRadius = radius
      blurredNode.setRenderEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP))
    }

  }

  private var blurRadius = -1f

  private fun drawView(canvas: Canvas, view: View) {
    if (view.visibility != View.VISIBLE || view.alpha <= 0f || view is GlassHost) return
    if (view !in ancestors || view !is ViewGroup) {
      if (isScroller(view)) drawIsolated(canvas, view) else drawScrolled(canvas, view)
      return
    }
    view.background?.let { bg ->
      if (bg.bounds.isEmpty) bg.setBounds(0, 0, view.width, view.height)
      bg.draw(canvas)
    }
    val save = canvas.save()
    if (clipsChildren(view)) canvas.clipRect(0, 0, view.width, view.height)
    canvas.translate(-view.scrollX.toFloat(), -view.scrollY.toFloat())
    for (i in 0 until view.childCount) {
      val index = view.getChildDrawingOrder(i)
      val child = view.getChildAt(index) ?: continue
      drawChild(canvas, child)
    }
    canvas.restoreToCount(save)
  }

  private fun drawChild(canvas: Canvas, child: View) {
    if (child.visibility != View.VISIBLE || child.alpha <= 0f) return
    val save = canvas.save()
    canvas.translate(child.left.toFloat(), child.top.toFloat())
    val m: Matrix = child.matrix
    if (!m.isIdentity) canvas.concat(m)
    if (child.alpha < 1f) {
      canvas.saveLayerAlpha(0f, 0f, child.width.toFloat(), child.height.toFloat(), (child.alpha * 255).toInt())
    }
    drawView(canvas, child)
    canvas.restoreToCount(save)
  }

  /**
   * Draws a scrolling view into a fresh RenderNode of its own size. Android 12+ overscroll
   * "stretch" is applied to whatever RenderNode the scroll view is drawn into; drawn straight
   * into the capture, it would stretch the whole backdrop (with the wrong bounds) and stay
   * stuck on it. A fresh node per frame stretches exactly like the real list and never lingers.
   */
  private fun drawIsolated(canvas: Canvas, view: View) {
    val w = view.width
    val h = view.height
    if (w <= 0 || h <= 0) return
    val node = RenderNode("liquid-glass-scroller")
    node.setPosition(0, 0, w, h)
    val c = node.beginRecording(w, h)
    try {
      drawScrolled(c, view)
    } finally {
      node.endRecording()
    }
    canvas.drawRenderNode(node)
  }

  /**
   * View.draw() doesn't apply the view's own scroll offset: Android applies it before calling
   * draw (in the parent / display-list update). Without this, a ScrollView always draws as if
   * scrolled to the top. (View.draw counter-translates its background, so that stays put.)
   */
  private fun drawScrolled(canvas: Canvas, view: View) {
    val sx = view.scrollX
    val sy = view.scrollY
    if (sx == 0 && sy == 0) {
      view.draw(canvas)
      return
    }
    val save = canvas.save()
    canvas.translate(-sx.toFloat(), -sy.toFloat())
    view.draw(canvas)
    canvas.restoreToCount(save)
  }

  private fun isScroller(view: View): Boolean =
      view is ScrollView || view is HorizontalScrollView ||
          view.javaClass.name.let { it.contains("ScrollView") || it.contains("RecyclerView") }

  private fun clipsChildren(view: ViewGroup): Boolean =
      view is ScrollView || view is HorizontalScrollView || view.clipChildren ||
          view.javaClass.name.contains("ScrollView")

  companion object {
    const val BLUR_DOWNSCALE = 0.5f

    private val captures = WeakHashMap<View, BackdropCapture>()

    /** True while a capture is drawing the tree (glass views must not draw then). */
    @JvmStatic
    var recording = false
      private set

    fun obtain(root: View): BackdropCapture = captures.getOrPut(root) { BackdropCapture(root) }

    /**
     * Redraws all live glass (after the tuning or the light changed). Glass drawn through its
     * own layer only picks up new uniforms when its host redraws, so hosts are invalidated
     * too, not just the windows.
     */
    @JvmStatic
    fun invalidateAll() {
      for (cap in captures.values.toList()) {
        cap.root.invalidate()
        for (client in cap.clients) client.host.invalidate()
      }
      MotionLight.update()
    }
  }
}
