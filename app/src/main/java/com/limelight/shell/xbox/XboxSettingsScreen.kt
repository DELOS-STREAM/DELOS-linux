package com.limelight.shell.xbox

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ps.rememberPsMicrophone
import com.limelight.shell.screens.ConsoleRow
import com.limelight.shell.screens.ConsoleSection
import com.limelight.shell.screens.ConsoleSettings
import com.limelight.shell.screens.ConsoleTab
import com.limelight.shell.screens.settingSearchTerms
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.SettingsCapabilities
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.StreamSettingsStore
import com.limelight.shell.settings.choiceLabel
import com.limelight.shell.settings.nextSettingChoice
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources
import com.limelight.xbox.XboxPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The account's rows: no settings of the file. */
private const val PLAN = "xbox_plan"
private const val HOURS = "xbox_hours"
private const val WHO = "xbox_who"
private const val SIGN_IN = "xbox_sign_in"
private const val SIGN_OUT = "xbox_sign_out"
private const val FORMAT = "xbox_format"
private const val SIZE = "xbox_size"

/** The tabs of the XBOX settings; a key without `xbox_` is one of the app's own settings, kept in the console's file ([XboxPrefs]). */
internal enum class XboxSettingsTab(@StringRes override val label: Int, override val icon: String, override val sections: List<ConsoleSection>) : ConsoleTab {
    STREAM(R.string.settings_tab_stream, Symbols.CAST, listOf(
        ConsoleSection(R.string.settings_section_video, listOf(SIZE, XboxPrefs.EXPERIMENTAL_1440P, "list_fps", FORMAT)),
        ConsoleSection(R.string.settings_section_timing, listOf(XboxPrefs.FRAME_PACING)),
    )),
    PICTURE(R.string.ps_settings_tab_picture, Symbols.MONITOR, listOf(
        ConsoleSection(R.string.settings_section_picture, listOf("list_video_scale_mode")),
        ConsoleSection(R.string.settings_native_section_statistics, listOf("checkbox_enable_perf_overlay")),
    )),
    CONTROLS(R.string.settings_tab_controls, Symbols.SPORTS_ESPORTS, listOf(
        ConsoleSection(R.string.settings_section_controllers, listOf("checkbox_enable_rumble", "checkbox_flip_face_buttons", "seekbar_deadzone")),
    )),
    AUDIO(R.string.settings_tab_audio, Symbols.GRAPHIC_EQ, listOf(ConsoleSection(R.string.xbox_settings_section_voice, listOf(XboxPrefs.MICROPHONE)))),
    ACCOUNT(R.string.xbox_settings_tab_account, Symbols.ACCOUNT_CIRCLE, listOf(
        ConsoleSection(R.string.xbox_game_pass, listOf(PLAN, HOURS)),
        ConsoleSection(R.string.xbox_account, listOf(WHO, SIGN_IN, SIGN_OUT)),
    ));

    override val saves: Boolean get() = this != ACCOUNT

    companion object {
        /** What a console can stream of the app's own choices. */
        val ALLOWED = mapOf("list_fps" to setOf("30", "60"), XboxPrefs.FRAME_PACING to setOf("balanced", "latency", "smoothness"),
            "list_video_scale_mode" to setOf("fit", "fill"))
    }
}

/** The XBOX settings on the console settings' screen ([ConsoleSettings]): the stream's rows from the app's catalog and the account. */
@Composable
internal fun XboxSettingsScreen(profiles: ProfileStore, startTab: String? = null, startRow: String? = null, search: Boolean = false) {
    LaunchedEffect(Unit) { ShellSide.set(PlatformSide.XBOX) }
    val context = LocalContext.current
    val res = textResources()
    profiles.catalog.refresh(res)
    val prefs = remember { XboxPrefs.prefs(context) }
    val stream = remember(prefs) { StreamSettingsStore(profiles.catalog) { prefs } }
    DisposableEffect(stream) { onDispose { stream.close() } }
    val values by stream.values.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    var caps by remember(activity) { mutableStateOf(SettingsCapabilities.last) }
    LaunchedEffect(activity) { if (activity != null) caps = withContext(Dispatchers.Default) { SettingsCapabilities.read(activity) } }
    ConsoleSettings(
        XboxSettingsTab.entries, startTab, startRow, ready = caps != null, side = PlatformSide.XBOX, note = stringResource(R.string.xbox_settings_note),
        rowsOf = { tab ->
            val own = if (tab == XboxSettingsTab.ACCOUNT) accountRows() else ownRows(values, prefs)
            tab.sections.flatMap { it.keys }.mapNotNull { key ->
                own.firstOrNull { it.key == key } ?: profiles.catalog.all.firstOrNull { it.key == key }?.let { catalogRow(it, values, stream) }
            }
        },
        search = search, terms = { key -> profiles.catalog.all.firstOrNull { it.key == key }?.let { settingSearchTerms(res, it) } },
        open = { tab, row -> Screen.XboxSettings(tab, row) }, openSearch = { tab, row -> Screen.XboxSettingsSearch(tab, row) },
    )
}

