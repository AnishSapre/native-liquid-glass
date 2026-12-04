package com.nativeliquidglass

import com.facebook.react.bridge.Dynamic
import com.facebook.react.module.annotations.ReactModule
import com.facebook.react.uimanager.PixelUtil
import com.facebook.react.uimanager.ThemedReactContext
import com.facebook.react.uimanager.annotations.ReactProp
import com.facebook.react.views.view.ReactViewGroup
import com.facebook.react.views.view.ReactViewManager

/** Extends the plain View manager so <GlassView> keeps every normal View prop. */
@ReactModule(name = LiquidGlassViewManager.NAME)
class LiquidGlassViewManager : ReactViewManager() {
  override fun getName() = NAME

  override fun createViewInstance(context: ThemedReactContext): ReactViewGroup =
      LiquidGlassView(context)

  @ReactProp(name = "cornerRadius", defaultDouble = -1.0)
  fun setCornerRadius(view: ReactViewGroup, radius: Double) {
    (view as LiquidGlassView).glassRenderer.cornerRadius =
        if (radius < 0) -1f else PixelUtil.toPixelFromDIP(radius)
  }

  @ReactProp(name = "tintColor", customType = "Color")
  fun setTintColor(view: ReactViewGroup, color: Int?) {
    (view as LiquidGlassView).glassRenderer.tintColor = color ?: 0
  }

  @ReactProp(name = "variant")
  fun setVariant(view: ReactViewGroup, variant: String?) {
    (view as LiquidGlassView).glassRenderer.variant =
        if (variant == "clear") GlassRenderer.Variant.CLEAR else GlassRenderer.Variant.REGULAR
  }

  @ReactProp(name = "colorScheme")
  fun setColorScheme(view: ReactViewGroup, scheme: String?) {
    (view as LiquidGlassView).glassRenderer.scheme = parseScheme(scheme)
  }

  @ReactProp(name = "interactive")
  fun setInteractive(view: ReactViewGroup, interactive: Boolean) {
    (view as LiquidGlassView).interactive = interactive
  }

  @ReactProp(name = "glassShadow", defaultBoolean = true)
  fun setGlassShadow(view: ReactViewGroup, shadow: Boolean) {
    (view as LiquidGlassView).glassRenderer.shadow = shadow
  }

  companion object {
    const val NAME = "NativeLiquidGlassView"

    fun parseScheme(s: String?) =
        when (s) {
          "light" -> GlassRenderer.Scheme.LIGHT
          "dark" -> GlassRenderer.Scheme.DARK
          else -> GlassRenderer.Scheme.SYSTEM
        }
  }
}
