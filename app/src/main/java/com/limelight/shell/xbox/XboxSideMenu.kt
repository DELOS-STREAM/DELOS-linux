package com.limelight.shell.xbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.data.PlaytimeFormat
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.SideAside
import com.limelight.shell.screens.SideLead
import com.limelight.shell.screens.SideLine
import com.limelight.shell.screens.SideMenuHeader
import com.limelight.shell.screens.SidePcState
import com.limelight.shell.screens.SideStats
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.*

/** Whether the side menu is the XBOX side's: over the start screen while that side shows. */
internal fun xboxSideMenu(shell: ShellState): Boolean = XBOX_SUPPORTED && shell.screen == Screen.Start && ShellSide.preview == PlatformSide.XBOX

/** "11 h 20 min" as its numbers, each with its unit. */
internal fun amountsOf(time: String): List<PlaytimeFormat.Parts> = AMOUNT.findAll(time).map { PlaytimeFormat.Parts(it.groupValues[1], it.groupValues[2].trim()) }.toList()

private val AMOUNT = Regex("(\\d+)(\\D+)")

/** The header's card on the XBOX side: the cloud's time left this month and the Gamerscore, each only where the service gave it. */
@Composable
internal fun xboxSideStats(): SideStats {
    val source = rememberXbox()
    val account = source.account.collectAsStateWithLifecycle()
    val player = source.player.collectAsStateWithLifecycle()
    // Read by the whole shell, for the menu's width: only another number is news to it
    val known by remember(account, player) {
        derivedStateOf {
            val shown = player.value.takeIf { account.value.signedIn == true }
            XboxAccountFacts(shown, XBOX_CLOUD_SUPPORTED).playtime?.left to shown?.gamerscore
        }
    }
    val (left, score) = known
    return SideStats(
        left?.let { SideLead(stringResource(R.string.xbox_side_left), amountsOf(xboxTime(it))) },
        score?.let { SideAside("Gamerscore", groupedNumber(it), score = true) }, // l10n-ignore
    )
}

/** The side menu's header on the XBOX side: the player in the place of the profile, and what he is signed in with in that of the PC. */
@Composable
internal fun XboxSideHeader(stats: SideStats) {
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val signedIn = account.signedIn == true
    val player = source.player.collectAsStateWithLifecycle().value.takeIf { signedIn }
    val plan = XboxAccountFacts(player, XBOX_CLOUD_SUPPORTED).plan
    SideMenuHeader(
        avatar = { PlayerPicture(player, 72f) },
        name = player?.title ?: stringResource(if (signedIn) R.string.xbox_account else R.string.xbox_name),
        line = if (signedIn) SideLine(plan ?: stringResource(R.string.xbox_account), SidePcState.ONLINE) else SideLine(stringResource(R.string.xbox_account_none)),
        stats = stats,
    )
}

/** One of the XBOX side's own rows. */
internal enum class XboxSideRow(val icon: String, val label: Int) {
    REFRESH(Symbols.REFRESH, R.string.xbox_side_refresh),
    SETTINGS(Symbols.SETTINGS, R.string.xbox_settings_title),
    SIGN_IN(Symbols.ACCOUNT_CIRCLE, R.string.xbox_step_sign_in),
    SIGN_OUT(Symbols.LOGOUT, R.string.xbox_sign_out);

    val key get() = "xbox-$name"

    companion object {
        fun of(signedIn: Boolean) = if (signedIn) listOf(REFRESH, SETTINGS, SIGN_OUT) else listOf(SETTINGS, SIGN_IN)
    }
}

/** The XBOX side's own rows for the account as it is. */
@Composable
internal fun xboxSideRows(): List<XboxSideRow> = XboxSideRow.of(rememberXbox().account.collectAsStateWithLifecycle().value.signedIn == true)

/** [rows] under the ones every side has, set off by the header's rule. */
@Composable
internal fun XboxSideRows(rows: List<XboxSideRow>, navigation: FocusedListNavigation<String>) {
    val shell = LocalShell.current
    val res = textResources()
    val source = rememberXbox()
    Box(Modifier.padding(vertical = 14.px).fillMaxWidth().height(1.px).background(LocalDelosColors.current.line))
    Column(Modifier.onFocusChanged { shell.sideRowOpens = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(SETTING_ROWS.gap.px)) {
        rows.forEach { row ->
            SettingRow(row.icon, res.getString(row.label), RowValue.Action {
                shell.closeLayer()
                when (row) {
                    XboxSideRow.REFRESH -> refreshXbox(source)
                    XboxSideRow.SETTINGS -> shell.navigate(Screen.XboxSettings())
                    XboxSideRow.SIGN_IN -> shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CONSOLE), back = Screen.Start))
                    XboxSideRow.SIGN_OUT -> signOutOfXbox(source, shell, res)
                }
            }, Modifier.focusedListRow(navigation, row.key), compact = true)
        }
    }
}
