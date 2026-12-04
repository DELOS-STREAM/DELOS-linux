package com.limelight.display

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Display
import com.limelight.shell.platform.PreferenceManager
import java.awt.DisplayMode
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.util.Locale

/** One screen of the computer with what Delos made of it. */
data class ClassifiedDisplay(val facts: DisplayFacts, val classification: DisplayClassification) {
    val role get() = classification.role

    /** One technical line, as on Android: `id 0 "Screen 0" 2560x1440 96 dpi 144.0 Hz, state ON, flags none: MAIN (reason)`. English, for the log. */
    fun summary(): String = String.format(
        Locale.ROOT, "id %d \"%s\" %dx%d %d dpi %.1f Hz, state %s, flags %s: %s (%s)",
        facts.id, shownName(), facts.width, facts.height, facts.densityDpi, facts.refreshRate, DisplayInventory.stateName(facts.state),
        DisplayInventory.flagNames(facts.flags), role, classification.reason.text,
    )

    /** The same facts as lines for the Debug info panel; Linux has no type text, product info or adaptive refresh report. */
    fun details(): String = buildString {
        appendLine("id ${facts.id}, ${facts.width}x${facts.height}, ${facts.densityDpi} dpi, ${String.format(Locale.ROOT, "%.1f", facts.refreshRate)} Hz")
        appendLine("state ${DisplayInventory.stateName(facts.state)}, flags ${DisplayInventory.flagNames(facts.flags)}")
        append("${role.name}: ${classification.reason.text}")
    }

    fun shownName(): String = facts.name
}

/**
 * The computer's screens as AWT lists them, classified by [DisplayClassifier] like Android's displays: the default screen is
 * id 0 (MAIN) and every other one is a monitor (EXTERNAL, unless the user's [SecondDisplayOverride] says otherwise). DELOS for
 * Linux uses them for Debug info only: its window stays on the screen the window manager put it on ([DualScreen]).
 */
object DisplayInventory {
    fun overrideOf(context: Context): SecondDisplayOverride =
        SecondDisplayOverride.read(PreferenceManager.getDefaultSharedPreferences(context.applicationContext))

    /** All screens, the default one first (id 0), classified; empty without a display server. */
    fun list(context: Context): List<ClassifiedDisplay> {
        if (GraphicsEnvironment.isHeadless()) return emptyList()
        val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val default = environment.defaultScreenDevice
        val screens = listOf(default) + environment.screenDevices.filter { it != default }
        val dpi = runCatching { Toolkit.getDefaultToolkit().screenResolution }.getOrDefault(0)
        val override = overrideOf(context)
        return screens.mapIndexed { id, screen ->
            val mode = screen.displayMode
            val facts = DisplayFacts(
                id = id,
                name = screen.iDstring.orEmpty(),
                flags = if (id == Display.DEFAULT_DISPLAY) 0 else Display.FLAG_PRESENTATION,
                width = mode.width,
                height = mode.height,
                densityDpi = dpi,
                refreshRate = if (mode.refreshRate == DisplayMode.REFRESH_RATE_UNKNOWN) 0f else mode.refreshRate.toFloat(),
                typeHint = if (id == Display.DEFAULT_DISPLAY) DisplayTypeHint.INTERNAL else DisplayTypeHint.EXTERNAL,
            )
            ClassifiedDisplay(facts, DisplayClassifier.classify(facts, override))
        }
    }

    fun stateName(state: Int): String = when (state) {
        Display.STATE_ON -> "ON"
        Display.STATE_OFF -> "OFF"
        Display.STATE_DOZE -> "DOZE"
        Display.STATE_DOZE_SUSPEND -> "DOZE_SUSPEND"
        Display.STATE_ON_SUSPEND -> "ON_SUSPEND"
        Display.STATE_VR -> "VR"
        else -> "UNKNOWN"
    }

    /** The public flags by name, `none` when no flag is set. */
    fun flagNames(flags: Int): String = buildList {
        if (flags and Display.FLAG_PRESENTATION != 0) add("PRESENTATION")
        if (flags and Display.FLAG_PRIVATE != 0) add("PRIVATE")
        if (flags and Display.FLAG_SECURE != 0) add("SECURE")
        if (flags and Display.FLAG_SUPPORTS_PROTECTED_BUFFERS != 0) add("PROTECTED_BUFFERS")
        if (flags and Display.FLAG_ROUND != 0) add("ROUND")
    }.ifEmpty { listOf("none") }.joinToString("|")
}
