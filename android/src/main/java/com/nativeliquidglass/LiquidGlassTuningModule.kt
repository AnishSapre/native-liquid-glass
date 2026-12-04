package com.nativeliquidglass

import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.bridge.ReadableType
import com.facebook.react.bridge.WritableMap
import com.facebook.react.module.annotations.ReactModule

/** `setGlassTuning` / `getGlassTuning` from JS: reads and writes [GlassTuning]. */
@ReactModule(name = NativeLiquidGlassTuningSpec.NAME)
class LiquidGlassTuningModule(context: ReactApplicationContext) : NativeLiquidGlassTuningSpec(context) {
  override fun setTuning(values: ReadableMap) {
    val out = HashMap<String, Float>()
    val it = values.keySetIterator()
    while (it.hasNextKey()) {
      val key = it.nextKey()
      when (values.getType(key)) {
        ReadableType.Number -> out[key] = values.getDouble(key).toFloat()
        ReadableType.Boolean -> out[key] = if (values.getBoolean(key)) 1f else 0f
        else -> Unit
      }
    }
    GlassTuning.apply(out)
  }

  override fun resetTuning() {
    GlassTuning.reset()
  }

  override fun getTuning(): WritableMap =
      Arguments.createMap().apply {
        for ((k, v) in GlassTuning.snapshot()) putDouble(k, v.toDouble())
      }
}
