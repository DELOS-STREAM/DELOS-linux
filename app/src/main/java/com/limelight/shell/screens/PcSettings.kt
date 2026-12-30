package com.limelight.shell.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalLibrary
import com.limelight.shell.Screen
import com.limelight.shell.data.Pc
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.settings.GpuVerdict
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.SettingsCapabilities
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.StreamSettingsStore
import com.limelight.shell.settings.choiceLabel
import com.limelight.shell.settings.impact
import com.limelight.shell.settings.nextSettingChoice
import com.limelight.shell.settings.pyroWaveRecommendedBitrateKbps
import com.limelight.shell.settings.rememberAutoAudio
import com.limelight.shell.settings.rowShownFor
import com.limelight.shell.settings.withAutoAudio
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.textResources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What this device can do, read off the main thread; what was read last until then. [read] hears it. */
@Composable
internal fun rememberCapabilities(read: (SettingsCapabilities) -> Unit = {}): SettingsCapabilities? {
    val activity = LocalActivity.current
    var device by remember(activity) { mutableStateOf(SettingsCapabilities.last) }
    LaunchedEffect(activity) {
        if (activity != null) device = withContext(Dispatchers.Default) { SettingsCapabilities.read(activity) }.also(read)
    }
    return device
}

/** The rows of a PC's settings that are the profile's stream settings, with the link test's for the PC used last. */
@Composable
internal fun pcSettings(profiles: ProfileStore, pcs: List<Pc>): SettingsContent {
    val res = textResources()
    val stream = remember(profiles) { StreamSettingsStore(profiles.catalog, profiles::settings) }
    val profile by profiles.profiles.collectAsStateWithLifecycle()
    DisposableEffect(stream, profile.currentId) {
        stream.reload()
        onDispose { stream.close() }
    }
    val values by stream.values.collectAsStateWithLifecycle()
    val pc = settingsPc(LocalLibrary.current, pcs)
    val guidance = rememberLinkGuidance(pc, values)
    val device = rememberCapabilities { stream.capabilities = it }
    LaunchedEffect(device, profile.currentId, values["checkbox_unlock_fps"]) { device?.let { stream.normalize(res, it) } }
    val gpu = rememberGpuFit(values)
    // A Pearl or Tide that is on but too slow for these settings is turned off (owner, 2026-12-14)
    LaunchedEffect(gpu) { gpu?.let { stream.turnOffWhatDoesNotFit(it) } }
    val classic = catalogRows(profiles.catalog.visible, stream, values, rememberDecodable(device, values, profiles.catalog), gpu, settingsActions(stream, Screen.Settings))
    val rows = withLinkRows(classic, guidance, pc, values, profiles.catalog.all.firstOrNull { it.key == "seekbar_bitrate_kbps" }) { spec, kbps -> stream.write(spec, kbps) }
    val hints = rows.filter { it.key == LINK_TEST_ROW || it.key == LINK_USE_ROW }.associate { it.key to it.description }
    // The PC's own line when the link is known (tested or not), else PyroWave's guide alone
    return SettingsContent(rows, values, hints = hints + ("seekbar_bitrate_kbps" to
        (guidance?.line(res) ?: pyroWaveRecommendedBitrateKbps(values)?.let { res.getString(R.string.link_recommended_plain, it / 1000) })))
}

/** The rows of the catalogue's [specs] this device has, with [values] of [stream]; a change goes to [write], a text or an action to [act]. */
@Composable
internal fun catalogRows(
    specs: List<SettingSpec>, stream: StreamSettingsStore, values: Map<String, *>, capabilities: SettingsCapabilities?, gpu: GpuVerdict?,
    act: (SettingSpec) -> Unit, write: (SettingSpec, Any) -> Unit = stream::write,
): List<SettingsItem> {
    val res = textResources()
    val touchscreen = LocalActivity.current?.let { hasTouchscreen(it) } != false
    val autoAudio = rememberAutoAudio()
    // A row's search terms depend on its setting and the language only; the list is rebuilt on every change
    val searchTerms = remember(res) { HashMap<String, String>() }
    val budget = rememberFrameBudget()
    val hidden = capabilities?.hidden.orEmpty()
    return specs.filter { spec ->
        spec.key !in hidden && spec.row !in hidden && com.limelight.shell.settings.TouchOnlySettings.shown(spec, touchscreen) &&
            // PyroWave color detail only with the PyroWave codec (owner, 2026-11-29), Pearl's own rows only in its mode
            rowShownFor(spec.row, values)
    }.map { spec ->
        val current = values[spec.key] ?: spec.default
        val row = when (spec.kind) {
            SettingKind.TOGGLE -> RowValue.Toggle(current as? Boolean ?: false) { write(spec, it) }
            SettingKind.CHOICE -> {
                val choices = (capabilities?.choices(res, spec, values) ?: spec.choices).withAutoAudio(res, spec.key, autoAudio)
                RowValue.Choice(spec.choiceLabel(res, current, choices), { dir ->
                    nextSettingChoice(current, choices, dir)?.let { write(spec, it.value) }
                }, options = choices.map { it.label }, selected = choices.indexOfFirst { it.value == current },
                    onPick = { i -> choices.getOrNull(i)?.let { write(spec, it.value) } })
            }
            SettingKind.SLIDER -> sliderValue(res, spec, current) { write(spec, it) }
            SettingKind.TEXT -> RowValue.Text(textValueLabel(res, spec.key, current)) { act(spec) }
            SettingKind.ACTION -> RowValue.Action { act(spec) }
        }
        val description = if (spec.key == "checkbox_enable_hdr" && capabilities?.brokenHdr == true)
            res.getString(R.string.settings_screen_hdr_firmware) else spec.description
        SettingsItem(spec.row, spec.tab, spec.section, spec.icon, spec.label,
            description, row, stream.enabled(spec, capabilities, gpu),
            detail = SettingsHelp.details(res, spec.copy(description = description), values, capabilities?.choices(res, spec, values) ?: spec.choices, budget,
                capabilities?.note(res, spec.key, values)),
            searchTerms = searchTerms.getOrPut(spec.key) { settingSearchTerms(res, spec) }, impact = impact(spec.key, values),
            gpuFit = SettingsHelp.gpuFit(res, spec.key, values, gpu))
    }
}

/** The slider of a catalogue's row. */
internal fun sliderValue(res: com.limelight.shell.platform.ShellText, spec: SettingSpec, current: Any?, write: (Int) -> Unit) =
    RowValue.Slider((current as? Number)?.toInt() ?: spec.min, spec.min, spec.max, spec.step, spec.unit, divisor = spec.divisor,
        minText = if (spec.key == "seekbar_gyro_smoothing") res.getString(R.string.settings_screen_gyro_off, 0) else null, onChange = write)
