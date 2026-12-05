package com.nativeliquidglass

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * Draws a piece of liquid glass for a host view. Hosts call [attach] / [detach] from their
 * window callbacks and [draw] at the start of their own drawing (content goes on top).
 *
 * Tiers, picked at draw time:
 *  - Android 13+: live backdrop, blur, and the full [GlassShader] (refraction, dispersion,
 *    specular rim, touch light).
 *  - Android 12: live backdrop and blur, with the rim highlight drawn with gradients.
 *  - Older, or a software canvas: a translucent frosted fill with the same rim highlight.
 */
class GlassRenderer(val host: View) {
  private val density = host.resources.displayMetrics.density

  enum class Variant { REGULAR, CLEAR }
  enum class Scheme { LIGHT, DARK, SYSTEM }

  /** Corner radius in px; negative means a capsule (radius = half the short side). */
  var cornerRadius = -1f
    set(v) { field = v; host.invalidate() }

  /** Colour mixed into the glass; its alpha is how strongly (0 = clear glass). */
  var tintColor = Color.TRANSPARENT
    set(v) { field = v; host.invalidate() }

  var variant = Variant.REGULAR
    set(v) { field = v; host.invalidate() }

  var scheme = Scheme.SYSTEM
    set(v) { field = v; host.invalidate() }

  /** Visual scale about the centre (press response). The backdrop stays aligned. */
  var scale = 1f
    set(v) { field = v; host.invalidate() }

  /** Lens magnification of the backdrop (1 = none). */
  var zoom = 1f
    set(v) { field = v; host.invalidate() }

  var shadow = true
    set(v) { field = v; host.invalidate() }

  /**
   * Whether the glass is drawn at all. Controls that are solid at rest and only turn into
   * glass while touched (slider thumb, segmented pill) switch it off when idle, so they cost
   * nothing in the glass pass.
   */
  var visible = true
    set(v) {
      if (field != v) {
        field = v
        host.invalidate()
      }
    }

  var touchX = 0f
  var touchY = 0f
  var touchStrength = 0f
    private set

  fun setTouch(x: Float, y: Float, strength: Float) {
    touchX = x
    touchY = y
    touchStrength = strength
    host.invalidate()
  }

  /**
   * A frozen backdrop for glass that lives in another window (menus, popovers): a screen
   * snapshot and the screen position of its top-left corner. When set, it is used instead of
   * the live capture.
   */
  var backdropSnapshot: Bitmap? = null
    set(v) { field = v; host.invalidate() }
  var snapshotScreenX = 0
  var snapshotScreenY = 0
  /** Screen pixels per snapshot pixel (snapshots are taken at reduced size). */
  var snapshotScale = 1f

