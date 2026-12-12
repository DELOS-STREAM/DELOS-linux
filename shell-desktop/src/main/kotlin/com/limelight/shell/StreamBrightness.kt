package com.limelight.shell

/**
 * The screen's brightness for the stream menu's slider (Android: StreamMenu.android.kt brightnessPercent and applyBrightness, the
 * stream window's brightness): [percent] now, 5 to 100; [set] applies it while the stream runs, and the platform gives the screen its
 * own brightness back when the stream ends.
 */
interface StreamBrightness {
    val percent: Int
    fun set(percent: Int)
}
