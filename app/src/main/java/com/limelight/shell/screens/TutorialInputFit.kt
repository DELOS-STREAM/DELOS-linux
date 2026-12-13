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
 * block scales by [Fit.block] (text included). All sizes in stage pixels.
 */
internal object TutorialInputFit {
    const val CARD_WIDTH = 560f
    const val CARD_HEIGHT = 440f
    const val CARD_CORNER = 40f
    const val CARD_PADDING = 48f
    const val CARD_ICON = 150f

    /** Heading under the kicker, note under the heading, cards under the note. */
    const val GAP_TITLE = 18f
    const val GAP_NOTE = 18f
    const val GAP_CARDS = 70f

    /** Clear space between a card's icon and its title: the gap between neighbouring blocks (docs/gui/SCREEN_SHAPES.md 6.1, rule 3). */
    const val ICON_GAP = 24f

    /** TutorialChoiceCard's focus look: focusEffects' ring at a 1.05 scale. */
    val LOOK = FocusLook(scale = 1.05f, outset = 5f, band = 5f)

    /** [card] scales the cards and their icons; [block] the whole block; [top] is where the block starts. */
    data class Fit(val card: Float, val block: Float, val top: Float)

    /** The block's height at card scale [card]: [text] is the kicker, heading and note together, without their gaps. */
    fun blockHeight(text: Float, card: Float): Float =
        text + GAP_TITLE + GAP_NOTE + GAP_CARDS + CARD_HEIGHT * card + LOOK.reach(CARD_HEIGHT * card)

    /**
     * The fit for a content area from [areaTop], [areaHeight] tall. [cardText] is the tallest card's title and note at a text width
     * (the card's inner width); it grows as the width shrinks, so the icon gap shrinks with the card scale.
     */
    fun fit(areaTop: Float, areaHeight: Float, text: Float, cardText: (Float) -> Float): Fit {
        fun iconGap(card: Float) = (CARD_HEIGHT - 2f * CARD_PADDING - CARD_ICON) * card - cardText((CARD_WIDTH - 2f * CARD_PADDING) * card)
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
        val height = blockHeight(text, card)
        val block = (areaHeight / height).coerceAtMost(1f)
        return Fit(card, block, areaTop + (areaHeight - height * block) / 2f)
    }
}
