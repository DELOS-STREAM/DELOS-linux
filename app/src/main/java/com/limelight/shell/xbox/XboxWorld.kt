package com.limelight.shell.xbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.LimeLog
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.ui.GameArt
import com.limelight.xbox.OkXboxHttp
import com.limelight.xbox.SystemXboxClock
import com.limelight.xbox.XboxAccount
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxConsoleStore
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxLog
import com.limelight.xbox.XboxTokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The cloud's hours of this month, in minutes. */
@Immutable
internal data class XboxPlaytime(val left: Int, val total: Int) {
    val share: Float get() = if (total <= 0) 0f else (left.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * The player as the Game Pass card, the side menu and the settings show him: each value null or empty where the service gave none, and what is
 * missing is left out. Personal: shown, never logged.
 */
@Immutable
internal data class XboxPlayer(
    val gamertag: String? = null,
    val picture: ImageBitmap? = null,
    val gamerscore: Int? = null,
    /** The subscription's name; with [subscribed] false there is none. */
    val plan: String? = null,
    /** False: the account has no Game Pass; null: not known. */
    val subscribed: Boolean? = null,
    val playtime: XboxPlaytime? = null,
    /** How many games the cloud has for him. */
    val games: Int? = null,
    /** The covers of the games he played last, else of the library's first ones ([played] false). */
    val covers: List<GameArt> = emptyList(),
    val played: Boolean = true,
)

/** What the XBOX side shows and does with the account. [LiveXbox] is the real one, the screen previews bring their own. */
internal interface XboxSource {
    val account: StateFlow<XboxAccountState>
    val kept: StateFlow<List<XboxKept>>
    /** Null: not known yet. */
    val player: StateFlow<XboxPlayer?>
    fun signIn()
    fun cancelSignIn()
    fun refresh()
    /** Signs out; the returned function takes it back. */
    fun signOut(): () -> Unit
    fun add(console: XboxConsole)
    /** Takes a console off the start screen; the returned function puts it back. */
    fun remove(id: String): () -> Unit
}

/** The account of this device, read once per run of the app, on the main thread. */
private class LiveXbox(context: Context) : XboxSource {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val log = XboxLog { LimeLog.info("XBOX: $it") } // l10n-ignore
    private val store = XboxConsoleStore(context)
    private val owner = XboxAccount(scope, OkXboxHttp(), SystemXboxClock, XboxTokenStore(context, log), store, log).also { it.open() }

    override val account get() = owner.state
    override val kept get() = store.consoles

    // The profile's picture, Gamerscore, plan and hours come with the cloud's calls; until then the card shows the name alone
    override val player = owner.state.map { state -> if (state.loading && state.gamertag == null) null else XboxPlayer(state.gamertag) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override fun signIn() = owner.signIn()
    override fun cancelSignIn() = owner.cancelSignIn()
    override fun refresh() = owner.refresh()
    override fun signOut() = owner.signOut()
    override fun add(console: XboxConsole) = store.add(console)
    override fun remove(id: String) = store.remove(id)
}

internal object XboxWorld {
    /** Debug builds: fixed states instead of the account, for the screen previews and the demo ([XboxDebug.demo]). */
    var preview: XboxSource? by mutableStateOf(null)

    private var live: XboxSource? = null

    fun source(context: Context): XboxSource = preview ?: live ?: LiveXbox(context.applicationContext).also { live = it }
}

@Composable
internal fun rememberXbox(): XboxSource {
    val context = LocalContext.current
    return remember(XboxWorld.preview) { XboxWorld.source(context) }
}
