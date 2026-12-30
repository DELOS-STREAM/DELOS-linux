package com.limelight.binding.input.geranos

/**
 * Whether DELOS Geranos is over the running stream (docs/gui/GERANOS.md): [on] in the settings and, [onlyWithout] a controller, none there; the
 * stream menu's switch goes before that until a controller comes or goes. [controllers]: how many are there now, built in, USB and Bluetooth.
 */
class GeranosPresence(on: Boolean, onlyWithout: Boolean, controllers: Int) {
    /** The switch as it is stored. */
    var on = on; private set

    /** A change of the rule itself counts at once, whatever the menu's switch said. */
    var onlyWithout = onlyWithout
        set(value) { field = value; raised = false; turnedOn = false }

    /** The controllers that count: one that comes counts at once, one that goes until [settled]. */
    private var counted = controllers
    private var present = controllers

    /** The menu's switch shows the controls beside a controller; [turnedOn]: it also turned them on in the settings. */
    private var raised = false
    private var turnedOn = false

    val shown: Boolean get() = raised || on && (!onlyWithout || counted == 0)

    /** This many controllers are there now. True: fewer than counted, ask again with [settled] after [SETTLE_MS] without another change. */
    fun seen(controllers: Int): Boolean {
        present = controllers
        if (controllers > counted) count()
        return controllers < counted
    }

    /** What went has not come back. */
    fun settled() { if (present != counted) count() }

    private fun count() {
        counted = present
        raised = false
        turnedOn = false
    }

    /**
     * The menu's switch. Where only a controller keeps the controls away it shows them for now; hiding them again then leaves the
     * settings as they were, so they still come once the controller has gone.
     */
    fun choose(show: Boolean) {
        if (show == shown) return
        if (show) {
            turnedOn = !on
            on = true
            raised = true
        } else {
            if (!raised || turnedOn) on = false
            raised = false
            turnedOn = false
        }
    }

    companion object {
        /** How long a controller may be away before the controls come: our USB driver takes one over from Android, Bluetooth drops for a moment. */
        const val SETTLE_MS = 2_000L
    }
}
