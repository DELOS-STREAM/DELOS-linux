package com.limelight.shell.settings

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The look of a fresh install (owner's choice, 2026-11-16; the Auto theme, 2026-12-28): what a profile without stored appearance keys reads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppearanceDefaultsTest {
    private val firstRun = Appearance(
        dark = true, followSystem = true, materialYou = false, palette = Palette.DELOS, background = BackgroundKind.CONTOUR,
        matchGameColors = true, heroBackground = true, heroBlur = 5, heroOpacity = 80, interfaceSize = InterfaceSize.AUTOMATIC, edgeBlur = EdgeBlur.SOFT,
    )

    private fun freshProfile() = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("appearance-defaults-test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    @Before fun aDarkSystem() = system(dark = true)

    private fun system(dark: Boolean) = ApplicationProvider.getApplicationContext<Application>().let { app ->
        app.onConfigurationChanged(Configuration(app.resources.configuration).apply {
            uiMode = uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        })
    }

    @Test
    fun aFreshProfileGetsTheFirstRunLook() {
        val prefs = freshProfile()
        assertEquals(firstRun, AppearanceStore { prefs }.appearance.value)
    }

    @Test
    fun theFirstRunThemeFollowsTheSystem() {
        val prefs = freshProfile()
        for (dark in listOf(false, true)) {
            system(dark)
            val read = AppearanceStore { prefs }.appearance.value
            assertEquals(ThemeChoice.AUTO, read.theme)
            assertEquals(dark, read.dark)
        }
    }

    @Test
    fun anUpdateKeepsTheThemeAProfileHolds() {
        // As a version without Auto stored it: the fixed theme alone
        for (dark in listOf(false, true)) {
            val prefs = freshProfile()
            prefs.edit().putBoolean("ui_dark", dark).commit()
            system(!dark)
            val read = AppearanceStore { prefs }.appearance.value
            assertEquals(if (dark) ThemeChoice.DARK else ThemeChoice.LIGHT, read.theme)
            assertEquals(dark, read.dark)
        }
    }

    @Test
    fun storedChoicesStillWinOverTheDefaults() {
        val prefs = freshProfile()
        // The stored keys of the profile settings (AppearanceStore)
        prefs.edit().putBoolean("ui_dark", false).putInt("ui_interface_size", 90).putString("ui_background", BackgroundKind.AURORA.name).commit()
        val read = AppearanceStore { prefs }.appearance.value
        assertEquals(false, read.dark)
        assertEquals(90, read.interfaceSize)
        assertEquals(BackgroundKind.AURORA, read.background)
    }

    @Test
    fun aProfileWithTheOldTextScaleStartsOnAutomatic() {
        // A profile from before the interface scale: its 100–130 % text scale meant something else and is not carried over
        for (legacy in listOf(100, 115, 130)) {
            val prefs = freshProfile()
            prefs.edit().putInt("ui_scale", legacy).commit()
            val store = AppearanceStore { prefs }
            assertEquals("ui_scale $legacy", InterfaceSize.AUTOMATIC, store.appearance.value.interfaceSize)
            // Saving writes the new key and drops the old one
            store.update { it.copy(interfaceSize = 110) }
            assertEquals(false, prefs.contains("ui_scale"))
            assertEquals(110, AppearanceStore { prefs }.appearance.value.interfaceSize)
        }
    }

    @Test
    fun aTvKeepsTheLookItHadWhenItsRowsArrive() {
        val prefs = freshProfile()
        prefs.edit().putBoolean("ui_dark", false).putString("ui_background", BackgroundKind.STILL.name).putBoolean("ui_reduced_motion", true)
            .putInt("ui_hero_blur", 20).putInt("ui_interface_size", 90).commit()
        AppearanceStore.dropUnseenTvLook(prefs)
        assertEquals(firstRun.copy(interfaceSize = 90), AppearanceStore { prefs }.appearance.value)
    }

    @Test
    fun anExistingProfileOnAnAndroidTvKeepsItsLook() {
        // The leanback feature alone changes nothing: the light look is how a TV draws, not what the profile holds
        val context = ApplicationProvider.getApplicationContext<Context>()
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        // A TV has no mode to follow: dark, whatever its configuration says
        system(dark = false)
        val prefs = freshProfile()
        assertEquals(firstRun, AppearanceStore { prefs }.appearance.value)
    }
}
