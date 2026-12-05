package com.nativeliquidglass

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.View
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Swings the glass's light as the phone tilts, like the highlights on iOS 26 glass.
 *
 * It listens to the gravity sensor only while some window with glass is started (see
 * [BackdropCapture]), at UI rate, and only redraws when the light has actually moved. The
 * light follows recent tilt and settles back to [GlassTuning]'s direction when the phone is
 * held still, so however the phone is held, the resting light is the tuned one.
 */
internal object MotionLight : SensorEventListener {
  private val active = HashSet<Any>()
  private var manager: SensorManager? = null
  /** A view on screen, for the display's rotation (the app context has no display). */
  private var displayView: WeakReference<View>? = null
  private var listening = false

  private var hasBaseline = false
  private val fast = FloatArray(2)
  private val slow = FloatArray(2)
  private var offX = 0f
  private var offY = 0f

  /** The light direction to draw with right now (unit length, screen space). */
  val x: Float
    get() = current()[0]
  val y: Float
    get() = current()[1]

  private val out = FloatArray(2)

  fun current(): FloatArray {
    val k = if (listening) GlassTuning.motionLight else 0f
    var lx = GlassTuning.lightX + k * offX
    var ly = GlassTuning.lightY + k * offY
    val len = sqrt(lx * lx + ly * ly)
    if (len > 1e-4f) {
      lx /= len
      ly /= len
    } else {
      lx = -0.53f
      ly = -0.85f
    }
    out[0] = lx
    out[1] = ly
    return out
  }

  /** A window with glass came on screen. */
  fun start(owner: Any, view: View) {
    if (manager == null) {
      manager = view.context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    displayView = WeakReference(view)
    active.add(owner)
    update()
  }

  /** It went off screen, or lost its last glass. */
  fun stop(owner: Any) {
    active.remove(owner)
    update()
  }

  /** Re-checks whether to listen (also after [GlassTuning.motionLight] changes). */
  fun update() {
    val want = active.isNotEmpty() && GlassTuning.motionLight != 0f && !GlassTuning.isEfficient
    if (want == listening) return
    val m = manager ?: return
    if (want) {
      val sensor = m.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: m.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
      if (sensor == null) return
      hasBaseline = false
      listening = m.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    } else {
      m.unregisterListener(this)
      listening = false
      offX = 0f
      offY = 0f
    }
  }

  override fun onSensorChanged(event: SensorEvent) {
    // Gravity in the device's natural axes (x right, y up), as fractions of g, turned into
    // screen axes (y down) for the current rotation.
    val gx = event.values[0] / SensorManager.GRAVITY_EARTH
    val gy = event.values[1] / SensorManager.GRAVITY_EARTH
    val (sx, sy) =
        when (rotation()) {
          Surface.ROTATION_90 -> gy to gx
          Surface.ROTATION_180 -> -gx to gy
          Surface.ROTATION_270 -> -gy to -gx
          else -> gx to -gy
        }
    if (!hasBaseline) {
      fast[0] = sx; fast[1] = sy
      slow[0] = sx; slow[1] = sy
      hasBaseline = true
    }
    // Light smoothing against jitter; the slow average is the posture the phone is held in.
    fast[0] += (sx - fast[0]) * 0.35f
    fast[1] += (sy - fast[1]) * 0.35f
    slow[0] += (sx - slow[0]) * 0.02f
    slow[1] += (sy - slow[1]) * 0.02f
    val nx = (fast[0] - slow[0]) * 1.6f
    val ny = (fast[1] - slow[1]) * 1.6f
    if (abs(nx - offX) + abs(ny - offY) < 0.01f) return
    offX = nx
    offY = ny
    if (Build.VERSION.SDK_INT >= 31) BackdropCapture.invalidateAll()
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

  private fun rotation(): Int = displayView?.get()?.display?.rotation ?: Surface.ROTATION_0
}
