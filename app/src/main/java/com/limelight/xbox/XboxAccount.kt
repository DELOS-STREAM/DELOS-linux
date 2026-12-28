package com.limelight.xbox

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** Where a sign-in is. */
internal sealed interface XboxSignInState {
    /** None under way: the screen shows the notice about the risk. */
    data object Idle : XboxSignInState

    /** Asking Microsoft for a code. */
    data object Asking : XboxSignInState

    /** Waiting until the player approved [code]. */
    class Waiting(val code: XboxDeviceCode) : XboxSignInState {
        /** The seconds the code is still good for, at [now] on the [XboxClock]. */
        fun secondsLeft(now: Long): Int = ((code.expiresAt - now + 999) / 1000).coerceAtLeast(0).toInt()
    }

    /** The code was not used in time. */
    data object Expired : XboxSignInState

    /** The player refused on Microsoft's page, or the account cannot be used for XBOX ([code]: the service's, when it gave one). */
    data class Refused(val code: String?) : XboxSignInState

    /** It could not be carried out: no internet, or the service is down. */
    data class Failed(val failure: XboxFailure) : XboxSignInState
}

/** The account and its consoles, as the interface shows them. */
internal data class XboxAccountState(
    /** Null until the kept sign-in was read. */
    val signedIn: Boolean? = null,
    val signIn: XboxSignInState = XboxSignInState.Idle,
    /** The consoles are being asked for. */
    val loading: Boolean = false,
    /** The account's consoles of the last answer; null before one. */
    val listed: List<XboxConsole>? = null,
    /** Why the last request failed; the [listed] of the one before stays. */
    val failure: XboxFailure? = null,
    /** Consoles a start did not reach since the last answer. */
    val unreachable: Set<String> = emptySet(),
    /** The account's name on XBOX, once it is known; personal: shown, never logged or kept. */
    val gamertag: String? = null,
)

/**
 * The signed-in Microsoft account for the interface: signing in with a code, the consoles of the account and signing out. Its functions
 * return at once and are called from [scope]'s thread; the blocking calls run on [io] and one thing at a time: what begins ends what was
 * under way.
 */
