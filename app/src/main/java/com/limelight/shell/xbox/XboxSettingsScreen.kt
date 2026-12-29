package com.limelight.shell.xbox

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.limelight.R
import com.limelight.binding.video.AmbientSettings
import com.limelight.ps.PsPrefs
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ps.ConsoleBitrate
import com.limelight.shell.ps.ConsoleSettingsKind
import com.limelight.shell.ps.EDGE_BLUR_KEY
import com.limelight.shell.ps.PsSettingsLogic
import com.limelight.shell.ps.PsSettingsTab
import com.limelight.shell.ps.consoleRows
import com.limelight.shell.ps.edgeBlurRow
import com.limelight.shell.screens.AmbientPreview
import com.limelight.shell.screens.ConsoleRow
import com.limelight.shell.screens.ConsoleSection
import com.limelight.shell.screens.ConsoleSettings
import com.limelight.shell.screens.ConsoleTab
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.SettingsCapabilities
import com.limelight.shell.settings.StreamSettingsStore
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.textResources
import com.limelight.xbox.XboxPlanPicture
import com.limelight.xbox.XboxPrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The account's rows: no settings of the file. */
private const val PLAN = "xbox_plan"
private const val HOURS = "xbox_hours"
private const val PICTURES = "xbox_pictures"
private const val MEGABYTE = 1_000_000L
private const val WHO = "xbox_who"
private const val SIGN_IN = "xbox_sign_in"
private const val SIGN_OUT = "xbox_sign_out"
private const val FORMAT = "xbox_format"

/**
 * The tabs of the XBOX settings, nearly the PlayStation's (owner, 2026-12-28): a tab [like] one of those has its rows ([consoleRows]), without
 * what an XBOX cannot do ([XboxSettingsTab.KIND]) and with the console's own `xbox_` rows. The values are the console's own ([XboxPrefs]).
 */
internal enum class XboxSettingsTab(@StringRes override val label: Int, override val icon: String, val like: PsSettingsTab?, own: List<ConsoleSection>? = null) : ConsoleTab {
    STREAM(R.string.settings_tab_stream, Symbols.CAST, PsSettingsTab.STREAM, listOf(
        ConsoleSection(R.string.settings_section_video, listOf(XboxPrefs.SIZE, XboxPrefs.FPS, XboxPrefs.BITRATE, PsPrefs.AUTO_BITRATE, FORMAT,
            PsPrefs.METERED_BITRATE, PsPrefs.METERED_AUTO_BITRATE)),
        ConsoleSection(R.string.settings_section_timing, listOf(XboxPrefs.FRAME_PACING)),
    )),
    PICTURE(R.string.ps_settings_tab_picture, Symbols.MONITOR, PsSettingsTab.PICTURE),
    NETWORK(R.string.ps_settings_tab_network, Symbols.NETWORK_CHECK, PsSettingsTab.NETWORK, listOf(ConsoleSection(R.string.xbox_side_cloud, listOf(SERVER))) +
        PsSettingsTab.NETWORK.sections.map { it.copy(keys = it.keys.filter { key -> key !in LEFT_OUT }) }.filter { it.keys.isNotEmpty() }),
    CONTROLS(R.string.settings_tab_controls, Symbols.SPORTS_ESPORTS, PsSettingsTab.CONTROLLER),
    AUDIO(R.string.settings_tab_audio, Symbols.GRAPHIC_EQ, PsSettingsTab.AUDIO),
    APPEARANCE(R.string.settings_tab_appearance, Symbols.APPEARANCE, PsSettingsTab.APPEARANCE),
    ACCOUNT(R.string.xbox_settings_tab_account, Symbols.ACCOUNT_CIRCLE, null, listOf(
        ConsoleSection(R.string.xbox_game_pass, listOf(PLAN, HOURS, PICTURES)),
        ConsoleSection(R.string.xbox_account, listOf(WHO, SIGN_IN, SIGN_OUT)),
    ));

    override val sections: List<ConsoleSection> = own ?: like!!.sections
        .map { it.copy(keys = it.keys.filter { key -> key !in LEFT_OUT }) }.filter { it.keys.isNotEmpty() }
    override val saves: Boolean get() = this != ACCOUNT

