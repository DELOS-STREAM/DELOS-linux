package com.limelight.shell.companion

import com.limelight.shell.side.PlatformSide
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.ps.PsHost
import com.limelight.ps.PsInternetPlay
import com.limelight.ps.PsPrefs
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ps.PsConsole
import com.limelight.shell.ps.PsPairStep
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources

/*
 * The pages of the PlayStation side (docs/DUAL_SCREEN.md, "Console pages"): the focused console on the start screen and the steps of adding one. All of them
 * wear the PlayStation look. The screens publish them from their own state; the buttons run what the same buttons of the main screen run.
 */

/** The name of a console's model: a product name, not translated. */
internal fun consoleModel(ps5: Boolean): String = if (ps5) "PlayStation 5" else "PlayStation 4" // l10n-ignore

/** What the page of a paired console says: its name and what its streams are set to. Whether it is on is not known until it is asked, so nothing is claimed. */
@Immutable
internal data class ConsoleCardData(
    val id: String, val name: String, val ps5: Boolean, val resolution: String, val fps: String, val codec: String, val hdr: Boolean,
    /** Internet play is on; null where the platform or the console has none. */
    val internet: Boolean?,
)

internal object ConsoleCard {
    /** The page of the console from its model's stream settings ([prefs], [PsPrefs.prefs]). */
    fun of(id: String, name: String, ps5: Boolean, prefs: SharedPreferences, internet: Boolean?): ConsoleCardData = ConsoleCardData(
        id, name, ps5,
        resolution = prefs.getString("list_resolution", null)?.substringAfter('x')?.let { "${it}p" }.orEmpty(),
        fps = prefs.getString("list_fps", null)?.let { "$it FPS" }.orEmpty(), // l10n-ignore
        codec = if (ps5 && prefs.getString("video_format", null) != "neverh265") "HEVC" else "H.264",
        hdr = ps5 && prefs.getBoolean("checkbox_enable_hdr", false),
        internet = internet.takeIf { ps5 },
    )
}

/** What the buttons of a console's page run, owner side: the start screen's own actions for this console. */
@Immutable
internal class ConsoleCallbacks(val play: () -> Unit, val settings: () -> Unit, val rename: () -> Unit)

/** A paired console focused on the start screen. */
internal data class ConsolePage(val data: ConsoleCardData, val calls: ConsoleCallbacks) : CompanionPage {
    override val key: String get() = "console/${data.id}"
    override val side: PlatformSide get() = PlatformSide.PLAYSTATION

    @Composable
    override fun Content() = CompanionFullPage {
        val model = consoleModel(data.ps5)
        DeviceHead(consoleIcon(data.ps5), data.name, model, stringResource(R.string.ps_console_meta, if (data.ps5) "PS5" else "PS4"), online = null) // l10n-ignore
        val facts = listOfNotNull(
            CompanionFact(stringResource(R.string.companion_shell_fact_model), model),
            data.resolution.takeIf { it.isNotEmpty() }?.let { CompanionFact(stringResource(R.string.stats_overlay_resolution), it) },
            data.fps.takeIf { it.isNotEmpty() }?.let { CompanionFact(stringResource(R.string.device_benchmark_frame_rate), it) },
            CompanionFact(stringResource(R.string.stats_overlay_codec), data.codec),
            if (data.ps5) CompanionFact(stringResource(R.string.device_benchmark_hdr_short), onOff(data.hdr)) else null,
            data.internet?.let { CompanionFact(stringResource(R.string.ps_settings_section_internet), onOff(it)) },
        )
        CompanionFacts(facts, Modifier.weight(1f), factColumns(facts.size))
        CompanionActions(listOf(
            CompanionAction(stringResource(R.string.ps_play_now), Symbols.PLAY_ARROW, calls.play, primary = true),
            CompanionAction(stringResource(R.string.companion_screen_settings), Symbols.SETTINGS, calls.settings),
            CompanionAction(stringResource(R.string.devices_menu_rename), Symbols.EDIT, calls.rename),
        ))
    }

    @Composable
    private fun onOff(on: Boolean): String = stringResource(if (on) R.string.common_on else R.string.common_off)
}

private fun consoleIcon(ps5: Boolean): String = if (ps5) Symbols.CONSOLE_PS5 else Symbols.CONSOLE_PS4

/** One step of adding a console: what to do in one title and one or two sentences, the step's own buttons, and the [host] it is about once one is chosen. */
internal data class ConsoleStepPage(val step: String, val icon: String, val title: String, val text: String, val actions: List<CompanionAction>, val host: PsHost? = null) : CompanionPage {
    override val key: String get() = "console/step/$step"
    override val side: PlatformSide get() = PlatformSide.PLAYSTATION

    @Composable
    override fun Content() = CompanionFullPage {
        if (host != null) DeviceHead(
            consoleIcon(host.ps5), host.name ?: consoleModel(host.ps5), consoleModel(host.ps5), stringResource(if (host.awake) R.string.ps_find_on else R.string.ps_find_rest), host.awake,
        )
        MessageBox(title, text, icon)
        if (actions.isNotEmpty()) CompanionActions(actions)
    }
}

/**
 * The start screen's PlayStation side: the focused [console], or adding one while the focus is on "Add console" ([adding]); nothing while it is on the
 * settings (the clock shows then).
 */
