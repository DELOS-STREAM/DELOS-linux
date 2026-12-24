package com.limelight.shell.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.limelight.R
import com.limelight.shell.link.mbps
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px

/*
 * The pages of the PC screens and of the library states (docs/DUAL_SCREEN.md, "PC and library pages"): the focused PC with its facts and its touch buttons,
 * the pairing steps (the PIN in huge digits), the empty and loading library. Every page is immutable data plus owner-side callbacks; the buttons run the
 * same `DeviceActions` the controller's menus run.
 */

/** What the buttons of a PC's page run, owner side: the same `DeviceActions` methods as the controller's `startMenu` / `deviceMenu`, bound to this PC. */
@Immutable
internal class PcCallbacks(
    val connect: () -> Unit,
    val wake: () -> Unit,
    val rescan: () -> Unit,
    val rename: () -> Unit,
    val setDefault: () -> Unit,
    val clearDefault: () -> Unit,
)

/** The short name of a PC whose own name is too long: "PC · 7C2A". */
@Composable
private fun pcAlias(uuid: String): String = CompanionFit.alias(stringResource(R.string.pc_alias_prefix), uuid)

@Composable
private fun yesNo(on: Boolean): String = stringResource(if (on) R.string.debug_yes else R.string.debug_no)

/** The page of one PC: its name and status, then what the app knows of it, or for one that does not answer what can be done, and the buttons for its status. */
internal data class PcPage(val data: PcCardData, val context: PcContext, val calls: PcCallbacks) : CompanionPage {
    override val key: String get() = "pc/${data.uuid}"

    @Composable
    override fun Content() = CompanionFullPage {
        DeviceHead(Symbols.DESKTOP_WINDOWS, data.name, pcAlias(data.uuid), status(), data.online)
        when {
            data.online -> PcCard.facts(data).let { kinds -> CompanionFacts(kinds.map { fact(it) }, Modifier.weight(1f), factColumns(kinds.size)) }
            data.canWake -> MessageBox(stringResource(R.string.companion_shell_asleep_title), stringResource(R.string.companion_shell_asleep_text), Symbols.DARK_MODE)
            else -> MessageBox(stringResource(R.string.companion_shell_offline_title), stringResource(R.string.pc_no_mac_note), Symbols.WIFI_OFF, short = stringResource(R.string.pc_no_mac_short))
        }
        val kinds = PcCard.actions(data, context)
        CompanionActions(kinds.mapIndexed { i, kind -> action(kind, first = i == 0).copy(weight = if (i == 0 && kinds.size == 2) 1.6f else 1f) })
    }

    @Composable
    private fun status(): String = when (data.status) {
        PcStatus.ONLINE -> stringResource(R.string.devices_status_online).let { if (data.connected) stringResource(R.string.pc_name_status, it, stringResource(R.string.devices_status_connected)) else it }
        PcStatus.ASLEEP -> stringResource(R.string.devices_status_asleep_wakes)
        PcStatus.OFFLINE -> stringResource(R.string.devices_status_offline)
    }

    @Composable
    private fun fact(kind: PcFactKind): CompanionFact = when (kind) {
        PcFactKind.SESSION -> CompanionFact(
            stringResource(R.string.companion_game_running),
            data.runningGame?.let { shortValue(it, stringResource(R.string.pc_session_busy)) } ?: stringResource(if (data.busy) R.string.pc_session_busy else R.string.pc_session_idle),
        )
        PcFactKind.HOST -> CompanionFact(stringResource(R.string.pc_fact_host), data.software?.let { stringResource(softwareName(it)) }.orEmpty())
        PcFactKind.LIBRARY -> (data.apps ?: 0).let { CompanionFact(stringResource(R.string.pc_fact_library), pluralStringResource(R.plurals.pc_apps, it, it)) }
        PcFactKind.LINK -> CompanionFact(stringResource(R.string.companion_shell_link_test), mbps(data.linkKbps ?: 0))
        PcFactKind.DEFAULT -> CompanionFact(stringResource(R.string.pc_flags_default), yesNo(data.isDefault == true))
        PcFactKind.WAKE -> CompanionFact(stringResource(R.string.pc_fact_wake), yesNo(data.canWake))
        PcFactKind.HOST_NAME -> CompanionFact(stringResource(R.string.pc_fact_host_name), data.serverName)
    }