/** A row of the app's catalog, narrowed to what a console can do. */
@Composable
private fun catalogRow(spec: SettingSpec, values: Map<String, *>, stream: StreamSettingsStore): ConsoleRow? {
    val res = textResources()
    val current = values[spec.key] ?: spec.default
    val choices = XboxSettingsTab.ALLOWED[spec.key]?.let { allowed -> spec.choices.filter { it.value in allowed } } ?: spec.choices
    val value = when (spec.kind) {
        SettingKind.TOGGLE -> RowValue.Toggle(current as? Boolean ?: false) { stream.write(spec, it) }
        SettingKind.CHOICE -> RowValue.Choice(spec.choiceLabel(res, current, choices), { dir -> nextSettingChoice(current, choices, dir)?.let { stream.write(spec, it.value) } },
            options = choices.map { it.label }, selected = choices.indexOfFirst { it.value == current }, onPick = { i -> choices.getOrNull(i)?.let { stream.write(spec, it.value) } })
        SettingKind.SLIDER -> RowValue.Slider((current as? Number)?.toInt() ?: spec.min, spec.min, spec.max, spec.step, spec.unit, spec.divisor) { stream.write(spec, it) }
        else -> return null
    }
    // The catalog's help for the frame rate speaks of the PC
    val help = if (spec.key == "list_fps") res.getString(R.string.xbox_settings_fps_help) else SettingsHelp.details(res, spec, values, choices)
    return ConsoleRow(spec.key, spec.icon, spec.label, spec.description, help, value)
}

/** The rows only a console has: what it sends, and the microphone. */
@Composable
private fun ownRows(values: Map<String, *>, prefs: com.limelight.shell.platform.SharedPreferences): List<ConsoleRow> {
    val res = textResources()
    val large = values[XboxPrefs.EXPERIMENTAL_1440P] as? Boolean ?: false
    val microphone = rememberPsMicrophone { prefs.edit().putBoolean(XboxPrefs.MICROPHONE, true).apply() }
    fun row(key: String, icon: String, label: String, help: Int, value: RowValue) = res.getString(help).let { ConsoleRow(key, icon, label, it, it, value) }
    return listOf(
        row(SIZE, Symbols.RESOLUTION, res.getString(R.string.title_resolution_list), R.string.xbox_settings_resolution_help,
            RowValue.Info(if (large) res.getString(R.string.xbox_settings_resolution_1440) else "1080p")), // l10n-ignore
        row(XboxPrefs.EXPERIMENTAL_1440P, Symbols.GPU, res.getString(R.string.xbox_settings_1440p), R.string.xbox_settings_1440p_help, RowValue.Toggle(large) { XboxPrefs.set1440p(prefs, it) }),
        row(FORMAT, Symbols.MONITOR, res.getString(R.string.xbox_settings_format), R.string.xbox_settings_format_help, RowValue.Info("H.264 · SDR")), // l10n-ignore
        row(XboxPrefs.MICROPHONE, Symbols.MICROPHONE, res.getString(R.string.ps_settings_microphone_title), R.string.xbox_settings_microphone_help,
            RowValue.Toggle(values[XboxPrefs.MICROPHONE] as? Boolean ?: false) { want ->
                if (want) microphone() else prefs.edit().putBoolean(XboxPrefs.MICROPHONE, false).apply()
            }),
    )
}

/** The account: the subscription and its hours while the app offers the cloud and the service gave them, who is signed in, and in or out. */
@Composable
private fun accountRows(): List<ConsoleRow> {
    val res = textResources()
    val shell = LocalShell.current
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val player by source.player.collectAsStateWithLifecycle()
    fun row(key: String, icon: String, label: Int, help: Int, value: RowValue) = res.getString(help).let { ConsoleRow(key, icon, res.getString(label), it, it, value) }
    if (account.signedIn != true) return listOf(row(SIGN_IN, Symbols.ACCOUNT_CIRCLE, R.string.xbox_step_sign_in, R.string.xbox_start_setup_note,
        RowValue.Action { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CONSOLE), back = Screen.XboxSettings(XboxSettingsTab.ACCOUNT.name, SIGN_IN))) }))
    val shown = player
    val plan = if (shown?.subscribed == false) res.getString(R.string.xbox_card_no_plan) else shown?.plan
    val time = shown?.playtime?.takeIf { shown.subscribed != false }
    val left = time?.let { res.getString(R.string.xbox_settings_hours_value, xboxTime(it.left), it.total / 60) }
    return listOfNotNull(
        if (XBOX_CLOUD_SUPPORTED && plan != null) row(PLAN, Symbols.PLAN, R.string.xbox_settings_plan, R.string.xbox_settings_plan_help, RowValue.Info(plan)) else null,
        if (XBOX_CLOUD_SUPPORTED && left != null) row(HOURS, Symbols.TIMER, R.string.xbox_settings_hours, R.string.xbox_settings_hours_help, RowValue.Info(left, time.share)) else null,
        row(WHO, Symbols.ACCOUNT_CIRCLE, R.string.xbox_settings_who, R.string.xbox_settings_who_help, RowValue.Info(shown?.gamertag ?: res.getString(R.string.xbox_account))),
        row(SIGN_OUT, Symbols.LOGOUT, R.string.xbox_sign_out, R.string.xbox_settings_sign_out_help, RowValue.Action {
            signOutOfXbox(source, shell, res)
            shell.navigate(Screen.Start)
        }),
    )
}
