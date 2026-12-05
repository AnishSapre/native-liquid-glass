package com.nativeliquidglass

import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * One window's live regular glass, shaded in as few passes as possible (Android 13+). Rebuilt
 * every frame by [BackdropCapture].
 *
 * Glass that sits close together (a top bar, a bottom toolbar) is grouped into a tile, and
 * each tile is one shader pass over just its own area, so the cost follows how much of the
 * screen is glass, not the screen size. Each member glass view draws its part of its tile.
 */
@RequiresApi(33)
internal class GlassSheet(private val density: Float) {
  private companion object {
    /**
     * Glass closer together than this (dp) shares a tile. Effectively "all glass in one
     * tile": on phone GPUs each extra offscreen pass costs far more than shading a larger
     * area, so one pass over the glass's bounding box beats several small ones.
     */
    const val GROUP_DP = 100000f
    /** Room around a tile for refraction to sample from (dp). */
    const val PAD_DP = 14f
  }

  private class Shape {
    var g: GlassRenderer? = null
    val box = RectF()
    var radius = 0f
    var zoom = 1f
    var frostLight = 0f
    var frostDark = 0f
    var dark = 0f
    var adaptive = 0f
    var tint = 0
    var touchX = 0f
    var touchY = 0f
    var touch = 0f
  }

  private inner class Tile {
    val node = RenderNode("liquid-glass-sheet-tile")
    val shader = RuntimeShader(GlassShader.SHEET_SOURCE)
    val bounds = RectF()
    val shapes = ArrayList<Shape>()
    val rects = FloatArray(GlassShader.SHEET_MAX * 4)
    val shapeData = FloatArray(GlassShader.SHEET_MAX * 4)
    val frosts = FloatArray(GlassShader.SHEET_MAX * 4)
    val tints = FloatArray(GlassShader.SHEET_MAX * 4)
    val touches = FloatArray(GlassShader.SHEET_MAX * 4)
    /** One per shape: the ambient light under it (see BackdropCapture.recordAmbient). */
    val ambient = ArrayList<RenderNode>()
  }

  private val tiles = ArrayList<Tile>() // pool: a RuntimeShader compiles once
  private val tileOf = HashMap<GlassRenderer, Tile>()
  private val shapePool = ArrayList<Shape>()
  private val shapes = ArrayList<Shape>()
  private val m = Matrix()
  private val pt = FloatArray(2)
  private val rootScreen = IntArray(2)

  operator fun contains(g: GlassRenderer) = g in tileOf

  /** The tile node that holds [g]'s glass (positioned in the window's root coordinates). */
  fun nodeFor(g: GlassRenderer): RenderNode? = tileOf[g]?.node

  fun update(cap: BackdropCapture, clients: Collection<GlassRenderer>) {
    tileOf.clear()
    collectShapes(cap, clients)

    // Group shapes whose padded boxes touch.
    val group = GROUP_DP * density
    val clusters = ArrayList<MutableList<Shape>>()
    val clusterBox = ArrayList<RectF>()
    for (s in shapes) {
      val r = RectF(s.box).apply { inset(-group, -group) }
      var merged = -1
      var i = 0
      while (i < clusterBox.size) {
        if (RectF.intersects(clusterBox[i], r)) {
          if (merged < 0) {
            merged = i
            clusters[i].add(s)
            clusterBox[i].union(r)
            i++
          } else {
            clusters[merged].addAll(clusters[i])
            clusterBox[merged].union(clusterBox[i])
            clusters.removeAt(i)
            clusterBox.removeAt(i)
          }
        } else i++
      }
      if (merged < 0) {
        clusters.add(mutableListOf(s))
        clusterBox.add(r)
      }
    }

    val w = cap.root.width.toFloat()
    val h = cap.root.height.toFloat()
    val pad = PAD_DP * density
    var used = 0
    for (cluster in clusters) {
      // Keep draw order inside a tile (topmost glass last).
      cluster.sortBy { shapes.indexOf(it) }
      var l = Float.MAX_VALUE
      var t = Float.MAX_VALUE
      var r = -Float.MAX_VALUE
      var b = -Float.MAX_VALUE
      for (s in cluster) {
        l = min(l, s.box.left)
        t = min(t, s.box.top)
        r = max(r, s.box.right)
        b = max(b, s.box.bottom)
      }
      l = floor(max(0f, l - pad))
      t = floor(max(0f, t - pad))
      r = ceil(min(w, r + pad))
      b = ceil(min(h, b + pad))
      if (r <= l || b <= t) continue

      val tile = if (used < tiles.size) tiles[used] else Tile().also { tiles.add(it) }
      used++
      tile.bounds.set(l, t, r, b)
      fillTile(tile, cluster)
      recordTile(tile, cap)
    }
    for (i in used until tiles.size) {
      tiles[i].node.setRenderEffect(null)
      tiles[i].node.discardDisplayList()
    }
  }

