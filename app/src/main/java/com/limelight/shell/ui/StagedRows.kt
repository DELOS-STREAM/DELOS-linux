package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos

/**
 * How many of a settings list's [count] rows are laid out now: a new list ([list]: its tab) starts with the first row and takes one more in each
 * frame, as rows enter one after the other anyway ([staggerEntrance]); all of them in one frame held a handheld's screen for 80 ms, a TV's for
 * a quarter of a second (docs/gui/PERFORMANCE.md). [first]: the row the focus goes to. A TV rests between the first screen and what lies under it.
 * Each row reads the number in a [StagedRow] of its own: read by the list, every step composed all the rows before the new one again.
 */
@Composable
internal fun stagedRows(list: Any?, count: Int, first: () -> Int): IntState {
    val tv = rememberTv()
    val start = remember(list) { StagedRows.start(Snapshot.withoutReadObservation(first), tv) }
    val shown = remember(list) { mutableIntStateOf(start) }
    val all by rememberUpdatedState(count)
    LaunchedEffect(list) {
        while (shown.intValue < all) {
            repeat(StagedRows.wait(shown.intValue, start, tv)) { withFrameNanos { } }
            shown.intValue++
        }
        // A row that a setting adds later shows at once
        shown.intValue = Int.MAX_VALUE
    }
    return shown
}

/** What belongs to the row at [index] of a list of which [laidOut] rows are there ([stagedRows]). */
@Composable
internal fun StagedRow(index: Int, laidOut: IntState, content: @Composable () -> Unit) {
    val there by remember(index, laidOut) { derivedStateOf { index < laidOut.intValue } }
    if (there) content()
}

internal object StagedRows {
    /** The rows a TV's screen shows at the most. */
    const val SCREEN = 6

    /** The frames a TV waits between the first screen and what lies under it: the screen's entrance and the ring's way to its row. */
    const val REST = 30

    /**
     * The rows of the first frame when the focus goes to the row at [first] (-1: none yet). Off a TV a list that opens further down has the
     * screen under that row too, so it stops scrolling where the whole list would.
     */
    fun start(first: Int, tv: Boolean): Int = if (first <= 0) 1 else first + 1 + if (tv) 0 else SCREEN

    /** How many frames pass before one more than [shown] rows are laid out, of a list that began with [start]. */
    fun wait(shown: Int, start: Int, tv: Boolean): Int = if (tv && shown == start - 1 + SCREEN) REST else 1
}
