package com.limelight.ps.remote

import android.net.ConnectivityManager
import com.limelight.ps.PsException
import com.limelight.ps.PsInternetPlay
import com.limelight.ps.PsLog
import com.limelight.ps.PsRoute
import com.limelight.shell.platform.Context
import com.limelight.shell.ps.PsConsole
import kotlinx.coroutines.flow.StateFlow

/**
 * Internet play on Android (docs/research/ps-remote-play-internet.md): opt-in, on while a PSN sign-in for it is kept
 * ([PsnTokenStore]); the route for a paired PS5 that is not on this network, and the clean-ups of the sign-in.
 */
object PsRemotePlay : PsInternetPlay {
    private const val TAG = "PsRemote"

    override fun signedIn(context: Context): StateFlow<Boolean> = PsnTokenStore.get(context).signedInFlow

    override fun available(context: Context, c: PsConsole): Boolean = c.console.target.ps5 && signedIn(context).value

    override fun route(context: Context, c: PsConsole, stage: (String) -> Unit): PsRoute = PsInternetRoute(context, c, stage)

    override fun signOut(context: Context) = PsnTokenStore.get(context).signOut()

    override fun consoleRemoved(context: Context, consoleId: String, remaining: List<PsConsole>) =
        PsnTokenStore.get(context).consoleRemoved(consoleId, anyLeft = remaining.isNotEmpty())

    /** Whether the network Android uses now is metered (PsRoutes.metered): mobile data, a hotspot that says so. */
    fun metered(context: Context): Boolean =
        runCatching { context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == true }.getOrDefault(false)

    /**
     * The session with the paired console [consoleId], named [names] (DELOS name, console nickname) for finding it among the
     * account's consoles: signed in, a session left behind left first, the console's PSN id known. Not opened yet
     * ([PsRemoteSession.open]); [cancelled] ends it between its steps. Blocking; throws [PsException] or [PsnSignInNeeded].
     */
    fun prepare(
        context: Context, consoleId: String, names: List<String>, progress: (PsRemoteStep) -> Unit, cancelled: () -> Boolean,
    ): PsRemoteSession {
        progress(PsRemoteStep.SIGN_IN)
        PsRemoteSession.awaitClosing()
        val store = PsnTokenStore.get(context)
        store.validTokens() ?: throw PsnSignInNeeded("no PSN sign-in for internet play")
        // Every call takes a fresh token: leaving the session after a long stream must not use one that expired meanwhile
        val api = PsnApi({ store.validTokens()?.access ?: throw PsnSignInNeeded("PSN sign-in gone") })
        leaveLeftover(store, api::leave)
        if (cancelled()) throw PsException("internet play: closed")
        progress(PsRemoteStep.FIND)
        val duid = store.consoleDuid(consoleId) ?: run {
            val consoles = api.consoles()
            val found = PsRemoteSession.match(consoles, names)
                ?: throw PsRemoteException(PsRemoteFailure.NO_CONSOLE, "PSN: no console with Remote Play on matches (${consoles.size} listed)")
            store.setConsoleDuid(consoleId, found.duid)
            found.duid
        }
        if (cancelled()) throw PsException("internet play: closed")
        PsLog.i(TAG, "opening an internet session")
        return PsRemoteSession(api, duid, store)
    }

    /**
     * Leaves the PSN session [record] still holds (a crash, a kill by the system, or a leave that failed): PSN may refuse a new one
     * while it exists. Forgotten once PSN answers the leave, also when the session no longer exists there; kept when PSN cannot be
     * reached, for the next start.
     */
    fun leaveLeftover(record: PsnSessionRecord, leave: (String) -> Unit) {
        val id = record.pendingSession ?: return
        if (leave(record, id, "a session left behind", leave)) PsLog.i(TAG, "left a session an earlier start left behind")
    }

    /**
     * Leaves the PSN session [id] ([what] names it in the log); true when PSN confirmed it. An answer from PSN, a refusal too (HTTP
     * 404: the console or PSN ended the session already), forgets it in [record]; without an answer it stays there, and the next
     * start leaves it ([leaveLeftover]).
     */
    fun leave(record: PsnSessionRecord?, id: String, what: String, leave: (String) -> Unit): Boolean {
        val left = try {
            leave(id)
            true
        } catch (e: PsException) {
            if (e.httpStatus == null) { PsLog.i(TAG, "$what could not be left: ${e.message}"); return false }
            PsLog.i(TAG, "$what is gone already (HTTP ${e.httpStatus})")
            false
        } catch (e: java.io.IOException) {
            PsLog.i(TAG, "$what could not be left: ${e.javaClass.simpleName}")
            return false
        }
        if (record != null && record.pendingSession == id) record.pendingSession = null
        return left
    }
}
