package com.limelight.shell.settings

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.video.AmbientSettings
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.profiles.ProfilesManager
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.ps.PsSettingsTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Ambient mode's settings (#174; DELOS for Apple AmbientModeTests): Settings → Appearance, the console's Appearance tab and the
 * values the stream reads, with the approved defaults and ranges.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class AmbientSettingTest {
    private lateinit var context: Context
    private lateinit var catalog: SettingsCatalog

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        catalog = SettingsCatalog(context)
    }

    private fun spec(key: String) = catalog.all.first { it.key == key }

    @Test fun theDefaultsAndRangesAreTheApprovedOnes() {
        assertEquals(AmbientSettings(false, AmbientSettings.Style.BLUR, 60, 40, false), PreferenceConfiguration.readPreferences(context).ambient)
        assertEquals(false, spec("checkbox_ambient_remove_letterbox").default)
        assertEquals(false, spec("checkbox_ambient_mode").default)
        assertEquals("blur", spec("list_ambient_style").default)
        assertEquals(listOf("blur", "glow"), spec("list_ambient_style").choices.map { it.value })
        assertEquals(listOf("Blur", "Glow"), spec("list_ambient_style").choices.map { it.label })
        val opacity = spec("seekbar_ambient_opacity")
        assertEquals(listOf(60, 5, 100, 5), listOf(opacity.default, opacity.min, opacity.max, opacity.step))
        val blur = spec("seekbar_ambient_blur")
        assertEquals(listOf(40, 20, 100, 5), listOf(blur.default, blur.min, blur.max, blur.step))
        assertEquals(" px", blur.unit)
    }

    @Test fun theStoredValuesReachTheStreamAndOddOnesAreReadLeniently() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val chosen = AmbientSettings(true, AmbientSettings.Style.GLOW, 35, 80, removeLetterbox = true)
        prefs.edit().apply { chosen.values().forEach { (key, value) -> putSetting(key, value) } }.commit()
        assertEquals(chosen, PreferenceConfiguration.readPreferences(context).ambient)
        // Out of range or unknown: the slider's nearest end, the default style
        prefs.edit().putInt("seekbar_ambient_opacity", 0).putInt("seekbar_ambient_blur", 500).putString("list_ambient_style", "neon").commit()
        val odd = PreferenceConfiguration.readPreferences(context).ambient
        assertEquals(listOf(5, 100), listOf(odd.opacity, odd.blur))
        assertEquals(AmbientSettings.Style.BLUR, odd.style)
        assertEquals(chosen, AmbientSettings.read(chosen.values()))
    }

    @Test fun theAppearanceTabHasItsOwnSectionAfterTheBackgrounds() {
        val keys = AmbientSettings.KEYS
        assertTrue(keys.all { spec(it).tab == SettingsTab.APPEARANCE })
        assertEquals(setOf("Ambient mode"), keys.map { spec(it).section }.toSet())
        // Right after the last Backgrounds row, in their own order
        assertEquals((0..5).map { SettingsLayout.order("ui_hero_opacity") + it }, (listOf("ui_hero_opacity") + keys).map { SettingsLayout.order(it) })
        // Style, opacity, blur and Remove letterboxing wait for the switch
        assertTrue(keys.drop(1).all { spec(it).dependency == "checkbox_ambient_mode" })
        // Every row has its help, every style its own text, and the words of TV lighting find them
        val res = context.resources
        assertTrue(keys.all { SettingsHelp.description(res, it, "").isNotBlank() })
        assertTrue(listOf("blur", "glow").all { SettingsHelp.choice(res, "list_ambient_style", it).isNotBlank() })
        assertTrue(com.limelight.shell.screens.SearchAliases.terms(res, "checkbox_ambient_mode").contains("ambilight"))
    }

    @Test fun theRowsAreKeptInTheProfileNotAsTheGamesOwnValues() {
        assertTrue(AmbientSettings.KEYS.none { it in GameSettingsStore.KEYS })
    }

    @Test fun aPlatformWithoutTheFillHidesTheRowsAndKeepsTheConsolesAppearanceTabForEdgeBlur() {
        assertEquals(emptySet<String>(), SettingsCapabilities.ambientHiddenKeys(true))
        val hidden = SettingsCapabilities.ambientHiddenKeys(false)
        assertEquals(AmbientSettings.KEYS.toSet(), hidden)
        assertTrue(PsSettingsTab.APPEARANCE in PsSettingsTab.visible(emptySet()))
        // Edge blur stays (DELOS for Linux); without it too (a TV that draws no fill) the tab goes
        assertTrue(PsSettingsTab.APPEARANCE in PsSettingsTab.visible(hidden))
        assertEquals(PsSettingsTab.entries - PsSettingsTab.APPEARANCE, PsSettingsTab.visible(hidden + com.limelight.shell.ps.EDGE_BLUR_KEY))
    }
}
