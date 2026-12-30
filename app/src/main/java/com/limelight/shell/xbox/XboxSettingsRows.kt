package com.limelight.shell.xbox

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.limelight.R
import com.limelight.ps.PsPrefs
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ps.ConsoleBitrate
import com.limelight.shell.ps.ConsoleSettingsKind
import com.limelight.shell.ps.PsSettingsLogic
import com.limelight.shell.ps.addConsoleRow
import com.limelight.shell.ps.consoleSettings
import com.limelight.shell.screens.SettingsContent
import com.limelight.shell.screens.SettingsItem
import com.limelight.shell.screens.rememberCapabilities
import com.limelight.shell.screens.settingsItem
import com.limelight.shell.settings.ScopeCopy
import com.limelight.shell.settings.SettingChoice
import com.limelight.shell.settings.SettingsCapabilities
import com.limelight.shell.settings.XBOX_FORMAT
import com.limelight.shell.settings.XBOX_HOURS
import com.limelight.shell.settings.XBOX_PICTURES
import com.limelight.shell.settings.XBOX_PLAN
import com.limelight.shell.settings.XBOX_SIGN_IN
import com.limelight.shell.settings.XBOX_SIGN_OUT
import com.limelight.shell.settings.XBOX_WHO
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources
import com.limelight.xbox.XboxPlanPicture
import com.limelight.xbox.XboxPrefs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MEGABYTE = 1_000_000L

/**
 * An XBOX's settings: 30 or 60 pictures of H.264 without HDR, whose bitrate ends where its quality tier does; with what the signed-in plan gives in
 * the cloud ([best]) in the bitrate's help (null: a sentence for every plan).
 */
internal fun xboxKind(best: XboxPlanPicture? = null, cloud: Boolean = XBOX_CLOUD_SUPPORTED) = ConsoleSettingsKind(
    PlatformSide.XBOX, R.string.xbox_settings_note, hidden = emptySet(), codecs = setOf(com.limelight.shell.settings.VideoCodec.H264),
    allowed = mapOf(XboxPrefs.FPS to setOf("30", "60"), XboxPrefs.FRAME_PACING to XboxPrefs.PACING_MODES),
    help = mapOf(XboxPrefs.FPS to R.string.ps_help_list_fps, XboxPrefs.BITRATE to R.string.xbox_settings_bitrate_help,
        XboxPrefs.FRAME_PACING to R.string.ps_help_frame_pacing) + PsSettingsLogic.sharedHelp,
    texts = mapOf(PsPrefs.METERED_BITRATE to R.string.xbox_settings_metered_bitrate_help, PsPrefs.GYRO_AIM to R.string.xbox_settings_gyro_aim_help),
    bitrate = ConsoleBitrate({ XboxPrefs.MAX_BITRATE_KBPS }, XboxPrefs::sureKbps, XboxPrefs::reportedKbps,
        if (!cloud) null else if (best == null) R.string.xbox_settings_bitrate_note else R.string.xbox_settings_bitrate_plan, best?.megabits ?: 0),
    gyroAimHeld = R.string.xbox_settings_gyro_aim_lt, internetPlay = false,
)

/** The XBOX's settings and the account ([consoleSettings]); [back]: these settings, to come back to from a screen opened here. */
@Composable
internal fun xboxSettings(profiles: ProfileStore, back: Screen, search: Boolean): SettingsContent {
    LaunchedEffect(Unit) { ShellSide.set(PlatformSide.XBOX) }
    val context = LocalContext.current
    val source = rememberXbox()
    val player by source.player.collectAsStateWithLifecycle()
    val best = XboxPlanPicture.of(player?.plan)
    val account by source.account.collectAsStateWithLifecycle()
    val servers = remember(source, account.signedIn, XboxWorld.previewServers) { if (account.signedIn == true) XboxWorld.servers(context) else null }
    if (servers != null && !search) {
        val shell = LocalShell.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        // Whatever the tab: the list then mostly opens with its numbers. Not while the screen comes in, and never beside a stream or its start
        if (shell.launch == null) LaunchedEffect(servers, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(ENTERED)
                servers.attend()
            }
        }
        DisposableEffect(servers) {
            servers.enter()
            onDispose { servers.leave() }
        }
    }
    return consoleSettings(profiles, remember(best) { xboxKind(best) }, back, XboxPrefs::prefs) { values, prefs ->
        streamRows(values, prefs, best) + listOfNotNull(servers?.let { serverRow(it) }) +
            addConsoleRow(Screen.Xbox(if (account.signedIn == true) XboxStep.Consoles else XboxStep.Notice(XboxWant.CONSOLE), back)) + accountRows()
    }
}

/** The screen has come in after so long. */
private const val ENTERED = 700L

