package com.limelight.shell.companion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.platform.SharedPreferences

/** How far the pointer rolls on after a flick, like a trackball: the time constant its speed fades with. */
internal enum class TouchGlide(val tauMs: Int) { OFF(0), SHORT(120), MEDIUM(280), LONG(650) }

/**
 * How the Companion Screen's touchpad moves a PC's pointer: set on its Controls page (More, Mouse and touchpad), kept for the device. A console's touchpad is the
 * DualSense's own and knows only [haptics].
 */
@Immutable
internal data class CompanionTouchSettings(
    /** The pointer's speed in percent, 30 to 250. */
    val speed: Int = 100,
    val glide: TouchGlide = TouchGlide.MEDIUM,
    /** Every touch is felt: clicks along the way of the finger and the roll, and one with every tap, button and key. */
    val haptics: Boolean = true,
    /** A tap clicks (one finger left, two fingers right). */
    val tapClicks: Boolean = true,
    /** The page follows the fingers. */
    val naturalScroll: Boolean = true,
) {
    fun save(prefs: SharedPreferences) = prefs.edit().putInt(SPEED, speed.coerceIn(SPEED_MIN, SPEED_MAX)).putString(GLIDE, glide.name).putBoolean(HAPTICS, haptics)
        .putBoolean(TAP, tapClicks).putBoolean(NATURAL, naturalScroll).apply()

    companion object {
        const val SPEED_MIN = 30
        const val SPEED_MAX = 250
        const val SPEED = "companion_touch_speed"
        const val GLIDE = "companion_touch_glide"
        const val HAPTICS = "companion_touch_haptics"
        const val TAP = "companion_touch_tap"
        const val NATURAL = "companion_touch_natural_scroll"

        fun read(prefs: SharedPreferences) = CompanionTouchSettings(
            prefs.getInt(SPEED, 100).coerceIn(SPEED_MIN, SPEED_MAX), TouchGlide.entries.firstOrNull { it.name == prefs.getString(GLIDE, null) } ?: TouchGlide.MEDIUM,
            prefs.getBoolean(HAPTICS, true), prefs.getBoolean(TAP, true), prefs.getBoolean(NATURAL, true),
        )
    }
}

/** The settings, live, and how to change them (kept at once). */
@Composable
internal fun rememberCompanionTouchSettings(): Pair<CompanionTouchSettings, (CompanionTouchSettings) -> Unit> {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    var settings by remember { mutableStateOf(CompanionTouchSettings.read(prefs)) }
    DisposableEffect(prefs) {
        val listener = com.limelight.shell.platform.OnSharedPreferenceChangeListener { _, _ -> settings = CompanionTouchSettings.read(prefs) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return settings to { it.save(prefs) }
}
