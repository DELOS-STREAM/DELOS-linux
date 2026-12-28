package com.limelight.shell.ps

import com.limelight.R
import com.limelight.shell.settings.SettingChoice
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.SettingsTab
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The PlayStation settings panel explains the selected choice in the console's own words (owner, 2026-12-01). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PsSettingsDetailsTest {
    private val res = RuntimeEnvironment.getApplication().resources
    private val fps = listOf(SettingChoice("30 FPS", "30"), SettingChoice("60 FPS", "60"))
    private fun spec(key: String, default: Any?, choices: List<SettingChoice> = emptyList()) = SettingSpec(
        key, "Label", "The PC's description", "category", "section", SettingsTab.STREAM,
        if (choices.isEmpty()) SettingKind.TOGGLE else SettingKind.CHOICE, default, choices,
    )

    @Test
    fun theSelectedChoiceCarriesItsConsoleText() {
        val text = PsSettingsLogic.details(res, spec("list_fps", "30", fps), mapOf("list_fps" to "60"), fps)
        assertEquals("60 FPS\n" + res.getString(R.string.ps_help_list_fps_60), text)
    }

    @Test
    fun theDefaultChoiceSpeaksWhenNothingIsStored() {
        val text = PsSettingsLogic.details(res, spec("list_fps", "30", fps), emptyMap<String, Any>(), fps)
        assertEquals("30 FPS\n" + res.getString(R.string.ps_help_list_fps_30), text)
    }

    @Test
    fun aValueWithoutAChoiceOrAConsoleTextKeepsTheSettingsDescription() {
        // A stored value the console does not offer: no choice to explain
        assertEquals("The PC's description", PsSettingsLogic.details(res, spec("list_fps", "30", fps), mapOf("list_fps" to "120"), fps))
        // A console row without choices (HDR): its own description
        assertEquals("The PC's description", PsSettingsLogic.details(res, spec("checkbox_enable_hdr", false), emptyMap<String, Any>(), emptyList()))
    }

    @Test
    fun aChoiceWithoutItsOwnConsoleTextOrNoValueAtAllKeepsTheSettingsDescription() {
        // An offered choice the console has no text for
        val odd = fps + SettingChoice("45 FPS", "45")
        assertEquals("The PC's description", PsSettingsLogic.details(res, spec("list_fps", "30", odd), mapOf("list_fps" to "45"), odd))
        // Nothing stored and no default
        assertEquals("The PC's description", PsSettingsLogic.details(res, spec("list_fps", null, fps), emptyMap<String, Any>(), fps))
    }

    @Test
    fun aModeTheDecoderCannotRunSaysSoAboveTheConsoleText() {
        val text = PsSettingsLogic.details(res, spec("list_fps", "30", fps), mapOf("list_fps" to "60"), fps, decoderNote = "Why not.")
        assertEquals("Why not.\n60 FPS\n" + res.getString(R.string.ps_help_list_fps_60), text)
        // A PS4 streams H.264 without HDR whatever its file holds
        val stored = mapOf("video_format" to "forceh265", "checkbox_enable_hdr" to true, "list_fps" to "60")
        assertEquals(stored + mapOf("video_format" to "neverh265", "checkbox_enable_hdr" to false), PsSettingsLogic.decoded(stored, hevc = false))
        assertEquals(stored, PsSettingsLogic.decoded(stored, hevc = true))
    }
}
