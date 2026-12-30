package com.limelight.shell.companion

import kotlin.math.roundToInt
import com.limelight.shell.screens.rememberResumes
import com.limelight.shell.screens.rememberPlaytime
import com.limelight.shell.screens.OverviewModel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalGameActions
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.data.App
import com.limelight.shell.data.Library
import com.limelight.shell.data.LocalGameMetadata
import com.limelight.shell.data.Pc
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ps.PsConsoleStore
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ps.PsPairStep
import com.limelight.shell.screens.hdrBadgeKind
import com.limelight.shell.ui.genreName
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.themeName
import com.limelight.shell.ui.topGenres
import com.limelight.shell.ui.topThemes

/**
 * Publishes the game focused on the home screen to the companion screen ([ShellState.companionGame][com.limelight.shell.ShellState.companionGame]),
 * live: every focus move, a metadata or artwork update and a change of what runs on the PC makes a new [CompanionGame]; leaving the
 * library clears it. The buttons it carries run the same paths as the controller: `GameActions.start` (which starts or resumes),
 * `quitAndStart` and the game settings screen. Nothing here starts anything by itself.
 */
@Composable
internal fun PublishCompanionGame(pc: Pc, app: App, order: Int, image: ImageBitmap?, running: App?, profiles: ProfileStore) {
    val shell = LocalShell.current
    val actions = LocalGameActions.current
    val metadata = LocalGameMetadata.current.entry(pc, app).data
    val currentImage by rememberUpdatedState(image)
    val other = running?.takeIf { it.id != app.id }
    val onAction: (ShellButton) -> Unit = remember(shell, actions, pc, app, other) {
        { button ->
            when (button) {
                ShellButton.START, ShellButton.RESUME -> actions.start(pc, app, currentImage)
                ShellButton.RESUME_OTHER -> other?.let { actions.start(pc, it, null) }
                ShellButton.QUIT_AND_START -> other?.let { actions.quitAndStart(pc, it, app, currentImage) }
                ShellButton.GAME_SETTINGS -> shell.navigate(Screen.GameSettings(pc, app))
            }
        }
    }
    val logo = rememberCompanionLogo(pc, app)
    val playtime = rememberPlaytime(profiles, pc.uuid, app.id, rememberResumes())
    val res = textResources()
    // Every genre and theme the game has, best first and in the user's language: the page shows what fits
    val genres = remember(metadata, res) {
        (topGenres(metadata?.candidate?.genres.orEmpty().filter { it.name.isNotBlank() }, metadata?.steamTags.orEmpty(), MAX_GENRES).map { genreName(res, it) } +
            topThemes(metadata?.candidate?.themes.orEmpty().filter { it.name.isNotBlank() }, metadata?.steamTags.orEmpty(), MAX_THEMES).map { themeName(res, it) }).distinct()
    }
    val game = remember(pc.uuid, pc.name, app.id, app.name, app.running, order, other?.name, logo, metadata, genres, playtime, onAction) {
        CompanionGame(
            key = "${pc.uuid}/${app.id}",
            name = app.name,
            running = app.running,
            otherRunning = other?.name.takeIf { !app.running },
            logo = logo.image,
            logoKnown = logo.known,
            year = metadata?.details?.firstReleaseDate?.let(OverviewModel::year) ?: metadata?.candidate?.year,
            studio = metadata?.details?.let(OverviewModel::developers)?.firstOrNull(),
            rating = metadata?.details?.criticRating?.roundToInt(),
            summary = metadata?.candidate?.summary,
            genres = genres,
            completionSeconds = metadata?.completion?.seconds?.takeIf { it > 0 },
            hdr = hdrBadgeKind(metadata),
            playtime = playtime,
            onAction = onAction,
            pcName = pc.name,
            order = order,
        )
    }
    PublishCompanionPage(remember(game) { GamePage(game) })
}

/** How many genres and themes the game page gets to choose from. */
private const val MAX_GENRES = 2
private const val MAX_THEMES = 1

/**
 * Publishes what a screen (or a layer over it) wants the companion window to show ([ShellState.companionPages][com.limelight.shell.ShellState.companionPages]):
 * [page] is kept live (every new value replaces the old), `null` publishes nothing, and leaving the composition removes it. Every publisher holds a
 * token of its own, so a screen that is being replaced (it stays for the length of the transition) clears only what IT published, never the next
 * screen's page. The window shows the page of the highest [CompanionPage.priority] ([chooseShellPage]).
 */
@Composable
internal fun PublishCompanionPage(page: CompanionPage?) {
    val shell = LocalShell.current
    val token = remember { Any() }
    SideEffect {
        if (page == null) shell.companionPages.remove(token)
        else if (shell.companionPages[token] != page) shell.companionPages[token] = page
    }
    DisposableEffect(shell, token) { onDispose { shell.companionPages.remove(token) } }
}