  private fun collectShapes(cap: BackdropCapture, clients: Collection<GlassRenderer>) {
    shapePool.addAll(shapes)
    shapes.clear()
    cap.root.getLocationOnScreen(rootScreen)
    for (g in clients) {
      if (!g.usesSheet) continue
      val host = g.host
      val w = host.width.toFloat()
      val h = host.height.toFloat()
      if (w <= 0f || h <= 0f || !host.isShown) continue

      g.hostToScreen(m)
      if (g.scale != 1f) m.preScale(g.scale, g.scale, w / 2f, h / 2f)
      val s = if (shapePool.isEmpty()) Shape() else shapePool.removeAt(shapePool.size - 1)
      s.g = g
      s.box.set(0f, 0f, w, h)
      m.mapRect(s.box)
      s.box.offset(-rootScreen[0].toFloat(), -rootScreen[1].toFloat())
      pt[0] = g.touchX
      pt[1] = g.touchY
      m.mapPoints(pt)
      val dark = g.isDark
      s.radius = g.radiusFor(w, h) * m.mapRadius(1f)
      s.zoom = g.zoom
      s.frostLight = g.frostAmount(false)
      s.frostDark = g.frostAmount(true)
      s.dark = if (dark) 1f else 0f
      s.adaptive = g.adaptiveWeight
      s.tint = g.tintColor
      s.touchX = pt[0] - rootScreen[0] - s.box.left
      s.touchY = pt[1] - rootScreen[1] - s.box.top
      s.touch = g.touchStrength
      shapes.add(s)
    }
  }

  private fun fillTile(tile: Tile, cluster: List<Shape>) {
    tile.shapes.clear()
    tile.rects.fill(0f)
    tile.shapeData.fill(0f)
    tile.frosts.fill(0f)
    tile.tints.fill(0f)
    tile.touches.fill(0f)
    var n = 0
    for (s in cluster) {
      if (n == GlassShader.SHEET_MAX) break // the rest fall back to a layer each
      val i = n * 4
      tile.rects[i] = s.box.left - tile.bounds.left
      tile.rects[i + 1] = s.box.top - tile.bounds.top
      tile.rects[i + 2] = s.box.width()
      tile.rects[i + 3] = s.box.height()
      tile.shapeData[i] = s.radius
      tile.shapeData[i + 1] = s.zoom
      tile.shapeData[i + 2] = s.dark
      tile.shapeData[i + 3] = s.adaptive
      tile.frosts[i] = s.frostLight
      tile.frosts[i + 1] = s.frostDark
      tile.tints[i] = Color.red(s.tint) / 255f
      tile.tints[i + 1] = Color.green(s.tint) / 255f
      tile.tints[i + 2] = Color.blue(s.tint) / 255f
      tile.tints[i + 3] = Color.alpha(s.tint) / 255f
      tile.touches[i] = s.touchX
      tile.touches[i + 1] = s.touchY
      tile.touches[i + 2] = s.touch
      tile.shapes.add(s)
      s.g?.let { tileOf[it] = tile }
      n++
    }
    GlassUniforms.setCommon(tile.shader, density)
    tile.shader.setIntUniform("uCount", n)
    tile.shader.setFloatUniform("uRect", tile.rects)
    tile.shader.setFloatUniform("uShape", tile.shapeData)
    tile.shader.setFloatUniform("uFrost", tile.frosts)
    tile.shader.setFloatUniform("uTint", tile.tints)
    tile.shader.setFloatUniform("uTouch", tile.touches)
  }

  /**
   * A tile's input: the backdrop under the tile and, below it, a small copy of each shape's
   * ambient light at the shape's own position (at [BackdropCapture.AMBIENT_ATLAS_SCALE]).
   */
  private fun recordTile(tile: Tile, cap: BackdropCapture) {
    val b = tile.bounds
    val tw = b.width().toInt()
    val th = b.height().toInt()
    val k = BackdropCapture.AMBIENT_ATLAS_SCALE
    val ah = ceil(th * k).toInt() + 2
    tile.node.setPosition(b.left.toInt(), b.top.toInt(), b.left.toInt() + tw, b.top.toInt() + th + ah)
    val c = tile.node.beginRecording(tw, th + ah)
    while (tile.ambient.size < tile.shapes.size) tile.ambient.add(RenderNode("liquid-glass-ambient"))
    for ((i, s) in tile.shapes.withIndex()) {
      val node = tile.ambient[i]
      cap.recordAmbient(node, s.box.left, s.box.top, s.box.width(), s.box.height())
      // Whole texels, where the shader looks for them.
      val x = floor((s.box.left - b.left) * k)
      val y = th + 2f + floor((s.box.top - b.top) * k)
      val w = floor(s.box.width() * k).coerceAtLeast(1f)
      val h = floor(s.box.height() * k).coerceAtLeast(1f)
      val save = c.save()
      c.clipRect(x, y, x + w, y + h)
      c.translate(x, y)
      c.scale(w / node.width, h / node.height)
      c.drawRenderNode(node)
      c.restoreToCount(save)
    }
    c.clipRect(0, 0, tw, th)
    c.translate(-b.left, -b.top)
    if (GlassTuning.sharp) {
      // Clear like iOS: the full-resolution backdrop, unblurred.
      c.drawRenderNode(cap.node)
    } else {
      val up = 1f / BackdropCapture.BLUR_DOWNSCALE
      c.scale(up, up)
      c.drawRenderNode(cap.blurredNode)
    }
    tile.node.endRecording()
    tile.shader.setFloatUniform("uAmb", 0f, th + 2f, k, 1f)
    tile.node.setRenderEffect(RenderEffect.createRuntimeShaderEffect(tile.shader, "content"))
  }
}
