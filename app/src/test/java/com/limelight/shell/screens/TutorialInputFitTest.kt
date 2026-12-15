package com.limelight.shell.screens

import com.limelight.shell.screens.TutorialInputFit.CARD_HEIGHT
import com.limelight.shell.screens.TutorialInputFit.CARD_ICON
import com.limelight.shell.screens.TutorialInputFit.CARD_PADDING
import com.limelight.shell.screens.TutorialInputFit.CARD_WIDTH
import com.limelight.shell.screens.TutorialInputFit.ICON_GAP
import com.limelight.shell.screens.TutorialInputFit.STACK_ICON
import com.limelight.shell.screens.TutorialInputFit.STACK_MIN_SCALE
import com.limelight.shell.screens.TutorialInputFit.StackCard
import com.limelight.shell.screens.TutorialInputFit.StackText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/** "How do you play?" stays inside its content area (owner, 2026-12-13): the cards give way first, then the whole block. */
class TutorialInputFitTest {
    /** Kicker, heading and the two-line note of the English page, stage pixels. */
    private val text = 198f

    /** A card's title (58) + 12 + its note at 27 px, 650 px long, wrapping to the width. */
    private fun cardText(width: Float) = 58f + 12f + ceil(650f / width) * 36.45f

    private fun iconGap(card: Float) = (CARD_HEIGHT - 2f * CARD_PADDING - CARD_ICON) * card - cardText((CARD_WIDTH - 2f * CARD_PADDING) * card)

    /** The stage height minus the hint bar (24 + 92) minus 48 clear above it and below the top edge. */
    private fun area(stageHeight: Float) = stageHeight - 116f - 2f * 48f

    @Test
    fun theOdinKeepsFullSizeCardsCentredClearOfTheHintBar() {
        val fit = TutorialInputFit.fit(48f, area(1080f), text, ::cardText)
        assertEquals(1f, fit.card, 0f)
        assertEquals(1f, fit.block, 0f)
        val height = TutorialInputFit.blockHeight(text, 1f)
        assertEquals(48f + (area(1080f) - height) / 2f, fit.top, .01f)
        assertTrue(fit.top + height <= 48f + area(1080f))
    }

    @Test
    fun aHighDensityPhoneShrinksOnlyTheCards() {
        // 2340 × 1080 at 420 dpi: the legibility floor leaves a stage 957 tall
        val fit = TutorialInputFit.fit(48f, area(957f), text, ::cardText)
        assertTrue(fit.card < 1f)
        assertEquals(1f, fit.block, 0f)
        assertEquals(area(957f), TutorialInputFit.blockHeight(text, fit.card), .01f)
        assertEquals(48f, fit.top, .01f)
        assertTrue(iconGap(fit.card) >= ICON_GAP)
    }

    @Test
    fun belowTheIconGapTheWholeBlockScales() {
        // 2400 × 1080 at 480 dpi: a stage 837 tall
        val fit = TutorialInputFit.fit(48f, area(837f), text, ::cardText)
        assertTrue(iconGap(fit.card) >= ICON_GAP)
        assertTrue(iconGap(fit.card - .01f) < ICON_GAP)
        assertTrue(fit.block < 1f)
        assertEquals(area(837f), TutorialInputFit.blockHeight(text, fit.card) * fit.block, .01f)
    }

    /**
     * The stacked cards' text at a text width, English: "Controller" (Unbounded Bold 48, 6.3 em) over "A gamepad, or the built-in
     * controls of a handheld" (Figtree 27, 650 px), the "Connected" badge 172 × 40; "Touch" (4.2 em) over a 400 px note.
     */
    private fun stackText(titleEm: Float = 6.3f, badge: Boolean = true, textScale: Float = 1f) = { width: Float ->
        val line = 36.45f * textScale
        listOf(
            StackText(minOf(titleEm * 48f * textScale, width), 58f * textScale, ceil(650f * textScale / width) * line,
                if (badge) 172f * textScale else 0f, if (badge) 40f * textScale else 0f),
            StackText(4.2f * 48f * textScale, 58f * textScale, ceil(400f * textScale / width) * line),
        )
    }