/**
 * Publishes the description of the row a settings screen has focused to the companion screen, live: every focus move or change of the row's value
 * makes a new [CompanionHelp]; leaving the screen clears it. Whether a window really shows it is [CompanionSession.showsHelp]: the screen draws its
 * own description unless one does.
 */
@Composable
internal fun PublishCompanionHelp(help: CompanionHelp) {
    PublishCompanionPage(remember(help) { SettingsHelpPage(help) })
}

/** True while a companion window shows the settings help: the settings screens then leave out their description and give the list the room. */
@Composable
internal fun companionShowsHelp(): Boolean = CompanionSession.showsHelp

/**
 * Publishes what the clock page and the welcome are made of ([ShellContext]): the PC the shell is connected to with its status and the game that runs on it, on a
 * screen of the PlayStation world the console, and whether anything is paired at all. Called once by the shell.
 */
@Composable
internal fun PublishCompanionContext(library: Library, pcs: List<Pc>) {
    val shell = LocalShell.current
    val res = textResources()
    val screen = shell.screen
    val side = companionSide(screen, ShellSide.active.collectAsStateWithLifecycle().value)
    val playStation = side == PlatformSide.PLAYSTATION
    val xbox = if (com.limelight.shell.xbox.XBOX_BUILT && side == PlatformSide.XBOX) com.limelight.shell.xbox.rememberXboxStart() else null
    val app = LocalContext.current
    val consoles by remember(app) { PsConsoleStore.get(app) }.consoles.collectAsStateWithLifecycle()
    val pc = when (library) {
        is Library.Ready -> library.pc
        is Library.Offline -> library.pc
        else -> null
    }
    val running = (library as? Library.Ready)?.apps?.firstOrNull { it.running }?.name
    val console = consoles.firstOrNull { it.id == shell.startFocus } ?: consoles.firstOrNull()
    val welcome = when (side) {
        PlatformSide.PC -> pcs.none { it.paired }
        PlatformSide.PLAYSTATION -> consoles.isEmpty()
        PlatformSide.XBOX -> xbox?.account?.signedIn == false
    }
    // Only from the screens one goes to pair from: never out of a guide or a benchmark that is running
    val canFind = screen == Screen.Start || screen == Screen.Home || screen == Screen.Devices
    val context = remember(res, side, xbox?.content?.consoles?.firstOrNull()?.name, canFind, screen, pc?.name, pc?.uuid, pc?.online, pc?.canWake, running, welcome, console?.name, console?.console?.target) {
        val find = when (side) {
            PlatformSide.PC -> Screen.PairPc(back = screen)
            PlatformSide.PLAYSTATION -> Screen.PairPs(PsPairStep.Find, back = Screen.Start)
            PlatformSide.XBOX -> Screen.Xbox(com.limelight.shell.xbox.XboxStep.Notice(com.limelight.shell.xbox.XboxWant.CONSOLE), back = Screen.Start)
        }
        ShellContext(
            host = if (playStation) console?.let { CompanionHostLine(it.name, res.getString(R.string.ps_console_meta, if (it.console.target.ps5) "PS5" else "PS4"), null) } // l10n-ignore
            else if (xbox != null) xbox.content.consoles.firstOrNull()?.let { CompanionHostLine(it.name, it.model, null) }
            else pc?.let { CompanionHostLine(it.name, pcStatusText(res, it), running, CompanionFit.alias(res.getString(R.string.pc_alias_prefix), it.uuid)) },
            welcome = welcome,
            side = side,
            onFind = if (canFind) ({ shell.navigate(find) }) else null,
        )
    }
    SideEffect { shell.companionContext = context }
    DisposableEffect(shell) { onDispose { shell.companionContext = null } }
}

/** Whose world [screen] belongs to: a console's own pages and settings are its side's always, the start screen the one it shows ([shown]). */
internal fun companionSide(screen: Screen, shown: PlatformSide): PlatformSide = when (screen) {
    is Screen.PairPs, is Screen.PsSettings, is Screen.PsSettingsSearch -> PlatformSide.PLAYSTATION
    is Screen.Xbox, Screen.XboxCloud, is Screen.XboxSettings, Screen.XboxSettingsSearch -> PlatformSide.XBOX
    // Opened from a platform's settings: still its world
    is Screen.DebugInfo -> companionSide(screen.back, shown)
    is Screen.DeviceDetails -> companionSide(screen.back, shown)
    is Screen.OscPreview -> companionSide(screen.back, shown)
    Screen.Start -> shown
    else -> PlatformSide.PC
}

/** The status of a PC as a word, as the PC screens say it: online, asleep and waking up, or offline. */
internal fun pcStatusText(res: ShellText, pc: Pc): String =
    res.getString(if (pc.online) R.string.devices_status_online else if (pc.canWake) R.string.devices_status_asleep_wakes else R.string.devices_status_offline)
