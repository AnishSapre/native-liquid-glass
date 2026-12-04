package com.nativeliquidglass

import android.graphics.Color

/** iOS system colours, for controls that should look the same on both platforms. */
object IosColors {
  fun systemBlue(dark: Boolean) = if (dark) Color.rgb(10, 132, 255) else Color.rgb(0, 122, 255)

  fun systemRed(dark: Boolean) = if (dark) Color.rgb(255, 69, 58) else Color.rgb(255, 59, 48)

  fun label(dark: Boolean) = if (dark) Color.WHITE else Color.BLACK

  fun secondaryLabel(dark: Boolean) = if (dark) Color.argb(153, 235, 235, 245) else Color.argb(153, 60, 60, 67)

  /** The translucent track of segmented controls and similar (tertiarySystemFill). */
  fun fill(dark: Boolean) = if (dark) Color.argb(46, 118, 118, 128) else Color.argb(20, 0, 0, 0)

  /** Same colour with its alpha multiplied by [factor]. */
  fun fade(color: Int, factor: Float) =
      Color.argb((Color.alpha(color) * factor).toInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
}
