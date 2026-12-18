package com.limelight.shell.ui

import com.limelight.shell.screens.SettingsFit
import com.limelight.shell.screens.SettingsLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A narrow settings list (the help beside it, `SettingsFit.Variant.BESIDE`) keeps each row's value beside its name whenever the two fit on
 * one line, and puts it under the name only when they do not (owner, 2026-12-18): on the iPhone's 1803 × 811 phone stage and the AYN Thor's
 * lower screen (1099 × 957). Text widths are estimates of Figtree at interface size 1 (the name 28 px semibold, about 15.7 px a character;
 * a value 25 px, about 14 px a character); the row measures the real text.
 */
class RowValueFitTest {
    private fun stage(width: Float, height: Float) =
        StageMetrics(dpPerPx = .43f, stageWidth = width, stageHeight = height, shape = StageShape.COMPACT)

    private val phone = stage(1803f, 811f)
    private val thor = stage(1099f, 957f)

    /** A row of the list beside the panel: the content between the margins, less the panel, its gap and the rows' 18 px inset on each side. */
    private fun rowWidth(s: StageMetrics) = s.stageWidth - 2f * SettingsLayout.margin(s) - SettingsFit.panelWidth(s) - SettingsFit.PANEL_GAP - 2f * 18f

    private fun name(text: String) = text.length * 15.7f
    /** A choice in a narrow list: both arrows and the label at its natural width (no 260 px box). */
    private fun choice(label: String) = 2f * RowValueFit.ARROW + 2f * RowValueFit.VALUE_GAP + label.length * 14f
    private fun room(s: StageMetrics) = RowValueFit.room(rowWidth(s), s.compactScale)
    private fun slider(s: StageMetrics) = RowValueFit.SLIDER_TRACK * s.compactScale + RowValueFit.VALUE_GAP + RowValueFit.SLIDER_NUMBER_TIGHT

    private fun under(s: StageMetrics, name: Float, value: Float) =
        RowValueFit.under(RowValueFit.room(rowWidth(s), s.compactScale), name, value, RowValueFit.GAP * s.compactScale)

    @Test fun bothStagesPutTheHelpBesideANarrowList() {
        for (s in listOf(phone, thor)) {
            assertEquals("${s.stageWidth}", SettingsFit.Variant.BESIDE,
                SettingsFit.variant(s, SettingsLayout.listTop(s) + 14f + SettingsLayout.SECTION_HEADING))
        }
        assertEquals(960f, rowWidth(phone), .5f)
        assertEquals(538f, rowWidth(thor), .5f)
    }

    /** The phone's rows have the room: a short choice and a slider stay beside their names, like a wide list. */
    @Test fun aPhoneKeepsShortValuesAndSlidersBeside() {
        assertFalse(under(phone, name("Picture fit"), choice("Fit")))
        assertFalse(under(phone, name("Resolution"), choice("1920 × 1080")))
        assertFalse(under(phone, name("Interface size"), slider(phone)))
        assertFalse(under(phone, name("Video bitrate"), slider(phone)))
    }

    /** Only a name and a value that are both long overflow the phone's row: that one row puts its value under the name. */
    @Test fun aPhonePutsALongNameWithALongValueUnder() {
        assertTrue(under(phone, name("Leistungsstatistiken beim Streamen anzeigen"), choice("Ausgewogen (Flüssigkeit bevorzugen)")))
        assertTrue(under(phone, name("Leistungsstatistiken beim Streamen anzeigen"), slider(phone)))
    }

    /**
     * A long choice (the automatic resolution, in English and with the longest localized "Automatic", 11 letters: Bulgarian "Автоматично", as German and French) is never cut:
     * on the phone it fits beside its name, whole; on the Thor it goes under the name, where the row's whole width holds it.
     */
    @Test fun aLongChoiceIsNeverCut() {
        for (label in listOf("Automatic · 1564 × 720", "Автоматично · 1564 × 720")) {
            val value = choice(label)
            assertTrue(label, value > RowValueFit.CHOICE_LABEL_TIGHT)
            assertFalse("phone $label", under(phone, name("Video resolution"), value))
            assertTrue("thor $label", under(thor, name("Video resolution"), value))
            assertTrue("thor under $label", value <= room(thor))
        }
    }

    /** The Thor's lower screen: a short choice still fits beside its name; a slider or a long value goes under it. */
    @Test fun theThorKeepsAShortChoiceBesideAndPutsASliderUnder() {
        assertFalse(under(thor, name("Picture fit"), choice("Fit")))
        assertTrue(under(thor, name("Video bitrate"), slider(thor)))
        assertTrue(under(thor, name("Interface size"), slider(thor)))
        assertTrue(under(thor, name("Frame pacing"), choice("Balanced (prefer smoothness)")))
    }
}
