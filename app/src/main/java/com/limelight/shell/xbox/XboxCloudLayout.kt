package com.limelight.shell.xbox

import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.StatusBarLayout
import com.limelight.shell.ui.contentArea
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where everything of the cloud's page stands on a stage, in stage px (owner, 2026-12-28; prototype C): the player's strip, the box with the
 * games played last, the tabs and the grid of 2:3 covers. The strip and the box scroll away with the covers; the tabs stop at the content
 * area's top. [columns]: the player's own number of covers a row, null the stage's.
 * [searching]: the results stand under the search field in one place, and over a [keyboard] that high, which holds the field itself, in the field's place.
 */
internal class XboxCloudLayout(stage: StageMetrics, val hasRecent: Boolean, columns: Int? = null, searching: Boolean = false, keyboard: Float = 0f) {
    /** The app's compact layout; [narrow] is about square (the lower screen of a two-screen handheld), [flat] a phone. */
    val compact = stage.shape == StageShape.COMPACT
    val narrow = stage.stageWidth < Compact.NARROW_STAGE

    /** Held upright (a tablet): what stands beside another thing has too little room. */
    val upright = stage.stageHeight > stage.stageWidth
    val flat = !narrow && stage.stageHeight < FLAT_HEIGHT
    private val tight = compact || flat

    val left = StatusBarLayout.edge(stage.safe.left)
    val width = stage.stageWidth - left - StatusBarLayout.edge(stage.safe.right)
    val top = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top

    /** Where the covers end, above the hint bar's glyphs. */
    val bottom = minOf(stage.stageHeight - ScreenInsets.footerContent(ScreenFooter.HINT_BAR, stage.safe.bottom) - 10f, if (keyboard > 0f) stage.stageHeight - keyboard - 14f else Float.MAX_VALUE)

    val gap = if (flat) 16f else if (narrow) 18f else 24f

    // The box: half a card always looks out at its end, so it reads as a row that goes on
    val boxPad = if (tight) 34f else 40f
    private val boxAir = if (tight) 22f else 28f
    val boxTitleHeight = if (tight) 34f else 38f
    val boxTitleY = boxAir - 8f
    val cardY = boxTitleY + boxTitleHeight + 32f

    /** How the head gives way on a stage too short for it: smaller cards first, then no strip; a part of the first covers always shows. */
    private val head: Pair<Float, Float> = run {
        val cards = if (narrow) 2.5f else if (flat) 5.5f else if (compact) 3.5f else 4.5f
        val strip = if (flat) 84f else if (narrow) 100f else 112f
        listOf(cards to strip, cards + 1f to strip, cards + 1f to 0f).run {
            firstOrNull { (cards, strip) ->
                val box = if (hasRecent) cardY + cardWidth(cards) * 9f / 16f + 10f + boxAir + gap else 0f
                top + (if (strip > 0f) strip + gap else 0f) + box + TABS_HEIGHT + 30f + LEAST_COVERS <= bottom
            } ?: last()
        }
    }
    /** 0: there is no strip. */
    val stripHeight = head.second
    val cardWidth = cardWidth(head.first)
    val cardHeight = (cardWidth * 9f / 16f).roundToInt().toFloat()
    val boxY = if (stripHeight > 0f) stripHeight + gap else 0f
    val boxHeight = if (hasRecent) cardY + cardHeight + 10f + boxAir else 0f

    /** The tabs' top while nothing is scrolled; scrolled they stand at [top]. */
    val tabsY = top + (if (hasRecent) boxY + boxHeight else stripHeight) + gap
    /** The first row's top while nothing is scrolled, and the line under the tabs that stand at [top]. */
    val pinnedY = top + TABS_HEIGHT + 30f
    val gridY = if (searching) (if (keyboard > 0f) top + 20f else pinnedY) else tabsY + TABS_HEIGHT + if (flat) 24f else 30f

    /** How far the page scrolls until the tabs stand still. */
    val fold get() = if (gridY > pinnedY) gridY - pinnedY else 0f

