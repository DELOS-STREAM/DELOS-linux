package com.limelight.shell.screens

import androidx.test.core.app.ApplicationProvider
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.shell.settings.SettingChoice
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.SettingsTab
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en")
class GameSettingsLabelTest {
    private val res get() = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    private fun spec(kind: SettingKind, choices: List<SettingChoice> = emptyList(), unit: String = "", divisor: Int = 1, min: Int = 0) =
        SettingSpec("k", "Label", "", "c", "s", SettingsTab.STREAM, kind, null, choices, min = min, unit = unit, divisor = divisor)

    @Test fun aGameShowsPearlsOwnRowsOnlyInPearlMode() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val catalog = com.limelight.shell.settings.SettingsCatalog(context)
        fun keys(mode: String) = gameSettingRows(res, catalog, SettingsTab.DISPLAY, emptySet(), true, mapOf("list_sgsr_quality" to mode)).map { it.key }
        val pearlOnly = listOf("list_pearl_net", "list_sgsr_supersampling_level").filter { it in keys("pearl") }
        assert(pearlOnly.isNotEmpty())
        assertEquals(emptyList<String>(), pearlOnly.filter { it in keys("sharpen") })
        assert("seekbar_sgsr_sharpness" in keys("sharpen"))
    }

    @Test fun aGameListsTheTouchControlsRumbleRowsAndCountsTheirSettingsOnce() {
        val catalog = com.limelight.shell.settings.SettingsCatalog(ApplicationProvider.getApplicationContext<android.content.Context>())
        fun rows(vararg values: Pair<String, Any>) = gameSettingRows(res, catalog, SettingsTab.CONTROLS, emptySet(), true, mapOf("checkbox_geranos" to true, *values)).map { it.row }
        val places = listOf("geranos_rumble_feel", "geranos_vibrate_strength")
        val listed = rows()
        assertEquals(places, listed.subList(listed.indexOf("checkbox_geranos_rumble") + 1, listed.indexOf("checkbox_geranos_rumble") + 3))
        assertEquals(emptyList<String>(), rows("checkbox_geranos_rumble" to false).filter { it in places })
        assertEquals(emptyList<String>(), places.filter { it in GameSettingsStore.ROW_KEYS })
        assertEquals(1, GameSettingsStore.CONTROLS_KEYS.count { it == "seekbar_vibrate_fallback_strength" })
    }

    @Test fun noOverridesFollowTheProfile() {
        assertEquals("Follows your profile", customSettingsLabel(res, 0))
    }

    @Test fun overridesAreCountedWithTheRightNumber() {
        assertEquals("1 custom setting", customSettingsLabel(res, 1))
        assertEquals("3 custom settings", customSettingsLabel(res, 3))
    }

    @Test fun tabBadgesCountOnlyThatTabsOverrides() {
        val custom = setOf("list_resolution", "video_format", "checkbox_full_range", "list_audio_config", "mouse_mode_list", "seekbar_gyro_smoothing")
        assertEquals(2, customCount(custom, GameSettingsStore.STREAM_KEYS))
        assertEquals(1, customCount(custom, GameSettingsStore.DISPLAY_KEYS))
        assertEquals(0, customCount(emptySet(), GameSettingsStore.STREAM_KEYS))
        assertEquals(listOf(2, 1, 1, 2), customCounts(custom))
        assertEquals(custom.size, customCounts(custom).sum())
    }

    @Test fun summaryNamesTheTabsOrExplainsHowASettingBecomesCustom() {
        assertEquals("2 on Stream · 1 on Display · 0 on Audio · 4 on Controls", customSummary(res, listOf(2, 1, 0, 4)))
        assertEquals("Change a row and it becomes custom for this app.", customSummary(res, listOf(0, 0, 0, 0)))
    }

    @Test fun profileValueIsShownLikeTheRowShowsIt() {
        val choices = listOf(SettingChoice("1080p", "1920x1080"), SettingChoice("720p", "1280x720"))
        assertEquals("1080p", profileValueLabel(res, spec(SettingKind.CHOICE, choices), "1920x1080", choices))
        assertEquals("On", profileValueLabel(res, spec(SettingKind.TOGGLE), true, emptyList()))
        assertEquals("Off", profileValueLabel(res, spec(SettingKind.TOGGLE), false, emptyList()))
        assertEquals("Off", profileValueLabel(res, spec(SettingKind.TOGGLE), null, emptyList()))
        assertEquals("40 Mbps", profileValueLabel(res, spec(SettingKind.SLIDER, unit = " Mbps", divisor = 1000), 40000, emptyList()))
        assertEquals("1.5x", profileValueLabel(res, spec(SettingKind.SLIDER, unit = "x", divisor = 100), 150, emptyList()))
        assertEquals("5", profileValueLabel(res, spec(SettingKind.SLIDER, min = 5), null, emptyList()))
    }

    // ---- Where the focused value comes from: one source for the panel and the companion screen ----

    @Test fun aCustomRowSaysWhatTheProfileHasAndKeepsTheValueApartForBold() {
        val source = gameSettingsSource(res, spec(SettingKind.CHOICE), isCustom = true, touch = false, currentLabel = "1080p", profileLabel = "720p", tabCustom = listOf(1, 0, 0, 0))
        assertEquals(true, source.custom)
        assertEquals("Custom for this app", source.title)
        assertEquals("720p", source.strong)
        assertEquals("Profile value: ", source.before)
        assertEquals(true, source.after.contains("X"))
    }

    @Test fun theTouchSentenceHasNoButtonName() {
        val source = gameSettingsSource(res, spec(SettingKind.CHOICE), isCustom = true, touch = true, currentLabel = "1080p", profileLabel = "720p", tabCustom = listOf(1, 0, 0, 0))
        assertEquals("720p", source.strong)
        assertEquals(false, source.after.contains("X"))
    }

    @Test fun aPlainRowFollowsTheProfileAndShowsTheCurrentValue() {
        val source = gameSettingsSource(res, spec(SettingKind.CHOICE), isCustom = false, touch = false, currentLabel = "720p", profileLabel = "720p", tabCustom = listOf(0, 0, 0, 0))
        assertEquals(false, source.custom)
        assertEquals("From profile", source.title)
        assertEquals("720p", source.strong)
    }

    @Test fun withNothingFocusedTheSourceSumsUpTheCustomSettings() {
        val none = gameSettingsSource(res, null, isCustom = false, touch = false, currentLabel = null, profileLabel = null, tabCustom = listOf(0, 0, 0, 0))
        assertEquals(false, none.custom)
        assertEquals("Follows your profile", none.title)
        assertEquals("", none.strong)
        val some = gameSettingsSource(res, null, isCustom = false, touch = false, currentLabel = null, profileLabel = null, tabCustom = listOf(2, 1, 0, 1))
        assertEquals(true, some.custom)
        assertEquals("4 custom settings", some.title)
        assertEquals("2 on Stream \u00b7 1 on Display \u00b7 0 on Audio \u00b7 1 on Controls", some.before)
    }
}
