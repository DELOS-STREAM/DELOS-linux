package com.limelight.shell.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.input.geranos.GeranosMigration
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.profiles.ProfilesManager
import com.limelight.ps.PsPrefs
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.data.ProfileStore
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.TreeMap

/**
 * A player who updates from 1.7.4 keeps every value: `settings-1.7.4.json` holds what 1.7.4 itself left on the disk and what its streams read
 * then, for each of its settings in each place (the profile, one app, the PS5's and the PS4's file, the device) at other values than the
 * defaults, and for mixes of them all. This version must read the same from those files, whatever became of the keys.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class UpdateFrom174Test {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val golden = JSONObject(javaClass.classLoader!!.getResource("settings-1.7.4.json")!!.readText())
    private val profile = "ui_profile_${golden.getString("profile")}"
    private val files = listOf("default", "profile", PsPrefs.FILE, PsPrefs.FILE_PS4)

    private fun file(name: String): SharedPreferences = when (name) {
        "default" -> PreferenceManager.getDefaultSharedPreferences(context)
        "profile" -> context.getSharedPreferences(profile, Context.MODE_PRIVATE)
        else -> context.getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    private fun JSONObject.values(): Map<String, Any> = keys().asSequence().associateWith { SettingsReads.decode(getString(it)) }
    private fun SharedPreferences.store(values: Map<String, Any>) = edit().apply { for ((key, value) in values) putSetting(key, value) }.commit()

    /** The disk as 1.7.4 left it after the player had set [set]: a place to its values. */
    private fun layDown(set: Map<String, Map<String, Any>>) {
        val disk = golden.getJSONObject("disk")
        for (name in files) file(name).run {
            edit().clear().commit()
            store(disk.getJSONObject(name).values())
        }
        val profiles = JSONObject(golden.getString("profiles.json"))
        val options = profiles.getJSONArray("profiles").getJSONObject(0).getJSONObject("options")
        for ((place, values) in set) when (place) {
            "profile" -> {
                file("profile").store(values)
                // Its linked stream profile holds the settings of the catalogue once more
                for ((key, value) in values) if (options.has(key)) options.put(key, value)
            }
            "game" -> file("profile").store(values.mapKeys { SettingsReads.gamePrefix(SettingsReads.GAME) + it.key })
            "device" -> file("default").store(values)
            "ps5" -> file(PsPrefs.FILE).store(values)
            "ps4" -> file(PsPrefs.FILE_PS4).store(values)
        }
        File(context.filesDir, "profiles/profiles.json").apply { parentFile!!.mkdirs() }.writeText(profiles.toString())
    }

    /** The app starts: its application, then its shell. */
    private fun start() {
        ProfilesManager::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        ProfilesManager.getInstance().load(context)
        GeranosMigration.run(context)
        ControlsMigration.run(context)
        KeyGridRemoval.run(context)
        ProfileStore(context).streamProfiles.close()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    /** What [old], 1.7.4's readings, are called and worth in this version, with the owner's decisions on what went. */
    private fun expected(old: Map<String, String>, themeChosen: Boolean): Map<String, String> {
        val now = TreeMap<String, String>()
        for ((name, value) in old) {
            val place = name.substringBefore('.')
            val console = place == "ps5" || place == "ps4"
            fun read(field: String) = old["$place.$field"]
            when (val field = name.substringAfter('.')) {
                // One speed for every direction, the horizontal one (decision 99)
                "touchSensitivityX" -> now["$place.touchSensitivity"] = value
                "trackpadSensitivityX" -> now["$place.trackpadSensitivity"] = value
                "touchSensitivityY", "touchPadYSensitity", "trackpadSensitivityY" -> Unit
                // One choice for two switches (decision 91): the second one of the vibration worked alone, the gyroscope's did not
                "vibrateFallbackToDevice" -> now[name] = (value == "true" || read("enableDeviceRumble") == "true").toString()
                "forceMotionSensorsFallbackToDevice" -> now[name] = (value == "true" && read("gamepadMotionSensorsFallbackToDevice") == "true").toString()
                // DELOS Geranos took the old touch gamepad's place (decision 77)
                "onscreenController" -> now["$place.geranos"] = value
                "hideOSCWhenHasGamepad" -> now["$place.geranosOnlyWithout"] = value
                "vibrateOsc" -> for (row in listOf("geranosHaptics", "geranosRumble")) now["$place.$row"] = value
                "oscOpacity" -> now["$place.geranosOpacity"] = if (value == "90") GeranosPrefs.OPACITY_DEFAULT.toString() else value
                "onlyL3R3", "showGuideButton", "enableNewAnalogStick", "enableNewAnalogStickOpacity" -> Unit
                // The key grid and the full keyboard's own size are gone (decision 90; 2026-12-30), Back is Guide and Task View (88)
                "enableKeyboard", "enableKeyboardSquare", "onscreenKeyboardHeight", "onscreenKeyboardAutoFitDisabled", "onscreenKeyboardWidth", "onscreenKeyboardAlignMode", "backGameBar" -> Unit
                // A request to a PC does nothing on a console (decision 62)
                "framePacing" -> now[name] = if (console && value.toInt() == com.limelight.preferences.PreferenceConfiguration.FRAME_PACING_CAP_FPS)
                    com.limelight.preferences.PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS.toString() else value
                "framePacingWarpFactor" -> now[name] = if (console) "0" else value
                // The driver's service reads the profile's, whoever streams
                "bindAllUsb" -> now[name] = old.getValue("app.$field")
                // A player who never chose a theme follows the system's (2026-12-28)
                "dark" -> if (themeChosen) now[name] = value
                else -> now[name] = value
            }
        }
        return now
    }

    private fun compare(what: String, old: Map<String, String>, found: MutableList<String>, theme: SharedPreferences = file("profile")) {
        val now = SettingsReads.all(context)
        for ((name, value) in expected(old, theme.contains("ui_dark"))) if (now[name] != value) found += "$what: $name was $value, is ${now[name]}"
    }

    private fun strings(json: JSONObject): Map<String, String> = json.keys().asSequence().filter { !json.isNull(it) }.associateWith { json.getString(it) }

    @Test fun everySettingOf174IsReadAsBefore() {
        val base = strings(golden.getJSONObject("reads"))
        val cases = golden.getJSONArray("cases")
        val lost = ArrayList<String>()
        layDown(emptyMap())
        start()
        compare("untouched", base, lost)
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val set = case.getJSONObject("set").let { places -> places.keys().asSequence().associateWith { places.getJSONObject(it).values() } }
            val reads = case.getJSONObject("reads")
            layDown(set)
            start()
            val single = set.values.singleOrNull()?.entries?.singleOrNull()
            // What only a screen or a later choice reads: stored as it was
            if (single != null && reads.length() == 0 && single.key !in GONE) {
                val key = if (set.keys.first() == "game") SettingsReads.gamePrefix(SettingsReads.GAME) + single.key else single.key
                val held = file(when (val place = set.keys.first()) { "game" -> "profile"; "device" -> "default"; "ps5" -> PsPrefs.FILE; "ps4" -> PsPrefs.FILE_PS4; else -> place }).all[key]
                if (held != single.value) lost += "${set.keys.first()} ${single.key}: held ${single.value}, holds $held"
            }
            compare(if (single != null) "${set.keys.first()} ${single.key}=${single.value}" else "case $i", base - reads.keys().asSequence().filter(reads::isNull).toSet() + strings(reads), lost)
        }
        assertEquals("${lost.size}\n${lost.take(200).joinToString("\n")}", 0, lost.size)
    }

    /**
     * 1.7.4 streamed a console with its file's values whoever played, and with the playing profile's rumble strength: the update may run while one profile
     * plays, and the other one's streams must stay as they were too. The readings of a changed profile are the second profile's here.
     */
    @Test fun aSecondProfileReadsAsBeforeToo() {
        val base = strings(golden.getJSONObject("reads"))
        val cases = golden.getJSONArray("cases")
        val lost = ArrayList<String>()
        val id = "00000000-0000-0000-0000-0000000000bb"
        val second = context.getSharedPreferences("ui_profile_$id", Context.MODE_PRIVATE)
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val places = case.getJSONObject("set")
            if (places.length() != 1 || !places.has("profile")) continue
            val values = places.getJSONObject("profile").values()
            val reads = case.getJSONObject("reads")
            layDown(emptyMap())
            second.edit().clear().commit()
            second.store(golden.getJSONObject("disk").getJSONObject("profile").values() + values)
            val shared = file("default")
            shared.edit().putString("ui_profiles", JSONArray(shared.getString("ui_profiles", "[]")).put(JSONObject().put("id", id).put("name", "Two").put("avatar", 1)).toString()).commit()
            start()
            compare("the first beside $values", base, lost)
            ProfileStore(context).run {
                switchTo(id)
                streamProfiles.close()
            }
            start()
            compare("the second with $values", base - reads.keys().asSequence().filter(reads::isNull).toSet() + strings(reads), lost, second)
        }
        assertEquals("${lost.size}\n${lost.take(100).joinToString("\n")}", 0, lost.size)
    }

    private companion object {
        /** The touch keyboard of the key grid, which went with it (decision 90). */
        val GONE = setOf("keyboard_axi_list")
    }
}