    companion object {
        /** An XBOX: 30 or 60 pictures of H.264 without HDR, whose bitrate ends where its quality tier does. */
        val KIND get() = kind(null)

        /** With what the signed-in plan gives in the cloud ([best]) in the bitrate's help; null: a sentence for every plan. */
        fun kind(best: XboxPlanPicture?, cloud: Boolean = XBOX_CLOUD_SUPPORTED) = ConsoleSettingsKind(
            hidden = LEFT_OUT, codecs = setOf(com.limelight.shell.settings.VideoCodec.H264),
            allowed = mapOf(XboxPrefs.FPS to setOf("30", "60"), XboxPrefs.FRAME_PACING to XboxPrefs.PACING_MODES),
            help = mapOf(XboxPrefs.FPS to R.string.ps_help_list_fps, XboxPrefs.BITRATE to R.string.xbox_settings_bitrate_help,
                XboxPrefs.FRAME_PACING to R.string.ps_help_frame_pacing) + PsSettingsLogic.upscalerHelp,
            texts = mapOf(PsPrefs.METERED_BITRATE to R.string.xbox_settings_metered_bitrate_help, PsPrefs.GYRO_AIM to R.string.xbox_settings_gyro_aim_help),
            bitrate = ConsoleBitrate({ XboxPrefs.MAX_BITRATE_KBPS }, XboxPrefs::sureKbps, XboxPrefs::reportedKbps,
                if (!cloud) null else if (best == null) R.string.xbox_settings_bitrate_note else R.string.xbox_settings_bitrate_plan, best?.megabits ?: 0),
            gyroAimHeld = R.string.xbox_settings_gyro_aim_lt, internetPlay = false,
            settings = { tab, row -> Screen.XboxSettings(entries.firstOrNull { it.like?.name == tab }?.name, row) },
        )

        /** The tabs with a row this device shows. */
        fun visible(hidden: Set<String>): List<XboxSettingsTab> = entries.filter { tab ->
            tab.sections.any { section -> section.keys.any { it.startsWith("ps_") || it.startsWith("xbox_") || it !in hidden } }
        }
    }
}

/**
 * The PlayStation's rows an XBOX does not have: its picture has one format (the FORMAT row says which), its size row is its own, the bitrate
 * has no lock (nothing comes above the slider's end), a DualSense's motors and touchpad have nothing to play on it, and internet play is PSN's. The microphone waits for the
 * second offer the service wants for it.
 */
private val LEFT_OUT = setOf(XboxPrefs.RESOLUTION, "video_format", "checkbox_enable_hdr", PsPrefs.UNLOCK_BITRATE, PsPrefs.DUALSENSE_USB,
    PsPrefs.TOUCHSCREEN_TOUCHPAD, PsPrefs.MICROPHONE, "ps_internet_play", PsPrefs.INTERNET_HANDOVER, "ps_psn_sign_out")

/** The XBOX settings on the console settings' screen ([ConsoleSettings]): the stream's rows and the account. */
@Composable
internal fun XboxSettingsScreen(
    profiles: ProfileStore, appearance: Appearance, updateAppearance: ((Appearance) -> Appearance) -> Unit,
    startTab: String? = null, startRow: String? = null, search: Boolean = false,
) {
    LaunchedEffect(Unit) { ShellSide.set(PlatformSide.XBOX) }
    val context = LocalContext.current
    val res = textResources()
    profiles.catalog.refresh(res)
    val prefs = remember { XboxPrefs.prefs(context) }
    val stream = remember(prefs) { StreamSettingsStore(profiles.catalog) { prefs } }
    // The rumble's strength is the profile's one value, as on the PC and PlayStation sides
    val controller = remember { StreamSettingsStore(profiles.catalog) { ProfileStore.currentSettings(context) } }
    DisposableEffect(stream, controller) { onDispose { stream.close(); controller.close() } }
    val own by stream.values.collectAsStateWithLifecycle()
    val shared by controller.values.collectAsStateWithLifecycle()
    val values = own + (RUMBLE_INTENSITY to (shared[RUMBLE_INTENSITY] ?: 100))
    val activity = LocalActivity.current
    var caps by remember(activity) { mutableStateOf(SettingsCapabilities.last) }
    LaunchedEffect(activity) { if (activity != null) caps = withContext(Dispatchers.Default) { SettingsCapabilities.read(activity) } }
    val tv = remember(context) { isTvDevice(context) }
    val tabs = remember(caps, tv) { XboxSettingsTab.visible(caps?.hidden.orEmpty() + if (tv) setOf(EDGE_BLUR_KEY) else emptySet()) }
    val player by rememberXbox().player.collectAsStateWithLifecycle()
    val best = XboxPlanPicture.of(player?.plan)
    val kind = remember(best) { XboxSettingsTab.kind(best) }
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val servers = remember(source, account.signedIn, XboxWorld.previewServers) { if (account.signedIn == true) XboxWorld.servers(context) else null }
    if (servers != null && !search) {
        val shell = LocalShell.current
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        // Whatever the tab: the list then mostly opens with its numbers. Not while the screen comes in, and never beside a stream or its start
        if (shell.launch == null) LaunchedEffect(servers, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                delay(ENTERED)
                servers.measure()
            }
        }
        DisposableEffect(servers) { onDispose { servers.leave() } }
    }
    ConsoleSettings(
        tabs, startTab, startRow, ready = caps != null, side = PlatformSide.XBOX, note = stringResource(R.string.xbox_settings_note),
        rowsOf = { tab ->
            val rows = when (tab.like) {
                null -> accountRows()
                PsSettingsTab.STREAM -> streamRows(values, prefs, best) + consoleRows(tab.like, kind, profiles.catalog, stream, controller, values, caps, prefs)
                PsSettingsTab.NETWORK -> listOfNotNull(servers?.let { serverRow(it) }) + consoleRows(tab.like, kind, profiles.catalog, stream, controller, values, caps, prefs)
                PsSettingsTab.APPEARANCE -> consoleRows(tab.like, kind, profiles.catalog, stream, controller, values, caps, prefs) +
                    if (tv) emptyList() else listOf(edgeBlurRow(res, appearance, updateAppearance))
                else -> consoleRows(tab.like, kind, profiles.catalog, stream, controller, values, caps, prefs)
            }
            tab.sections.flatMap { it.keys }.mapNotNull { key -> rows.firstOrNull { it.key == key } }
        },
        search = search, terms = { key -> profiles.catalog.all.firstOrNull { it.key == key }?.let { PsSettingsLogic.searchTerms(res, it, kind.allowed) } },
        open = { tab, row -> Screen.XboxSettings(tab, row) }, openSearch = { tab, row -> Screen.XboxSettingsSearch(tab, row) },
        extra = { row -> if (row?.key in AmbientSettings.KEYS) AmbientPreview(AmbientSettings.read(values), appearance.reducedMotion) },
    )
}

