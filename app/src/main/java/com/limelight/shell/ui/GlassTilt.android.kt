package com.limelight.shell.ui

import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The glass light of a screen tree ([GlassLight]): one that follows the device's tilt where [moves] (not on a TV, not with reduced
 * motion) and the device has a gravity sensor, else [StaticGlassLight]. The sensor listens only while the activity is resumed and
 * some glass is on screen, at the game rate (about 50 readings a second, the gravity sensor's fused low-power output). [resumed] is
 * the activity whose resume counts: a window of its own (the stream menu's dialog) passes the activity, as its own lifecycle does not
 * pause with it.
 */
@Composable
fun rememberGlassLight(moves: Boolean, resumed: LifecycleOwner = LocalLifecycleOwner.current): GlassLight {
    val context = LocalContext.current
    val light = remember(context, moves) { if (moves) TiltGlassLight.create(context) else null } ?: return StaticGlassLight
    LifecycleResumeEffect(light, lifecycleOwner = resumed) {
        light.foreground(true)
        onPauseOrDispose { light.foreground(false) }
    }
    return light
}

private class TiltGlassLight(private val context: Context, private val sensors: SensorManager, private val gravity: Sensor) :
    GlassLight(), SensorEventListener {
    private val filter = GlassTiltFilter()
    private var glass = 0
    private var front = false
    private var listening = false
    private var debug: BroadcastReceiver? = null
    private var sweeping = false
    private val sweep = Handler(Looper.getMainLooper())

    override val moves: Boolean get() = true

    override fun shown() { glass++; update() }

    override fun hidden() { glass--; update() }

    fun foreground(on: Boolean) { front = on; update() }

    private fun update() {
        val listen = glass > 0 && front
        if (listen == listening) return
        listening = listen
        if (listen) {
            sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_GAME)
            if (com.limelight.BuildConfig.DEBUG) listenForDebugTilt()
        } else {
            sensors.unregisterListener(this)
            debug?.let { context.unregisterReceiver(it) }
            debug = null
            sweep.removeCallbacksAndMessages(null)
            filter.reset()
            position.value = glassLightAt(0f)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (sweeping) return
        feed(event.values[0], event.values[1])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun feed(gx: Float, gy: Float) {
        filter.feed(gx, gy, quarterTurns())?.let { position.value = it }
    }

    @Suppress("DEPRECATION")
    private fun quarterTurns(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.display?.rotation ?: 0
    else (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation

    /**
     * Debug builds only: a tilt without moving the device, for measuring its cost (docs/gui/PERFORMANCE.md).
     * `adb shell am broadcast -a io.github.meitoncz.delos.debug.GLASS_TILT --ef seconds 10` sweeps the gravity round a 40° tilt once
     * every 2 s at 50 readings a second, as a hand turning the device would (the light sways some 30° each way), the sensor ignored
     * meanwhile; `--ef gx <m/s²> --ef gy <m/s²>` holds one reading until the next broadcast.
     */
    private fun listenForDebugTilt() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: android.content.Context, intent: Intent) {
                sweep.removeCallbacksAndMessages(null)
                val seconds = intent.getFloatExtra("seconds", 0f)
                if (seconds > 0f) {
                    sweeping = true
                    val start = SystemClock.uptimeMillis()
                    val tick = object : Runnable {
                        override fun run() {
                            val t = (SystemClock.uptimeMillis() - start) / 1000f
                            if (t >= seconds) { sweeping = false; return }
                            val a = 2f * PI.toFloat() * t / 2f
                            feed(6.3f * cos(a), 6.3f * sin(a))
                            sweep.postDelayed(this, 20)
                        }
                    }
                    tick.run()
                } else if (intent.hasExtra("gx")) {
                    sweeping = true
                    repeat(60) { feed(intent.getFloatExtra("gx", 0f), intent.getFloatExtra("gy", 0f)) }
                } else sweeping = false
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter("io.github.meitoncz.delos.debug.GLASS_TILT"), ContextCompat.RECEIVER_EXPORTED)
        debug = receiver
    }

    companion object {
        fun create(context: Context): TiltGlassLight? {
            val sensors = context.getSystemService(SensorManager::class.java) ?: return null
            val gravity = sensors.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: return null
            return TiltGlassLight(context, sensors, gravity)
        }
    }
}
