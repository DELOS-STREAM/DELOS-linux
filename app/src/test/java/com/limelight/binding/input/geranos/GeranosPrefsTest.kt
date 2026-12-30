package com.limelight.binding.input.geranos

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the settings of DELOS Geranos read as, and which rows Settings shows with it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class GeranosPrefsTest {
    private val prefs = ApplicationProvider.getApplicationContext<Application>().getSharedPreferences("geranos", Context.MODE_PRIVATE)
    private fun read() = GeranosPrefs.read(GeranosPrefs.values(prefs))
    private fun shown(keys: List<String>, vararg values: Pair<String, Any>) = keys.filter { GeranosPrefs.shows(it, mapOf(*values)) }

    @Test fun nothingStoredIsTheDefault() = assertEquals(GeranosSettings(), read())

    @Test fun everyChoiceIsReadAndKeptInItsRange() {
        prefs.edit().putString(GeranosPrefs.LAYOUT, "gamepad").putString(GeranosPrefs.MAIN, "rt").putString(GeranosPrefs.CAMERA, "mouse").putString(GeranosPrefs.PINS, "both")
            .putInt(GeranosPrefs.SENSITIVITY, 900).putInt(GeranosPrefs.SIZE, 10).putInt(GeranosPrefs.DEAD_ZONE, 40).putBoolean(GeranosPrefs.INVERT, true)
            .putBoolean(GeranosPrefs.TOGGLES, false).commit()
        assertEquals(
            GeranosSettings(GeranosKind.GAMEPAD, GeranosCamera.MOUSE, GeranosButton.RT, setOf(GeranosPin.LB, GeranosPin.RB, GeranosPin.DPAD), 2.5f, true, .8f, .4f, toggles = false),
            read(),
        )
        prefs.edit().putString(GeranosPrefs.LAYOUT, "unknown").putString(GeranosPrefs.MAIN, "x").commit()
        assertEquals(GeranosKind.CLEAN, read().kind)
        assertEquals(GeranosButton.X, read().main)
    }

    @Test fun offOnlyItsSwitchShows() {
        val own = listOf(GeranosPrefs.ONLY_WITHOUT, GeranosPrefs.LAYOUT, GeranosPrefs.PINS, GeranosPrefs.MAIN, GeranosPrefs.CAMERA, GeranosPrefs.DEAD_ZONE, GeranosPrefs.SIZE, GeranosPrefs.OPACITY, GeranosPrefs.HAPTICS,
            GeranosPrefs.RUMBLE, GeranosPrefs.FEEL_ROW, GeranosPrefs.STRENGTH_ROW)
        val both = listOf(GeranosPrefs.ENABLED, "list_resolution", GeranosPrefs.FEEL, GeranosPrefs.STRENGTH)
        assertEquals(both, shown(own + both))
        assertEquals(own + both, shown(own + both, GeranosPrefs.ENABLED to true))
    }

    @Test fun theStreamMenusRowsAreTheSettingsRows() {
        assertEquals(listOf(GeranosPrefs.ENABLED), GeranosPrefs.rows(GeranosPrefs.DEFAULTS))
        val on = GeranosPrefs.DEFAULTS + (GeranosPrefs.ENABLED to true)
        val vibration = listOf(GeranosPrefs.HAPTICS, GeranosPrefs.RUMBLE, GeranosPrefs.FEEL, GeranosPrefs.STRENGTH)
        assertEquals("last, in this order", vibration, GeranosPrefs.rows(on).takeLast(4))
        assertEquals("the game's vibration is off", vibration.take(2), GeranosPrefs.rows(on + (GeranosPrefs.RUMBLE to false)).takeLast(2))
        assertEquals("no motor", GeranosPrefs.HAPTICS, GeranosPrefs.rows(on, vibration.drop(1).toSet()).last())
    }

    @Test fun aRowShowsOnlyWhereItDoesSomething() {
        val on = GeranosPrefs.ENABLED to true
        assertFalse(GeranosPrefs.shows(GeranosPrefs.PINS, mapOf(on, GeranosPrefs.LAYOUT to "action")))
        assertFalse(GeranosPrefs.shows(GeranosPrefs.CAMERA, mapOf(on, GeranosPrefs.LAYOUT to "gamepad")))
        assertFalse(GeranosPrefs.shows(GeranosPrefs.DEAD_ZONE, mapOf(on, GeranosPrefs.CAMERA to "mouse")))
        assertTrue(GeranosPrefs.shows(GeranosPrefs.SIZE, mapOf(on, GeranosPrefs.LAYOUT to "gamepad")))
        assertEquals("under the switch, in every layout", GeranosPrefs.ONLY_WITHOUT, GeranosPrefs.rows(GeranosPrefs.DEFAULTS + on + (GeranosPrefs.LAYOUT to "gamepad"))[1])
    }
}
