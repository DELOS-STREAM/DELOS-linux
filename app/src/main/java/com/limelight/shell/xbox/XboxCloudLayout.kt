package com.limelight.shell.xbox

import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FIELD_HEIGHT
import com.limelight.shell.ui.FIELD_LOOK
import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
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
 * Where everything of the cloud's page stands on a stage, in stage px (owner, 2026-12-28; prototype C): the player, the
 * games played last, the tabs and the grid of 2:3 covers. The player and those games scroll away with the covers; the tabs stop at the content
 * area's top. [columns]: the player's own number of covers a row, null the stage's.
 * [searching]: the results stand under the search field in one place, and over a [keyboard] that high, which holds the field itself, in the field's place.
 */
internal class XboxCloudLayout(stage: StageMetrics, val hasRecent: Boolean, columns: Int? = null, private val searching: Boolean = false, private val keyboard: Float = 0f) {
    /** The app's compact layout; [narrow] is about square (the lower screen of a two-screen handheld), [flat] a phone. */
    val compact = stage.shape == StageShape.COMPACT
    val narrow = stage.stageWidth < Compact.NARROW_STAGE

    /** Held upright (a tablet): what stands beside another thing has too little room. */
    val upright = stage.stageHeight > stage.stageWidth
    val flat = !narrow && stage.stageHeight < FLAT_HEIGHT
    private val tight = compact || flat

    val left = StatusBarLayout.edge(stage.safe.left)
    val width = stage.stageWidth - left - StatusBarLayout.edge(stage.safe.right)
    private val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val top = area.top

    /** Where the covers and their focus end: the content area's limit, over a [keyboard] the focus air above it. */
    val bottom = minOf(stage.stageHeight - area.bottom, if (keyboard > 0f) stage.stageHeight - keyboard - FocusSpacing.AIR else Float.MAX_VALUE)

    /** The search field's top: its ring starts at the content area's. */
    val fieldY = top + FIELD_LOOK.reach(FIELD_HEIGHT)

    /** What the covers start under once the page is scrolled, and how far from it, their focus' own reach not counted. */
    private val pinned = if (!searching) top + TABS_HEIGHT else if (keyboard > 0f) top else fieldY + FIELD_HEIGHT
    private val air = if (searching && keyboard > 0f) 0f else FocusSpacing.AIR

    /** The room from [pinned] to a cover this high: neither its focus nor the one above it comes nearer than the focus air. */
    private fun under(cover: Float) = ceil(air + max(COVER.reach(cover), if (searching && keyboard == 0f) FIELD_LOOK.reach(FIELD_HEIGHT) else 0f))

    /** The tallest cover that stands between [pinned] and [bottom] with its focus. */
    private val tallest = max(LEAST_COVER, floor((bottom - pinned - air - 1f - 2 * COVER.reach(0f)) / COVER.scale))
    private val widest = tallest / COVER_RATIO

    /** The stage's own number of covers a row. */
    private val usual = if (narrow) 4 else if (compact && !flat) 5 else 6

    /**
     * The numbers of covers a row this stage offers: none too small to read, and only where the covers fill the row. A cover grows no higher than what
     * lies between the tabs and the hints; where that leaves gaps over [WIDEST_GAP] of the usual number's, the number is not offered.
     */
    val choices: IntRange = COLUMNS.filter { it == usual || fitted(it) >= SMALLEST && gap(it) <= WIDEST_GAP * gap(usual) }.let { offered ->
        // Without a hole: L2 and R2 go one by one
        generateSequence(usual) { n -> (n - 1).takeIf { it in offered } }.last()..generateSequence(usual) { n -> (n + 1).takeIf { it in offered } }.last()
    }
    private val found = min(330f, tallest) / COVER_RATIO
    val columns = if (searching) max(3, floor((width + 36f) / (found + 36f)).toInt()) else (columns ?: usual).coerceIn(choices)

