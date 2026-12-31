package com.limelight.shell.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsPrefs
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.screens.SettingsItem
import com.limelight.shell.screens.SettingsScopes
import com.limelight.shell.screens.settingsItem
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.PlatformSide.XBOX
import com.limelight.shell.ui.RowValue
import com.limelight.xbox.XboxPrefs
import com.limelight.shell.settings.ScopeCopy.Answer.REFUSES
import com.limelight.shell.settings.ScopeCopy.Answer.SAME
import com.limelight.shell.settings.ScopeCopy.Answer.TAKES
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "Use for … too" reaches only the platforms that offer the same value, and its Undo puts everything back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class ScopeCopyTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val res = context.resources
    private lateinit var profiles: ProfileStore
    private lateinit var copy: ScopeCopy
    private val all = PlatformSide.entries

    @Before fun setUp() {
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        profiles = ProfileStore(context)
        profiles.create("One", 0)
        copy = ScopeCopy.of(context, profiles, res, null, all)
    }

    @After fun tearDown() {
        copy.close()
        profiles.streamProfiles.close()
    }

    private fun ps(ps5: Boolean = true): SharedPreferences = PsPrefs.prefs(context, ps5)
    private val xbox get() = XboxPrefs.prefs(context)

    /** What each place says to [value], by its name. */
    private fun answers(key: String, side: PlatformSide, value: Any, ps5: Boolean = true) = copy.lines(key, copy.at(side, ps5), value).associate { it.place.name to it.answer }

    private fun give(key: String, side: PlatformSide, value: Any, ps5: Boolean = true) = copy.copy(copy.lines(key, copy.at(side, ps5), value))

    /** Both PlayStation models have settings, so each is a place of its own. */
    private fun bothModels() {
        copy.close()
        ps(false)
        copy = ScopeCopy.of(context, profiles, res, null, all)
    }

    @Test fun aValueGoesWhereItIsOfferedAndAnotherOneIsHeld() {
        bothModels()
        assertEquals(mapOf("PlayStation 5" to TAKES, "PlayStation 4" to TAKES, "XBOX" to TAKES), answers("seekbar_deadzone", PC, 20))
        val undo = give("seekbar_deadzone", PC, 20)
        assertEquals(listOf(20, 20, 20), listOf(ps(), ps(false), xbox).map { it.getInt("seekbar_deadzone", 0) })
        assertEquals(setOf(SAME), answers("seekbar_deadzone", PC, 20).values.toSet())
        undo()
        assertEquals(listOf(false, false, false), listOf(ps(), ps(false), xbox).map { it.contains("seekbar_deadzone") })
        assertEquals("120 pictures a second only a PC knows", setOf(REFUSES), answers("list_fps", PC, "120").values.toSet())
        assertEquals(setOf(TAKES), answers("list_fps", PLAYSTATION, "30").values.toSet())
        assertEquals("a pacing the consoles do not have", setOf(REFUSES), answers("frame_pacing", PC, "warp").values.toSet())
    }

    @Test fun aBitrateIsNotForAConsoleThatPicksItItself() {
        assertEquals("both start with the automatic one", setOf(REFUSES), answers("seekbar_bitrate_kbps", PC, 21_000).values.toSet())
        val before = ps().getInt("seekbar_bitrate_kbps", 0)
        give("seekbar_bitrate_kbps", PC, 21_000)
        assertEquals(before, ps().getInt("seekbar_bitrate_kbps", 0))
        xbox.edit().putBoolean(PsPrefs.AUTO_BITRATE, false).commit()
        assertEquals(mapOf("PlayStation" to REFUSES, "XBOX" to TAKES), answers("seekbar_bitrate_kbps", PC, 21_000))
    }

    @Test fun aSliderStaysInTheOthersRange() {
        for (prefs in listOf(ps(), xbox)) prefs.edit().putBoolean(PsPrefs.AUTO_BITRATE, false).commit()
        assertEquals("an XBOX ends at 30 Mbps, a PlayStation at 50", mapOf("PlayStation" to TAKES, "XBOX" to REFUSES), answers("seekbar_bitrate_kbps", PC, 45_000))
        assertEquals(REFUSES, answers("seekbar_bitrate_kbps", PC, 90_000)["PlayStation"])
        ps().edit().putBoolean(PsPrefs.UNLOCK_BITRATE, true).commit()
        assertEquals(TAKES, answers("seekbar_bitrate_kbps", PC, 90_000)["PlayStation"])
    }

    @Test fun aRowMayHaveAnotherKeyAndAnotherNameOfTheValueThere() {
        bothModels()
        give("list_resolution", PLAYSTATION, "1280x720")
        assertEquals("720", xbox.getString(XboxPrefs.SIZE, null))
        give(XboxPrefs.SIZE, XBOX, "1080")
        assertEquals("1920x1080", ps().getString("list_resolution", null))
        assertEquals("Auto exists only on an XBOX", setOf(REFUSES), answers(XboxPrefs.SIZE, XBOX, XboxPrefs.AUTO).values.toSet())
        give("checkbox_sound_on_device", PC, false)
        assertEquals(false, ps(false).getBoolean(PsPrefs.SOUND_ON_DEVICE, true))
        assertEquals("a PS4 has no HDR row", setOf("PC"), answers("checkbox_enable_hdr", PLAYSTATION, true).keys)
    }

    @Test fun anXboxSendsOneFormatAndTakesNoOther() {
        assertEquals("H.264 is what it sends", SAME, answers("video_format", PC, "neverh265")["XBOX"])
        for (codec in listOf("forceh265", "forceav1", "auto")) assertEquals(codec, REFUSES, answers("video_format", PC, codec)["XBOX"])
        val before = HashMap(xbox.all)
        give("video_format", PLAYSTATION, "forceh265")
        assertEquals(before, HashMap(xbox.all))
    }

    @Test fun aCopyToThePcIsPutBackWhole() {
        val before = HashMap(profiles.settings().all)
        val undo = give("video_format", PLAYSTATION, "neverh265")
        assertEquals("neverh265", profiles.settings().getString("video_format", null))
        undo()
        assertEquals(before, HashMap(profiles.settings().all))
    }

    @Test fun aPlayStationIsTwoPlacesOnceBothModelsAreInUse() {
        val never = { _: Boolean -> false }
        assertEquals("none yet: the PS5's settings are what a new one gets", listOf(true), ScopeCopy.models(emptySet(), null, never))
        assertEquals(listOf(false), ScopeCopy.models(setOf(false), null, never))
        assertEquals(listOf(true, false), ScopeCopy.models(setOf(false), true, never))
        assertEquals(listOf(true, false), ScopeCopy.models(setOf(true), null) { !it })
        assertEquals("asking for the places makes no file of a PS4", false, PsPrefs.used(context, false))
    }

    private fun scopes(side: PlatformSide, vararg items: SettingsItem, values: Map<String, *> = emptyMap<String, Any>(), shown: List<PlatformSide> = all, shell: ShellState = ShellState(Screen.Start), ps5: Boolean = true) =
        SettingsScopes(res, shell, side, items.toList(), values, profiles, copy, shown, ps5)

    private fun toggle(key: String, on: Boolean = true) = settingsItem(res, key, "", "Name", "Help", RowValue.Toggle(on) {})

    @Test fun theBadgeAndTheSentenceSayWhoseValueItIs() {
        val rumble = toggle("checkbox_enable_rumble")
        val clicks = toggle("ui_haptics")
        val entry = SettingsItem("page:rumble", SettingsTab.CONTROLS, "", "", "Rumble", "", RowValue.Action {})
        val scopes = scopes(XBOX, rumble, clicks)
        assertEquals(listOf(false), scopes.badges(rumble.key).map { it.global })
        assertEquals(listOf(true), scopes.badges(clicks.key).map { it.global })
        assertEquals("a page with both", listOf(false, true), scopes.badges(entry.key).map { it.global })
        assertEquals("Applies to PC, PlayStation and XBOX.", scopes.line(clicks)!!.text)
        assertEquals("Applies only to XBOX. PC and PlayStation have their own values.", scopes.line(rumble)!!.text)
        assertEquals("Some of it applies only to XBOX, some to every platform.", scopes.line(entry)!!.text)
        assertTrue(res.getString(R.string.settings_scope_nowhere_else) in scopes(PC, toggle("checkbox_use_virtual_display")).line(toggle("checkbox_use_virtual_display"))!!.text)
        val version = settingsItem(res, "about_version", "", "Version", "", RowValue.Info("1"))
        assertEquals("The same for PC, PlayStation and XBOX.", scopes.line(version)!!.text)
        assertEquals("an app with one platform says nothing", emptyList<Any>(), scopes(PC, rumble, shown = listOf(PC)).badges(rumble.key))
        assertNull(scopes.line(null))
    }

    @Test fun aRowThisDeviceHidesElsewhereIsNamedNowhere() {
        val usb = toggle(PsPrefs.DUALSENSE_USB)
        assertEquals("Applies only to PlayStation. PC has its own value.", scopes(PLAYSTATION, usb).line(usb)!!.text)
        // The desktop shows no USB rows on the PC's side
        val narrow = ScopeCopy.of(context, profiles, res, SettingsCapabilities(emptyList(), 0, 60f, false, false, false, false, setOf("checkbox_dualsense_usb")), all)
        val line = SettingsScopes(res, ShellState(Screen.Start), PLAYSTATION, listOf(usb), emptyMap<String, Any>(), profiles, narrow, all).line(usb)!!
        assertTrue(line.text, res.getString(R.string.settings_scope_nowhere_else) in line.text)
        narrow.close()
    }

    @Test fun holdingARowOffersItsValueToTheOthersWithUndo() {
        val shell = ShellState(Screen.Start)
        val key = "checkbox_flip_face_buttons"
        val row = toggle(key)
        val scopes = scopes(PC, row, values = mapOf(key to true), shell = shell)
        assertNotNull("the help says how", scopes.line(row)!!.hold)
        val more = scopes.more(row)!!()!!
        assertEquals("Use On also for", more.title)
        assertEquals(listOf("PlayStation" to "now Off", "XBOX" to "now Off"), more.places.map { it.label to it.detail })
        assertEquals("Use everywhere", more.all!!.label)
        more.all!!.run()
        assertTrue(xbox.getBoolean(key, false) && ps().getBoolean(key, false))
        assertEquals("Name: On for PlayStation and XBOX too", shell.toast!!.text)
        val after = scopes.more(row)!!()!!
        assertNull(after.all)
        assertEquals("both have it: shown, no action", listOf(true, true), after.places.map { it.done && it.run == null && it.detail == "On" })
        assertNull(scopes.line(row)!!.hold)
        shell.runToastAction()
        assertEquals(false, xbox.getBoolean(key, false))
        // A shared row and one that opens something hold nothing to give
        assertNull(scopes.more(toggle("ui_sounds")))
        assertNull(scopes.more(settingsItem(res, "devices_pair", "", "", "", RowValue.Action {})))
    }

    /** The owner's case: the PS5 has the PC's size already, the PS4 still has another one. */
    @Test fun aRowNamesEveryPlaceWithWhatItHolds() {
        bothModels()
        val shell = ShellState(Screen.Start)
        val row = settingsItem(res, "list_resolution", "", "Resolution", "", RowValue.Choice("Native (1920 × 1080)", {}))
        val pc = scopes(PC, row, values = mapOf(row.key to "1920x1080"), shell = shell)
        XboxPrefs.setSize(xbox, "1080")
        val more = pc.more(row)!!()!!
        assertEquals("Use 1080p also for", more.title)
        assertEquals(listOf("PlayStation 5" to "1080p", "PlayStation 4" to "now 720p", "XBOX" to "1080p"), more.places.map { it.label to it.detail })
        assertEquals(listOf(true, false, true), more.places.map { it.done })
        assertNull("one place left: its own line is enough", more.all)
        more.places[1].run!!()
        assertEquals("1920x1080", ps(false).getString("list_resolution", null))
        assertEquals("Resolution: 1080p for PlayStation 4 too", shell.toast!!.text)

        val large = scopes(PC, row, values = mapOf(row.key to "2560x1440")).more(row)!!()!!
        assertEquals("PlayStation 5 does not offer 1440p", large.places[0].label)
        assertTrue(large.places[0].run == null && !large.places[0].done)
        // From a PS4 the PS5 is another place, and the PC too
        val ps4 = scopes(PLAYSTATION, row, values = mapOf(row.key to "1280x720"), ps5 = false).more(row)!!()!!
        assertEquals(listOf("PC", "PlayStation 5", "XBOX"), ps4.places.map { it.label })
    }
}
