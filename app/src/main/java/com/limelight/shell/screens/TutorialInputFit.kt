package com.limelight.shell.screens

import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusLook

/**
 * How "How do you play?" fits its content area (owner, 2026-12-13; docs/DESIGN_SYSTEM.md, "Content area"): the block of kicker,
 * heading, note and the two choice cards, including the focused card's growth and ring, stays inside the window minus the
 * header and the footer (the hint bar) minus [Compact.MARGIN] of clear space on both sides, centred there.
 *
 * It fits by scaling only the cards and their icons by one factor ([Fit.card]); the text and the gaps keep their size. The cards
 * stop shrinking where a card's title would come closer than [ICON_GAP] to its icon; when the block still does not fit, the whole
 * block scales by [Fit.block] (text included). The icon is a glyph and grows with the interface size like the text; where the
 * full-size card's text then comes within [ICON_GAP] of it (16:9 at 120 %), only the icon gives way ([Fit.icon], down to
 * [CARD_ICON_MIN], docs/DESIGN_SYSTEM.md L7). All sizes in stage pixels.
 *
 * A compact stage stacks the cards ([stack]): each card's icon stands beside its text, [ICON_GAP] apart, the text clear of the
 * "Connected" badge by the same gap, and the card as tall as its tallest content; the block then fits by [stackFit].
 */
internal object TutorialInputFit {
    const val CARD_WIDTH = 560f
    const val CARD_HEIGHT = 440f
    const val CARD_CORNER = 40f
    const val CARD_PADDING = 48f
    const val CARD_ICON = 150f

    /** The least a side-by-side card's icon gives way to its text at card scale 1: half its size at interface size 1. */
    const val CARD_ICON_MIN = CARD_ICON / 2f

    /** Heading under the kicker, note under the heading, cards under the note. */
    const val GAP_TITLE = 18f
    const val GAP_NOTE = 18f
    const val GAP_CARDS = 70f

    /** Clear space between a card's icon and its title: the gap between neighbouring blocks (docs/gui/SCREEN_SHAPES.md 6.1, rule 3). */
    const val ICON_GAP = 24f

    /** A card's title over its note. */
    const val TEXT_GAP = 12f

    /** The badge's distance from the card's top and end edges at card scale 1. */
    const val BADGE_INSET = 44f

    /** The stacked cards (compact): their widest, their icon at interface size 1, the gap under the note and between the cards. */
    const val STACK_WIDTH = 760f
    const val STACK_ICON = 110f
    const val STACK_GAP_CARDS = 50f
    const val STACK_GAP = 48f

    /** The stacked cards' smallest scale: their padding stays at least [ICON_GAP], the gap between neighbouring blocks. */
    const val STACK_MIN_SCALE = ICON_GAP / CARD_PADDING

    /** TutorialChoiceCard's focus look: focusEffects' ring at a 1.05 scale. */
    val LOOK = FocusLook(scale = 1.05f, outset = 5f, band = 5f)

    /**
     * [card] scales the cards and their icons; [block] the whole block; [top] is where the block starts; [icon] is the side-by-side
     * card's icon at card scale 1 as a share of its full size (`CARD_ICON` × the interface size), under 1 where the card's text needs the room.
     */
    data class Fit(val card: Float, val block: Float, val top: Float, val icon: Float = 1f)

