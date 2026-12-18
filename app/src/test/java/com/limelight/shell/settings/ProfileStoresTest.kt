package com.limelight.shell.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The start-up and appearance choices a profile keeps: written, read back by a second store, clamped, TV defaults. */
@RunWith(RobolectricTestRunner::class)
class ProfileStoresTest {
    private lateinit var prefs: SharedPreferences

    @Before fun clean() {
        prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("profile_stores_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
    }

    @Test fun startupDefaultsUpdatesAndReloads() {
        val store = StartupStore { prefs }
        assertNull(store.startup.value.defaultPc)
        assertFalse(store.startup.value.skipStart)
        store.update { it.copy(defaultPc = "pc-1", skipStart = true) }
        assertEquals(Startup("pc-1", true), StartupStore { prefs }.startup.value)
        // Another writer changes the file: reload picks it up
        prefs.edit().putBoolean("ui_skip_start", false).commit()
        store.reload()
        assertEquals(Startup("pc-1", false), store.startup.value)
    }

    @Test fun appearanceRoundTripsEveryField() {
        val store = AppearanceStore { prefs }
        assertEquals(Appearance(), store.appearance.value)
        val chosen = Appearance(dark = false, materialYou = true, palette = Palette.entries.last(), clock = ClockFormat.H24,
            matchGameColors = false, background = BackgroundKind.STILL, heroBackground = false, heroBlur = 12, heroOpacity = 40,
            interfaceSize = 115, reducedMotion = true, sounds = false, haptics = false)
        store.update { chosen }
        assertEquals(chosen, AppearanceStore { prefs }.appearance.value)
    }

    @Test fun storedValuesOutOfRangeOrUnknownFallBack() {
        prefs.edit().putInt("ui_hero_blur", 99).putInt("ui_hero_opacity", -5).putInt("ui_interface_size", 300)
            .putString("ui_palette", "NO_SUCH_PALETTE").putString("ui_background", "").commit()
        val a = AppearanceStore { prefs }.appearance.value
        assertEquals(40, a.heroBlur)
        assertEquals(0, a.heroOpacity)
        assertEquals(InterfaceSize.MAX, a.interfaceSize)
        prefs.edit().putInt("ui_interface_size", 10).commit()
        assertEquals(InterfaceSize.MIN, AppearanceStore { prefs }.appearance.value.interfaceSize)
        // Off its 5 % step: the nearest step
        prefs.edit().putInt("ui_interface_size", 93).commit()
        assertEquals(95, AppearanceStore { prefs }.appearance.value.interfaceSize)
        assertEquals(Appearance().palette, a.palette)
        assertEquals(Appearance().background, a.background)
    }

    @Test fun tvDefaultsAreLighterButKeepAChosenLook() {
        AppearanceStore.applyTvDefaults(prefs)
        val tv = AppearanceStore { prefs }.appearance.value
        assertEquals(BackgroundKind.STILL, tv.background)
        assertEquals(Appearance().heroBlur, tv.heroBlur) // fixed on a TV (TV_HERO_BLUR), the stored value is left alone
        assertTrue(tv.reducedMotion)

        prefs.edit().clear().putString("ui_background", BackgroundKind.CONTOUR.name).putInt("ui_hero_blur", 7).commit()
        AppearanceStore.applyTvDefaults(prefs)
        val kept = AppearanceStore { prefs }.appearance.value
        assertEquals(BackgroundKind.CONTOUR, kept.background)
        assertEquals(7, kept.heroBlur)
        assertTrue(kept.reducedMotion)
    }
}
