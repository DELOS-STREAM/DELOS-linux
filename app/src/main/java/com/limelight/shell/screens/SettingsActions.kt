package com.limelight.shell.screens

import androidx.annotation.StringRes
import com.limelight.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.Screen
import com.limelight.shell.settingsSide
import com.limelight.shell.DialogField
import com.limelight.shell.DialogSpec
import com.limelight.shell.Layer
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.StreamSettingsStore
import com.limelight.shell.settings.ProfileShortcuts
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources
import com.limelight.utils.SpecialKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.input.KeyboardType
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** An import that failed for a reason the user can act on; [text] is the string that says why. */
private class ShortcutFileException(@StringRes val text: Int) : Exception()

/** The import and help actions, exposed without the old settings activity. */
@Composable
internal fun settingsActions(stream: StreamSettingsStore, /** The settings it is on: Debug info goes back there. */ back: Screen): (SettingSpec) -> Unit {
    val context = LocalContext.current
    val res = textResources()
    val shell = LocalShell.current
    val tracker = LocalFocusTracker.current
    val scope = rememberCoroutineScope()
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
                        ?: throw ShortcutFileException(R.string.settings_actions_file_open_failed)
                    if (bytes.size > 1_048_576) throw ShortcutFileException(R.string.settings_actions_file_too_large)
                    val json = JSONObject(bytes.toString(Charsets.UTF_8))
                    if (json.optJSONArray("data") == null) throw ShortcutFileException(R.string.settings_actions_no_shortcut_data)
                    ProfileShortcuts.preferences(context).edit().putString(SpecialKeys.KEY_NAME, json.toString()).apply()
                }
            }
            shell.showToast(res.getString(result.exceptionOrNull()?.let { (it as? ShortcutFileException)?.text ?: R.string.settings_actions_import_failed } ?: R.string.settings_actions_imported), if (result.isSuccess) Symbols.CHECK_CIRCLE else Symbols.ERROR)
        }
    }
    return { spec ->
        when (spec.key) {
            "import_special_button_file" -> runCatching { importFile(arrayOf("application/json", "text/plain")) }
                .onFailure { shell.showToast(res.getString(R.string.settings_actions_no_file_picker), Symbols.ERROR) }
            "pref_debug_info" -> {
                back.settingsSide?.let { shell.settings(it).focus = spec.key }
                shell.navigate(Screen.DebugInfo(back))
            }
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
