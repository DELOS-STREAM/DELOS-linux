package com.limelight.shell.companion

import com.limelight.shell.ui.StagePlanner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The header of the companion's DELOS Pearl and DELOS Tide sheets: the title is never cut with an ellipsis. Where it does not fit beside the
 * Enabled switch and Close, the switch goes on its own row (Thor's lower screen, Czech, 120 %: the title needs 333, the row left it 281).
 */
class SheetHeaderFitTest {
    /** Titles in em of Unbounded SemiBold (unbounded.ttf at weight 600, fontTools advances, no kerning). */
    private val titles = mapOf("DELOS Pearl" to 7.705f, "DELOS Tide" to 7.171f)

    /** The switch's two labels and Close per language, in em of Figtree SemiBold (figtree.ttf at weight 600). */
    private val buttons = mapOf(
        "en" to Triple(5.521f, 5.725f, 2.557f),
        "cs" to Triple(8.243f, 8.35f, 2.708f),
        "de" to Triple(5.748f, 6.214f, 4.448f),
    )

    /** The companion panels (px at dpi): Thor's lower screen first. */
    private val shapes = listOf(Triple(1240f, 1080f, 420f), Triple(960f, 720f, 300f), Triple(1024f, 768f, 320f), Triple(720f, 720f, 255f), Triple(960f, 640f, 330f))

    /** A CompanionButton with an icon: 22 padding on both sides, the icon (1 em at the text size + 6) and its 14 gap, the label at MIN_TEXT. */
    private fun button(labelEm: Float, ts: Float) = 2 * 22f + (MIN_TEXT + 6) * ts + 14f + labelEm * MIN_TEXT * ts

    @Test
    fun theTitleIsNeverCutBesideTheSwitch() {
        var stackedCzech = false
        for ((w, h, dpi) in shapes) for (ts in listOf(1f, 1.2f, 1.3f)) for ((lang, b) in buttons) for ((title, titleEm) in titles) {
            val plan = StagePlanner.plan(w / (dpi / 160f), h / (dpi / 160f))
            val pad = CompanionFit.cardPadding(Panel(plan.stageWidth / ts, plan.stageHeight / ts))
            val row = plan.stageWidth - 2 * CompanionFit.MARGIN - 2 * pad
            val titleW = titleEm * TITLE_SIZE * ts
            // The heading: the 64 px disc, its 16 gap and the title on one line
            val heading = 64f + 16f + titleW
            val switch = maxOf(button(b.first, ts), button(b.second, ts))
            val close = button(b.third, ts)
            val own = SheetHeaderFit.switchOwnRow(row, heading, switch, close)
            val room = row - 80f - close - SheetHeaderFit.GAP - if (own) 0f else switch + SheetHeaderFit.GAP
            assertTrue("$lang $title at $ts on ${w}x$h: needs $titleW, room $room", titleW <= room)
            if (own) assertTrue("$lang switch on its row at $ts", switch <= row)
            if (lang == "cs" && ts == 1.2f && w == 1240f) stackedCzech = own
        }
        assertTrue("Thor, Czech at 120 % puts the switch on its own row", stackedCzech)
    }

    @Test
    fun theSwitchStaysInTheRowWhereEverythingFits() {
        // Thor's lower screen in English at 100 %: 277 of title beside the switch and Close in a 954.6 row
        val row = 1098.6f - 2 * CompanionFit.MARGIN - 2 * 24f
        assertFalse(SheetHeaderFit.switchOwnRow(row, 80f + 7.705f * TITLE_SIZE, button(5.725f, 1f), button(2.557f, 1f)))
    }
}