    @Composable
    private fun action(kind: PcActionKind, first: Boolean): CompanionAction {
        val (label, icon, run) = when (kind) {
            PcActionKind.LIBRARY -> Triple(R.string.pc_action_library, Symbols.LIBRARY, calls.connect)
            PcActionKind.WAKE -> Triple(R.string.pc_action_wake, Symbols.WAKE, calls.wake)
            PcActionKind.SEARCH -> Triple(R.string.pc_action_search, Symbols.SEARCH, calls.rescan)
            PcActionKind.RENAME -> Triple(R.string.devices_menu_rename, Symbols.EDIT, calls.rename)
            PcActionKind.DEFAULT_ON -> Triple(R.string.pc_action_default_on, Symbols.STAR, calls.setDefault)
            PcActionKind.DEFAULT_OFF -> Triple(R.string.pc_action_default_off, Symbols.STAR, calls.clearDefault)
        }
        return CompanionAction(stringResource(label), icon, run, primary = first)
    }
}

/** [value] of a fact when it takes at most two lines of one of three columns, else [short] (a name is never cut in the middle). */
@Composable
internal fun shortValue(value: String, short: String): String {
    val width = (pageWidth() - 2 * CompanionCanvas.GAP) / 3f - 2 * 32
    return if (rememberTextFit().at(38, weight = FontWeight.SemiBold).lines(value, width) <= 2) value else short
}

private fun softwareName(software: HostSoftware): Int = when (software) {
    HostSoftware.VIBEPOLLO -> R.string.pc_host_vibepollo
    HostSoftware.GEFORCE -> R.string.pc_host_geforce
    HostSoftware.SUNSHINE -> R.string.pc_host_sunshine
}

/** The host that was found on the Pair a PC screen and is not paired: how pairing goes and the two ways to pair. */
internal data class PairHostPage(val uuid: String, val name: String, val online: Boolean, val onPin: () -> Unit, val onCode: () -> Unit) : CompanionPage {
    override val key: String get() = "pair/host/$uuid"

    @Composable
    override fun Content() = CompanionFullPage {
        DeviceHead(Symbols.DESKTOP_WINDOWS, name, pcAlias(uuid), stringResource(if (online) R.string.pairing_pc_ready else R.string.pairing_pc_offline), online)
        MessageBox(stringResource(R.string.pairing_pc_title), stringResource(if (online) R.string.companion_shell_pair_text else R.string.pair_host_offline), Symbols.KEY)
        CompanionActions(
            listOf(
                CompanionAction(stringResource(R.string.pairing_pc_with_pin), Symbols.DIALPAD, onPin, primary = true, weight = 1.4f),
                CompanionAction(stringResource(R.string.pair_action_code), Symbols.PASSWORD, onCode),
            ),
        )
    }
}

/** What the "Enter address" and "Search again" circles of the Pair a PC screen do, for the companion's explanation page. */
internal enum class PairInfo { ADDRESS, SEARCH }

/** The explanation of one of those circles, with a button that does what A does on it ([onAction]). */
internal data class PairInfoPage(val info: PairInfo, val onAction: () -> Unit) : CompanionPage {
    override val key: String get() = "pair/info/$info"

    @Composable
    override fun Content() = CompanionFullPage {
        val address = info == PairInfo.ADDRESS
        val title = stringResource(if (address) R.string.pairing_pc_address else R.string.pairing_pc_search_again)
        MessageBox(
            title, stringResource(if (address) R.string.pair_address_note else R.string.pair_search_note), if (address) Symbols.ADD_ADDRESS else Symbols.SEARCH,
            short = if (address) stringResource(R.string.pair_address_short) else "",
        )
        CompanionActions(listOf(CompanionAction(title, if (address) Symbols.EDIT else Symbols.REFRESH, onAction, primary = true)))
    }
}

/**
 * The PIN of a pairing in digits readable across a desk, with where to type them; Cancel runs the screen's own cancel. The PIN is what the screen itself
 * shows; it is on the page only while the pairing screen is, and no passphrase ever is.
 */
internal data class PinPage(val uuid: String, val pcName: String, val pin: String, val onCancel: () -> Unit) : CompanionPage {
    override val key: String get() = "pair/pin/$uuid"

