package com.limelight.shell

import com.limelight.shell.platform.ShellKeys

/**
 * The stream menu's tour (owner, 2026-12-22, on the Steam Deck: "it should guide me from left to right; when a hint wants a tile pressed,
 * it waits until I close that popup, then the next one appears"). The first time the menu opens it walks the dock from left to right, one
 * hint at a time over the tile it explains, which holds the focus. A tile that opens a page in the menu ([Kind.TRY]: Overlay, Bitrate or
 * Brightness, Upscaler, Frame generation, More) asks to be tried: A opens it, the hint waits while it is open and the next step comes when
 * it closes. A tile that leaves the menu or the stream ([Kind.INFO]: Resume, Keyboard, Disconnect, Quit) is only explained. Right goes to
 * the next step, Left back, B ends the tour for good; closing the menu pauses it at its step and the next opening goes on there.
 */
internal object StreamMenuTour {
    enum class Kind { INFO, TRY }

    data class Step(val item: BarItem, val kind: Kind)

    /** The ids of the tour hint's chips ([com.limelight.shell.ui.HintChip]). */
    const val CHIP_NEXT = "next"
    const val CHIP_BACK = "back"
    const val CHIP_END = "end"

    /** The tour over the dock's [tiles] in their order (each with whether it opens a page in the menu). */
    fun steps(tiles: List<Pair<BarItem, Boolean>>): List<Step> =
        tiles.map { (item, opensPage) -> Step(item, if (opensPage) Kind.TRY else Kind.INFO) }

    /**
     * What [keyCode] does to the tour on [step]: Right and Left move ([TourKey.NEXT], [TourKey.BACK]); B, Esc and the system's Back end it;
     * A, Enter or the D-pad's centre tries a [Kind.TRY] tile (it opens; the tour waits) or does an [Kind.INFO] tile's action, which the
     * tour counts as read ([TourKey.ACT]); every other key is the menu's.
     */
    fun key(keyCode: Int, step: Step): TourKey = when (keyCode) {
        ShellKeys.KEYCODE_DPAD_RIGHT -> TourKey.NEXT
        ShellKeys.KEYCODE_DPAD_LEFT -> TourKey.BACK
        ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_ESCAPE, ShellKeys.KEYCODE_BACK -> TourKey.END
        ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_ENTER, ShellKeys.KEYCODE_DPAD_CENTER, ShellKeys.KEYCODE_NUMPAD_ENTER ->
            if (step.kind == Kind.TRY) TourKey.TRY else TourKey.ACT
        else -> TourKey.PASS
    }
}

internal enum class TourKey { NEXT, BACK, END, TRY, ACT, PASS }

/**
 * One opening of the menu with the tour on: its [steps] from [start] (the step a closed menu paused it at). [trying]: the step's tile is
 * open, its hint waits; [ended]: past the last step or ended with B, for good.
 */
internal class TourRun(val steps: List<StreamMenuTour.Step>, start: Int) {
    var index = start.coerceIn(0, maxOf(0, steps.lastIndex))
        private set
    var trying = false
        private set
    var ended = steps.isEmpty()
        private set

    val step: StreamMenuTour.Step get() = steps[index]

    /** The next step; past the last one the tour has ended. */
    fun next() {
        trying = false
        if (index >= steps.lastIndex) ended = true else index++
    }

    fun back() {
        trying = false
        if (index > 0) index--
    }

    fun end() {
        trying = false
        ended = true
    }

    /** The step's tile was tried: its page opened, the hint waits. */
    fun tried() {
        trying = true
    }

    /** The menu's page closed again: a tried step is done. */
    fun pageClosed() {
        if (trying) next()
    }
}