    private val view = bottom - (if (searching) gridY else pinnedY) - 10f
    private val tallest = max(200f, view - 24f) / COVER_RATIO

    /** The numbers of covers a row this stage can show: none too small to read, none taller than what lies between the tabs and the hints. */
    val choices: IntRange = COLUMNS.filter { n -> fitted(n).first.let { it >= SMALLEST && min(it, tallest) >= .74f * it } }
        .let { if (it.isEmpty()) COLUMNS.last..COLUMNS.last else it.first()..it.last() }
    private val found = min(330f, view - 14f).coerceAtLeast(120f)
    val columns = if (searching) max(3, floor((width + 36f) / (found / COVER_RATIO + 36f)).toInt()) else (columns ?: if (narrow) 4 else if (compact && !flat) 5 else 6).coerceIn(choices)

    val coverWidth = floor(min(fitted(this.columns).first, if (searching) found / COVER_RATIO else tallest))
    val coverHeight = (coverWidth * COVER_RATIO).roundToInt().toFloat()
    val gapX = ((width - this.columns * coverWidth) / (this.columns - 1)).let { if (searching) min(it, 46f) else it }
    val gapY = ceil(2 * reach(coverHeight) + 8f)
    val pitch = coverHeight + gapY

    private fun cardWidth(shown: Float) = (width - boxPad - floor(shown) * CARD_GAP) / shown

    /** The cover's width and the room between two of them (two rings and air) for [n] a row. */
    private fun fitted(n: Int): Pair<Float, Float> {
        var gapX = 40f
        var cover = 0f
        repeat(4) {
            cover = (width - (n - 1) * gapX) / n
            gapX = ceil(2 * reach(cover) + 8f)
        }
        return cover to gapX
    }

    fun rows(count: Int): Int = (count + columns - 1) / columns

    /** The furthest the page of [count] games scrolls: the last row stands whole above the hints. */
    fun end(count: Int): Float = max(0f, gridY + rows(count) * pitch - gapY + reach(coverHeight) + 8f - bottom)

    /**
     * Where the page rests with the focus in [row], coming from [y] of a grid with [count] games: the shortest way to a place where the row
     * clears the fade under the tabs and the next row's, centred where there is only room for one. The first row goes back to the page's
     * top only where it fits there; below it the tabs always stand at the top, so the page never rests half folded.
     */
    fun rest(row: Int, y: Float, count: Int): Float {
        val ring = reach(coverHeight)
        if (row == 0 && gridY + coverHeight + ring <= bottom + 6f) return 0f
        val top0 = gridY + row * pitch
        val high = pinnedY + FADE - 26f
        val low = bottom - coverHeight - ring - 26f
        val to = if (low - high < pitch * .75f) top0 - (if (low > high) (high + low) / 2 else max(pinnedY, low)) else y.coerceIn(top0 - low, top0 - high)
        return max(to, fold).coerceIn(0f, max(end(count), 0f))
    }

    companion object {
        val COLUMNS = 3..6

        /** The most covers a row at all: small search results on a wide stage. */
        const val MOST = 24
        const val TABS_HEIGHT = 64f
        const val CARD_GAP = 37f
        const val COVER_RATIO = 1.5f
        /** The covers' fade under the standing tabs. */
        const val FADE = 104f
        private const val SMALLEST = 158f
        private const val LEAST_COVERS = 60f
        private const val FLAT_HEIGHT = 960f

        /** The kind of a stage: the player's own number of covers belongs to it. */
        fun kind(stage: StageMetrics): String = when {
            stage.stageWidth < Compact.NARROW_STAGE -> "narrow"
            stage.stageHeight < FLAT_HEIGHT -> "flat"
            stage.shape == StageShape.COMPACT -> "compact"
            else -> "wide"
        }

        /** How far a focused cover of this [size] reaches past itself: its growth, its ring and the ring's distance. */
        fun reach(size: Float) = .0275f * size + 10.55f
    }
}
