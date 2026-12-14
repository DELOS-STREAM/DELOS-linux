package com.limelight.shell

import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.EaseSpring

/**
 * What is particular to the stream menu's motion: the delays and durations of the dock's entrance and exit, which run
 * on one clock in milliseconds (docs/prototype/delos-gui.html, `#quickmenu`; every element takes its own progress from
 * the clock with [Motion.progress], like the prototype's per-element animations with a delay), and the page morph of
 * the popover. The easings, the common durations, the springs and the progress arithmetic are the shared
 * [Motion] language, which every screen uses.
 */
internal object StreamMenuMotion {
    // Durations, milliseconds
    const val STAGGER_TILE = 42
    const val EXIT_STAGGER = 8
    const val DOCK = 640

    // The entrance of the dock (delays from the moment the menu opens)
    const val TILE_DELAY = 100
    const val LABEL_EXTRA_DELAY = 140
    const val HEAD_DELAY = 60
    const val CAPTION_DELAY = 520
    const val LABEL_DURATION = (Motion.ENTER * .8f).toInt()

    // A page that is replaced by another page of the same tile: its rows leave, then the new rows enter
    const val MORPH_ROWS_OUT = 140
    const val MORPH_SWAP = 150L
    const val MORPH_TITLE = 360
    const val HELP_DURATION = 300
    const val HELP_FIRST_DELAY = 260
    const val HELP_FIRST_DURATION = 400

    // A text that changes with what its row is (DELOS Pearl's mode, owner's variant D, 2026-12-14): the old one fades out, the new one
    // fades in after it, and a box between two widths follows on the geometry spring
    const val SWAP_OUT = 140
    const val SWAP_IN_DELAY = 110
    const val SWAP_IN = 320

    /** A wider text being made room for shows once its box lacks less than this (stage pixels), fading in over that distance. */
    const val SWAP_ROOM = 40f

    /** The fade at the clipped end of a text whose box is still growing, stage pixels. */
    const val SWAP_EDGE = 14f

    fun tileDelay(index: Int): Int = Motion.staggerDelay(index, TILE_DELAY, STAGGER_TILE)

    fun labelDelay(index: Int): Int = tileDelay(index) + LABEL_EXTRA_DELAY

    /** Both the tile and its shared ring sample this exact entrance clock and curve. */
    fun tileProgress(time: Float, index: Int): Float = Motion.progress(time, tileDelay(index), Motion.ENTER, EaseSpring)

    /** The tile's exit starts later the further left it is: the last one leaves first. */
    fun exitDelay(index: Int): Int = Motion.reverseStaggerDelay(index, BarItem.entries.size, EXIT_STAGGER)

    /** The time the whole entrance of the dock needs, milliseconds. */
    val ENTER_TOTAL: Int = maxOf(
        tileDelay(BarItem.entries.size - 1) + Motion.ENTER,
        CAPTION_DELAY + Motion.ENTER,
        labelDelay(BarItem.entries.size - 1) + LABEL_DURATION,
    )

    /** The time the whole exit needs, milliseconds: the first tile starts last. */
    val EXIT_TOTAL: Int = exitDelay(0) + Motion.EXIT

    /** The menu's window closes this long after the exit starts: the exit, then the 80 ms the prototype waits before it hides the menu. */
    const val CLOSE = Motion.EXIT + 80
}