internal class XboxAccount(
    private val scope: CoroutineScope, private val http: XboxHttp, private val clock: XboxClock, private val store: XboxStore,
    private val kept: XboxConsoleStore, private val log: XboxLog, private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val flow = MutableStateFlow(XboxAccountState())
    val state: StateFlow<XboxAccountState> get() = flow

    // Reading the kept sign-in opens the Keystore: off the main thread
    private val tokens by lazy { XboxTokens(http, clock, store, log) }
    private val api by lazy { XboxApi(http, tokens, XboxIdentity.WINDOWS, log) }
    private var job: Job? = null

    /** The last sign-out: what comes after it waits for it instead of ending it, or the sign-in would stay on the device. */
    private var signingOut: Job? = null

    private fun begin(work: suspend CoroutineScope.() -> Unit) {
        val before = job
        val out = signingOut
        job = scope.launch {
            if (before !== out) before?.cancelAndJoin()
            out?.join()
            work()
        }
    }

    private suspend fun <T> blocking(call: () -> T): T = try {
        runInterruptible(io, call)
    } catch (e: XboxException) {
        // The interrupt of a cancelled call comes back as its failure
        if (e.failure == XboxFailure.CANCELLED) throw CancellationException("stopped") else throw e
    }

    /** Reads the kept sign-in, and the consoles when there is one. */
    fun open() = begin {
        val signedIn = blocking { tokens.signedIn }
        flow.update { it.copy(signedIn = signedIn) }
        if (signedIn) load()
    }

    /** Asks for a code and waits for the player; also for a new code while one is shown. */
    fun signIn() {
        flow.update { it.copy(signIn = XboxSignInState.Asking) }
        begin {
            val signIn = XboxSignIn(http, clock, log)
            try {
                val code = blocking { signIn.start() }
                flow.update { it.copy(signIn = XboxSignInState.Waiting(code)) }
                val token = blocking { signIn.await(code) }
                val back = blocking { tokens.signedIn }
                blocking { tokens.signIn(token) }
                flow.update { it.copy(signedIn = true, loading = true, failure = null, listed = null, gamertag = null) }
                val refused = load()
                // An account without an XBOX profile is approved by Microsoft and refused by XBOX: that is no sign-in
                if (refused != null && !back) {
                    blocking { tokens.signOut() }
                    flow.value = XboxAccountState(signedIn = false, signIn = XboxSignInState.Refused(refused.code))
                } else flow.update { it.copy(signIn = XboxSignInState.Idle) }
            } catch (e: XboxException) {
                log.line("sign-in ended: ${e.message}")
                flow.update { it.copy(signIn = when (e.failure) {
                    XboxFailure.CODE_EXPIRED -> XboxSignInState.Expired
                    XboxFailure.DECLINED, XboxFailure.REFUSED -> XboxSignInState.Refused(e.code)
                    else -> XboxSignInState.Failed(e.failure)
                }) }
            }
        }
    }

    /** The player left the sign-in; a sign-in that is there already stays. */
    fun cancelSignIn() {
        if (flow.value.signIn == XboxSignInState.Idle) return
        flow.update { it.copy(signIn = XboxSignInState.Idle) }
        begin { }
    }

    /** Asks for the account's consoles again. */
    fun refresh() {
        if (flow.value.signedIn == true && flow.value.signIn == XboxSignInState.Idle) begin { load() }
    }

    /** Gets the consoles; returns the refusal when the account itself was refused, for the sign-in that led here. */
    private suspend fun load(): XboxException? {
        flow.update { it.copy(loading = true, failure = null) }
        try {
            val listed = blocking { api.consoles() }
            kept.update(listed)
            flow.update { it.copy(loading = false, listed = listed, unreachable = emptySet()) }
            if (flow.value.gamertag == null) name()
        } catch (e: XboxException) {
            log.line("consoles: ${e.message}")
            flow.update { it.copy(loading = false, failure = e.failure, signedIn = e.failure != XboxFailure.SIGNED_OUT) }
            return e.takeIf { it.failure == XboxFailure.REFUSED && it.step in ACCOUNT_STEPS }
        } catch (e: CancellationException) {
            flow.update { it.copy(loading = false) }
            throw e
        }
        return null
    }

    /** Asks for the account's name; without an answer the interface simply does without it. */
    private suspend fun name() {
        val name = try {
            blocking { tokens.gamertag() }
        } catch (e: XboxException) {
            log.line("account name: ${e.message}")
            return
        }
        flow.update { it.copy(gamertag = name) }
    }

    /** A start of console [id] failed with [failure]: when it was not reached, it shows as unreachable until the next answer. */
    fun startFailed(id: String, failure: XboxFailure) {
        if (failure == XboxFailure.CONSOLE_OFFLINE || failure == XboxFailure.REMOTE_FEATURES_OFF) flow.update { it.copy(unreachable = it.unreachable + id) }
    }

    /**
     * Signs out: the sign-in goes from this device, the consoles from the start screen. The returned function takes both back (the toast's
     * Undo), unless someone has signed in since; until then only the running app remembers the sign-in.
     */
    fun signOut(): () -> Unit {
        val consoles = kept.clear()
        flow.value = XboxAccountState(signedIn = false)
        var sign: (() -> Unit)? = null
        begin { sign = blocking { tokens.signOut() } }
        signingOut = job
        return {
            if (flow.value.signedIn == false && flow.value.signIn == XboxSignInState.Idle) begin {
                sign?.let { blocking(it) }
                val signedIn = blocking { tokens.signedIn }
                if (signedIn) consoles()
                flow.update { it.copy(signedIn = signedIn) }
                if (signedIn) load()
            }
        }
    }

    private companion object {
        /** The steps in which XBOX looks at the account, not at a console. */
        val ACCOUNT_STEPS = setOf("user token", "streaming token", "streaming login")
    }
}