    val coverWidth = floor(min(fitted(this.columns), if (searching) found else widest))
    val coverHeight = (coverWidth * COVER_RATIO).roundToInt().toFloat()
    val gapX = ((width - this.columns * coverWidth) / (this.columns - 1)).let { if (searching) min(it, 46f) else it }
    val gapY = ceil(COVER.minGap(coverHeight))
    val pitch = coverHeight + gapY

    /** The covers' fades under the standing tabs and over the hints, where they are gone. Where only one row fits both give way, so its focus stays clear. */
    private val fades = min(FADE_TOP + FADE_END, max(0f, bottom - pinned - air - 1f - coverHeight - 2 * COVER.reach(coverHeight)))
    val fadeTop = fades * FADE_TOP / (FADE_TOP + FADE_END)
    val fadeEnd = fades - fadeTop

    /**
     * Between the page's blocks (the player, "Continue playing", the tabs), which stand on the page without boxes or lines: always from one's
     * visible edge to the next one's (owner, 2026-12-29). A focused card or tool keeps the focus air inside it.
     */
    val blockGap = if (tight) 44f else 52f

    val titleHeight = if (tight) 34f else 38f
    /** From the title's line to the top of its capitals: what is seen of it begins there. */
    val titleInset = if (tight) 8f else 7f

    private val shownCards = if (narrow) 2.5f else if (flat) 6.5f else if (compact) 3.5f else 4.5f

    /** The least room for a name on a card: twelve letters and the dots after them, in the size the text really has. */
    private val nameRoom = NAME_EMS * stage.textPx(CARD_NAME)

    /** How wide a card is and the room to the next one when [shown] of them fit: half a card always looks out at the covers' right edge, and the row runs on to the screen's. */
    private fun cardFit(shown: Float): Pair<Float, Float> {
        var width = 0f
        var gap = 0f
        repeat(4) {
            gap = ceil(CARD.minGap(width))
            width = (this.width - floor(shown) * gap) / shown
        }
        return width to gap
    }

    /** The player's row. */
    val stripDisc = if (tight) 60f else 72f
    val stripTitle = if (tight) 25f else 28f
    val stripNote = if (tight) 22f else 24f
    /** Both its lines whole, also where the smallest text size makes them higher than its picture. */
    val stripHeight = max(stripDisc, ceil((stage.textPx(stripTitle) + stage.textPx(stripNote)) * LINE + STRIP_GAP))

    /** The cards of "Continue playing": as high as 16:9 cards of which [tall] fit. A lower card is no narrower than its game's name needs: it gets wider than 16:9 instead. */
    private inner class Cards(tall: Float) {
        private val fit = generateSequence(if (flat) 5.5f else shownCards) { it - 1f }.takeWhile { it >= 2.5f }.map(::cardFit).toList().let { fits -> fits.firstOrNull { it.first - 2 * FocusSpacing.AIR >= nameRoom } ?: fits.last() }
        val width = fit.first
        val gap = fit.second
        val height = (cardFit(tall).first * 9f / 16f).roundToInt().toFloat()
        val y = ceil(titleHeight + FocusSpacing.AIR + CARD.reach(height))
    }

    /**
     * How the head gives way on a stage too short for it: the cards get smaller, down to [LOW_CARD] high. Where still no covers would show the
     * page opens one block down ([opening]).
     */
    private val cards: Cards = run {
        val sizes = (0..4).map { Cards(shownCards + it) }.filterIndexed { i, cards -> i == 0 || cards.height >= LOW_CARD }
        sizes.firstOrNull { shows(it, 0f) } ?: sizes.last()
    }
    private fun shows(cards: Cards, scrolled: Float) = tabs(cards) - scrolled + TABS_HEIGHT + under(coverHeight) + LEAST_COVERS <= bottom

    private fun tabs(cards: Cards): Float = top + (if (hasRecent) rowY + cards.y + cards.height else stripHeight) + blockGap - TAB_INSET

    val cardWidth = cards.width
    val cardHeight = cards.height
    val cardGap = cards.gap

