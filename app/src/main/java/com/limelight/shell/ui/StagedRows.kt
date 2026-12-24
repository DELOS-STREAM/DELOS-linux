package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos

/**
 * How many of a settings list's [count] rows are laid out now. On a TV a new list ([list]: its tab) starts with the rows down to the one the
 * focus goes to ([first]) and takes one more in each frame until its first screen is full, then rests until the screen has come in and takes
 * the rest: all of them in one frame held the screen back for a quarter of a second (docs/gui/PERFORMANCE.md). Everywhere else all at once.
 */
@Composable
internal fun stagedRows(list: Any?, count: Int, first: Int): Int {
    if (!rememberTv()) return count
    val start = remember(list) { StagedRows.start(first) }
    var shown by remember(list) { mutableIntStateOf(start) }
    val all by rememberUpdatedState(count)
    LaunchedEffect(list) {
        while (shown < all) {
            repeat(StagedRows.wait(shown, start)) { withFrameNanos { } }
            shown++
        }
    }
    return minOf(shown, count)
}

internal object StagedRows {
    /** The rows a TV's screen shows at the most. */
    const val SCREEN = 6

    /** The frames between the first screen and what lies under it: the screen's entrance and the ring's way to its row. */
    const val REST = 30

    /** The rows of the first frame when the focus goes to the row at [first] (-1: none yet). */
    fun start(first: Int): Int = first.coerceAtLeast(0) + 1

    /** How many frames pass before one more than [shown] rows are laid out, of a list that began with [start]. */
    fun wait(shown: Int, start: Int): Int = if (shown == start - 1 + SCREEN) REST else 1
}
