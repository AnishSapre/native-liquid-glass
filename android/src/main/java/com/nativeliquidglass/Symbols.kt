package com.nativeliquidglass

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.Log
import androidx.core.graphics.PathParser

/**
 * Icons by SF Symbol name, so the same `systemImage` prop works on both platforms. Android
 * draws the closest Material Symbols Rounded glyph (see [SymbolIcons]).
 */
object Symbols {
  private val cache = HashMap<String, Path?>()
  private val warned = HashSet<String>()

  fun has(name: String?): Boolean = name != null && SymbolIcons.paths.containsKey(name)

  fun path(name: String): Path? =
      cache.getOrPut(name) {
        val data = SymbolIcons.paths[name]
        if (data == null && warned.add(name)) {
          Log.w("LiquidGlass", "No Android icon for SF Symbol \"$name\"; it will be left out.")
        }
        data?.let { PathParser.createPathFromPathData(it) }
      }

  /** Draws the icon centred on (cx, cy) in a size x size box. */
  fun draw(canvas: Canvas, name: String, cx: Float, cy: Float, size: Float, paint: Paint) {
    val p = path(name) ?: return
    val save = canvas.save()
    canvas.translate(cx - size / 2f, cy - size / 2f)
    canvas.scale(size / 960f, size / 960f)
    canvas.translate(0f, 960f)
    // SF Symbols in iOS glass buttons are semibold; Material Symbols' default weight is
    // lighter, so thicken the outline a little.
    val style = paint.style
    val stroke = paint.strokeWidth
    val join = paint.strokeJoin
    paint.style = Paint.Style.FILL_AND_STROKE
    paint.strokeWidth = 12f
    paint.strokeJoin = Paint.Join.ROUND
    canvas.drawPath(p, paint)
    paint.style = style
    paint.strokeWidth = stroke
    paint.strokeJoin = join
    canvas.restoreToCount(save)
  }
}