/** What only an XBOX has: the size it is asked for, with what the plan gives of it in the cloud ([best]), and the one format it sends. */
@Composable
private fun streamRows(values: Map<String, *>, prefs: SharedPreferences, best: XboxPlanPicture?): List<SettingsItem> {
    val res = textResources()
    val caps = rememberCapabilities()
    val names = remember(res, caps, values) { sizeNames(res, caps, values) }
    val size = PsSettingsLogic.choiceIndex(XboxPrefs.SIZES, values[XboxPrefs.SIZE] as? String ?: XboxPrefs.AUTO)
    fun pick(index: Int) = XboxPrefs.setSize(prefs, XboxPrefs.SIZES[index])
    val help = res.getString(R.string.xbox_settings_resolution_help)
    val format = res.getString(R.string.xbox_settings_format_help)
    return listOf(
        settingsItem(res, XboxPrefs.SIZE, Symbols.RESOLUTION, res.getString(R.string.title_resolution_list), help,
            RowValue.Choice(names[size], { step -> pick(PsSettingsLogic.nextChoice(size, step, names.size)) }, options = names, selected = size, onPick = ::pick),
            detail = listOfNotNull(names[size], help, planHelp(best)?.let { res.getString(it, best?.lines ?: 0) }).joinToString("\n\n")),
        settingsItem(res, XBOX_FORMAT, Symbols.MONITOR, res.getString(R.string.xbox_settings_format), format, RowValue.Info("H.264 · SDR")), // l10n-ignore
    )
}

/** The sizes an XBOX is asked for; the one that is this screen's own says so, as in the PC's list. */
internal fun sizeNames(res: ShellText, caps: SettingsCapabilities?, values: Map<String, *>): List<String> = XboxPrefs.SIZES.map { size ->
    val plain = SettingChoice("${size}p", ScopeCopy.translate(XboxPrefs.SIZE, "list_resolution", size) as? String ?: "") // l10n-ignore
    if (size == XboxPrefs.AUTO) res.getString(R.string.xbox_settings_resolution_auto) else (caps?.named(res, listOf(plain), values)?.single() ?: plain).label
}

/** What the resolution's help says of the cloud; null in an app without it. */
@StringRes
internal fun planHelp(best: XboxPlanPicture?, cloud: Boolean = XBOX_CLOUD_SUPPORTED): Int? = when {
    !cloud -> null
    best == null -> R.string.xbox_settings_resolution_any_plan
    best.lines < XboxPlanPicture.MOST_LINES -> R.string.xbox_settings_resolution_plan
    else -> R.string.xbox_settings_resolution_best_plan
}

/** The account: the subscription and its hours while the app offers the cloud and the service gave them, who is signed in, and in or out. */
@Composable
private fun accountRows(): List<SettingsItem> {
    val res = textResources()
    val shell = LocalShell.current
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val player by source.player.collectAsStateWithLifecycle()
    fun row(key: String, icon: String, label: Int, help: Int, value: RowValue) = settingsItem(res, key, icon, res.getString(label), res.getString(help), value)
    if (account.signedIn != true) return listOf(row(XBOX_SIGN_IN, Symbols.ACCOUNT_CIRCLE, R.string.xbox_step_sign_in, R.string.xbox_start_setup_note,
        RowValue.Action { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CONSOLE), back = Screen.XboxSettings(XBOX_SIGN_IN))) }))
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val library = remember(source) { XboxWorld.library(context) }
    var deleted by remember { mutableIntStateOf(0) }
    val pictures by produceState(0L, library, deleted) { value = library?.picturesSize() ?: 0L }
    val shown = player
    val facts = XboxAccountFacts(shown, XBOX_CLOUD_SUPPORTED)
    val plan = if (facts.withoutPlan) res.getString(R.string.xbox_plan_none) else facts.plan
    val time = facts.playtime
    val left = time?.let { res.getString(R.string.xbox_settings_hours_value, xboxTime(it.left), it.total / 60) }
    return listOfNotNull(
        if (plan != null) row(XBOX_PLAN, Symbols.PLAN, R.string.xbox_settings_plan, R.string.xbox_settings_plan_help, RowValue.Info(plan)) else null,
        if (left != null) row(XBOX_HOURS, Symbols.TIMER, R.string.xbox_settings_hours, R.string.xbox_settings_hours_help, RowValue.Info(left, time.share)) else null,
        if (pictures > 0) res.getString(R.string.xbox_settings_covers_help, "${(pictures + MEGABYTE / 2).coerceAtLeast(MEGABYTE) / MEGABYTE} MB").let { help -> // l10n-ignore
            settingsItem(res, XBOX_PICTURES, Symbols.IMAGE, res.getString(R.string.xbox_settings_covers), help, RowValue.Action {
                scope.launch {
                    library?.deletePictures()
                    deleted++
                    shell.showToast(res.getString(R.string.xbox_settings_covers_deleted), Symbols.CHECK_CIRCLE)
                }
            })
        } else null,
        row(XBOX_WHO, Symbols.ACCOUNT_CIRCLE, R.string.xbox_settings_who, R.string.xbox_settings_who_help, RowValue.Info(shown?.gamertag ?: res.getString(R.string.xbox_account))),
        row(XBOX_SIGN_OUT, Symbols.LOGOUT, R.string.xbox_sign_out, R.string.xbox_settings_sign_out_help, RowValue.Action {
            signOutOfXbox(source, shell, res)
            shell.navigate(Screen.Start)
        }),
    )
}
