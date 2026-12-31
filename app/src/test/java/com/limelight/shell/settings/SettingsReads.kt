package com.limelight.shell.settings

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import com.limelight.DelosStreamActivity
import com.limelight.display.MainScreenChoice
import com.limelight.display.SecondDisplayOverride
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsPrefs
import com.limelight.shell.StatsPosition
import com.limelight.shell.companion.CompanionDim
import com.limelight.shell.data.ProfileStore
import org.robolectric.Robolectric
import java.lang.reflect.Modifier

/** Everything the app and its streams read from the settings, by name: "pc.fps" is a PC stream's frame rate, "ps5.fps" a PS5's. */
internal object SettingsReads {
    const val PC = "00000000-0000-0000-0000-0000000000aa"
    const val GAME = 7
    const val OTHER = 8

    /** Stored values with their types: "b:true", "i:5", "f:0.8", "s:text". */
    fun encode(value: Any?): String = when (value) {
        is Boolean -> "b:$value"
        is Int -> "i:$value"
        is Long -> "l:$value"
        is Float -> "f:$value"
        is Set<*> -> "S:" + value.map { it.toString() }.sorted().joinToString("|")
        else -> "s:$value"
    }

    fun decode(text: String): Any = text.substring(2).let {
        when (text[0]) {
            'b' -> it.toBoolean()
            'i' -> it.toInt()
            'l' -> it.toLong()
            'f' -> it.toFloat()
            'S' -> it.split('|').filter(String::isNotEmpty).toSet()
            else -> it
        }
    }

    fun gamePrefix(app: Int) = "ui_game_${java.util.UUID.nameUUIDFromBytes(PC.toByteArray())}_${app}_"

    private fun describe(out: MutableMap<String, String>, name: String, value: Any?) {
        when (value) {
            null, is Number, is Boolean, is String -> out[name] = value.toString()
            is Enum<*> -> out[name] = value.name
            is IntArray -> out[name] = value.contentToString()
            is Map<*, *> -> for ((key, held) in value) describe(out, "$name.$key", held)
            is Collection<*> -> out[name] = value.map { it.toString() }.sorted().toString()
            else -> fields(out, "$name.", value)
        }
    }

    fun fields(out: MutableMap<String, String>, prefix: String, of: Any) {
        var type: Class<*>? = of.javaClass
        while (type != null && type != Any::class.java) {
            for (field in type.declaredFields) {
                if (Modifier.isStatic(field.modifiers) || field.isSynthetic || field.name.startsWith("$")) continue
                field.isAccessible = true
                describe(out, prefix + field.name, field.get(of))
            }
            type = type.superclass
        }
    }

    /** A PC's stream of [app], launched as the app launches it. */
    private fun stream(out: MutableMap<String, String>, name: String, context: Context, app: Int) {
        val profile = ProfileStore.currentSettings(context)
        val intent = Intent(context, DelosStreamActivity::class.java)
        GameSettingsStore.attach(intent, GameSettingsStore(profile, PC, app).snapshot())
        val activity = Robolectric.buildActivity(DelosStreamActivity::class.java, intent).get()
        fields(out, "$name.", PreferenceConfiguration.readPreferences(activity))
        out["$name.statsPosition"] = StatsPosition.read(GameSettingsStore.overlay(activity, profile)).name
    }

    private fun console(out: MutableMap<String, String>, name: String, context: Context, prefs: SharedPreferences) {
        fields(out, "$name.", PreferenceConfiguration.readPreferences(context, prefs))
        for ((key, value) in prefs.all) if (key.startsWith("ps_")) out["$name.raw.$key"] = value.toString()
    }

    fun all(context: Context): Map<String, String> {
        val out = java.util.TreeMap<String, String>()
        val shared = PreferenceManager.getDefaultSharedPreferences(context)
        val profile = ProfileStore.currentSettings(context)
        fields(out, "app.", PreferenceConfiguration.readPreferences(context))
        stream(out, "game", context, GAME)
        stream(out, "other", context, OTHER)
        console(out, "ps5", context, PsPrefs.prefs(context, true))
        console(out, "ps4", context, PsPrefs.prefs(context, false))
        fields(out, "look.", AppearanceStore { profile }.appearance.value)
        fields(out, "start.", StartupStore { profile }.startup.value)
        out["menu.swipe"] = StreamMenuSettings.swipe(profile).toString()
        out["menu.buttons"] = profile.getString(StreamMenuSettings.KEY_BUTTONS, null).toString()
        out["discord"] = profile.all[DISCORD_PRESENCE_KEY].toString()
        out["screen.second"] = SecondDisplayOverride.read(shared).name
        out["screen.main"] = MainScreenChoice.read(shared).name
        fields(out, "dim.", CompanionDim.read(shared))
        return out
    }
}
