package com.limelight.shell.settings

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.test.core.app.ApplicationProvider
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ShellTheme
import com.limelight.shell.TestRecomposer
import com.limelight.shell.current
import com.limelight.shell.platform.SystemTheme
import com.limelight.shell.screens.SearchAliases
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.overVideoColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Settings → Appearance → Theme → Auto: what is stored, what it shows, and how it follows the system. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en")
class AutoThemeTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = app.getSharedPreferences("auto-theme-test", Context.MODE_PRIVATE)

    @Before fun fresh() {
        prefs.edit().clear().commit()
        system(dark = false)
    }

    /** The system switches its mode, as the running app hears of it. */
    private fun system(dark: Boolean) = app.onConfigurationChanged(Configuration(app.resources.configuration).apply {
        uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    })

    private fun television() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        system(dark = false)
    }

    private fun read() = AppearanceStore { prefs }.appearance.value

    @Test fun everyChoiceIsReadBack() {
        for (choice in ThemeChoice.entries) {
            AppearanceStore { prefs }.update { it.withTheme(choice) }
            assertEquals(choice, read().theme)
        }
    }

    @Test fun darkAndLightAreStoredAsBeforeAuto() {
        val store = AppearanceStore { prefs }
        store.update { it.withTheme(ThemeChoice.AUTO) }
        for (choice in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            store.update { it.withTheme(choice) }
            assertEquals(choice == ThemeChoice.DARK, prefs.getBoolean("ui_dark", choice != ThemeChoice.DARK))
            assertFalse(prefs.contains("ui_theme"))
        }
    }

    @Test fun autoLeavesTheLastFixedThemeForVersionsWithoutIt() {
        val store = AppearanceStore { prefs }
        store.update { it.withTheme(ThemeChoice.LIGHT) }
        system(dark = true)
        store.update { it.withTheme(ThemeChoice.AUTO) }
        store.update { it.copy(sounds = false) }
        assertEquals(false, prefs.getBoolean("ui_dark", true))
    }

    @Test fun anUnknownThemeOfANewerVersionFallsBackToTheFixedOne() {
        prefs.edit().putString("ui_theme", "SEPIA").commit()
        for (dark in listOf(true, false)) {
            prefs.edit().putBoolean("ui_dark", dark).commit()
            assertEquals(if (dark) ThemeChoice.DARK else ThemeChoice.LIGHT, read().theme)
        }
    }

    @Test fun autoShowsTheSystemsModeAndAFixedThemeDoesNot() {
        val store = AppearanceStore { prefs }
        for (dark in listOf(true, false)) {
            system(dark)
            for (choice in ThemeChoice.entries) {
                store.update { it.withTheme(choice) }
                assertEquals("$choice, system dark=$dark", if (choice == ThemeChoice.AUTO) dark else choice == ThemeChoice.DARK, store.appearance.value.dark)
            }
        }
    }

    @Test fun aChangeOfTheSystemReachesARunningScreenWithoutStartingItAgain() {
        prefs.edit().putString("ui_theme", "AUTO").commit()
        val store = AppearanceStore { prefs }
        val shown = mutableListOf<Boolean>()
        var starts = 0
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val time = TestRecomposer()
        activity.setContentView(ComposeView(activity).apply {
            setParentCompositionContext(time.recomposer)
            setContent {
                remember { starts++ }
                val dark = store.current().dark
                if (shown.lastOrNull() != dark) shown += dark
            }
        })
        time.run(100)
        system(dark = true)
        time.run(100)
        system(dark = false)
        time.run(100)
        assertEquals(listOf(false, true, false), shown)
        assertEquals(1, starts)
    }

    @Test fun aChangeInSightCrossFadesAndOneMadeOutOfSightIsThereAtOnce() {
        prefs.edit().putString("ui_theme", "AUTO").commit()
        val store = AppearanceStore { prefs }
        val drawn = mutableListOf<Color>()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val time = TestRecomposer()
        val feedback = Feedback(activity)
        activity.setContentView(ComposeView(activity).apply {
            setParentCompositionContext(time.recomposer)
            setContent { ShellTheme(store, feedback) { LocalDelosColors.current.bg.let { if (drawn.lastOrNull() != it) drawn += it } } }
        })
        time.run(200)
        val light = delosColors(Appearance(dark = false), null).bg
        val dark = delosColors(Appearance(), null).bg
        assertEquals(listOf(light), drawn)

        system(dark = true)
        time.run(1000)
        assertEquals(dark, drawn.last())
        assertTrue("No cross-fade: $drawn", drawn.size > 3)

        controller.pause().stop()
        system(dark = false)
        time.run(200)
        drawn.clear()
        controller.start().resume()
        time.run(1000)
        assertEquals(listOf(light), drawn)
        feedback.release()
    }

    @Test fun theRowStepsThroughAutoLightDark() {
        assertEquals(listOf(ThemeChoice.AUTO, ThemeChoice.LIGHT, ThemeChoice.DARK), ThemeChoice.offered)
        assertEquals(ThemeChoice.LIGHT, ThemeChoice.AUTO.step(1))
        assertEquals(ThemeChoice.AUTO, ThemeChoice.DARK.step(1))
        assertEquals(ThemeChoice.DARK, ThemeChoice.AUTO.step(-1))
    }

    @Test fun aTvOffersNoAutoAndShowsAStoredOneDark() {
        prefs.edit().putString("ui_theme", "AUTO").putBoolean("ui_dark", false).commit()
        television()
        assertFalse(SystemTheme.available)
        assertEquals(listOf(ThemeChoice.LIGHT, ThemeChoice.DARK), ThemeChoice.offered)
        assertTrue(read().dark)
        // The row stands on the theme that shows, and a step from it is a real change
        assertEquals(ThemeChoice.DARK, read().theme)
        AppearanceStore { prefs }.update { it.withTheme(it.theme.step(1)) }
        assertEquals(ThemeChoice.LIGHT, read().theme)
        assertFalse(read().dark)
    }

    @Test fun aLightSystemLeavesWhatLiesOverTheVideoDark() {
        val auto = AppearanceStore { prefs }.run { update { it.withTheme(ThemeChoice.AUTO) }; appearance.value }
        assertFalse(delosColors(auto, null).dark)
        assertEquals(overVideoColors(Appearance(), null, PlatformSide.PC), overVideoColors(auto, null, PlatformSide.PC))
    }

    @Test fun theSearchFindsAutoWhileAnotherThemeIsChosen() {
        val terms = SearchAliases.terms(app.resources, "ui_dark")
        for (word in listOf("auto", "system", "night")) assertTrue(word, terms.contains(word))
    }
}