    /** A part of a card, from its top-left corner. */
    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        /** Whether [other] stays at least [gap] away from this on some side. */
        fun clear(other: Bounds, gap: Float): Boolean =
            left >= other.right + gap || other.left >= right + gap || top >= other.bottom + gap || other.top >= bottom + gap
    }

    /**
     * A stacked card's content as measured at [textWidth][stackTextWidth]: its title's width and height, its note's height and its
     * badge's size (0 × 0 without one).
     */
    data class StackText(val titleWidth: Float, val titleHeight: Float, val noteHeight: Float, val badgeWidth: Float = 0f, val badgeHeight: Float = 0f) {
        val height: Float get() = titleHeight + TEXT_GAP + noteHeight
    }

    /** A stacked card [width] × [height] and its parts; the title and the note start at [text]'s left and top, [text] as wide as they wrap. */
    data class StackCard(val width: Float, val height: Float, val icon: Bounds, val text: Bounds, val title: Bounds, val note: Bounds, val badge: Bounds?)

    /** The stacked cards laid out at card scale [Fit.card] and how their block fits ([fit]); [gap] is between the two cards. */
    data class Stack(val cards: List<StackCard>, val fit: Fit) {
        val gap: Float get() = stackGap(cards.first().height)
    }

    /** The stacked cards' width in a stage [stageWidth] wide with [sides] of cutout: at most [STACK_WIDTH], the focused card clear of the margins. */
    fun stackWidth(stageWidth: Float, sides: Float): Float =
        minOf(STACK_WIDTH, stageWidth - sides - 2f * (Compact.MARGIN + LOOK.reach(STACK_WIDTH)))

    /** The width a stacked card [width] wide leaves its text beside an [icon] that size at card scale [scale]. */
    fun stackTextWidth(width: Float, icon: Float, scale: Float): Float = width - 2f * CARD_PADDING * scale - icon * scale - ICON_GAP

    /**
     * The stacked cards [width] wide at card [scale] (padding, icon, badge inset) with an [icon] that size at scale 1: the icon and
     * the text side by side, [ICON_GAP] apart and centred on each other, at each card's bottom; where the text would come within
     * [ICON_GAP] of the badge, it goes that gap below the badge. Both cards are as tall as the taller one needs.
     */
    fun stack(width: Float, icon: Float, cards: List<StackText>, scale: Float = 1f): List<StackCard> {
        val pad = CARD_PADDING * scale
        val glyph = icon * scale
        val inset = BADGE_INSET * scale
        val textLeft = pad + glyph + ICON_GAP
        fun layout(card: StackText, height: Float): StackCard {
            val row = maxOf(glyph, card.height)
            val rowTop = height - pad - row
            val textTop = rowTop + (row - card.height) / 2f
            val iconTop = rowTop + (row - glyph) / 2f
            val title = Bounds(textLeft, textTop, textLeft + card.titleWidth, textTop + card.titleHeight)
            val noteTop = title.bottom + TEXT_GAP
            val note = Bounds(textLeft, noteTop, width - pad, noteTop + card.noteHeight)
            val badge = if (card.badgeWidth > 0f) Bounds(width - inset - card.badgeWidth, inset, width - inset, inset + card.badgeHeight) else null
            return StackCard(width, height, Bounds(pad, iconTop, pad + glyph, iconTop + glyph),
                Bounds(textLeft, textTop, width - pad, textTop + card.height), title, note, badge)
        }
        val height = cards.maxOf { card ->
            val row = maxOf(glyph, card.height)
            // The row right under the top padding, unless its text would crowd the badge there: then the text starts the gap below it
            val high = layout(card, pad + row + pad)
            val badge = high.badge
            val rowTop = if (badge == null || (high.title.clear(badge, ICON_GAP) && high.note.clear(badge, ICON_GAP))) pad
            else maxOf(pad, badge.bottom + ICON_GAP - (row - card.height) / 2f)
            rowTop + row + pad
        }
        return cards.map { layout(it, height) }
    }

    /** The gap between the stacked cards [height] tall: [STACK_GAP], or more where the focused card's reach needs it (L4). */
    fun stackGap(height: Float): Float = maxOf(STACK_GAP, LOOK.minGap(height))

    /** The stacked block's height: the text [text] tall without its gaps over two cards [card] tall, the focused one's reach included. */
    fun stackHeight(text: Float, card: Float): Float = text + GAP_TITLE + GAP_NOTE + STACK_GAP_CARDS + 2f * card + stackGap(card) + LOOK.reach(card)

    /**
     * The stacked cards [width] wide with an [icon] that size, fitted to a content area from [areaTop], [areaHeight] tall under the
     * text [text] tall: the cards' padding and icon shrink (down to [STACK_MIN_SCALE]) until the block fits; when it still does not,
     * the whole block scales. [measure] gives both cards' text at a text width (it wraps as the icon and padding shrink).
     */
    fun stackFit(areaTop: Float, areaHeight: Float, text: Float, width: Float, icon: Float, measure: (Float) -> List<StackText>): Stack {
        fun at(scale: Float) = stack(width, icon, measure(stackTextWidth(width, icon, scale)), scale)
        fun fits(cards: List<StackCard>) = stackHeight(text, cards.first().height) <= areaHeight
        var scale = 1f
        var cards = at(1f)
        if (!fits(cards)) {
            // The block grows with the card scale (the text wraps less as it shrinks, never more): halve the interval
            var low = STACK_MIN_SCALE
            var high = 1f
            if (fits(at(low))) repeat(16) {
                val mid = (low + high) / 2f
                if (fits(at(mid))) low = mid else high = mid
            }
            scale = low
            cards = at(scale)
        }
        return Stack(cards, place(areaTop, areaHeight, stackHeight(text, cards.first().height), scale))
    }

    /** A block [height] tall centred in the area, scaled down as a whole where it is taller. */
    private fun place(areaTop: Float, areaHeight: Float, height: Float, card: Float): Fit {
        val block = (areaHeight / height).coerceAtMost(1f)
        return Fit(card, block, areaTop + (areaHeight - height * block) / 2f)
    }

    /** The block's height at card scale [card]: [text] is the kicker, heading and note together, without their gaps. */
    fun blockHeight(text: Float, card: Float): Float =
        text + GAP_TITLE + GAP_NOTE + GAP_CARDS + CARD_HEIGHT * card + LOOK.reach(CARD_HEIGHT * card)

    /**
     * The fit for a content area from [areaTop], [areaHeight] tall. [cardText] is the tallest card's title and note at a text width
     * (the card's inner width); it grows as the width shrinks, so the icon gap shrinks with the card scale. [icon] is the icon as drawn
     * at card scale 1 ([CARD_ICON] × the interface size): where the full-size card's text comes within [ICON_GAP] of it, it gives
     * way first, down to [CARD_ICON_MIN].
     */
    fun fit(areaTop: Float, areaHeight: Float, text: Float, icon: Float, cardText: (Float) -> Float): Fit {
        val glyph = minOf(icon, CARD_HEIGHT - 2f * CARD_PADDING - cardText(CARD_WIDTH - 2f * CARD_PADDING) - ICON_GAP).coerceAtLeast(minOf(icon, CARD_ICON_MIN))
        fun iconGap(card: Float) = (CARD_HEIGHT - 2f * CARD_PADDING - glyph) * card - cardText((CARD_WIDTH - 2f * CARD_PADDING) * card)
        // The block grows linearly with the card scale: the ring's fixed part plus the card and its growth per unit of scale
        val ring = LOOK.reach(0f)
        var card = ((areaHeight - text - GAP_TITLE - GAP_NOTE - GAP_CARDS - ring) / (CARD_HEIGHT + LOOK.reach(CARD_HEIGHT) - ring)).coerceAtMost(1f)
        if (card < 1f && iconGap(card) < ICON_GAP) {
            // The smallest card scale that keeps the icon gap: the gap grows with the scale, so halve the interval
            var low = card.coerceAtLeast(0f)
            var high = 1f
            repeat(16) {
                val mid = (low + high) / 2f
                if (iconGap(mid) >= ICON_GAP) high = mid else low = mid
            }
            card = high
        }
        return place(areaTop, areaHeight, blockHeight(text, card), card).copy(icon = glyph / icon)
    }
}