@Composable
internal fun PublishCompanionConsole(console: PsConsole?, adding: Boolean, internetPlay: PsInternetPlay?, onPlay: (PsConsole) -> Unit, onRename: (PsConsole) -> Unit) {
    val shell = LocalShell.current
    val res = textResources()
    val app = LocalContext.current
    val play by rememberUpdatedState(onPlay)
    val rename by rememberUpdatedState(onRename)
    val internet = internetPlay?.let { remember(it) { it.on(app) }.collectAsStateWithLifecycle().value }
    val page = remember(console, adding, internet, res, shell) {
        when {
            console != null -> {
                val ps5 = console.console.target.ps5
                ConsolePage(
                    ConsoleCard.of(console.id, console.name, ps5, PsPrefs.prefs(app, ps5), internet),
                    ConsoleCallbacks(play = { play(console) }, settings = { shell.navigate(Screen.PsSettings(ps5)) }, rename = { rename(console) }),
                )
            }
            adding -> ConsoleStepPage(
                "add", Symbols.CONSOLE_PS5, res.getString(R.string.ps_pair_new), res.getString(R.string.ps_start_pair_note),
                listOf(CompanionAction(res.getString(R.string.ps_step_find), Symbols.SEARCH, { shell.navigate(Screen.PairPs(PsPairStep.Find, back = Screen.Start)) }, primary = true)),
            )
            else -> null
        }
    }
    PublishCompanionPage(page)
}

/** Finding a console: the search, what to do when none answered, or the [focused] one of the [hosts] that did (null [hosts]: still searching). */
@Composable
internal fun PublishCompanionConsoleFind(hosts: List<PsHost>?, focused: PsHost?, onPick: (PsHost) -> Unit, onSearch: () -> Unit) {
    val res = textResources()
    val pick by rememberUpdatedState(onPick)
    val search by rememberUpdatedState(onSearch)
    val page = remember(hosts, focused, res) {
        val host = focused?.takeIf { hosts.orEmpty().contains(it) }
        val again = listOf(CompanionAction(res.getString(R.string.ps_search_again), Symbols.REFRESH, { search() }, primary = true))
        when {
            hosts == null -> ConsoleStepPage("find", Symbols.SEARCH, res.getString(R.string.ps_find_title), res.getString(R.string.ps_find_searching), emptyList())
            host != null -> ConsoleStepPage(
                "host/${host.hostId ?: host.address.hostAddress}", Symbols.KEY, res.getString(R.string.companion_shell_pair_console_title), res.getString(R.string.companion_shell_pair_console_text),
                listOf(CompanionAction(res.getString(R.string.pairing_otp_action), Symbols.KEY, { pick(host) }, primary = true)), host,
            )
            hosts.isEmpty() -> ConsoleStepPage("find", Symbols.SEARCH, res.getString(R.string.ps_find_title), res.getString(R.string.ps_find_none), again)
            else -> ConsoleStepPage("find", Symbols.SEARCH, res.getString(R.string.ps_search_again), res.getString(R.string.ps_find_searching), again)
        }
    }
    PublishCompanionPage(page)
}

/** The PSN sign-in: why it is needed ([note], or the [error] of the last try) and its buttons; [onKeep]: go on with the account of an earlier one. */
@Composable
internal fun PublishCompanionConsoleSignIn(note: String, error: String?, onSignIn: () -> Unit, onKeep: (() -> Unit)?) {
    val res = textResources()
    val signIn by rememberUpdatedState(onSignIn)
    val keep by rememberUpdatedState(onKeep)
    val canKeep = onKeep != null
    val page = remember(note, error, canKeep, res) {
        ConsoleStepPage(
            "sign_in", if (error == null) Symbols.ACCOUNT_CIRCLE else Symbols.ERROR, res.getString(R.string.ps_sign_in_title), error ?: note,
            listOfNotNull(
                if (canKeep) CompanionAction(res.getString(R.string.ps_sign_in_keep), Symbols.CHECK, { keep?.invoke() }, primary = true) else null,
                CompanionAction(res.getString(R.string.ps_sign_in_button), Symbols.PLAYSTATION_MARK, { signIn() }, primary = !canKeep),
            ),
        )
    }
    PublishCompanionPage(page)
}

/** Typing the console's code: where to find it, that it pairs ([busy]) or why it did not ([error]). The digits stay on the main display. */
@Composable
internal fun PublishCompanionConsoleCode(busy: Boolean, error: String?) {
    val shell = LocalShell.current
    val res = textResources()
    val page = remember(busy, error, res, shell) {
        ConsoleStepPage(
            "code", if (error == null) Symbols.KEY else Symbols.ERROR, res.getString(R.string.companion_shell_code_title),
            if (busy) res.getString(R.string.ps_pin_pairing) else error ?: res.getString(R.string.companion_shell_code_text),
            listOf(CompanionAction(res.getString(R.string.common_cancel), Symbols.CLOSE, { shell.back() }, enabled = !busy)),
        )
    }
    PublishCompanionPage(page)
}

/** The console is paired: play now or go back to the start screen. */
@Composable
internal fun PublishCompanionConsoleDone(name: String, onPlay: () -> Unit, onStart: () -> Unit) {
    val res = textResources()
    val play by rememberUpdatedState(onPlay)
    val start by rememberUpdatedState(onStart)
    val page = remember(name, res) {
        ConsoleStepPage(
            "done", Symbols.CHECK_CIRCLE, res.getString(R.string.ps_paired_title, name), res.getString(R.string.ps_paired_note),
            listOf(
                CompanionAction(res.getString(R.string.ps_play_now), Symbols.PLAY_ARROW, { play() }, primary = true, weight = 1.6f),
                CompanionAction(res.getString(R.string.ps_back_to_start), Symbols.CHEVRON_LEFT, { start() }),
            ),
        )
    }
    PublishCompanionPage(page)
}
