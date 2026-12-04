package com.limelight.utils

import com.limelight.shell.platform.Context
import com.limelight.shell.screens.DebugPad
import com.limelight.shell.screens.DebugVibrator

/**
 * DELOS for Linux twin of app/src/main/java/com/limelight/utils/DeviceVibrator.java. A PC has no built-in vibrator and the
 * shell drives no controller's rumble on the desktop (the stream does), so [get] finds none (see [DebugVibrator]).
 */
object DeviceVibrator {
    /** The device's default vibrator: none in a PC. */
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    internal fun get(context: Context): DebugVibrator? = null

    /** The default vibrator of a controller (the debug screen's [DebugPad]; Android: an InputDevice): none through the shell. */
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    internal fun get(device: DebugPad): DebugVibrator? = null

    /** Vibrates once for the given duration with the default amplitude; there is never a vibrator to call it with. */
    @JvmStatic
    @Suppress("UNUSED_PARAMETER")
    internal fun vibrateOnce(vibrator: DebugVibrator?, durationMs: Long) = Unit
}
