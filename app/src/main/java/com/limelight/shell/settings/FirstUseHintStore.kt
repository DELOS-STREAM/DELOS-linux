package com.limelight.shell.settings

import com.limelight.shell.platform.Context
import com.limelight.shell.ui.FirstUseHints
import com.limelight.shell.ui.HintKind

/**
 * Which first-use hints ended (used or closed) and how often each showed ([FirstUseHints]); the device's, like the tutorial's
 * completion ([TutorialStore]). Replaying the tutorial shows them all again ([resetAll]).
 */
class FirstUseHintStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("delos_hints", Context.MODE_PRIVATE)

    /** Whether [kind] shows on this occasion. */
    fun shows(kind: HintKind): Boolean = FirstUseHints.eligible(prefs.getBoolean(doneKey(kind), false), prefs.getInt(shownKey(kind), 0))

    /** [kind] appeared once more. */
    fun shown(kind: HintKind) {
        prefs.edit().putInt(shownKey(kind), prefs.getInt(shownKey(kind), 0) + 1).apply()
    }

    /** [kind] ended for good: its feature was used, or it was closed. */
    fun finish(kind: HintKind) {
        prefs.edit().putBoolean(doneKey(kind), true).apply()
    }

    /** Whether [kind] ended for good ([finish]). */
    fun done(kind: HintKind): Boolean = prefs.getBoolean(doneKey(kind), false)

    /** The step a tour of [kind] paused at (the stream menu's, StreamMenuTour), 0 before it ran. */
    fun step(kind: HintKind): Int = prefs.getInt(stepKey(kind), 0)

    /** The tour of [kind] paused at [step]. */
    fun pause(kind: HintKind, step: Int) {
        prefs.edit().putInt(stepKey(kind), step).apply()
    }

    fun resetAll() {
        prefs.edit().clear().apply()
    }

    private fun doneKey(kind: HintKind) = "done_" + kind.key
    private fun shownKey(kind: HintKind) = "shown_" + kind.key
    private fun stepKey(kind: HintKind) = "step_" + kind.key
}
