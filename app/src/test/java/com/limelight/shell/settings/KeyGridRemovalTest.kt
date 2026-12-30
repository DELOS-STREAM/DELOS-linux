package com.limelight.shell.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.profiles.ProfilesManager
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.data.ProfileStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/** What an older version stored for the key grid is deleted wherever it lies, and nothing else is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class KeyGridRemovalTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val shared get() = PreferenceManager.getDefaultSharedPreferences(context)

    /** The grid as a player had it: on, with a layout, an opacity and floating sticks of its own. */
    private val grid = mapOf(
        "checkbox_enable_keyboard" to true, "keyboard_axi_list" to "OSC_Keyboard_3", "checkbox_enable_keyboard_square" to true,
        "seekbar_key_grid_opacity" to 40, "checkbox_key_grid_free_stick" to true,
    )

    /** Neighbours with names much like the grid's: the Full keyboard's and Send keys'. */
    private val kept = mapOf("seekbar_keyboard_axi_opacity" to 55, "checkbox_vibrate_keyboard" to true, "checkbox_enable_clear_default_special_button" to true)

    private fun SharedPreferences.store(values: Map<String, Any>) = edit().apply {
        for ((key, value) in values) when (value) { is Boolean -> putBoolean(key, value); is Int -> putInt(key, value); else -> putString(key, value as String) }
    }.commit()

    private fun file(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Before fun fresh() {
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
    }

    @Test fun theGridsSettingsAndLayoutsGoFromEveryProfileAndTheRestStays() {
        val profiles = ProfileStore(context)
        val first = profiles.create("One", 0)
        val second = profiles.create("Two", 1)
        profiles.streamProfiles.close()
        val files = listOf(file("ui_profile_${first.id}"), file("ui_profile_${second.id}"), shared)
        val game = "ui_game_${UUID.nameUUIDFromBytes("pc".toByteArray())}_7_"
        for (file in files) file.store(grid + kept + grid.mapKeys { game + it.key })
        val layouts = listOf("OSC_Keyboard", "OSC_Keyboard_5", "ui_layout_${first.id}_OSC_Keyboard_2", "ui_layout_${second.id}_OSC_Keyboard")
        val shortcuts = "ui_layout_${first.id}_specialPrefs"
        for (name in layouts + shortcuts) file(name).edit().putString("key_29", "{}").commit()

        repeat(2) { KeyGridRemoval.run(context) }

        for (file in files) {
            assertTrue(file.all.keys.none { key -> grid.keys.any(key::endsWith) })
            for ((key, value) in kept) assertEquals(key, value, file.all[key])
        }
        for (name in layouts) assertFalse(name, file(name).contains("key_29"))
        assertTrue(file(shortcuts).contains("key_29"))
    }

    @Test fun aProfileFileOfAnOlderVersionStartsAStreamWithoutTheGrid() {
        // Android's backup brings files/profiles back; Gson reads every number as a double
        val id = UUID.randomUUID()
        val profile = File(context.filesDir, "profiles/profiles.json").apply { parentFile!!.mkdirs() }
        profile.writeText("""{"profiles":[{"uuid":"$id","name":"Old","createdUtc":1,"modifiedUtc":1,"options":{"checkbox_enable_keyboard":true,"keyboard_axi_list":"OSC_Keyboard_2","seekbar_key_grid_opacity":40,"checkbox_key_grid_free_stick":true,"seekbar_keyboard_axi_opacity":55}}],"activeProfileId":"$id"}""")
        fresh()
        // Also before it is cleaned up, the settings are read without them
        assertEquals(55, PreferenceConfiguration.readPreferences(context).oscKeyboardOpacity)
        KeyGridRemoval.run(context)
        assertEquals(55, PreferenceConfiguration.readPreferences(context).oscKeyboardOpacity)
        assertFalse(grid.keys.any { "\"$it\"" in profile.readText() })
    }

    @Test fun nothingOfTheGridChangesNothing() = assertTrue(KeyGridRemoval.changes(kept).isEmpty())
}
