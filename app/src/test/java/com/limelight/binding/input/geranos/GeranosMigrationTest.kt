package com.limelight.binding.input.geranos

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsPrefs
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.xbox.XboxPrefs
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

/** What was set for the on-screen gamepad of 1.7 becomes DELOS Geranos' in every place an older version stored it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class GeranosMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val shared get() = PreferenceManager.getDefaultSharedPreferences(context)
    private val shown = "checkbox_show_onscreen_controls"
    private val opacity = "seekbar_osc_opacity"
    private val vibration = "checkbox_vibrate_osc"

    /** Everything a profile of 1.7 stored for the old gamepad, nothing changed by the player. */
    private val defaults = mapOf(
        shown to false, opacity to 90, vibration to true, "checkbox_hide_osc_when_has_gamepad" to true, "checkbox_only_show_L3R3" to false,
        "checkbox_show_guide_button" to true, "checkbox_enable_analog_stick_new" to false, "seekbar_osc_free_analog_stick_opacity" to 20,
    )

    private fun game(key: String, app: Int = 7) = "ui_game_${UUID.nameUUIDFromBytes("pc".toByteArray())}_${app}_$key"

    /** [stored] after the migration. */
    private fun after(stored: Map<String, Any>): Map<String, Any?> =
        stored.toMutableMap<String, Any?>().apply { for ((key, value) in GeranosMigration.changes(stored)) if (value == null) remove(key) else put(key, value) }

    private fun SharedPreferences.store(values: Map<String, Any>) = edit().apply {
        for ((key, value) in values) when (value) { is Boolean -> putBoolean(key, value); is Int -> putInt(key, value); else -> putString(key, value as String) }
    }.commit()

    @Before fun fresh() {
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
    }

    @Test fun onStaysOnOffStaysOffAndTheDefaultsAreNotTakenOver() {
        assertEquals(mapOf(GeranosPrefs.ENABLED to true, "list_fps" to "60"), after(defaults + mapOf(shown to true, "list_fps" to "60")))
        assertEquals(mapOf(GeranosPrefs.ENABLED to false), after(defaults))
    }

    @Test fun nothingStoredChangesNothing() {
        assertTrue(GeranosMigration.changes(mapOf("list_fps" to "60", GeranosPrefs.OPACITY to 60)).isEmpty())
    }

    @Test fun whatThePlayerChangedIsTakenOver() {
        assertEquals(
            mapOf(GeranosPrefs.ENABLED to true, GeranosPrefs.OPACITY to 40, GeranosPrefs.HAPTICS to false, GeranosPrefs.RUMBLE to false),
            after(defaults + mapOf(shown to true, opacity to 40, vibration to false)),
        )
    }

    @Test fun aGeranosValueThatIsSetWins() {
        val off = mapOf(GeranosPrefs.ENABLED to false, GeranosPrefs.OPACITY to 60)
        assertEquals(off, after(defaults + off + mapOf(shown to true, opacity to 40)))
        // On already: the player sees its own values, also the unchanged ones
        val on = mapOf(GeranosPrefs.ENABLED to true)
        assertEquals(on, after(defaults + on + mapOf(opacity to 40, vibration to false)))
    }

    @Test fun aChosenSizeStaysAsLargeInTheHandAndIsCarriedOverOnce() {
        val old = "seekbar_geranos_size"
        try {
            GeranosMigration.base = 1.6f
            assertEquals(mapOf(GeranosPrefs.SIZE to 100), after(mapOf(old to 100)))
            assertEquals(mapOf(GeranosPrefs.SIZE to 80), after(mapOf(old to 130)))
            assertEquals("Gson reads a double; the smallest there is", mapOf(GeranosPrefs.SIZE to 80), after(mapOf(old to 90.0)))
            GeranosMigration.base = 1.3f
            assertEquals(mapOf(GeranosPrefs.SIZE to 100, game(GeranosPrefs.SIZE) to 90), after(mapOf(old to 130, game(old) to 115)))
            assertEquals("a second run", emptyMap<String, Any?>(), GeranosMigration.changes(after(mapOf(old to 130))))
            assertEquals("a newer one wins", mapOf(GeranosPrefs.SIZE to 120), after(mapOf(old to 130, GeranosPrefs.SIZE to 120)))
            GeranosMigration.base = 1f
            for (size in 80..130 step 5) assertEquals("a phone", mapOf(GeranosPrefs.SIZE to size), after(mapOf(old to size)))
        } finally {
            GeranosMigration.base = 1f
        }
    }

    @Test fun aGamesOverridesAreCarriedOverForThatGameAlone() {
        val stored = defaults + mapOf(
            game(shown) to true, game(opacity) to 90, game("list_fps") to "30", game("checkbox_only_show_L3R3") to true,
            game(shown, 8) to false, game(vibration, 8) to true,
        )
        assertEquals(
            mapOf(
                GeranosPrefs.ENABLED to false, game("list_fps") to "30", game(GeranosPrefs.ENABLED) to true, game(GeranosPrefs.OPACITY) to 90,
                game(GeranosPrefs.ENABLED, 8) to false, game(GeranosPrefs.HAPTICS, 8) to true, game(GeranosPrefs.RUMBLE, 8) to true,
            ),
            after(stored),
        )
        // A profile that has DELOS Geranos on: the old gamepad's switch did nothing in the game
        assertEquals(mapOf(GeranosPrefs.ENABLED to true), after(mapOf(GeranosPrefs.ENABLED to true, game(shown) to false, game(opacity) to 30)))
    }

    @Test fun everyProfileGoesOverAndTheStoredLayoutsGo() {
        val profiles = ProfileStore(context)
        val first = profiles.create("One", 0)
        val second = profiles.create("Two", 1)
        profiles.streamProfiles.close()
        val files = listOf(first, second).map { context.getSharedPreferences("ui_profile_${it.id}", Context.MODE_PRIVATE) }
        // As 1.7 left them: no DELOS Geranos yet
        for (file in files + shared) file.edit().remove(GeranosPrefs.ENABLED).commit()
        files[0].store(defaults + (shown to true))
        files[1].store(defaults)
        shared.store(mapOf(shown to true))
        val layouts = listOf("OSC", "ui_layout_${first.id}_OSC", "ui_layout_${second.id}_specialPrefs")
        for (name in layouts) context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString("1", "{}").commit()

        GeranosMigration.run(context)

        assertEquals(listOf(true, false, true), (files + shared).map { it.getBoolean(GeranosPrefs.ENABLED, false) })
        for (file in files + shared) assertTrue(file.all.keys.none { it in defaults })
        assertEquals(listOf(false, false, true), layouts.map { context.getSharedPreferences(it, Context.MODE_PRIVATE).contains("1") })
        // Again: the player's later choice stays
        files[0].edit().putBoolean(GeranosPrefs.ENABLED, false).commit()
        GeranosMigration.run(context)
        assertFalse(files[0].getBoolean(GeranosPrefs.ENABLED, true))
    }

    @Test fun aProfileFileFromABackupOfAnOlderVersionGoesOver() {
        // Android's backup brings files/profiles back and no preferences; Gson reads every number as a double
        val id = UUID.randomUUID()
        val file = File(context.filesDir, "profiles/profiles.json").apply { parentFile!!.mkdirs() }
        file.writeText("""{"profiles":[{"uuid":"$id","name":"Old","createdUtc":1,"modifiedUtc":1,"options":{"$shown":true,"$opacity":40,"$vibration":true,"list_fps":"60"}}],"activeProfileId":"$id"}""")
        repeat(2) {
            fresh()
            GeranosMigration.run(context)
            val config = PreferenceConfiguration.readPreferences(context)
            assertTrue(config.geranos)
            assertEquals(40, config.geranosOpacity)
            assertTrue(config.geranosHaptics)
            assertFalse(shown in file.readText())
        }
    }

    @Test fun theConsolesSettingsGoOverWhenTheyAreOpened() {
        for (open in listOf<() -> SharedPreferences>({ PsPrefs.prefs(context) }, { PsPrefs.prefs(context, ps5 = false) }, { XboxPrefs.prefs(context) })) {
            open().store(defaults + (shown to true))
            assertTrue(open().getBoolean(GeranosPrefs.ENABLED, false))
            assertFalse(open().contains(shown))
        }
    }

    @Test fun aMigratedGameStartsWithTheTouchControls() {
        val settings = context.getSharedPreferences("a_profile", Context.MODE_PRIVATE)
        settings.store(defaults + mapOf(game(shown) to true))
        GeranosMigration.migrate(settings)
        assertTrue(GameSettingsStore(settings, "pc", 7).preferences.getBoolean(GeranosPrefs.ENABLED, false))
        assertFalse(GameSettingsStore(settings, "pc", 8).preferences.getBoolean(GeranosPrefs.ENABLED, false))
    }

    /** Shown beside a gamepad (owner: a migration changes nobody's values), for a profile and for one game. */
    @Test fun whoKeptThemBesideAGamepadKeepsThem() {
        val beside = "checkbox_hide_osc_when_has_gamepad"
        assertEquals(mapOf(GeranosPrefs.ENABLED to true, GeranosPrefs.ONLY_WITHOUT to false), after(defaults + mapOf(shown to true, beside to false)))
        assertEquals("a game's own value always counts",
            mapOf(GeranosPrefs.ENABLED to true, GeranosPrefs.ONLY_WITHOUT to false, game(GeranosPrefs.ONLY_WITHOUT) to true, game(GeranosPrefs.ONLY_WITHOUT, 8) to false),
            after(defaults + mapOf(shown to true, beside to false, game(beside) to true, game(beside, 8) to false)))
        assertEquals("a newer choice wins", mapOf(GeranosPrefs.ENABLED to true, GeranosPrefs.ONLY_WITHOUT to true),
            after(defaults + mapOf(shown to true, beside to false, GeranosPrefs.ONLY_WITHOUT to true)))
    }

    /** The stream menu of a console once offered the camera as a mouse, which a console has not; its settings have no row to undo it. */
    @Test fun aConsolesCameraIsNeverTheMouse() {
        for (open in listOf<() -> SharedPreferences>({ PsPrefs.prefs(context) }, { XboxPrefs.prefs(context) })) {
            open().store(mapOf(GeranosPrefs.CAMERA to "mouse"))
            assertEquals("stick", open().getString(GeranosPrefs.CAMERA, "stick"))
        }
        assertEquals("a PC's stays", mapOf(GeranosPrefs.CAMERA to "mouse"), after(mapOf(GeranosPrefs.CAMERA to "mouse")))
    }
}
