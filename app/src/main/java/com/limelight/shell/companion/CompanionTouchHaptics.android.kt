package com.limelight.shell.companion

import android.media.AudioAttributes
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.limelight.shell.platform.LocalContext
import com.limelight.utils.DeviceVibrator

/** The device's motor for the touchpad; nothing on a device without one. */
@Composable
internal fun rememberTouchHaptics(): TouchHaptics {
    val context = LocalContext.current.applicationContext
    return remember(context) { DeviceVibrator.get(context)?.takeIf { it.hasVibrator() }?.let(::MotorHaptics) ?: NoTouchHaptics }
}

/**
 * What the touchpad and the buttons are felt with (owner, 2026-12-23): short, crisp ticks like a watch's crown for the touchpad, the system's click for a button and a key.
 * On the AYN Thor that click lasts 43 ms, too long along the way of a finger, and the click primitive 7 ms, which is not felt. The effects are made once. Touch
 * usage: they follow the system's touch feedback intensity like the shell's own cues.
 */
private class MotorHaptics(private val motor: Vibrator) : TouchHaptics {
    // The call into the system's vibrator waits for it: on the main thread it held up the finger's next movement. The runs are made once
    private val keyRun = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK).let { Runnable { play(it) } }
    private val clickRun = pulse(TAP_MS, TAP_STRENGTH).let { Runnable { play(it) } }
    private val tickRun = pulse(TICK_MS, TICK_STRENGTH).let { Runnable { play(it) } }

    override fun tick() { player.post(tickRun) }
    override fun key() { player.post(keyRun) }
    override fun click() { player.post(clickRun) }

    // Who vibrates, for Android 13 and later and for the versions before; made once, a tick allocates nothing
    private val touch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH) else null
    private val sonification = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build()

    private fun play(effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && touch != null) motor.vibrate(effect, touch)
        else @Suppress("DEPRECATION") motor.vibrate(effect, sonification)
    }

    private fun pulse(ms: Long, strength: Int) = VibrationEffect.createOneShot(ms, if (motor.hasAmplitudeControl()) strength else VibrationEffect.DEFAULT_AMPLITUDE)

    private companion object {
        /** Shorter is not crisper, only weaker: the motor swings on for longer than any of these. */
        const val TICK_MS = 14L
        const val TAP_MS = 18L

        /** Of 255. */
        const val TICK_STRENGTH = 180
        const val TAP_STRENGTH = 200
        val player by lazy { Handler(HandlerThread("companion-haptics", Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper) }
    }
}
