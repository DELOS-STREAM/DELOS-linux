package com.limelight.shell.xbox

import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.StatusBarLayout

/**
 * The XBOX side's one line (owner, 2026-12-27; docs/DESIGN_SYSTEM.md, "Start screen layouts"): the consoles' circles on the left, exactly the
 * PC side's, and the Game Pass tile on the right. While both fit they are one group in the middle of the stage; else the tile stands at the
 * content's right edge and only the circles scroll, never under it. The line's height is the PC and PlayStation sides', which this never
 * changes. Pure; stage pixels. `XboxLineFitTest`.
 */
internal object XboxLineFit {
    /** Between the last circle's item and the tile: clearly more than between two circles ([CircleRowLayout.GAP]). */
    val AIR = CircleRowLayout.GAP.gap + 36f

    /** The circles' own scroll area ends this far from the tile. */
    const val CLEAR = FocusSpacing.AIR

    /** Where the scrolled circles start to fade, from the end of their area: the next circle still shows that there is more. */
    const val FADE = 90f

    /**
     * [scrolls]: the circles do. [rowX], [rowWidth]: the circles' scroll area with the anchor's room at its start; [tileX]: null without a tile.
     * [whole]: how many circles show whole beside the tile while the first has the focus.
     */
    data class Fit(val scrolls: Boolean, val rowX: Float, val rowWidth: Float, val tileX: Float?, val tile: Int, val whole: Int)

    /** The circles' items ([items] wide, [gap] apart, circles [side] across) on a [stage] wide, with a tile in the first of its [tiles] widths that fits; none without one. */
    fun choose(items: List<Float>, gap: Float, side: Float, stage: Float, safeLeft: Float, safeRight: Float, tiles: List<Float>): Fit {
        val start = CircleRowLayout.logoStart(safeLeft, side)
        val left = StatusBarLayout.edge(safeLeft)
        val right = stage - StatusBarLayout.edge(safeRight)
        val row = items.sum() + (items.size - 1).coerceAtLeast(0) * gap
        if (tiles.isEmpty()) return Fit(row > stage - start - CircleRowLayout.logoStart(safeRight, side), 0f, stage, null, 0, items.size)
        val reach = CircleRowLayout.LOOK.reach(side)
        // The group stands on the stage's middle, as every other line of the screen
        tiles.forEachIndexed { i, tile ->
            val x = (stage - row - AIR - tile) / 2f
            if (x - reach >= left && x + row + AIR + tile <= right) return Fit(false, x - start, row + 2f * start, x + row + AIR, i, items.size)
        }
        fun whole(tile: Float): Int {
            var x = start
            return items.takeWhile { w -> (x + w <= right - tile - AIR + .5f).also { x += w + gap } }.size
        }
        // The widest tile that leaves two circles whole, else the narrowest one
        val pick = tiles.indexOfFirst { whole(it) >= 2 }.takeIf { it >= 0 } ?: tiles.lastIndex
        val tileX = right - tiles[pick]
        return Fit(true, 0f, tileX - CLEAR, tileX, pick, whole(tiles[pick]))
    }
}
