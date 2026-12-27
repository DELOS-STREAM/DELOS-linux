package com.limelight.shell.settings

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.display.MainScreenChoice
import com.limelight.display.SecondDisplayOverride
import com.limelight.profiles.ProfilesManager
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.StatsPosition
import com.limelight.shell.screens.NativeSettingsHelp
import com.limelight.shell.ui.RowValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Every selectable value of a setting has its own complete help text, and the help of a selected value is that text alone, never
 * followed by the setting's shared description (owner, 2026-12-01). Texts may be longer than the help box: it scrolls.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class SettingsHelpChoiceTest {
    private lateinit var context: Context
    private lateinit var catalog: SettingsCatalog
    private val res get() = context.resources

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        catalog = SettingsCatalog(context)
    }

    @Test fun everySelectableValueHasItsOwnText() {
        val missing = catalog.all.flatMap { spec ->
            spec.choices.filter { SettingsHelp.choice(res, spec.key, it.value).isBlank() }.map { "${spec.key}=${it.value}" }
        }
        assertTrue("Values without their own help:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    @Test fun theSelectedValueShowsItsOwnTextWithoutTheSharedDescription() {
        catalog.all.filter { it.choices.isNotEmpty() && it.description.isNotBlank() }.forEach { spec ->
            spec.choices.forEach { choice ->
                val help = SettingsHelp.details(res, spec, mapOf(spec.key to choice.value))
                val own = SettingsHelp.choice(res, spec.key, choice.value)
                assertTrue("${spec.key}=${choice.value} starts with its label and text", help.startsWith("${choice.label}\n$own"))
                if (!own.contains(spec.description)) {
                    assertFalse("${spec.key}=${choice.value} repeats the shared description", help.contains(spec.description))
                }
            }
        }
    }

    @Test fun aSettingWithoutValuesShowsItsDescription() {
        val toggle = catalog.all.first { it.choices.isEmpty() && it.description.isNotBlank() }
        assertEquals(toggle.description, SettingsHelp.details(res, toggle, emptyMap<String, Any>()))
    }

    /** Value sets that add a dynamic note under the selected value's own text. */
    private val contexts = listOf<Map<String, Any>>(
        emptyMap(),
        mapOf("video_format" to "pyrowave", "list_resolution" to "3840x2160", "list_fps" to "120", "checkbox_enable_hdr" to true),
        mapOf("pref_low_latency_frame_balance" to true, "list_sgsr_quality" to "sharpen"),
    )

    @Test fun everyValueInEveryContextKeepsItsOwnTextFirst() {
        catalog.all.forEach { spec ->
            val values = spec.choices.map { it.value }.ifEmpty { listOf(null) }
            contexts.forEach { context -> values.forEach { value ->
                val all = if (value == null) context else context + (spec.key to value)
                val help = SettingsHelp.details(res, spec, all)
                val choice = spec.choices.firstOrNull { it.value == value }
                if (choice != null) assertTrue("${spec.key}=$value with $context", help.startsWith(choice.label + "\n"))
                else if (spec.description.isNotBlank()) assertTrue("${spec.key} with $context", help.startsWith(spec.description))
            } }
        }
    }

    @Test fun aStoredValueTheDeviceCannotOfferKeepsItsTextAndAddsTheNotice() {
        val spec = catalog.all.first { it.choices.size > 1 }
        val first = spec.choices.first()
        val help = SettingsHelp.details(res, spec, mapOf(spec.key to first.value), spec.choices.drop(1))
        assertTrue(help.startsWith("${first.label}\n${SettingsHelp.choice(res, spec.key, first.value)}"))
        assertTrue(help.contains(res.getString(com.limelight.R.string.help_note_unavailable)))
    }

    @Test fun notesFollowTheOwnText() {
        val pacing = catalog.all.first { it.key == "frame_pacing" }
        val help = SettingsHelp.details(res, pacing, mapOf("frame_pacing" to "warp2", "pref_low_latency_frame_balance" to true))
        assertTrue(help.startsWith("Warp 2\n" + SettingsHelp.choice(res, "frame_pacing", "warp2") + "\n"))
        assertTrue(help.contains(res.getString(com.limelight.R.string.help_note_lfr_balanced)))
        assertFalse(help.contains(pacing.description))
    }

    @Test fun everyNativeChoiceHasItsOwnText() {
        val native = mapOf(
            "ui_palette" to Palette.entries.map { it.name },
            "ui_background" to BackgroundKind.entries.map { it.name },
            "ui_clock" to ClockFormat.entries.map { it.name },
            "ui_dark" to ThemeChoice.entries.map { it.name },
            "ui_reduced_motion" to listOf("full", "reduced"),
            "ui_stats_position" to StatsPosition.entries.map { it.name },
            "ui_default_pc" to listOf("none", "pc"),
            SecondDisplayOverride.KEY to SecondDisplayOverride.entries.map { it.name },
            MainScreenChoice.KEY to MainScreenChoice.entries.map { it.name },
        )
        val missing = native.flatMap { (key, ids) -> ids.filter { NativeSettingsHelp.choice(res, key, it).isBlank() }.map { "$key/$it" } }
        assertTrue("Native choices without their own help:\n" + missing.joinToString("\n"), missing.isEmpty())
    }

    @Test fun aNativeChoiceShowsItsOwnTextOnly() {
        val value = RowValue.Choice("Dusk", {})
        assertEquals("Dusk\nOwn text.", NativeSettingsHelp.details("Shared description.", value, "Own text."))
        assertEquals("Shared description.", NativeSettingsHelp.details("Shared description.", value, ""))
    }

    @Test fun dynamicValuesHaveText() {
        listOf("640x360", "2560x1600", "1234x567").forEach { assertTrue(SettingsHelp.choice(res, "list_resolution", it).isNotBlank()) }
        listOf("24", "59.94", "360").forEach { assertTrue(SettingsHelp.choice(res, "list_fps", it).isNotBlank()) }
    }
}