    @Composable
    override fun Content() = CompanionFullPage {
        MessageBox(
            stringResource(R.string.pairing_pin_title, pcName), stringResource(R.string.pairing_pin_note), short = stringResource(R.string.pair_pin_short),
            shortTitle = stringResource(R.string.pairing_pin_title, pcAlias(uuid)), extraHeight = DIGIT_HEIGHT.toFloat(),
        ) { PinDigits(pin) }
        CompanionActions(listOf(CompanionAction(stringResource(R.string.pair_cancel_action), Symbols.CLOSE, onCancel)))
    }
}

private const val DIGIT_HEIGHT = 300

/** The digits of a PIN (`.pin b`), each on a tile of its own. */
@Composable
private fun PinDigits(pin: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(26.px)) {
        pin.forEach { digit ->
            CompanionBox(Modifier.size(230.px, DIGIT_HEIGHT.px), fill = LocalCompanionFills.current.tile) {
                CompanionText(digit.toString(), 190, Modifier.align(Alignment.Center), lineHeight = 1f, display = true)
            }
        }
    }
}

/** A pairing with a one-time code: the code was typed on the main display, the PC's answer is awaited. Neither it nor the passphrase is shown. */
internal data class CodePage(val uuid: String, val pcName: String, val onCancel: () -> Unit) : CompanionPage {
    override val key: String get() = "pair/code/$uuid"

    @Composable
    override fun Content() = CompanionFullPage {
        MessageBox(
            stringResource(R.string.pairing_code_title, pcName), stringResource(R.string.pairing_code_note), Symbols.PASSWORD,
            shortTitle = stringResource(R.string.pairing_code_title, pcAlias(uuid)),
        )
        CompanionActions(listOf(CompanionAction(stringResource(R.string.pair_cancel_action), Symbols.CLOSE, onCancel)))
    }
}

/** The PC accepted the pairing: what the PIN screen shows for the moment before it moves on, and the two ways on (the screen's own: open the library, back). */
internal data class PairResultPage(val uuid: String, val pcName: String, val onOpen: () -> Unit, val onBack: () -> Unit) : CompanionPage {
    override val key: String get() = "pair/result/$uuid"

    @Composable
    override fun Content() = CompanionFullPage {
        DeviceHead(Symbols.DESKTOP_WINDOWS, pcName, pcAlias(uuid), stringResource(R.string.devices_status_online), true)
        MessageBox(stringResource(R.string.pair_result_eyebrow), stringResource(R.string.pair_result_text), Symbols.CHECK_CIRCLE)
        CompanionActions(
            listOf(
                CompanionAction(stringResource(R.string.pair_open_library), Symbols.LIBRARY, onOpen, primary = true, weight = 1.4f),
                CompanionAction(stringResource(R.string.pair_back_hosts), Symbols.DESKTOP_WINDOWS, onBack),
            ),
        )
    }
}

/** The library states that have no game to focus and no page of a PC: nothing to read from the host yet, no PC at all, or an empty library. */
internal enum class LibraryNotice { EMPTY, LOADING, NO_PC }

/** [onReconnect] and [onDetails] (the empty library), [onDetails] is the way back to the PCs for the others. */
internal data class LibraryNoticePage(val notice: LibraryNotice, val onReconnect: () -> Unit, val onDetails: () -> Unit) : CompanionPage {
    override val key: String get() = "library/$notice"

    @Composable
    override fun Content() = CompanionFullPage {
        when (notice) {
            LibraryNotice.EMPTY -> MessageBox(stringResource(R.string.pc_empty_title), stringResource(R.string.pc_empty_text), Symbols.LIBRARY, short = stringResource(R.string.pc_empty_short))
            LibraryNotice.LOADING -> MessageBox(stringResource(R.string.pc_loading_title), stringResource(R.string.pc_loading_text), Symbols.HOURGLASS_TOP)
            LibraryNotice.NO_PC -> MessageBox(stringResource(R.string.pc_nopc_title), stringResource(R.string.pc_nopc_text), Symbols.DEVICES)
        }
        CompanionActions(
            if (notice == LibraryNotice.EMPTY) listOf(
                CompanionAction(stringResource(R.string.pc_action_reconnect), Symbols.REFRESH, onReconnect, primary = true, weight = 1.4f),
                CompanionAction(stringResource(R.string.pc_action_details), Symbols.DESKTOP_WINDOWS, onDetails),
            )
            else listOf(CompanionAction(stringResource(R.string.pc_action_back_pcs), Symbols.DESKTOP_WINDOWS, onDetails, primary = notice == LibraryNotice.NO_PC)),
        )
    }
}