    /** "Continue playing" from the page's top, and its cards from its own. */
    val rowY get() = stripHeight + blockGap - titleInset
    val cardY = cards.y
    val rowHeight = if (hasRecent) cardY + cardHeight else 0f

    /** The tabs' top while nothing is scrolled; scrolled they stand at [top]. */
    val tabsY = tabs(cards)

    /** How far the page is scrolled while the focus is on the cards or the tabs: past the player where the covers would not show otherwise; Up from the cards brings him back. */
    val opening = if (searching || !hasRecent || shows(cards, 0f)) 0f else rowY
    /** The first row's top while nothing is scrolled, and the line under the tabs that stand at [top]. */
    val pinnedY = pinned + under(coverHeight)
    val gridY = if (searching) pinnedY else tabsY + TABS_HEIGHT + under(coverHeight)

    /** How far the page scrolls until the tabs stand still. */
    val fold get() = if (gridY > pinnedY && !searching) gridY - pinnedY else 0f

    /** The cover's width for [n] a row, with the room two of them need between them. */
    private fun fitted(n: Int): Float {
        var cover = 0f
        repeat(4) { cover = (width - (n - 1) * ceil(COVER.minGap(cover))) / n }
        return cover
    }

    /** The room between the covers of [n] a row. */
    private fun gap(n: Int): Float = (width - n * floor(min(fitted(n), widest))) / (n - 1)

    fun rows(count: Int): Int = (count + columns - 1) / columns

    /** The furthest the page of [count] games scrolls: the last row stands whole above the hints, its focus included. A page that needs more than a [part] of the head's room scrolls until the tabs stand. */
    fun end(count: Int): Float = part(count) ?: whole(count).let { if (it > opening && it < fold) fold else it }

    /**
     * Where a list so short that it does not need the whole head's room leaves the page, whatever has the focus: the head folds only as far as
     * the games need, so half the screen is never empty (2026-12-29). First the player goes, then the title of the games played last;
     * their cards may lose [CARDS_GO] of their height at the content's top. Null: the list needs more.
     */
    private fun part(count: Int): Float? {
        if (searching || !hasRecent) return null
        val need = whole(count)
        val cards = rowY + cardY
        return when {
            need <= opening -> opening
            need <= rowY -> rowY
            need <= cards + CARDS_GO * cardHeight -> max(need, cards)
            else -> null
        }?.takeIf { it < fold }
    }

    /** Where a page of [count] games goes by itself when it stands at [y], further than its end, as after a longer list; null: it stays. */
    fun back(y: Float, count: Int): Float? = end(count).takeIf { y > it + 1f }

    /** The room under the last row that lets a short list scroll that far; [at]: where the page stands now, if further, as when it comes from a longer list. */
    fun tail(count: Int, at: Float = 0f): Float = max(end(count), min(at, fold)) - whole(count)
    private fun whole(count: Int) = max(0f, gridY + rows(count) * pitch - gapY + COVER.reach(coverHeight) - bottom)

    /**
     * Where the page rests with the focus in [row], coming from [y] of a grid with [count] games: the shortest way to a place where the row
     * and its focus clear both fades, halfway between them where there is only room for one. The first row goes back to the page's
     * top only where it fits there; below it the tabs always stand at the top, except over a list that needs only a [part] of the head's room.
     */
    fun rest(row: Int, y: Float, count: Int): Float {
        part(count)?.let { return it }
        val ring = COVER.reach(coverHeight)
        if (row == 0 && gridY - opening + coverHeight + ring <= bottom) return opening
        val top0 = gridY + row * pitch
        val high = pinnedY + fadeTop
        val low = bottom - fadeEnd - ring - coverHeight
        val to = if (low - high < pitch * .75f) top0 - ((high + low) / 2).coerceIn(pinnedY, max(pinnedY, bottom - ring - coverHeight)) else y.coerceIn(top0 - low, top0 - high)
        return max(to, fold).coerceIn(0f, max(end(count), 0f))
    }

