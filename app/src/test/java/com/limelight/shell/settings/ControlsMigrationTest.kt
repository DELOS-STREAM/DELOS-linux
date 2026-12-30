package com.limelight.shell.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.input.geranos.GeranosMigration
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsPrefs
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.data.ProfileStore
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

/** The rows of Controls that became one keep what the player had set, in every place an older version stored it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class ControlsMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val fallback = "checkbox_vibrate_fallback"
    private val always = "checkbox_enable_device_rumble"
    private val gyroFallback = "checkbox_gamepad_motion_fallback"
    private val gyroAlways = "checkbox_force_device_motion"
    private val vibration = PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING
    private val gyro = PreferenceConfiguration.DEVICE_MOTION_PREF_STRING

    private fun game(key: String, app: Int = 7) = "ui_game_${UUID.nameUUIDFromBytes("pc".toByteArray())}_${app}_$key"

    /** [stored] after the migration. */
    private fun after(vararg stored: Pair<String, Any>): Map<String, Any?> = mapOf(*stored).let { before ->
        before.toMutableMap<String, Any?>().apply { for ((key, value) in ControlsMigration.changes(before)) if (value == null) remove(key) else put(key, value) }
    }

    private fun SharedPreferences.store(vararg values: Pair<String, Any>) = edit().apply {
        for ((key, value) in values) when (value) { is Boolean -> putBoolean(key, value); is Int -> putInt(key, value); else -> putString(key, value as String) }
    }.commit()

    @Before fun fresh() {
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
    }

    @Test fun theHorizontalSpeedIsKeptForBothDirections() {
        assertEquals(
            mapOf("seekbar_trackpad_sensitivity_x" to -80, "seekbar_touchpad_sensitivity_opacity" to 150, "seekbar_touch_sensitivity_opacity_x" to 200),
            after("seekbar_trackpad_sensitivity_x" to -80, "seekbar_trackpad_sensitivity_y" to 40, "seekbar_touchpad_sensitivity_opacity" to 150,
                "seekbar_touchpad_sensitivity_y_opacity" to 60, "seekbar_touch_sensitivity_opacity_x" to 200, "seekbar_touch_sensitivity_opacity_y" to 90),
        )
        // Only the vertical one was changed: the horizontal one's default stands
        assertEquals(emptyMap<String, Any>(), after("seekbar_trackpad_sensitivity_y" to 40, game("seekbar_touch_sensitivity_opacity_y") to 50))
    }

    @Test fun twoSwitchesBecomeOneChoice() {
        assertEquals(mapOf(vibration to "off", gyro to "off"), after(fallback to false, always to false, gyroFallback to false, gyroAlways to false))
        assertEquals(mapOf(vibration to "fallback", gyro to "fallback"), after(fallback to true, gyroFallback to true, gyroAlways to false))
        assertEquals(mapOf(vibration to "always", gyro to "always"), after(fallback to true, always to true, gyroFallback to true, gyroAlways to true))
        // The second switch without the first: the device vibrated all the same, its gyroscope did nothing
        assertEquals(mapOf(vibration to "always", gyro to "off"), after(fallback to false, always to true, gyroFallback to false, gyroAlways to true))
    }

    @Test fun aGameThatChangedOneSwitchKeepsWhatItsStreamDid() {
        assertEquals(
            mapOf(vibration to "fallback", game(vibration) to "always", game(vibration, 8) to "off", gyro to "always", game(gyro) to "off"),
            after(fallback to true, always to false, game(always) to true, game(fallback, 8) to false, gyroFallback to true, gyroAlways to true, game(gyroFallback) to false),
        )
        // The profile went over before (a game's file part came back later)
        assertEquals(mapOf(gyro to "fallback", game(gyro) to "always"), after(gyro to "fallback", game(gyroAlways) to true))
        assertEquals(mapOf(vibration to "off", game(vibration) to "fallback"), after(vibration to "off", game(fallback) to true))
    }

    @Test fun aChoiceThatIsMadeWinsAndNothingOldChangesNothing() {
        assertEquals(mapOf(vibration to "off"), after(vibration to "off", fallback to true, always to true))
        assertTrue(ControlsMigration.changes(mapOf(vibration to "always", "seekbar_trackpad_sensitivity_x" to 50, game("list_fps") to "30")).isEmpty())
    }

    @Test fun everyProfileAndItsGamesGoOverOnce() {
        val profiles = ProfileStore(context)
        val files = listOf(profiles.create("One", 0), profiles.create("Two", 1)).map { context.getSharedPreferences("ui_profile_${it.id}", Context.MODE_PRIVATE) }
        profiles.streamProfiles.close()
        val shared = PreferenceManager.getDefaultSharedPreferences(context)
        for (file in files + shared) file.edit().remove(vibration).remove(gyro).commit()
        files[0].store(fallback to true, always to true, "seekbar_trackpad_sensitivity_x" to 120, "seekbar_trackpad_sensitivity_y" to 50, game(fallback) to false, game(always) to false)
        files[1].store(gyroFallback to true)
        shared.store(fallback to true)

        repeat(2) { ControlsMigration.run(context) }

        assertEquals(listOf("always", null, "fallback"), (files + shared).map { it.getString(vibration, null) })
        assertEquals("fallback", files[1].getString(gyro, null))
        assertEquals(120, files[0].getInt("seekbar_trackpad_sensitivity_x", 0))
        assertEquals("off", files[0].getString(game(vibration), null))
        val old = listOf(fallback, always, gyroFallback, gyroAlways, "seekbar_trackpad_sensitivity_y")
        for (file in files + shared) assertTrue(file.all.keys.none { key -> old.any(key::endsWith) })
        // The player's later choice stays
        files[0].edit().putString(vibration, "off").commit()
        ControlsMigration.run(context)
        assertEquals("off", files[0].getString(vibration, null))
    }

    @Test fun anOldProfileGoesThroughBothMigrationsWhicheverRunsFirst() {
        val size = "seekbar_geranos_size"
        val old = arrayOf<Pair<String, Any>>("checkbox_show_onscreen_controls" to true, "checkbox_vibrate_osc" to false, size to 130, fallback to true, always to true,
            "seekbar_trackpad_sensitivity_x" to 80, "seekbar_trackpad_sensitivity_y" to 60, game(size) to 115, game(fallback) to false, game(always) to false, "list_fps" to "60")
        val geranos = { prefs: SharedPreferences -> GeranosMigration.migrate(prefs) }
        val controls = { prefs: SharedPreferences -> ControlsMigration.migrate(prefs) }
        try {
            GeranosMigration.base = 1.3f
            for (order in listOf(listOf(geranos, controls), listOf(controls, geranos))) {
                val file = context.getSharedPreferences("old_profile", Context.MODE_PRIVATE)
                file.edit().clear().commit()
                file.store(*old)
                repeat(2) { order.forEach { it(file) } }
                assertEquals(
                    mapOf(GeranosPrefs.ENABLED to true, GeranosPrefs.HAPTICS to false, GeranosPrefs.RUMBLE to false, GeranosPrefs.SIZE to 100, vibration to "always",
                        "seekbar_trackpad_sensitivity_x" to 80, game(GeranosPrefs.SIZE) to 90, game(vibration) to "off", "list_fps" to "60"),
                    file.all,
                )
            }
        } finally {
            GeranosMigration.base = 1f
        }
    }

    @Test fun aProfileFileOfAnOlderVersionGoesOver() {
        // Gson reads every number as a double
        val id = UUID.randomUUID()
        val file = File(context.filesDir, "profiles/profiles.json").apply { parentFile!!.mkdirs() }
        file.writeText("""{"profiles":[{"uuid":"$id","name":"Old","createdUtc":1,"modifiedUtc":1,"options":{"$gyroFallback":true,"$gyroAlways":true,"seekbar_trackpad_sensitivity_x":70,"seekbar_trackpad_sensitivity_y":30}}],"activeProfileId":"$id"}""")
        fresh()
        ControlsMigration.run(context)
        val config = PreferenceConfiguration.readPreferences(context)
        assertTrue(config.forceMotionSensorsFallbackToDevice)
        assertTrue(config.gamepadMotionSensorsFallbackToDevice)
        assertEquals(70, config.trackpadSensitivity)
        assertFalse("sensitivity_y" in file.readText())
    }

    @Test fun theConsolesSettingsGoOverAndNewOnesVibrateForAPadWithoutAMotor() {
        val files = listOf<() -> SharedPreferences>({ PsPrefs.prefs(context) }, { PsPrefs.prefs(context, ps5 = false) }, { XboxPrefs.prefs(context) })
        for (open in files) assertEquals("fallback", open().getString(vibration, null))
        for (open in files) {
            open().edit().remove(vibration).putBoolean(fallback, false).putBoolean(gyroFallback, true).commit()
            assertEquals("off", open().getString(vibration, null))
            assertEquals("fallback", open().getString(gyro, null))
            assertFalse(open().contains(fallback))
        }
    }

    @Test fun theStreamReadsTheChoices() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        for ((choice, reads) in mapOf("off" to (false to false), "fallback" to (true to false), "always" to (true to true))) {
            prefs.edit().putString(vibration, choice).putString(gyro, choice).commit()
            val config = PreferenceConfiguration.readPreferences(context)
            assertEquals(choice, reads, config.vibrateFallbackToDevice to config.enableDeviceRumble)
            assertEquals(choice, reads, config.gamepadMotionSensorsFallbackToDevice to config.forceMotionSensorsFallbackToDevice)
        }
    }
}
