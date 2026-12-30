package com.limelight.shell.xbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.R
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.xbox.CloudAccess
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.SystemXboxClock
import com.limelight.xbox.XboxAccount
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxConsoleGames
import com.limelight.xbox.XboxConsoleStore
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxLeftSessions
import com.limelight.xbox.XboxLibrary
import com.limelight.xbox.XboxService
import com.limelight.xbox.XboxServers
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The cloud's hours of this month, in minutes. */
@Immutable
internal data class XboxPlaytime(val left: Int, val total: Int) {
    val share: Float get() = if (total <= 0) 0f else (left.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * The player as the start screen's cloud side, the companion window, the side menu and the settings show him: each value null or empty where the service gave none, and what is
 * missing is left out. Personal: shown, never logged.
 */
@Immutable
internal data class XboxPlayer(
    val gamertag: String? = null,
    val picture: ImageBitmap? = null,
    val gamerscore: Int? = null,
    /** The subscription's name; with [subscribed] false there is none. */
    val plan: String? = null,
    /** False only after the service answered that the account has no Game Pass; null: not known (still asked, no connection, a failed query). */
    val subscribed: Boolean? = null,
    val playtime: XboxPlaytime? = null,
    /** His real name, where he gave one. */
    val name: String? = null,
) {
    /** What he is called first: his name, or the gamertag alone. */
    val title: String? get() = name ?: gamertag

    /** The gamertag under his name; null where it already stands first. */
    val tag: String? get() = gamertag.takeIf { name != null }

    val pass: XboxPass get() = when (subscribed) {
        true -> XboxPass.ACTIVE
        false -> XboxPass.NONE
        null -> XboxPass.UNKNOWN
    }
}

/** What is known of the player's Game Pass, and how a side without readings says it. [UNKNOWN] never reads as a missing one. */
internal enum class XboxPass(val title: Int, val note: Int) {
    ACTIVE(R.string.xbox_game_pass, R.string.xbox_game_pass),
    NONE(R.string.xbox_plan_none, R.string.xbox_plan_none_note),
    UNKNOWN(R.string.xbox_plan_unknown, R.string.xbox_plan_unknown_note),
}

/** The account's player; the plan and the hours come with the cloud's calls, until then the subscription is not known. */
internal fun XboxAccountState.player() = XboxPlayer(profile?.gamertag, profile?.picture, profile?.gamerscore, name = profile?.name)

/** This player with what the cloud's library knows of his plan; what it does not know stays as it is. */
internal fun XboxPlayer.with(library: CloudLibrary) = copy(
    plan = library.plan ?: plan,
    subscribed = when (library.access) {
        CloudAccess.ALLOWED -> true
        CloudAccess.NO_PLAN -> false
        else -> subscribed
    },
    playtime = library.time?.let { time -> time.totalMinutes?.let { XboxPlaytime(time.leftMinutes, it) } } ?: playtime,
)

/** What the XBOX side shows and does with the account. [LiveXbox] is the real one, the screen previews bring their own. */
internal interface XboxSource {
    val account: StateFlow<XboxAccountState>
    val kept: StateFlow<List<XboxKept>>
    /** Null: not known yet. */
    val player: StateFlow<XboxPlayer?>
    fun signIn()
    fun cancelSignIn()
    /** Asks for the consoles again; [all]: the player wished it, so for his name and picture too. */
    fun refresh(all: Boolean = true)
    /** The side is on the screen: the time to ask for what only it shows. */
    fun shown() = Unit
    /** A start did not reach the console [id]: it is not on after all. */
    fun unreached(id: String) = Unit
    /** Signs out; the returned function takes it back. */
    fun signOut(): () -> Unit
    fun add(console: XboxConsole)
    /** Names a console in DELOS; a blank name brings Microsoft's back. */
    fun rename(id: String, name: String)
    /** Takes a console off the start screen; the returned function puts it back. */
    fun remove(id: String): () -> Unit
}

/** The account of this device, read once per run of the app, on the main thread. */
private class LiveXbox(context: Context) : XboxSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val service = XboxService.get(context)
    private val store = XboxConsoleStore(context)
    private val owner = XboxAccount(scope, service.http, SystemXboxClock, service.store, store, service.profiles, service.profileStore, service.log, forgetMore = { service.library.forget(); service.consoleGames.forget(); service.servers.forget() }, makeTokens = { service.tokens }).also { it.open() }

    init {
        // What the last run of the app did not finish fetching for the cloud goes on
        if (XBOX_CLOUD_SUPPORTED) {
            service.library.resume()
            scope.launch {
                service.library.state.distinctUntilChangedBy { it.games }.collect { XboxCloudState.prepare(context, service.library, Locale.getDefault()) }
            }
        }
    }

    override val account get() = owner.state
    override val kept get() = store.consoles

    override val player = (if (XBOX_CLOUD_SUPPORTED) owner.state.combine(service.library.state) { state, library -> state to library } else owner.state.map { it to null })
        .map { (state, library) -> if (state.loading && state.profile == null) null else state.player().let { if (library == null) it else it.with(library) } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override fun signIn() = owner.signIn()
    override fun cancelSignIn() = owner.cancelSignIn()
    override fun refresh(all: Boolean) = owner.refresh(all)
    override fun shown() {
        owner.sideShown()
        XboxLeftSessions.endAtStart(service)
    }
    override fun unreached(id: String) = owner.startFailed(id, XboxFailure.CONSOLE_OFFLINE)
    override fun signOut() = owner.signOut()
    override fun add(console: XboxConsole) = store.add(console)
    override fun rename(id: String, name: String) = store.rename(id, name)
    override fun remove(id: String) = store.remove(id)
}

internal object XboxWorld {
    /** Debug builds: fixed states instead of the account, for the screen previews and the demo ([XboxDebug.demo]). */
    var preview: XboxSource? by mutableStateOf(null)

    /** Debug builds: the invented games of the screen previews and the demo. */
    var previewLibrary: XboxLibrary? by mutableStateOf(null)

    private var live: XboxSource? = null

    /** The account's cloud library; null where this app has none. */
    fun library(context: Context): XboxLibrary? =
        if (preview != null) previewLibrary ?: XboxDebug.demoLibrary?.invoke(context.applicationContext)?.also { previewLibrary = it } else if (XBOX_CLOUD_SUPPORTED) XboxService.get(context).library else null

    /** Debug builds: what the invented consoles have installed. */
    var previewGames: XboxConsoleGames? by mutableStateOf(null)

    /** What is installed on the account's consoles; null where this app does not know. */
    fun consoleGames(context: Context): XboxConsoleGames? = if (preview != null) previewGames else if (XBOX_SUPPORTED) XboxService.get(context).consoleGames else null

    /** Debug builds: the invented servers of the screen previews and the demo. */
    var previewServers: XboxServers? by mutableStateOf(null)

    /** The cloud's servers to choose from; null where this app has none. */
    fun servers(context: Context): XboxServers? = if (!XBOX_CLOUD_SUPPORTED) null else if (preview != null) previewServers else XboxService.get(context).servers

    fun source(context: Context): XboxSource = preview ?: live ?: LiveXbox(context.applicationContext).also { live = it }
}

@Composable
internal fun rememberXbox(): XboxSource {
    val context = LocalContext.current
    return remember(XboxWorld.preview) { XboxWorld.source(context) }
}

/** The cloud library of the page on the screen, which opens only where there is one ([XboxHandOver.openLibrary]). */
@Composable
internal fun rememberXboxLibrary(): XboxLibrary {
    val context = LocalContext.current
    return remember(XboxWorld.preview, XboxWorld.previewLibrary) { checkNotNull(XboxWorld.library(context)) }
}
