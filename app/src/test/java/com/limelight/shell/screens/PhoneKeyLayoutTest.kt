package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone key screen (Fable's audit, 2026-12-15): its column takes its limits from the content area alone (no inset of its own, L2)
 * and the steps card holds all three steps in every language and interface size.
 */
class PhoneKeyLayoutTest {
    /** The steps' words in em (Figtree, measured with the bundled font file), and the note's lines. */
    private class Page(val steps: List<FloatArray>, val noteLines: Int)

    private val pages = mapOf(
        "en" to Page(listOf(
            floatArrayOf(2.223f, 1.952f, 2.002f, 2.833f, 3.296f, .918f, 2.275f, 1.634f, 3.751f),
            floatArrayOf(2.479f, 2.002f, 6.114f, 1.527f, 1.557f, 1.654f, 1.479f, 2.512f),
            floatArrayOf(2.500f, 3.137f, 1.482f, 1.557f, 1.654f, 2.508f, .610f, 2.196f),
        ), 1),
        "cs" to Page(listOf(
            floatArrayOf(4.166f, 1.651f, 6.140f, 2.270f, 2.594f, 1.894f, 3.257f),
            floatArrayOf(1.984f, 1.478f, 1.527f, 6.114f, .510f, 2.632f, 1.068f, 3.690f),
            floatArrayOf(3.802f, 2.500f, 1.478f, 2.217f, .510f, 2.081f, 2.208f),
        ), 1),
        "de" to Page(listOf(
            floatArrayOf(3.327f, 1.690f, 2.433f, 1.461f, 1.470f, 3.365f, 2.050f, 2.422f, 2.376f, 3.878f),
            floatArrayOf(2.234f, 1.690f, 12.664f, 1.336f, 1.702f, 2.338f, 1.437f, 3.616f),
            floatArrayOf(2.500f, 2.234f, 1.702f, 4.196f, 1.690f, 4.189f, 1.882f),
        ), 2),
        "fr" to Page(listOf(
            floatArrayOf(3.818f, 2.117f, .730f, 3.297f, 1.144f, 4.525f, 1.138f, 3.033f, 2.389f, 3.458f, .253f),
            floatArrayOf(2.778f, .730f, 1.308f, 1.527f, 6.114f, .924f, 3.652f, 3.868f),
            floatArrayOf(2.500f, 2.784f, .924f, 4.535f, .730f, 1.308f, 1.213f),
        ), 2),
    )

    /** The lines [words] take at [size] px in [width] px, broken between words (a space is .247 em). */
    private fun lines(words: FloatArray, size: Float, width: Float): Int {
        var count = 1
        var line = -1f
        for (word in words) {
            val next = if (line < 0f) word else line + .247f + word
            if (line >= 0f && next * size > width) { count++; line = word } else line = next
        }
        return count
    }

    /** The three steps and their gaps: each the 44 px disc or its text (24, line 1.2) 6 under its top; the first with the address pill. */
    private fun steps(page: Page): Float {
        val width = PhoneKeyLayout.STEPS_WIDTH - 2f * PhoneKeyLayout.STEPS_PAD_H - 44f - 20f
        return page.steps.mapIndexed { i, words ->
            maxOf(44f, 6f + lines(words, 24f, width) * 24f * 1.2f + if (i == 0) 14f + 22f * 1.2f + 24f else 0f)
        }.sum() + 2f * PhoneKeyLayout.STEP_GAP
    }

    /** The title (Unbounded 42, line 1.24, one line) and its note (24, line 1.2). */
    private fun head(page: Page) = 42f * 1.24f + PhoneKeyLayout.HEAD_GAP + page.noteLines * 24f * 1.2f

    /** The status line (its 34 px glyph or 26 px text) and the countdown (22). */
    private val status = maxOf(34f, 26f * 1.2f) + 12f + 22f * 1.2f

    @Test
    fun theStepsCardHoldsAllThreeSteps() {
        // A fixed 360 px card left 272 inside: German with larger text needed 316, so step 3 was cut away
        for ((language, page) in pages) {
            val steps = steps(page)
            assertTrue(language, PhoneKeyLayout.stepsHeight(steps) >= steps + 2f * PhoneKeyLayout.STEPS_PAD_V)
            assertTrue(language, PhoneKeyLayout.stepsHeight(steps) >= PhoneKeyLayout.QR)
        }
    }

    @Test
    fun theColumnFitsTheContentArea() {
        // 16:9 and 16:10 at every interface size that keeps the stage standard or tall. Its own 56 px inset put German 4 px past the 16:9
        // area; on 16:10 at 120 % the gaps around the cards give way to their floor and then the QR card gets smaller
        for ((language, page) in pages) for (panel in listOf(TestPanels.ODIN, TestPanels.SIXTEEN_TEN)) for (size in TestPanels.SIZES) {
            val plan = panel.plan(size)
            if (plan.shape == StageShape.COMPACT) continue
            val area = contentArea(plan.stageHeight, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
            val fit = PhoneKeyLayout.fit(area.height, head(page), steps(page), status)
            val block = PhoneKeyLayout.blockHeight(head(page), steps(page), status, fit)
            val case = "$language on $panel at $size (${plan.stageHeight} high)"
            assertTrue("$case: $block in ${area.height}", area.fits(block))
            assertTrue("$case gap ${fit.gap}", fit.gap >= PhoneKeyLayout.GAP_FLOOR)
            assertTrue("$case QR ${fit.qr}", fit.qr >= PhoneKeyLayout.QR_MIN)
        }
        // Where the column fits, today's gaps and QR card
        val odin = TestPanels.ODIN.plan()
        val area = contentArea(odin.stageHeight, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        assertEquals(PhoneKeyLayout.Fit.FULL, PhoneKeyLayout.fit(area.height, head(pages.getValue("en")), steps(pages.getValue("en")), status))
    }

    @Test
    fun theGapsGiveWayBeforeTheQrCard() {
        // 20 px too tall: both gaps 10 px tighter, the QR card whole; 60 px: the gaps at their floor, the QR card 32 px smaller
        val steps = 239f
        val full = PhoneKeyLayout.blockHeight(95f, steps, 72f)
        assertEquals(PhoneKeyLayout.Fit(PhoneKeyLayout.GAP - 10f, PhoneKeyLayout.QR), PhoneKeyLayout.fit(full - 20f, 95f, steps, 72f))
        assertEquals(PhoneKeyLayout.Fit(PhoneKeyLayout.GAP_FLOOR, PhoneKeyLayout.QR - 32f), PhoneKeyLayout.fit(full - 60f, 95f, steps, 72f))
        // Never under the steps card beside it: a smaller code would not make the row lower
        assertEquals(steps + 2f * PhoneKeyLayout.STEPS_PAD_V, PhoneKeyLayout.fit(full - 200f, 95f, steps, 72f).qr, .001f)
    }
}