    companion object {
        val COLUMNS = 3..6

        /** The most covers a row at all: small search results on a wide stage. */
        const val MOST = 24
        const val TABS_HEIGHT = 64f
        /** The tab's pill stands this far inside its line. */
        const val TAB_INSET = 2f

        /** What the focus adds to a cover, to a card of the row and to a tool of the bar. */
        val COVER = FocusLook(1.055f, RING.gap, RING.width)
        val CARD = FocusLook(1.03f, RING.gap, RING.width)
        val TOOL = FocusLook(FocusSpacing.PILL.scale, RING.gap, RING.width)
        const val COVER_RATIO = 1.5f
        private const val FADE_TOP = 104f
        const val FADE_END = 84f
        private const val SMALLEST = 158f

        /** A row is filled by covers, not by gaps (owner, 2026-12-29): the widest gap of an offered number against the usual one's. */
        const val WIDEST_GAP = 1.35f
        private const val LEAST_COVERS = 60f

        /** How much of the height of the cards played last a short list may take. */
        private const val CARDS_GO = .4f
        private const val LEAST_COVER = 160f
        private const val LOW_CARD = 104f

        /** The size of a card's name. */
        const val CARD_NAME = 24f
        /** A line of Figtree against its size. */
        private const val LINE = 1.2f
        /** Between the strip's lines. */
        const val STRIP_GAP = 4f

        /** What an empty list needs: its title on two lines, the note and a button with its focus. */
        const val MESSAGE_ROOM = 260f

        /** The page's layout; where "Continue playing" would leave no room for the message of an [empty] list, it goes. */
        fun of(stage: StageMetrics, recent: Boolean, empty: Boolean, columns: Int?, searching: Boolean = false, keyboard: Float = 0f): XboxCloudLayout {
            val whole = XboxCloudLayout(stage, recent, columns, searching, keyboard)
            return if (recent && empty && !searching && whole.bottom - whole.gridY < MESSAGE_ROOM) XboxCloudLayout(stage, false, columns) else whole
        }
        private const val NAME_EMS = 10.4f
        private const val FLAT_HEIGHT = 960f

        /** The kind of a stage: the player's own number of covers belongs to it. */
        fun kind(stage: StageMetrics): String = when {
            stage.stageWidth < Compact.NARROW_STAGE -> "narrow"
            stage.stageHeight < FLAT_HEIGHT -> "flat"
            stage.shape == StageShape.COMPACT -> "compact"
            else -> "wide"
        }
    }
}

/**
 * What the tabs' line shows beside the tools: the first look that fits gives up the shoulder badges, then the counts of the tabs that are not
 * chosen, then the words of the switch. Everything in stage px.
 */
internal data class CloudTabsFit(val badges: Boolean, val counts: Boolean, val words: Boolean) {
    companion object {
        /** The least room between the tabs and the tools. */
        const val GAP = 16f

        /**
         * [tabs]: each tab's width without its count, [counts]: each count's, of which the [chosen] one always shows; [badges]: both badges' width,
         * null where none are shown; [everyCount]: there is room for all counts by design; [words]: the switch with its words; [tools]: the two round ones.
         */
        fun of(room: Float, tabs: List<Float>, counts: List<Float>, chosen: Int, badges: Float?, everyCount: Boolean, words: Float, tools: Float): CloudTabsFit {
            fun width(look: CloudTabsFit) = tabs.sum() + (if (look.counts) counts.sum() else counts.getOrElse(chosen) { 0f }) + (if (look.badges) badges ?: 0f else 0f) +
                GAP + tools + if (look.words) words else 60f
            val all = CloudTabsFit(badges != null, everyCount, words = true)
            return listOf(all, all.copy(badges = false), all.copy(badges = false, counts = false), CloudTabsFit(badges = false, counts = false, words = false)).let { looks -> looks.firstOrNull { width(it) <= room } ?: looks.last() }
        }
    }
}