/** The screen has come in after so long. */
private const val ENTERED = 700L

private const val RUMBLE_INTENSITY = "controller_rumble_intensity"

/** What only an XBOX has: the size it is asked for, with what the plan gives of it in the cloud ([best]), and the one format it sends. */
@Composable
private fun streamRows(values: Map<String, *>, prefs: SharedPreferences, best: XboxPlanPicture?): List<ConsoleRow> {
    val res = textResources()
    val names = XboxPrefs.SIZES.map { if (it == XboxPrefs.AUTO) res.getString(R.string.xbox_settings_resolution_auto) else "${it}p" } // l10n-ignore
    val size = PsSettingsLogic.choiceIndex(XboxPrefs.SIZES, values[XboxPrefs.SIZE] as? String ?: XboxPrefs.AUTO)
    fun pick(index: Int) = XboxPrefs.setSize(prefs, XboxPrefs.SIZES[index])
    val help = res.getString(R.string.xbox_settings_resolution_help)
    val format = res.getString(R.string.xbox_settings_format_help)
    return listOf(
        ConsoleRow(XboxPrefs.SIZE, Symbols.RESOLUTION, res.getString(R.string.title_resolution_list), help, listOfNotNull(names[size], help, planHelp(best)?.let { res.getString(it, best?.lines ?: 0) }).joinToString("\n\n"),
            RowValue.Choice(names[size], { step -> pick(PsSettingsLogic.nextChoice(size, step, names.size)) }, options = names, selected = size, onPick = ::pick)),
        ConsoleRow(FORMAT, Symbols.MONITOR, res.getString(R.string.xbox_settings_format), format, format, RowValue.Info("H.264 · SDR")), // l10n-ignore
    )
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
private fun accountRows(): List<ConsoleRow> {
    val res = textResources()
    val shell = LocalShell.current
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val player by source.player.collectAsStateWithLifecycle()
    fun row(key: String, icon: String, label: Int, help: Int, value: RowValue) = res.getString(help).let { ConsoleRow(key, icon, res.getString(label), it, it, value) }
    if (account.signedIn != true) return listOf(row(SIGN_IN, Symbols.ACCOUNT_CIRCLE, R.string.xbox_step_sign_in, R.string.xbox_start_setup_note,
        RowValue.Action { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CONSOLE), back = Screen.XboxSettings(XboxSettingsTab.ACCOUNT.name, SIGN_IN))) }))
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
        if (plan != null) row(PLAN, Symbols.PLAN, R.string.xbox_settings_plan, R.string.xbox_settings_plan_help, RowValue.Info(plan)) else null,
        if (left != null) row(HOURS, Symbols.TIMER, R.string.xbox_settings_hours, R.string.xbox_settings_hours_help, RowValue.Info(left, time.share)) else null,
        if (pictures > 0) res.getString(R.string.xbox_settings_covers_help, "${(pictures + MEGABYTE / 2).coerceAtLeast(MEGABYTE) / MEGABYTE} MB").let { help -> // l10n-ignore
            ConsoleRow(PICTURES, Symbols.IMAGE, res.getString(R.string.xbox_settings_covers), help, help, RowValue.Action {
                scope.launch {
                    library?.deletePictures()
                    deleted++
                    shell.showToast(res.getString(R.string.xbox_settings_covers_deleted), Symbols.CHECK_CIRCLE)
                }
            })
        } else null,
        row(WHO, Symbols.ACCOUNT_CIRCLE, R.string.xbox_settings_who, R.string.xbox_settings_who_help, RowValue.Info(shown?.gamertag ?: res.getString(R.string.xbox_account))),
        row(SIGN_OUT, Symbols.LOGOUT, R.string.xbox_sign_out, R.string.xbox_settings_sign_out_help, RowValue.Action {
            signOutOfXbox(source, shell, res)
            shell.navigate(Screen.Start)
        }),
    )
}
