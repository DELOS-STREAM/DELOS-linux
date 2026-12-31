package com.limelight.shell.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsPrefs
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.StatsPosition
import com.limelight.shell.data.ProfileStore
import com.limelight.utils.RumblePreferences
import com.limelight.xbox.XboxPrefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.util.TreeMap

/** A row the player never touched shows its default; the streams must read the same, so storing that default may change nothing they read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class ShownDefaultsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var profiles: ProfileStore

    @Before fun setUp() {
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        profiles = ProfileStore(context)
        profiles.create("One", 0)
    }

    @After fun tearDown() = profiles.streamProfiles.close()

    private fun reads(prefs: SharedPreferences?): Map<String, String> = TreeMap<String, String>().also { out ->
        SettingsReads.fields(out, "", PreferenceConfiguration.readPreferences(context, prefs))
        val held = prefs ?: ProfileStore.currentSettings(context)
        out["statsPosition"] = StatsPosition.read(held).name
        out["aim"] = PsPrefs.gyroAim(held).toString()
        out["autoBitrate"] = PsPrefs.autoBitrate(held).toString()
    }

    private fun wrong(place: String, prefs: () -> SharedPreferences, read: () -> SharedPreferences?): List<String> {
        val specs = profiles.catalog.all.filter { it.kind != SettingKind.ACTION && it.key != RumblePreferences.FEEL && it.default != null && it.kind != SettingKind.TEXT }
        val rows = specs.associate { it.key to it.default!! } + if (place == "PC") emptyMap() else PsPrefs.DEFAULTS
        return rows.flatMap { (key, default) ->
            val before = prefs().all[key]
            prefs().edit().putSetting(key, null).commit()
            // What a console's file starts with is stored, and its row shows that
            if (key in prefs().all) return@flatMap emptyList()
            val untouched = reads(read())
            prefs().edit().putSetting(key, default).commit()
            val chosen = reads(read())
            prefs().edit().putSetting(key, before).commit()
            (untouched.keys + chosen.keys).filter { untouched[it] != chosen[it] }.map { "$place $key: the row says $default, but $it is ${untouched[it]} and not ${chosen[it]}" }
        }
    }

    /** Android 12 crashes on a gamepad's sensors: they are off there until the player wants them. */
    @Test fun theMotionSensorsAreShownOffWhereTheyAre() {
        val sdk = Build.VERSION.SDK_INT
        ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 31)
        try {
            val prefs = PsPrefs.prefs(context, true)
            val shown = StreamSettingsStore(SettingsCatalog(context)) { prefs }.let { row -> row.value(row.catalog.all.first { it.key == "checkbox_gamepad_motion_sensors" }) }
            assertEquals(PreferenceConfiguration.readPreferences(context, prefs).gamepadMotionSensors, shown)
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
        }
    }

    @Test fun aStreamReadsWhatAnUntouchedRowShows() {
        // The linked stream profile would hold the profile's rows once more
        val found = wrong("PC", { ProfileStore.currentSettings(context) }) { null } +
            wrong("PlayStation 5", { PsPrefs.prefs(context, true) }) { PsPrefs.prefs(context, true) } +
            wrong("PlayStation 4", { PsPrefs.prefs(context, false) }) { PsPrefs.prefs(context, false) } +
            wrong("XBOX", { XboxPrefs.prefs(context) }) { XboxPrefs.prefs(context) }
        assertEquals(found.joinToString("\n"), 0, found.size)
    }
}
