package com.limelight.shell.xbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.platform.stringResource
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.*

/** Whether the side menu is the XBOX side's: over the start screen while that side shows. */
internal fun xboxSideMenu(shell: ShellState): Boolean = XBOX_SUPPORTED && shell.screen == Screen.Start && ShellSide.preview == PlatformSide.XBOX

/** The side menu's header on the XBOX side: the player, what he is signed in with, and the cloud's hours of this month. */
@Composable
internal fun XboxSideHeader() {
    val colors = LocalDelosColors.current
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val player by source.player.collectAsStateWithLifecycle()
    val signedIn = account.signedIn == true
    val name = player?.gamertag?.takeIf { signedIn } ?: stringResource(if (signedIn) R.string.xbox_account else R.string.xbox_name)
    val plan = player?.plan?.takeIf { signedIn && XBOX_CLOUD_SUPPORTED }
    val line = if (!signedIn) stringResource(R.string.xbox_account_none) else listOfNotNull(stringResource(R.string.xbox_account), plan).joinToString(" · ")
    Column(Modifier.staggerEntrance().fillMaxWidth()) {
        Row(Modifier.padding(start = 12.px, end = 12.px, bottom = 22.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.px)) {
            PlayerPicture(player.takeIf { signedIn }, 72f)
            Column(verticalArrangement = Arrangement.spacedBy(6.px)) {
                BasicText(name, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(line, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val time = player?.playtime?.takeIf { signedIn && XBOX_CLOUD_SUPPORTED && player?.subscribed != false }
        if (time != null) {
            val shape = RoundedCornerShape(24.px)
            Column(
                Modifier.padding(start = 12.px, end = 12.px, bottom = 24.px).fillMaxWidth().clip(shape).background(colors.surface).border(1.px, colors.line, shape).padding(horizontal = 24.px, vertical = 18.px),
                verticalArrangement = Arrangement.spacedBy(8.px),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.px)) {
                    BasicText(stringResource(R.string.xbox_side_left), Modifier.weight(1f).alignByBaseline(), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx))
                    BasicText(xboxTime(time.left), Modifier.alignByBaseline(), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 22.tpx, fontFeatureSettings = "tnum"))
                }
                PlaytimeBar(time.share, Modifier.fillMaxWidth())
            }
        }
    }
}

/** The side menu's rows on the XBOX side: a new list, the settings and signing in or out. */
@Composable
internal fun ColumnScope.XboxSideRows(first: FocusRequester) {
    val shell = LocalShell.current
    val res = textResources()
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val signedIn = account.signedIn == true
    class Item(val key: String, val icon: String, val label: Int, val run: () -> Unit)
    val items = listOfNotNull(
        if (signedIn) Item("refresh", Symbols.REFRESH, R.string.xbox_side_refresh) { refreshXbox(source) }
        else Item("sign_in", Symbols.ACCOUNT_CIRCLE, R.string.xbox_step_sign_in) { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CONSOLE), back = Screen.Start)) },
        Item("settings", Symbols.SETTINGS, R.string.xbox_settings_title) { shell.navigate(Screen.XboxSettings()) },
        if (signedIn) Item("sign_out", Symbols.LOGOUT, R.string.xbox_sign_out) { signOutOfXbox(source, shell, res) } else null,
    )
    val navigation = rememberFocusedListNavigation(items.map { it.key }, allowUpExit = false)
    SideMenuScroll(navigation) {
        items.forEachIndexed { i, item ->
            SettingRow(item.icon, res.getString(item.label), RowValue.Action {
                shell.closeLayer()
                item.run()
            }, Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier).focusedListRow(navigation, item.key), compact = true)
        }
    }
}
