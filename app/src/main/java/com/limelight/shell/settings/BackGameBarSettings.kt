package com.limelight.shell.settings

import com.limelight.shell.platform.SharedPreferences
import androidx.compose.runtime.*
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.ui.RowValue

/** "Back as Guide and Task View" of the profile; the settings row and what the tutorial says of Back follow it. */
@Composable
fun rememberBackGameBarValue(prefs: SharedPreferences, onChanged: () -> Unit = {}): RowValue.Toggle {
    val key = PreferenceConfiguration.BACK_GAME_BAR_PREF_STRING
    var enabled by remember(prefs) { mutableStateOf(prefs.getBoolean(key, PreferenceConfiguration.DEFAULT_BACK_GAME_BAR)) }
    DisposableEffect(prefs) {
        val listener = com.limelight.shell.platform.OnSharedPreferenceChangeListener { source, changed ->
            if (changed == key) enabled = source.getBoolean(key, PreferenceConfiguration.DEFAULT_BACK_GAME_BAR)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return RowValue.Toggle(enabled) { on ->
        enabled = on
        prefs.edit().putBoolean(key, on).apply()
        onChanged()
    }
}
