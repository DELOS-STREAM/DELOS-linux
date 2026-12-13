package com.limelight.shell.screens

import com.limelight.shell.screens.TutorialInputFit.CARD_HEIGHT
import com.limelight.shell.screens.TutorialInputFit.CARD_ICON
import com.limelight.shell.screens.TutorialInputFit.CARD_PADDING
import com.limelight.shell.screens.TutorialInputFit.CARD_WIDTH
import com.limelight.shell.screens.TutorialInputFit.ICON_GAP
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

    @Test
    fun aCardTextThatCrowdsTheIconAtFullSizeKeepsTheCardsWhole() {
        val long = { width: Float -> 58f + 12f + ceil(1600f / width) * 36.45f }
        val fit = TutorialInputFit.fit(48f, area(957f), text, long)
        assertEquals(1f, fit.card, 0f)
        assertEquals(area(957f), TutorialInputFit.blockHeight(text, 1f) * fit.block, .01f)
    }
}
