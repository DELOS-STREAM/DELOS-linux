package com.limelight.shell.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsPrefs
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.StatsSize
import com.limelight.shell.data.ProfileStore
import com.limelight.utils.RumblePreferences
import com.limelight.xbox.XboxPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** The rows every platform shares have one value; an update of the app changes no stream, whichever version wrote its files. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class ConsoleStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val intensity = RumblePreferences.INTENSITY
    private val joycon = "checkbox_enable_joyconfix"
    private val multi = "checkbox_multi_controller"

    private fun file(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val ps5 get() = file(PsPrefs.FILE)
    private val ps4 get() = file(PsPrefs.FILE_PS4)
    private val xbox get() = file(XboxPrefs.FILE)
    private val shared get() = PreferenceManager.getDefaultSharedPreferences(context)

    /** What the streams of a PC, a PS5, a PS4 and an XBOX read. */
    private fun pc() = PreferenceConfiguration.readPreferences(context)
    private fun consoles() = listOf(PsPrefs.prefs(context, true), PsPrefs.prefs(context, false), XboxPrefs.prefs(context))
        .map { PreferenceConfiguration.readPreferences(context, it) }

    private fun SharedPreferences.store(vararg values: Pair<String, Any?>) = edit().apply { for ((key, value) in values) putSetting(key, value) }.commit()

    /** The three consoles' files as an older version left them, [values] in each. */
    private fun oldFiles(vararg values: Pair<String, Any?>) {
        ps5.store("list_resolution" to "1920x1080", "list_fps" to "60", *values)
        ps4.store("list_resolution" to "1280x720", "list_fps" to "60", *values)
        xbox.store(XboxPrefs.SIZE to "1920x1080", "list_fps" to "60", *values)
    }

    @Before fun fresh() {
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
    }

    @Test fun aConsoleKeepsItsOwnValueOfASharedRowAfterTheUpdate() {
        shared.store(CameraCutout.KEY to CameraCutout.BESIDE, joycon to true, IGNORE_LIMITS_KEY to true)
        oldFiles(StatsSize.KEY to 150, multi to false, IGNORE_LIMITS_KEY to true)

        repeat(3) {
            for (console in consoles()) {
                // What the file held, and the default of what it did not
                assertFalse(console.multiController)
                assertFalse(console.enableJoyConFix)
            }
            for (prefs in listOf(PsPrefs.prefs(context, true), PsPrefs.prefs(context, false), XboxPrefs.prefs(context))) {
                assertEquals(150, prefs.getInt(StatsSize.KEY, 100))
                assertEquals(CameraCutout.WHOLE, prefs.getString(CameraCutout.KEY, null))
            }
        }
        // The same value is the shared one from now on: nothing of its own is kept
        assertFalse(IGNORE_LIMITS_KEY in ps5.all)
        assertTrue(pc().multiController)
        assertTrue(pc().enableJoyConFix)
        assertEquals(StatsSize.DEFAULT, shared.getInt(StatsSize.KEY, StatsSize.DEFAULT))
    }

    @Test fun aUsbDriverThatIsOffForThePcStillServesAConsolesDualSense() {
        // Until 1.7 a PlayStation's stream started the driver whatever the PC's row said: a wired DualSense has its adaptive triggers from it
        shared.store("checkbox_usb_driver" to false)
        oldFiles()
        repeat(2) { for (console in consoles()) assertTrue(console.usbDriver) }
        assertFalse(pc().usbDriver)
        PsPrefs.prefs(context).edit().putBoolean("checkbox_usb_driver", false).commit()
        assertTrue("one value from the first change on", consoles().none { it.usbDriver })
    }

    @Test fun theFirstChangeOnAnySideIsTheOneValueForAll() {
        val profiles = ProfileStore(context)
        profiles.create("One", 0)
        val shared = profiles.settings()
        oldFiles(StatsSize.KEY to 150, multi to false, joycon to true)
        consoles()
        // On the XBOX's screen
        XboxPrefs.prefs(context).edit().putInt(StatsSize.KEY, 120).apply()
        assertEquals(listOf(120, 120, 120, 120), listOf(PsPrefs.prefs(context, true), PsPrefs.prefs(context, false), XboxPrefs.prefs(context), shared).map { it.getInt(StatsSize.KEY, 100) })
        // On the PC's, through the profile (what the settings screen writes)
        for (there in listOf(true, false)) {
            profiles.settings().store(joycon to there, multi to !there)
            shadowIdle()
        }
        for (console in consoles()) { assertTrue(console.multiController); assertFalse(console.enableJoyConFix) }
        assertTrue(listOf(ps5, ps4, xbox).none { joycon in it.all || multi in it.all || StatsSize.KEY in it.all })
        // Choosing the value the profile already has counts too: the console's own goes
        ps5.store(StatsSize.KEY to 90)
        PsPrefs.prefs(context).edit().putInt(StatsSize.KEY, 120).commit()
        assertEquals(120, PsPrefs.prefs(context).getInt(StatsSize.KEY, 100))
        profiles.streamProfiles.close()
    }

    @Test fun anOwnRowDoesNotLeakAndTheRumbleStartsAsItWas() {
        shared.store(intensity to 40)
        // A value the console's file held was never read
        oldFiles(intensity to 95, "list_vrr" to "60")
        assertEquals(listOf(40, 40, 40), consoles().map { it.controllerRumbleIntensity })
        XboxPrefs.prefs(context).edit().putInt(intensity, 70).putString("list_fps", "120").apply()
        assertEquals(listOf(40, 40, 70), consoles().map { it.controllerRumbleIntensity })
        assertEquals(40, pc().controllerRumbleIntensity)
        assertEquals(listOf(60, 60, 120), consoles().map { it.fps.toInt() })
        shared.store(intensity to 10)
        assertEquals(listOf(40, 40, 70), consoles().map { it.controllerRumbleIntensity })
    }

    @Test fun anOldFileThatComesBackIsCarriedOverAgain() {
        oldFiles(multi to false)
        consoles()
        XboxPrefs.prefs(context).edit().putBoolean(multi, true).apply()
        assertTrue(consoles().all { it.multiController })
        // A backup of the old version over the new one
        xbox.edit().clear().commit()
        xbox.store(XboxPrefs.SIZE to "1920x1080", multi to false, "checkbox_usb_driver" to false, intensity to 5)
        assertEquals(listOf(true, true, false), consoles().map { it.multiController })
        assertEquals(100, consoles().last().controllerRumbleIntensity)
        assertEquals(listOf(true, true, false), consoles().map { it.usbDriver })
    }

    @Test fun aNewConsoleStartsWithTheSharedValues() {
        shared.store(multi to false, joycon to true, intensity to 55, "checkbox_usb_driver" to false)
        for (console in consoles()) {
            assertFalse(console.multiController)
            assertTrue(console.enableJoyConFix)
            assertFalse(console.usbDriver)
            assertEquals(55, console.controllerRumbleIntensity)
        }
        // The first PS4 takes over what the PS5's old file kept for itself
        listOf(ps5, ps4).forEach { it.edit().clear().commit() }
        ps5.store("list_resolution" to "1920x1080", StatsSize.KEY to 140, intensity to 5)
        val seeded = PsPrefs.prefs(context, false)
        assertEquals(140, seeded.getInt(StatsSize.KEY, 100))
        assertEquals(55, seeded.getInt(intensity, 0))
        assertEquals("1280x720", seeded.getString("list_resolution", null))
    }

    @Test fun eachProfileHasItsSharedValuesAndItsGamesStayUntouched() {
        val profiles = ProfileStore(context)
        val (one, two) = listOf(profiles.create("One", 0), profiles.create("Two", 1))
        profiles.switchTo(one.id)
        val game = "ui_game_${UUID.nameUUIDFromBytes("pc".toByteArray())}_7_"
        file("ui_profile_${one.id}").store(StatsSize.KEY to 80, "${game}${StatsSize.KEY}" to 130, "$game$intensity" to 20)
        shadowIdle()
        assertEquals(80, XboxPrefs.prefs(context).getInt(StatsSize.KEY, 100))
        profiles.switchTo(two.id)
        // Changed in a console's stream after the shell went away: the next start does not bring the old value back
        profiles.streamProfiles.close()
        XboxPrefs.prefs(context).edit().putInt(StatsSize.KEY, 160).commit()
        ProfileStore(context).streamProfiles.close()
        assertEquals(160, XboxPrefs.prefs(context).getInt(StatsSize.KEY, 100))
        profiles.switchTo(one.id)
        assertEquals(130, file("ui_profile_${one.id}").getInt("${game}${StatsSize.KEY}", 0))
        assertEquals(20, file("ui_profile_${one.id}").getInt("$game$intensity", 0))
        assertFalse(XboxPrefs.prefs(context).all.keys.any { it.startsWith("ui_game_") })
        profiles.streamProfiles.close()
    }

    @Test fun anotherProfileAndAnUndoneDeletionLeaveAConsoleItsValue() {
        oldFiles(StatsSize.KEY to 120)
        val profiles = ProfileStore(context)
        val first = profiles.create("One", 0)
        assertEquals(listOf(120, 120, 120), consoles().map { it.statsSize })
        val second = profiles.create("Two", 1)
        profiles.switchTo(first.id)
        assertTrue(profiles.delete(first.id))
        assertTrue(profiles.undoDelete(first.id))
        assertEquals(first.id, profiles.profiles.value.currentId)
        assertEquals(second.id, profiles.profiles.value.all[1].id)
        assertEquals("only the row's own change makes one value of it", listOf(120, 120, 120), consoles().map { it.statsSize })
        assertEquals(100, pc().statsSize)
        profiles.streamProfiles.close()
    }

    @Test fun theRumbleIsThePlayingProfilesUntilTheConsoleHasItsOwn() {
        oldFiles(intensity to 5)
        val profiles = ProfileStore(context)
        val (one, two) = listOf(profiles.create("One", 0), profiles.create("Two", 1))
        file("ui_profile_${two.id}").store(intensity to 40)
        profiles.switchTo(one.id)
        assertEquals(listOf(100, 100, 100), consoles().map { it.controllerRumbleIntensity })
        profiles.switchTo(two.id)
        assertEquals(listOf(40, 40, 40), consoles().map { it.controllerRumbleIntensity })
        assertEquals("its row shows the same", 40, PsPrefs.prefs(context).all[intensity])
        PsPrefs.prefs(context).edit().putInt(intensity, 70).commit()
        assertEquals(listOf(70, 40, 40), consoles().map { it.controllerRumbleIntensity })
        profiles.switchTo(one.id)
        assertEquals(listOf(70, 100, 100), consoles().map { it.controllerRumbleIntensity })
        assertEquals("a console's row is no profile's", 100, pc().controllerRumbleIntensity)
        profiles.streamProfiles.close()
    }

    @Test fun aListenerHearsBothPlacesAndClearingLeavesTheProfile() {
        val prefs = XboxPrefs.prefs(context)
        val heard = ArrayList<String?>()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> heard += key }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        prefs.edit().putString("list_fps", "30").putBoolean(joycon, true).commit()
        shadowIdle()
        assertTrue(heard.containsAll(listOf("list_fps", joycon)))
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
        assertTrue(prefs.contains(joycon) && prefs.all[joycon] == true)
        prefs.edit().clear().commit()
        assertTrue(prefs.getBoolean(joycon, false))
        assertFalse(prefs.contains("list_fps"))
        prefs.edit().remove(joycon).commit()
        assertFalse(shared.contains(joycon))
    }

    private fun shadowIdle() = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
}
