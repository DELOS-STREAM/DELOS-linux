package com.limelight.display

import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Display
import com.limelight.shell.platform.PreferenceManager

/**
 * The dual-screen plan on Linux: DELOS for Linux shows the shell and the stream in one window, so there is never a pair of
 * panels; every answer is the single-screen one (no plan, the default display), as on a single-screen Android device.
 */
object DualScreen {
    /** Whether a second screen of the device can have a role of its own here at all. */
    const val SUPPORTED = false

    fun choiceOf(context: Context): MainScreenChoice =
        MainScreenChoice.read(PreferenceManager.getDefaultSharedPreferences(context.applicationContext))

    fun plan(@Suppress("UNUSED_PARAMETER") context: Context): PanelPair? = null

    /** No pair on Linux, whatever the screens: other monitors are never a companion panel of the window. */
    fun plan(@Suppress("UNUSED_PARAMETER") displays: List<ClassifiedDisplay>, @Suppress("UNUSED_PARAMETER") choice: MainScreenChoice): PanelPair? = null

    fun displayIdOf(@Suppress("UNUSED_PARAMETER") activity: Activity): Int = Display.DEFAULT_DISPLAY

    fun mainDisplayId(@Suppress("UNUSED_PARAMETER") context: Context): Int = Display.DEFAULT_DISPLAY
}
