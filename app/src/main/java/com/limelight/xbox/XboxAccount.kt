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

    /** Approved: the account is looked at. It can no longer be cancelled, since the sign-in is there. */
    data object Finishing : XboxSignInState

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
    /** The player's name, Gamerscore and picture, once they are known. */
    val profile: XboxProfile? = null,
)

/**
 * The signed-in Microsoft account for the interface: signing in with a code, the consoles of the account and signing out. Its functions
 * return at once and are called from [scope]'s thread; the blocking calls run on [io] and one thing at a time: what begins ends what was
 * under way.
 */
internal class XboxAccount(
    private val scope: CoroutineScope, private val http: XboxHttp, private val clock: XboxClock, private val store: XboxStore,
    private val kept: XboxConsoleStore, private val profiles: XboxProfiles, private val profileStore: XboxProfileStore, private val log: XboxLog,
    private val io: CoroutineDispatcher = Dispatchers.IO, private val wall: () -> Long = System::currentTimeMillis,
    /** What else is the account's and goes with it: the cloud library. */
    private val forgetMore: suspend () -> Unit = {},
    makeTokens: () -> XboxTokens = { XboxTokens(http, clock, store, log) },
) {
    private val flow = MutableStateFlow(XboxAccountState())
    val state: StateFlow<XboxAccountState> get() = flow

    // Reading the kept sign-in opens the Keystore: off the main thread
    private val tokens by lazy(makeTokens)
    private val api by lazy { XboxApi(http, tokens, XboxIdentity.WINDOWS, log) }
    private var job: Job? = null

    /** The last sign-out: what comes after it waits for it instead of ending it, or the sign-in would stay on the device. */
    private var signingOut: Job? = null

    // The profile has its own job: asking for the consoles again does not end it
    private var profileJob: Job? = null
    private var keptProfile: XboxKeptProfile? = null
    private var profileTriedAt: Long? = null

    /** When the consoles were asked for last. */
    private var listTriedAt = 0L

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
        // Together with the sign-in: the start screen opens with the picture, not with the outline first
        val profile = blocking { if (signedIn) profileStore.read()?.let { it to profiles.shown(it) } else { profileStore.write(null); null } }
        keptProfile = profile?.first
        flow.update { it.copy(signedIn = signedIn, profile = profile?.second) }
        if (signedIn) load() else forgetMore()
    }

    /** Asks for a code and waits for the player; also for a new code while one is shown. */
    fun signIn() {
        if (flow.value.signIn == XboxSignInState.Finishing) return
        flow.update { it.copy(signIn = XboxSignInState.Asking) }
        begin {
            val signIn = XboxSignIn(http, clock, log)
            try {
                val code = blocking { signIn.start() }
                flow.update { it.copy(signIn = XboxSignInState.Waiting(code)) }
                val token = blocking { signIn.await(code) }
                flow.update { it.copy(signIn = XboxSignInState.Finishing) }
                val back = blocking { tokens.signedIn }
                forgetProfile()
                blocking { tokens.signIn(token) }
                flow.update { it.copy(signedIn = true, loading = true, failure = null, listed = null, profile = null) }
                val refused = load()
                // An account without an XBOX profile is approved by Microsoft and refused by XBOX: that is no sign-in
                if (refused != null && !back) {
                    blocking { tokens.signOut() }
                    flow.value = XboxAccountState(signedIn = false, signIn = XboxSignInState.Refused(refused.code))
                } else {
                    flow.update { it.copy(signIn = XboxSignInState.Idle) }
                    askProfile()
                }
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
        if (flow.value.signIn == XboxSignInState.Idle || flow.value.signIn == XboxSignInState.Finishing) return
        flow.update { it.copy(signIn = XboxSignInState.Idle) }
        begin { }
    }

    /** Asks for the account's consoles again, and with [all], the player's own wish, for his profile, whatever its age. */
    fun refresh(all: Boolean = true) {
        if (flow.value.signedIn == true && flow.value.signIn == XboxSignInState.Idle) begin {
            load()
            if (all) askProfile()
        }
    }

    /**
     * The XBOX side is on the screen: asks for the consoles when the last list did not come or is more than some minutes old (one may have been turned on
     * or off since), and for the profile when the kept one, or the last try, is.
     */
    fun sideShown() {
        // Microsoft ended the sign-in in the cloud library or a stream: the side learns it now, as from its own calls
        if (flow.value.signedIn == true && !tokens.signedIn) return refresh(all = false)
        if (flow.value.run { !loading && (failure != null || clock.now() - listTriedAt >= FRESH_MS) }) refresh(all = false)
        if (keptProfile.let { it != null && wall() - it.at in 0 until FRESH_MS }) return
        if (profileTriedAt?.let { clock.now() - it < FRESH_MS } == true) return
        askProfile()
    }

    private fun askProfile() {
        val now = flow.value
        if (now.signedIn != true || now.signIn != XboxSignInState.Idle || profileJob?.isActive == true) return
        profileTriedAt = clock.now()
        profileJob = scope.launch { profile() }
    }

    /** Gets the profile and keeps it; without an answer the one there stays. */
    private suspend fun profile() {
        val old = keptProfile
        try {
            val fresh = blocking { profiles.load(tokens, old, wall()) }
            blocking { profileStore.write(fresh) }
            keptProfile = fresh
            val before = flow.value.profile
            // The same picture stays the same object: nothing to fade
            val shown = if (before != null && old?.picture != null && fresh.picture.contentEquals(old.picture)) before.copy(gamertag = fresh.gamertag, gamerscore = fresh.gamerscore, name = fresh.name)
                else blocking { profiles.shown(fresh) }
            flow.update { it.copy(profile = shown) }
        } catch (e: XboxException) {
            log.line("profile: ${e.message}")
            if (e.failure == XboxFailure.SIGNED_OUT) {
                blocking { profileStore.write(null) }
                keptProfile = null
                forgetMore()
                flow.update { it.copy(signedIn = false, failure = e.failure, profile = null) }
            }
        }
    }

    /** Ends a request for the profile and removes the kept one. */
    private suspend fun forgetProfile() {
        profileJob?.cancelAndJoin()
        forgetMore()
        blocking { profileStore.write(null) }
        keptProfile = null
        profileTriedAt = null
    }

    /** Gets the consoles; returns the refusal when the account itself was refused, for the sign-in that led here. */
    private suspend fun load(): XboxException? {
        listTriedAt = clock.now()
        flow.update { it.copy(loading = true, failure = null) }
        try {
            // Whose consoles these are, before the list that may fail: those of the account before must not stay. What cannot be learned now, the next list tells
            try { blocking { tokens.learnAccount() } } catch (e: XboxException) { log.line("account: ${e.message}") }
            kept.belongTo(store.account)
            val listed = blocking { api.consoles() }
            kept.belongTo(store.account)
            kept.update(listed)
            flow.update { it.copy(loading = false, listed = listed, unreachable = emptySet()) }
        } catch (e: XboxException) {
            log.line("consoles: ${e.message}")
            val out = e.failure == XboxFailure.SIGNED_OUT
            if (out) forgetProfile()
            flow.update { it.copy(loading = false, failure = e.failure, signedIn = !out, profile = it.profile.takeUnless { out }) }
            return e.takeIf { it.failure == XboxFailure.REFUSED && it.step in ACCOUNT_STEPS }
        } catch (e: CancellationException) {
            flow.update { it.copy(loading = false) }
            throw e
        }
        return null
    }

    /** A start of console [id] failed with [failure]: when it was not reached, it shows as unreachable until the next answer. */
    fun startFailed(id: String, failure: XboxFailure) {
        if (failure == XboxFailure.CONSOLE_OFFLINE || failure == XboxFailure.REMOTE_FEATURES_OFF) flow.update { it.copy(unreachable = it.unreachable + id) }
    }

    /**
     * Signs out: the sign-in and the profile go from this device, the consoles from the start screen. The returned function takes all back (the toast's
     * Undo), unless someone has signed in since; until then only the running app remembers the sign-in.
     */
    fun signOut(): () -> Unit {
        val consoles = kept.clear()
        val shown = flow.value.profile
        val profile = keptProfile
        flow.value = XboxAccountState(signedIn = false)
        var sign: (() -> Unit)? = null
        begin {
            // The sign-in first: the app may be closed at any moment, and the rest is worth nothing without it
            profileJob?.cancel()
            sign = blocking { tokens.signOut() }
            forgetProfile()
        }
        signingOut = job
        return {
            if (flow.value.signedIn == false && flow.value.signIn == XboxSignInState.Idle) begin {
                sign?.let { blocking(it) }
                val signedIn = blocking { tokens.signedIn }
                if (signedIn) consoles()
                if (signedIn && profile != null) {
                    blocking { profileStore.write(profile) }
                    keptProfile = profile
                }
                flow.update { it.copy(signedIn = signedIn, profile = shown.takeIf { signedIn }) }
                if (signedIn) load()
            }
        }
    }

    private companion object {
        /** So long a list of the consoles and a profile are good for when the side shows again. */
        const val FRESH_MS = 5 * 60_000L

        /** The steps in which XBOX looks at the account, not at a console. */
        val ACCOUNT_STEPS = setOf("user token", "streaming token", "streaming login")
    }
}
