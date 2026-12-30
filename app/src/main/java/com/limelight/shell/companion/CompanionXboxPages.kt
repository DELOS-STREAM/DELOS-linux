package com.limelight.shell.companion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.StartFocus
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.textResources
import com.limelight.shell.xbox.XboxHandOver
import com.limelight.shell.xbox.XboxPlayer
import com.limelight.shell.xbox.XboxStart
import com.limelight.shell.xbox.XboxStep
import com.limelight.shell.xbox.XboxWant
import com.limelight.shell.xbox.xboxIcon
import com.limelight.shell.xbox.xboxTime
import com.limelight.xbox.XboxEntry

/** The console focused on the start screen's XBOX side: its model, its state in words ([online]: it is on) and what can be done with it. */
internal data class XboxConsolePage(val id: String, val name: String, val icon: String, val model: String, val status: String, val online: Boolean, val actions: List<CompanionAction>) : CompanionPage {
    override val key: String get() = "xbox/$id"
    override val side: PlatformSide get() = PlatformSide.XBOX

    @Composable
    override fun Content() = CompanionFullPage {
        DeviceHead(icon, name, model, status, online)
        CompanionFacts(listOf(CompanionFact(stringResource(R.string.companion_shell_fact_model), model), CompanionFact(stringResource(R.string.companion_shell_fact_status), status)),
            Modifier.weight(1f), columns = 2)
        CompanionActions(actions)
    }
}

/** The start screen's cloud side in words: the player, his plan and what the service gave of his readings. */
internal data class XboxCardPage(val player: XboxPlayer) : CompanionPage {
    override val key: String get() = "xbox/game_pass"
    override val side: PlatformSide get() = PlatformSide.XBOX

    @Composable
    override fun Content() = CompanionFullPage {
        val unsubscribed = player.subscribed == false
        val plan = player.plan ?: stringResource(player.pass.title)
        DeviceHead(Symbols.PERSON, player.gamertag ?: stringResource(R.string.xbox_account), stringResource(R.string.xbox_account), plan, online = null)
        val facts = listOfNotNull(
            player.gamerscore?.let { CompanionFact("Gamerscore", com.limelight.shell.xbox.groupedNumber(it)) }, // l10n-ignore
            player.playtime?.takeUnless { unsubscribed }?.let { CompanionFact(stringResource(R.string.xbox_settings_hours), xboxTime(it.left)) },
        )
        if (facts.isNotEmpty()) CompanionFacts(facts, Modifier.weight(1f), columns = facts.size)
    }
}

/** A step of the XBOX side: what to do or what went wrong, and the step's own button. */
internal data class XboxStepPage(val title: String, val text: String, val icon: String, val actions: List<CompanionAction>) : CompanionPage {
    override val key: String get() = "xbox/step/$title"
    override val side: PlatformSide get() = PlatformSide.XBOX

    @Composable
    override fun Content() = CompanionFullPage {
        MessageBox(title, text, icon)
        if (actions.isNotEmpty()) CompanionActions(actions)
    }
}

/** What the XBOX side of the start screen shows on the companion window for the [focused] element (null: another side is shown): a console, the account or a way to begin. */
@Composable
internal fun PublishCompanionXbox(start: XboxStart, focused: String?, onRename: (XboxEntry) -> Unit) {
    val shell = LocalShell.current
    val res = textResources()
    val context = com.limelight.shell.platform.LocalContext.current
    val feedback = com.limelight.shell.ui.LocalFeedback.current
    val current by rememberUpdatedState(start)
    val rename by rememberUpdatedState(onRename)
    val console = start.content.consoles.firstOrNull { it.id == focused }
    val status = console?.let { com.limelight.shell.xbox.consoleStatus(it, start.account).text }
    val page = remember(focused, status, console?.name, start.player, res, shell, context, feedback) {
        when {
            console != null -> XboxConsolePage(console.id, console.name, xboxIcon(console.console.type), console.model, status.orEmpty(), console.status == com.limelight.xbox.XboxStatus.ON, listOf(
                CompanionAction(res.getString(R.string.ps_play_now), Symbols.PLAY_ARROW, { XboxHandOver.play(shell, context, feedback, console, current.account) }, primary = true),
                CompanionAction(res.getString(R.string.companion_screen_settings), Symbols.SETTINGS, { shell.navigate(Screen.XboxSettings()) }),
                CompanionAction(res.getString(R.string.devices_menu_rename), Symbols.EDIT, { rename(current.content.consoles.firstOrNull { it.id == console.id } ?: console) }),
            ))
            focused == StartFocus.CARD -> XboxCardPage(start.shownPlayer)
            focused == StartFocus.ADD -> XboxStepPage(res.getString(R.string.xbox_add_console), res.getString(R.string.xbox_consoles_missing), Symbols.CONSOLE_XBOX,
                listOf(CompanionAction(res.getString(R.string.xbox_step_console), Symbols.SEARCH, { shell.navigate(Screen.Xbox(XboxStep.Consoles, back = Screen.Start)) }, primary = true)))
            focused == StartFocus.ENTRY || focused == StartFocus.ENTRY_CLOUD -> {
                val cloud = focused == StartFocus.ENTRY_CLOUD
                XboxStepPage(res.getString(if (cloud) R.string.xbox_entry_cloud else R.string.xbox_entry_console), res.getString(if (cloud) R.string.xbox_entry_cloud_text else R.string.xbox_entry_console_text),
                    if (cloud) Symbols.CLOUD else Symbols.CONSOLE_XBOX, listOf(CompanionAction(res.getString(R.string.xbox_step_sign_in), Symbols.ACCOUNT_CIRCLE,
                        { shell.navigate(Screen.Xbox(XboxStep.Notice(if (cloud) XboxWant.CLOUD else XboxWant.CONSOLE), back = Screen.Start)) }, primary = true)))
            }
            else -> null
        }
    }
    PublishCompanionPage(page)
}

/** Publishes a page of the XBOX side ([XboxStepPage]) while it is shown. */
@Composable
internal fun PublishCompanionXboxStep(title: String, text: String, icon: String, actions: List<CompanionAction>) {
    // The newest actions run, whichever the page was made with
    val now by rememberUpdatedState(actions)
    val page = remember(title, text, icon, actions.map { it.label }) {
        XboxStepPage(title, text, icon, actions.mapIndexed { i, a -> a.copy(onClick = { now.getOrNull(i)?.onClick?.invoke() }) })
    }
    PublishCompanionPage(page)
}
