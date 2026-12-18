package com.limelight.shell.screens

import androidx.annotation.StringRes
import com.limelight.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.Screen
import com.limelight.shell.DialogField
import com.limelight.shell.DialogSpec
import com.limelight.shell.Layer
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.StreamSettingsStore
import com.limelight.shell.settings.ProfileLayouts
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources
import com.limelight.utils.ToastKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.KeyboardType
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** An import that failed for a reason the user can act on; [text] is the string that says why. */
private class LayoutFileException(@StringRes val text: Int) : Exception()

/** Existing reset, import, export and help actions, exposed without the old settings activity. */
@Composable
internal fun settingsActions(profiles: ProfileStore, stream: StreamSettingsStore): (SettingSpec) -> Unit {
    val context = LocalContext.current
    val res = textResources()
    val shell = LocalShell.current
    val tracker = LocalFocusTracker.current
    val scope = rememberCoroutineScope()
    var importing by rememberSaveable { mutableStateOf("") }
    var layout by rememberSaveable { mutableStateOf("OSC_Keyboard") }
    var exported by rememberSaveable { mutableStateOf("") }
    val importFile = rememberOpenDocument { file ->
        if (file != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = file.openInput()?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (output.size() <= 1_048_576) {
                            val count = input.read(buffer, 0, minOf(buffer.size, 1_048_577 - output.size()))
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                        ?: throw LayoutFileException(R.string.settings_actions_file_open_failed)
                    if (bytes.size > 1_048_576) throw LayoutFileException(R.string.settings_actions_file_too_large)
                    val json = JSONObject(bytes.toString(Charsets.UTF_8))
                    if (importing == "import_keyboard_file") {
                        val values = json.keys().asSequence().associateWith { key ->
                            val value = json.get(key)
                            if (value !is String) throw LayoutFileException(R.string.settings_actions_layout_not_text)
                            value
                        }
                        ProfileLayouts.preferences(context, layout).edit().apply {
                            clear()
                            values.forEach { (key, value) -> putString(key, value) }
                        }.apply()
                    } else {
                        if (json.optJSONArray("data") == null) throw LayoutFileException(R.string.settings_actions_no_shortcut_data)
                        ProfileLayouts.preferences(context, shortcutPreferences).edit()
                            .putString(shortcutDataKey, json.toString()).apply()
                    }
                }
            }
            shell.showToast(res.getString(result.exceptionOrNull()?.let { (it as? LayoutFileException)?.text ?: R.string.settings_actions_import_failed } ?: R.string.settings_actions_imported), if (result.isSuccess) Symbols.CHECK_CIRCLE else Symbols.ERROR)
        }
    }
    val exportFile = rememberCreateDocument("application/json") { file ->
        if (file != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val output = file.openOutput() ?: error("The file could not be opened") // l10n-ignore: never shown, any failure reads "Export failed"
                    output.bufferedWriter().use { it.write(exported) }
                }
            }
            shell.showToast(res.getString(if (result.isSuccess) R.string.settings_actions_exported else R.string.settings_actions_export_failed), if (result.isSuccess) Symbols.CHECK_CIRCLE else Symbols.ERROR)
        }
    }
    return { spec ->
        when (spec.key) {
            "option_reset_osc_preference" -> {
                ProfileLayouts.preferences(context, oscPreferences).edit().clear().apply()
                shell.showToast(res.getString(R.string.settings_actions_osc_reset), Symbols.RESET, kind = ToastKind.SUCCESS)
            }
            "option_reset_osc" -> {
                val name = profiles.settings().getString("keyboard_axi_list", "OSC_Keyboard")!!
                ProfileLayouts.preferences(context, name).edit().clear().apply()
                shell.showToast(res.getString(R.string.settings_actions_keyboard_reset), Symbols.RESET, kind = ToastKind.SUCCESS)
            }
            "import_keyboard_file", "import_special_button_file" -> {
                importing = spec.key
                layout = profiles.settings().getString("keyboard_axi_list", "OSC_Keyboard")!!
                runCatching { importFile(arrayOf("application/json", "text/plain")) }
                    .onFailure { shell.showToast(res.getString(R.string.settings_actions_no_file_picker), Symbols.ERROR) }
            }
            "export_keyboard_file" -> {
                val name = profiles.settings().getString("keyboard_axi_list", "OSC_Keyboard")!!
                exported = JSONObject(ProfileLayouts.preferences(context, name).all).toString(2)
                runCatching { exportFile("$name.json") }.onFailure { shell.showToast(res.getString(R.string.settings_actions_no_file_picker), Symbols.ERROR) }
            }
            "pref_debug_info" -> shell.navigate(Screen.DebugInfo)
            else -> if (spec.url != null) {
                runCatching { openUrl(context, spec.url) }
                    .onFailure { shell.showToast(res.getString(R.string.settings_actions_no_app_for_link), Symbols.ERROR) }
            } else {
                shell.openLayer(Layer.Dialog(DialogSpec(
                    spec.label, spec.description,
                    listOf(DialogField(spec.icon, initial = stream.value(spec)?.toString() ?: "", keyboard = textRowKeyboard(spec.key), maxLength = 32)),
                    res.getString(R.string.settings_actions_save),
                ) { (text) ->
                    val error = stream.writeText(res, spec, text)
                    if (error != null) shell.showToast(error, Symbols.ERROR)
                    error == null
                }), tracker)
            }
        }
    }
}

/**
 * The keyboard of a settings text row (inventory G-06): the refresh rate and the bitrate are decimal numbers, the custom resolution is
 * "1920x1080" (digits and an x, no capital letter); any other row is text.
 */
internal fun textRowKeyboard(key: String): KeyboardType = when (key) {
    "custom_refresh_rate", "edit_diy_bitrate" -> KeyboardType.Decimal
    "edit_diy_w_h" -> KeyboardType.Ascii
    else -> KeyboardType.Text
}