    /** Every part of a stacked card inside its padding and [ICON_GAP] clear of the others: the icon never covers the title. */
    private fun assertNoOverlap(card: StackCard, scale: Float) {
        val pad = TutorialInputFit.CARD_PADDING * scale
        val parts = listOfNotNull("icon" to card.icon, "title" to card.title, "note" to card.note, card.badge?.let { "badge" to it })
        for (i in parts.indices) for (j in i + 1 until parts.size) {
            val (a, first) = parts[i]
            val (b, second) = parts[j]
            if (a == "title" && b == "note") assertTrue("the note under the title", second.top - first.bottom >= TutorialInputFit.TEXT_GAP - .01f)
            else assertTrue("$a and $b of $card", first.clear(second, ICON_GAP - .01f))
        }
        for ((name, part) in parts) if (name != "badge") assertTrue("$name inside $card", part.left >= pad - .01f && part.top >= pad - .01f &&
            part.right <= card.width - pad + .01f && part.bottom <= card.height - pad + .01f)
    }

    /** A compact stage's area: the stage height minus the edge's 64 and the hint bar's 74 + 56. */
    private fun compactArea(stageHeight: Float) = stageHeight - 64f - 130f

    @Test
    fun theStackedCardsKeepTheIconBesideTheTitleOnEveryCompactStage() {
        // The 1:1 handheld (1116 tall) and the Thor's lower screen (957), at every interface size
        for (stageHeight in listOf(1116f, 957f)) for (textScale in listOf(1f, 1.1f, 1.2f, 1.3f)) {
            val stack = TutorialInputFit.stackFit(64f, compactArea(stageHeight), 200f * textScale, 760f, STACK_ICON * textScale, stackText(textScale = textScale))
            assertTrue(stack.fit.card >= STACK_MIN_SCALE)
            for (card in stack.cards) {
                assertNoOverlap(card, stack.fit.card)
                assertEquals(stack.cards.first().height, card.height, 0f)
            }
            val height = TutorialInputFit.stackHeight(200f * textScale, stack.cards.first().height) * stack.fit.block
            if (stack.fit.block < 1f) assertEquals(compactArea(stageHeight), height, .01f) else assertTrue(height <= compactArea(stageHeight) + .01f)
            assertTrue(stack.fit.top >= 64f - .01f)
            assertTrue(stack.gap >= TutorialInputFit.LOOK.minGap(stack.cards.first().height))
        }
    }

    @Test
    fun theStackedCardsGiveWayBeforeTheText() {
        // The Thor's lower screen at interface size 1: the padding and the icon shrink, the text keeps its size
        val stack = TutorialInputFit.stackFit(64f, compactArea(957f), 200f, 760f, STACK_ICON, stackText())
        assertTrue(stack.fit.card < 1f)
        assertEquals(1f, stack.fit.block, 0f)
        assertTrue(TutorialInputFit.stackHeight(200f, stack.cards.first().height) <= compactArea(957f) + .01f)
    }

    @Test
    fun aTitleReachingUnderTheBadgeGoesBelowIt() {
        // A 10 em title runs under the badge: the text starts the gap below it
        val cards = TutorialInputFit.stack(760f, STACK_ICON, stackText(titleEm = 10f)(TutorialInputFit.stackTextWidth(760f, STACK_ICON, 1f)))
        val badge = cards.first().badge!!
        assertEquals(badge.bottom + ICON_GAP, cards.first().title.top, .01f)
        assertNoOverlap(cards.first(), 1f)
        // A short title beside the badge keeps the card low
        val short = TutorialInputFit.stack(760f, STACK_ICON, stackText(titleEm = 4f)(TutorialInputFit.stackTextWidth(760f, STACK_ICON, 1f)))
        assertTrue(short.first().height < cards.first().height)
        assertNoOverlap(short.first(), 1f)
    }

    @Test
    fun aCardTextThatCrowdsTheIconAtFullSizeKeepsTheCardsWhole() {
        val long = { width: Float -> 58f + 12f + ceil(1600f / width) * 36.45f }
        val fit = TutorialInputFit.fit(48f, area(957f), text, long)
        assertEquals(1f, fit.card, 0f)
        assertEquals(area(957f), TutorialInputFit.blockHeight(text, 1f) * fit.block, .01f)
    }
}
