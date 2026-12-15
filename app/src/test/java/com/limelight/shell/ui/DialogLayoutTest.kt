package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A dialog taller than its content area (Fable's audit, 2026-12-15: the one-time-code dialog is 536 px against the Pocket Micro's
 * 434 and its Save / Cancel vanished): the buttons stay whole and the title, note and fields scroll above them.
 */
class DialogLayoutTest {
    private fun stage(widthPx: Float, heightPx: Float, dpi: Float, textScale: Float): StageMetrics {
        val density = dpi / 160f
        val plan = StagePlanner.plan(widthPx / density, heightPx / density)
        return StageMetrics(plan.dpPerPx, textScale, plan.stageWidth, plan.stageHeight, plan.shape)
    }

    /** The short compact panels of docs/HANDHELD_DEVICES.md: Pocket Micro, Retroid Mini, the DS-style handhelds' screens, the Thor's lower one. */
    private fun shapes(textScale: Float) = listOf(
        "micro" to stage(960f, 640f, 330f, textScale), "retroid mini" to stage(1280f, 960f, 430f, textScale),
        "dds bottom" to stage(960f, 720f, 300f, textScale), "thor bottom" to stage(1240f, 1080f, 420f, textScale),
    )

    /** The one-time-code dialog's body: the title (38, line 1.24), a two-line note (24, line 1.4), two fields and the ring room under them. */
    private fun body(s: Float) = 38f * s * 1.24f + 22f + 2f * 24f * s * 1.4f + 22f + 2f * FIELD_HEIGHT + DIALOG_FIELDS.gap + DialogLayout.RING_ROOM

    private val footer = DialogLayout.footerTop(true) + PILL_HEIGHT

    @Test
    fun theButtonsStayWholeAndTheFocusedFieldShowsOnEveryShortStage() {
        for (s in listOf(1f, 1.2f, 1.3f)) for ((name, stage) in shapes(s)) {
            val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
            val room = area.height - 2f * 36f
            val shown = minOf(body(s), DialogLayout.bodyRoom(room, footer))
            assertTrue("$name at $s: the card ${shown + footer + 72f} in ${area.height}", shown + footer <= room + .01f)
            // A field scrolled into view keeps the fade and its ring clear on both sides
            assertTrue("$name at $s: the body $shown", shown >= FIELD_HEIGHT + 2f * (DialogLayout.FADE + DialogLayout.RING_ROOM))
        }
    }

    @Test
    fun theButtonsStandWhereTheyDidAndNothingScrollsOnTheOdin() {
        // The last field's ring room inside the body and the footer's top make the gap to the buttons the focus rule's, as before
        assertEquals(DIALOG_BUTTONS.gap, DialogLayout.RING_ROOM + DialogLayout.footerTop(true), .001f)
        val odin = stage(1920f, 1080f, 369f, 1f).contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        assertTrue(body(1f) <= DialogLayout.bodyRoom(odin.height - 2f * 52f, footer))
    }
}
