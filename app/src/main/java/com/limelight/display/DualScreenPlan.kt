package com.limelight.display

import androidx.annotation.StringRes
import com.limelight.R
import com.limelight.shell.platform.Display
import com.limelight.shell.platform.SharedPreferences

/** Settings > Display > Main screen: which panel of a dual-screen device shows the shell and the stream (docs/DUAL_SCREEN.md). */
enum class MainScreenChoice(val value: String, @StringRes val labelRes: Int) {
    /** The larger panel (by pixels); the default display when both are the same size. */
    AUTOMATIC("automatic", R.string.settings_native_main_screen_automatic),

    /** The other panel. */
    SWAPPED("swapped", R.string.settings_native_main_screen_swapped),
    ;

    fun step(direction: Int): MainScreenChoice = entries[Math.floorMod(ordinal + direction, entries.size)]

    companion object {
        /** Device-wide, like [SecondDisplayOverride.KEY]: the default shared preferences are excluded from backup. */
        const val KEY = "display_main_screen"

        fun read(prefs: SharedPreferences): MainScreenChoice = entries.firstOrNull { it.value == prefs.getString(KEY, null) } ?: AUTOMATIC

        fun write(prefs: SharedPreferences, choice: MainScreenChoice) {
            prefs.edit().putString(KEY, choice.value).apply()
        }
    }
}

/** What [DualScreenPlanner] needs to know about one display: no `Display` object, so the choice is a table test. */
data class PanelSource(val id: Int, val role: DisplayRole, val width: Int, val height: Int)

data class Panel(val id: Int, val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
}

/** The two panels of a dual-screen device: the [main] one gets the shell and the stream, the [companion] one the companion screen. */
data class PanelPair(val main: Panel, val companion: Panel) {
    /** The panel that is not on display [displayId]; null when that display belongs to neither panel (an external monitor, an overlay). */
    fun otherThan(displayId: Int): Panel? = when (displayId) {
        main.id -> companion
        companion.id -> main
        else -> null
    }

    /**
     * Where an activity that lives on display [displayId] belongs: the main panel when it sits on the companion one, null when
     * it is already right or on neither panel (a monitor or TV, which the dual-screen logic leaves alone).
     */
    fun mainFor(displayId: Int): Int? = if (displayId == companion.id) main.id else null
}

/** Which of the two panels is main, as a pure function of the display list and the user's choice (docs/DUAL_SCREEN.md). */
object DualScreenPlanner {
    /**
     * The pair of panels, or null when there is no [DisplayRole.BUILT_IN_COMPANION] display (or no default display): then the
     * device has one screen as far as Delos is concerned and nothing about it changes. With several companions the one with the
     * lowest id counts. External and virtual displays are never part of the pair.
     */
    fun plan(displays: List<PanelSource>, choice: MainScreenChoice): PanelPair? {
        val default = displays.firstOrNull { it.id == Display.DEFAULT_DISPLAY && it.role == DisplayRole.MAIN }?.panel() ?: return null
        val companion = displays.filter { it.role == DisplayRole.BUILT_IN_COMPANION }.minByOrNull { it.id }?.panel() ?: return null
        // A tie goes to the default display: where the launcher put the app anyway
        val larger = if (companion.pixels > default.pixels) companion else default
        val smaller = if (larger === default) companion else default
        return if (choice == MainScreenChoice.AUTOMATIC) PanelPair(larger, smaller) else PanelPair(smaller, larger)
    }

    private fun PanelSource.panel() = Panel(id, width, height)
}