  val isDark: Boolean
    get() =
        when (scheme) {
          Scheme.LIGHT -> false
          Scheme.DARK -> true
          Scheme.SYSTEM ->
              (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                  Configuration.UI_MODE_NIGHT_YES
        }

  /** Whether this device gets the full refracting shader. */
  val hasShader: Boolean
    get() = Build.VERSION.SDK_INT >= 33

  /** Overrides for heavier surfaces like menus (iOS menus blur and frost much more). */
  var blurDpOverride: Float? = null
  var frostOverride: Float? = null

  internal val blurPx: Float
    get() = (blurDpOverride ?: if (variant == Variant.CLEAR) 1f else GlassTuning.blurDp) * density

  /** Live regular glass on Android 13+ is drawn by its window's shared sheet. */
  internal val usesSheet: Boolean
    get() =
        visible && Build.VERSION.SDK_INT >= 33 && capture != null && backdropSnapshot == null &&
            variant == Variant.REGULAR && blurDpOverride == null && frostOverride == null

  internal fun frostAmount(dark: Boolean): Float =
      frostOverride ?: when {
        variant == Variant.CLEAR -> if (dark) GlassTuning.clearFrostDark else GlassTuning.clearFrostLight
        dark -> GlassTuning.frostDark
        else -> GlassTuning.frostLight
      }

  /**
   * How much the glass follows the backdrop's brightness instead of the colour scheme: only
   * regular glass that follows the system scheme, and only as much as [GlassTuning.adaptive]
   * says (off by default: the controls on top pick their colours from [isDark], which doesn't
   * know what the shader decided).
   */
  internal val adaptiveWeight: Float
    get() =
        if (scheme == Scheme.SYSTEM && variant == Variant.REGULAR && frostOverride == null) GlassTuning.adaptive
        else 0f

  internal val refractionPx: Float
    get() = GlassTuning.refractionDp * density

  private var capture: Any? = null // BackdropCapture, typed loosely to keep it off old APIs
  private var layer: Any? = null // GlassLayer
  private val lastTransform = Matrix()

  /**
   * Glass over a snapshot (in another window, like a menu) has no live capture telling it
   * each frame whether it moved, so it watches its own window. Animating scale / position
   * doesn't redraw a view's content, and the backdrop mapping is baked into that content.
   */
  private val moveWatcher =
      android.view.ViewTreeObserver.OnPreDrawListener {
        if (Build.VERSION.SDK_INT >= 31) {
          hostToScreen(frameTransform)
          if (visible && frameTransform != lastTransform) host.invalidate()
        }
        true
      }
  private var watchedObserver: android.view.ViewTreeObserver? = null

  fun attach() {
    if (Build.VERSION.SDK_INT < 31) return
    if (backdropSnapshot == null) {
      capture = BackdropCapture.obtain(host.rootView).also { it.add(this) }
    } else {
      watchedObserver = host.viewTreeObserver.also { it.addOnPreDrawListener(moveWatcher) }
    }
  }

  fun detach() {
    if (Build.VERSION.SDK_INT >= 31) (capture as? BackdropCapture)?.remove(this)
    capture = null
    watchedObserver?.let { if (it.isAlive) it.removeOnPreDrawListener(moveWatcher) }
    if (host.viewTreeObserver.isAlive) host.viewTreeObserver.removeOnPreDrawListener(moveWatcher)
    watchedObserver = null
  }

  private val frameTransform = Matrix()
  private val screenLoc = IntArray(2)

  /**
   * Called by the capture every frame, after it re-records the backdrop. If we moved against
   * the backdrop, redraw; otherwise just re-record our glass layer so it re-renders with the
   * new backdrop. (A layer with a RenderEffect only re-renders when its own display list
   * changes, and re-recording it doesn't invalidate any view, so this can't loop.)
   */
  internal fun onBackdropFrame() {
    // Hidden glass (an idle slider thumb or selection pill) never draws, so it would never
    // record where it is and would redraw the whole window on every frame, forever.
    if (Build.VERSION.SDK_INT < 31 || !visible) return
    hostToScreen(frameTransform)
    val cap = capture as? BackdropCapture
    val inSheet = Build.VERSION.SDK_INT >= 33 && cap?.sheet?.contains(this) == true
    if (frameTransform != lastTransform || inSheet != drawnFromSheet) host.invalidate()
    else if (!inSheet) (layer as? GlassLayer)?.refresh(this, cap)
  }

  private var drawnFromSheet = false
  private val sheetToHost = Matrix()
  private val sheetRootScreen = IntArray(2)

  /** Shows our part of our glass tile: one cheap textured draw. */
  @androidx.annotation.RequiresApi(33)
  private fun drawFromSheet(canvas: Canvas, cap: BackdropCapture, sheet: GlassSheet, w: Float, h: Float) {
    hostToScreen(sheetToHost)
    if (scale != 1f) sheetToHost.preScale(scale, scale, w / 2f, h / 2f)
    sheetToHost.invert(sheetToHost)
    cap.root.getLocationOnScreen(sheetRootScreen)
    val save = canvas.save()
    canvas.clipRect(-1f, -1f, w + 1f, h + 1f)
    canvas.concat(sheetToHost)
    canvas.translate(sheetRootScreen[0].toFloat(), sheetRootScreen[1].toFloat())
    sheet.nodeFor(this)?.let { canvas.drawRenderNode(it) }
    canvas.restoreToCount(save)
  }

  internal fun hostToScreen(out: Matrix) {
    out.reset()
    if (Build.VERSION.SDK_INT >= 29) {
      // Already in screen space: the window's own position is included.
      host.transformMatrixToGlobal(out)
    } else {
      host.getLocationOnScreen(screenLoc)
      out.setTranslate(screenLoc[0].toFloat(), screenLoc[1].toFloat())
    }
  }

  fun radiusFor(w: Float, h: Float): Float =
      if (cornerRadius < 0f) min(w, h) / 2f else min(cornerRadius, min(w, h) / 2f)

  /** Draws the glass filling (0, 0, w, h) of the host's canvas. */
  fun draw(canvas: Canvas, w: Float, h: Float) {
    if (!visible || w <= 0f || h <= 0f || recordingBackdrop()) return
    val save = canvas.save()
    if (scale != 1f) canvas.scale(scale, scale, w / 2f, h / 2f)
    val r = radiusFor(w, h)
    if (shadow) drawShadow(canvas, w, h, r)

    var drewGlass = false
    if (Build.VERSION.SDK_INT >= 31 && canvas.isHardwareAccelerated) {
      val snapshot = backdropSnapshot
      val cap = capture as? BackdropCapture
      val sheet = if (Build.VERSION.SDK_INT >= 33) cap?.sheet else null
      if (cap != null && sheet != null && this in sheet) {
        hostToScreen(lastTransform)
        drawFromSheet(canvas, cap, sheet, w, h)
        drawnFromSheet = true
        drewGlass = true
      } else if (snapshot != null || cap != null) {
        val glassLayer = (layer as? GlassLayer) ?: GlassLayer().also { layer = it }
        hostToScreen(lastTransform)
        glassLayer.draw(canvas, this, cap, w, h, r)
        drawnFromSheet = false
        drewGlass = true
      }
    }
    if (!drewGlass) drawFallback(canvas, w, h, r)
    canvas.restoreToCount(save)
  }

  private fun recordingBackdrop(): Boolean =
      Build.VERSION.SDK_INT >= 31 && BackdropCapture.recording

  // --- shadow & fallback ------------------------------------------------------------------

  private val path = Path()
  private val rimPath = Path()
  private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
  private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
  // One filter per tuning value: the GPU caches blurred shadows per filter object.
  private var shadowBlur: BlurMaskFilter? = null
  private var shadowBlurDp = -1f

  private var pathW = -1f
  private var pathH = -1f
  private var pathR = -1f

  /**
   * The shape's outline. Rebuilt only when the size changes: the GPU caches a blurred shadow
   * by the path's identity, and a path rebuilt every frame would blur and upload it again.
   */
  private fun shapePath(w: Float, h: Float, r: Float): Path {
    if (w != pathW || h != pathH || r != pathR) {
      pathW = w
      pathH = h
      pathR = r
      path.reset()
      ContinuousCorners.addTo(path, 0f, 0f, w, h, r)
    }
    return path
  }

  private fun drawShadow(canvas: Canvas, w: Float, h: Float, r: Float) {
    val dark = isDark
    val p = shapePath(w, h, r)
    val save = canvas.save()
    if (Build.VERSION.SDK_INT >= 26) canvas.clipOutPath(p)
    else @Suppress("DEPRECATION") canvas.clipPath(p, android.graphics.Region.Op.DIFFERENCE)
    val alpha = if (dark) GlassTuning.shadowDark else GlassTuning.shadowLight
    shadowPaint.color = Color.argb((alpha * 255f).toInt().coerceIn(0, 255), 0, 0, 0)
    if (shadowBlurDp != GlassTuning.shadowBlurDp || shadowBlur == null) {
      shadowBlurDp = GlassTuning.shadowBlurDp
      shadowBlur = BlurMaskFilter((shadowBlurDp * density).coerceAtLeast(0.1f), BlurMaskFilter.Blur.NORMAL)
    }
    shadowPaint.maskFilter = shadowBlur
    canvas.translate(0f, GlassTuning.shadowOffsetDp * density)
    canvas.drawPath(p, shadowPaint)
    canvas.restoreToCount(save)
  }

  private fun drawFallback(canvas: Canvas, w: Float, h: Float, r: Float) {
    val dark = isDark
    val p = shapePath(w, h, r)
    fillPaint.color = if (dark) Color.argb(170, 44, 44, 48) else Color.argb(185, 250, 250, 252)
    canvas.drawPath(p, fillPaint)
    if (Color.alpha(tintColor) > 0) {
      fillPaint.color = tintColor
      canvas.drawPath(p, fillPaint)
    }
    drawRim(canvas, w, h, r)
  }

  /** Specular rim for the tiers without the shader. */
  internal fun drawRim(canvas: Canvas, w: Float, h: Float, r: Float) {
    val dark = isDark
    val stroke = 1f * density
    rimPaint.strokeWidth = stroke
    val hi = Color.argb(if (dark) 120 else 210, 255, 255, 255)
    val mid = Color.argb(if (dark) 18 else 40, 255, 255, 255)
    rimPaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(hi, mid, Color.argb(if (dark) 60 else 110, 255, 255, 255)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    rimPath.reset()
    ContinuousCorners.addTo(rimPath, stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f, r - stroke / 2f)
    canvas.drawPath(rimPath, rimPaint)
  }
}

/** The Android 12+ path: live backdrop through RenderNodes and RenderEffects. */
@RequiresApi(31)
internal class GlassLayer {
  private val inner = RenderNode("liquid-glass-inner")
  private val outer = RenderNode("liquid-glass-outer")
  private val shader: RuntimeShader? =
      if (Build.VERSION.SDK_INT >= 33) RuntimeShader(GlassShader.SOURCE) else null
  private val toScreen = Matrix()
  private val toHost = Matrix()
  private val outline = Outline()
  private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

  private var lastW = 0f
  private var lastH = 0f
  private val rootScreen = IntArray(2)
  private val box = RectF()
  private var hasAmbient = false

  /** Re-records the backdrop into the layer (same size and effect) for a new frame. */
  fun refresh(g: GlassRenderer, cap: BackdropCapture?) {
    if (lastW > 0f) recordInner(g, cap, lastW, lastH)
  }

  private fun recordInner(g: GlassRenderer, cap: BackdropCapture?, w: Float, h: Float): Float {
    // The lens only bends inward, so the margin just covers blur, antialiasing and the outline.
    val dp = g.host.resources.displayMetrics.density
    val margin = ceil(g.blurPx * 2f + GlassTuning.edgeBlurDp * dp + dp + 2f)
    val nw = ceil(w + margin * 2f).toInt()
    val nh = ceil(h + margin * 2f).toInt()
    val k = BackdropCapture.AMBIENT_ATLAS_SCALE
    val wantAmbient = shader != null && !GlassTuning.isEfficient
    val ambH = if (wantAmbient) ceil(nh * k).toInt() + 2 else 0

    // Map the backdrop (in screen space) into this node: undo the host's on-screen transform
    // and our own press scale, then shift by the margin.
    g.hostToScreen(toScreen)
    if (g.scale != 1f) toScreen.preScale(g.scale, g.scale, w / 2f, h / 2f)
    toScreen.invert(toHost)

    inner.setPosition(0, 0, nw, nh + ambH)
    val c = inner.beginRecording(nw, nh + ambH)
    val snapshot = g.backdropSnapshot
    // Below the backdrop, a small copy of the ambient (blurred) backdrop. Only for live glass
    // that isn't rotated: a snapshot has none, and the copy is axis-aligned.
    hasAmbient = false
    if (wantAmbient && snapshot == null && cap != null && toScreen.rectStaysRect()) {
      box.set(-margin, -margin, w + margin, h + margin)
      toScreen.mapRect(box)
      cap.root.getLocationOnScreen(rootScreen)
      cap.drawAmbient(c, 0f, nh + 2f, box.left - rootScreen[0], box.top - rootScreen[1], nw.toFloat(), nh.toFloat(), box.width() / nw)
      hasAmbient = true
    }
    c.clipRect(0, 0, nw, nh)
    c.translate(margin, margin)
    c.concat(toHost)
    if (snapshot != null) {
      c.translate(g.snapshotScreenX.toFloat(), g.snapshotScreenY.toFloat())
      c.scale(g.snapshotScale, g.snapshotScale)
      c.drawBitmap(snapshot, 0f, 0f, bitmapPaint)
    } else if (cap != null) {
      cap.root.getLocationOnScreen(rootScreen)
      c.translate(rootScreen[0].toFloat(), rootScreen[1].toFloat())
      if (g.variant == GlassRenderer.Variant.REGULAR && g.blurDpOverride == null && !GlassTuning.sharp) {
        // The shared, already-blurred backdrop (half resolution).
        val up = 1f / BackdropCapture.BLUR_DOWNSCALE
        c.scale(up, up)
        c.drawRenderNode(cap.blurredNode)
      } else {
        c.drawRenderNode(cap.node)
      }
    }
    inner.endRecording()
    lastW = w
    lastH = h
    return margin
  }

  fun draw(canvas: Canvas, g: GlassRenderer, cap: BackdropCapture?, w: Float, h: Float, r: Float) {
    val margin = recordInner(g, cap, w, h)
    val nw = ceil(w + margin * 2f).toInt()
    val nh = ceil(h + margin * 2f).toInt()

    // Live regular glass samples the shared blurred backdrop, so only snapshots (menus) and
    // clear glass blur here.
    val ownBlurPx =
        if (cap != null && g.backdropSnapshot == null && g.variant == GlassRenderer.Variant.REGULAR && g.blurDpOverride == null) 0f
        else g.blurPx
    val blur = ownBlurPx.let { if (it > 0.5f) RenderEffect.createBlurEffect(it, it, Shader.TileMode.CLAMP) else null }
    val dark = g.isDark
    val effect: RenderEffect? =
        if (shader != null) {
          setUniforms(shader, g, w, h, r, margin, dark)
          val glass = RenderEffect.createRuntimeShaderEffect(shader, "content")
          if (blur != null) RenderEffect.createChainEffect(glass, blur) else glass
        } else {
          blur
        }
    inner.setRenderEffect(effect)

    outer.setPosition(0, 0, nw, nh)
    outline.setRoundRect(margin.toInt(), margin.toInt(), (margin + w).toInt(), (margin + h).toInt(), r)
    outer.setOutline(outline)
    // The shader cuts its own (continuous-corner) shape with antialiasing; only the plain
    // blur tier needs the outline clip (a path outline can't clip before Android 13).
    outer.clipToOutline = shader == null
    val oc = outer.beginRecording(nw, nh)
    oc.drawRenderNode(inner)
    if (shader == null) {
      // Android 12: frost, tint and rim drawn by hand on top of the blur.
      val frost = if (dark) Color.argb(90, 20, 20, 22) else Color.argb(70, 255, 255, 255)
      oc.save()
      oc.translate(margin, margin)
      oc.drawColor(frost)
      if (Color.alpha(g.tintColor) > 0) oc.drawColor(g.tintColor)
      g.drawRim(oc, w, h, r)
      oc.restore()
    }
    outer.endRecording()

    canvas.save()
    canvas.translate(-margin, -margin)
    canvas.drawRenderNode(outer)
    canvas.restore()
  }

  private fun setUniforms(s: RuntimeShader, g: GlassRenderer, w: Float, h: Float, r: Float, margin: Float, dark: Boolean) {
    GlassUniforms.setCommon(s, g.host.resources.displayMetrics.density)
    s.setFloatUniform("uSize", w, h)
    s.setFloatUniform("uOrigin", margin, margin)
    s.setFloatUniform("uRadius", r)
    s.setFloatUniform("uZoom", g.zoom)
    val t = g.tintColor
    s.setFloatUniform("uTint", Color.red(t) / 255f, Color.green(t) / 255f, Color.blue(t) / 255f, Color.alpha(t) / 255f)
    s.setFloatUniform("uScheme", if (dark) 1f else 0f, g.adaptiveWeight)
    s.setFloatUniform("uFrost", g.frostAmount(false), g.frostAmount(true))
    s.setFloatUniform("uTouch", g.touchX, g.touchY, g.touchStrength)
    val k = BackdropCapture.AMBIENT_ATLAS_SCALE
    val nh = ceil(h + margin * 2f)
    s.setFloatUniform("uAmb", 0f, nh + 2f, k, if (hasAmbient) 1f else 0f)
  }
}

/** The uniforms both glass shaders share, from [GlassTuning] and [MotionLight]. */
@RequiresApi(33)
internal object GlassUniforms {
  fun setCommon(s: RuntimeShader, density: Float) {
    val t = GlassTuning
    s.setFloatUniform("uRefraction", t.refractionDp * density)
    s.setFloatUniform("uBevel", t.bevelDp * density)
    s.setFloatUniform("uChroma", t.chroma)
    s.setFloatUniform("uRimWidth", t.rimWidthDp * density)
    val light = MotionLight.current()
    s.setFloatUniform("uLight", light[0], light[1])
    s.setFloatUniform("uLook", t.ambientMix, t.saturation, t.lift, t.edgeDarken)
    s.setFloatUniform("uLook2", t.innerShadow, t.highlightLight, t.highlightDark, t.backLight)
    s.setFloatUniform("uShapeK", t.cornerExtent, t.cornerExponent, t.adaptiveLow, t.adaptiveHigh)
    s.setFloatUniform("uTouchK", t.touchLight, t.touchSpread, t.touchRim, 0f)
    s.setFloatUniform("uLens", t.refractionCap, t.bevelCap, t.lensShape, t.edgeBlurDp * density)
    s.setFloatUniform("uTone", t.gain, t.darkLift, t.darkGain, t.darkCurve)
    s.setFloatUniform("uTone2", t.darkSaturation, t.ambientMixDark, density, t.glow)
    s.setFloatUniform("uAmbStep", t.ambientDp * BackdropCapture.AMBIENT_STEP * density)
  }
}
