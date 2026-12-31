package com.limelight.display

import android.app.ActivityOptions
import android.content.Context
import android.os.Build
import android.view.Display
import androidx.preference.PreferenceManager

/**
 * The dual-screen plan of this device right now and the launch placement that follows from it. Every caller goes through
 * [plan]: without a built-in companion display it returns null / [Display.DEFAULT_DISPLAY] / the options untouched, so a
 * single-screen device (and the external-display mode with one device screen) behaves exactly as before.
 */
object DualScreen {
    /** Whether a second screen of the device can have a role of its own here at all. */
    const val SUPPORTED = true

    @JvmStatic
    fun choiceOf(context: Context): MainScreenChoice =
        MainScreenChoice.read(PreferenceManager.getDefaultSharedPreferences(context.applicationContext))

    @JvmStatic
    fun plan(context: Context): PanelPair? = plan(DisplayInventory.list(context), choiceOf(context))

    fun plan(displays: List<ClassifiedDisplay>, choice: MainScreenChoice): PanelPair? =
        DualScreenPlanner.plan(displays.map { PanelSource(it.facts.id, it.role, it.facts.width, it.facts.height) }, choice)

    /** The id of the display [activity] is on. */
    @JvmStatic
    @Suppress("DEPRECATION") // Activity.getDisplay() is API 30; the activity's own window manager answers on API 29 too
    fun displayIdOf(activity: android.app.Activity): Int = activity.windowManager.defaultDisplay.displayId

    /** The display the shell and the stream belong on: the main panel of a dual-screen device, else the default display. */
    @JvmStatic
    fun mainDisplayId(context: Context): Int = plan(context)?.main?.id ?: Display.DEFAULT_DISPLAY

    /** Puts [options] on the main panel of a dual-screen device (the same object, changed); untouched when there is only one screen. */
    @JvmStatic
    fun placeOnMain(context: Context, options: ActivityOptions): ActivityOptions {
        val pair = plan(context) ?: return options
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) options.setLaunchDisplayId(pair.main.id)
        return options
    }
}
