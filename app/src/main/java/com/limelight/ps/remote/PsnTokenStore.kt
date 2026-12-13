package com.limelight.ps.remote

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.limelight.ps.PsAccountId
import com.limelight.ps.PsLog
import com.limelight.ps.PsOAuth
import com.limelight.shell.platform.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Base64

/** Seals the token record at rest: [seal] gives bytes only [open] can read back; both throw when the key is not usable. */
interface PsnSeal {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/** Where a PSN session id waits until its leave is confirmed: a crash or a failed leave leaves it for the next start (9.12). */
interface PsnSessionRecord {
    var pendingSession: String?
}

/**
 * What internet play keeps (opt-in): the PSN tokens, sealed at rest (platformSeal: the Android Keystore, DELOS for Linux a key file; a key that
 * cannot be used counts as signed out, never plain text), whether internet play is switched on, which PSN console (duid) each paired console
 * is, and a PSN session not yet left. The sign-in stays while internet play is off (owner, 2026-12-12: sign in once), until the player signs
 * out, PSN refuses it, a console is paired with another PSN account, the last PlayStation is removed or the app is uninstalled. All in the
 * app's private preferences, excluded from backup.
 */
class PsnTokenStore private constructor(context: Context) : PsnSessionRecord {
    private val app = context.applicationContext
    private val prefs = context.applicationContext.getSharedPreferences("ps_psn", Context.MODE_PRIVATE)
    private val signedIn = MutableStateFlow(prefs.contains(SEALED))
    private val on = MutableStateFlow(isOn())

    init {
        // Builds before the tokens were sealed kept them as plain preferences: they go
        if (LEGACY.any(prefs::contains)) prefs.edit().apply { LEGACY.forEach { remove(it) } }.apply()
    }

    /** Whether a PSN sign-in is kept on this device, also while internet play is off. */
    val signedInFlow: StateFlow<Boolean> get() = signedIn

    /** Whether internet play is on: switched on, with a sign-in kept. */
    val onFlow: StateFlow<Boolean> get() = on

    // A sign-in kept by a build before the switch was its own counts as on: that build had it on while it was kept
    private fun isOn() = prefs.contains(SEALED) && prefs.getBoolean(ENABLED, true)

    private fun publish() {
        signedIn.value = prefs.contains(SEALED)
        on.value = isOn()
    }

    // Guards the sealed record and [generation]; held only for preference work, never across a network call or a notification
    private val lock = Any()
    // One token refresh at a time ([validTokens]); never taken while [lock] is held
    private val refreshing = Any()
    // Counts every change of the sealed record (a sign-in, a refresh, a refusal, a sign-out), so a refresh that took long can tell
    // whether the record it started from still stands
    private var generation = 0L

    /** Runs [block] under [lock], then tells the flows: an observer never runs while the lock is held. */
    private inline fun <T> change(block: () -> T): T = try { synchronized(lock, block) } finally { publish() }

    /** The kept tokens; null without a sign-in, or when the sealed record cannot be read (then it is forgotten). */
    var tokens: PsnTokens?
        get() = change { read() }
        set(value) = change { write(value) }

    /** Under [lock]: the kept record, forgotten when it cannot be read. */
    private fun read(): PsnTokens? {
        val sealed = prefs.getString(SEALED, null) ?: return null
        return runCatching { decode(String(sealer().open(Base64.getDecoder().decode(sealed)), Charsets.UTF_8)) }
            .onFailure { PsLog.w(TAG, "the kept PSN sign-in cannot be read: signed out (${it.javaClass.simpleName})") }
            .getOrNull() ?: run { forget(); null }
    }

    /** Under [lock]: keeps [value] sealed, or forgets the record for null. */
    private fun write(value: PsnTokens?) {
        if (value == null) { forget(); return }
        val sealed = runCatching { Base64.getEncoder().encodeToString(sealer().seal(encode(value).toByteArray(Charsets.UTF_8))) }
            .onFailure { PsLog.w(TAG, "the PSN sign-in cannot be sealed: not kept (${it.javaClass.simpleName})") }
            .getOrNull() ?: run { forget(); return }
        val edit = prefs.edit().putString(SEALED, sealed).putString(ACCOUNT, value.account)
        // Another PSN account has other consoles: the matches of the old one go (they would never work again)
        if (prefs.getString(ACCOUNT, null)?.let { it != value.account } == true) consoleKeys().forEach { edit.remove(it) }
        edit.apply()
        generation++
    }

    private fun sealer(): PsnSeal = seal ?: platformSeal(app)

    /** Under [lock]: forgets the tokens only (PSN refused them); the console matches stay for a sign-in with the same account. */
    private fun forget() {
        prefs.edit().remove(SEALED).apply()
        generation++
    }

    /**
     * A fresh access token, refreshed first through [refresh] when it is near its end (9.2 step 5); null without a sign-in. A
     * refusal by PSN forgets the tokens; any other failure (no network) keeps them for the next try. The refresh (up to PSN's
     * time-out) runs outside the store's lock, one at a time: the screens can read the store and sign out meanwhile, and a
     * sign-in or sign-out during it stands over its answer.
     */
    fun validTokens(refresh: (PsnTokens) -> PsnTokens = PsnAuth::refresh): PsnTokens? {
        synchronized(refreshing) {
            val (t, seen) = change { read() to generation }
            if (t == null || t.fresh()) return t
            val fresh = try {
                refresh(t)
            } catch (e: PsnSignInNeeded) {
                if (change { (generation == seen).also { if (it) forget() } }) throw e
                return tokens
            }
            return change { if (generation == seen) fresh.also { write(it) } else read() }
        }
    }

    /** The PSN duid of the paired console [consoleId], once matched. */
    fun consoleDuid(consoleId: String): String? = prefs.getString("$CONSOLE$consoleId", null)

    fun setConsoleDuid(consoleId: String, duid: String) = prefs.edit().putString("$CONSOLE$consoleId", duid).apply()

    /** Forgets the match of [consoleId]: the next start looks the console up on PSN again. */
    fun forgetConsoleDuid(consoleId: String) = prefs.edit().remove("$CONSOLE$consoleId").apply()

    override var pendingSession: String?
        get() = prefs.getString(PENDING, null)
        set(value) { prefs.edit().apply { if (value == null) remove(PENDING) else putString(PENDING, value) }.apply() }

    /**
     * Turns internet play on with the kept sign-in, refreshed first when near its end ([validTokens]): true when it is on, false when
     * a new sign-in is needed (none kept, or PSN refused it, which forgets it). Without an answer from PSN (no network) the kept sign-in
     * is trusted and internet play goes on: the next start refreshes it. Blocking.
     */
    fun turnOn(refresh: (PsnTokens) -> PsnTokens = PsnAuth::refresh): Boolean {
        val kept = try {
            validTokens(refresh)
        } catch (e: PsnSignInNeeded) {
            PsLog.i(TAG, "the kept PSN sign-in was refused: a new sign-in is needed")
            null
        } catch (e: Exception) {
            PsLog.i(TAG, "the kept PSN sign-in could not be refreshed now (${e.javaClass.simpleName}): kept for the next start")
            tokens
        }
        if (kept == null) return false
        setEnabled(true)
        return true
    }

    /** Turns internet play off: the sign-in, the console matches and a session id not left yet stay for turning it on again. */
    fun turnOff() = setEnabled(false)

    private fun setEnabled(enabled: Boolean) = change {
        prefs.edit().putBoolean(ENABLED, enabled).apply()
    }

    /** Signs this device out of PSN (and so turns internet play off): the tokens, the account, every console match and a session id not left yet. */
    fun signOut() {
        change {
            prefs.edit().clear().apply()
            generation++
        }
    }

    /** The console [consoleId] was removed: its match goes, and the sign-in too when no PlayStation is left ([anyLeft]). */
    fun consoleRemoved(consoleId: String, anyLeft: Boolean) {
        if (anyLeft) forgetConsoleDuid(consoleId) else signOut()
    }

    /**
     * The account id (Base64) of Sony's sign-in [code]; with a [duid] (internet play asked for) the PSN tokens are kept too, and
     * the second value says whether they were. A sign-in with another PSN account whose tokens are not kept (internet play not asked
     * for, or PSN gave none to keep) signs the old account out ([signOut]): internet play must never come back on with the sign-in of
     * an account this device no longer pairs with. Pairing never fails for internet play. Blocking network calls; PsSignInActivity and
     * DELOS for Linux's clipboard sign-in.
     */
    fun signIn(code: String, duid: String?, accountId: (String) -> ByteArray = PsOAuth::accountId,
               exchange: (String, String) -> Pair<PsnTokens?, ByteArray> = { c, d -> PsnAuth.exchange(c, d) }): Pair<String, Boolean> {
        val (fresh, account) = if (duid == null) null to accountId(code) else exchange(code, duid)
        if (fresh != null) {
            tokens = fresh
            // The sign-in of internet play turns it on (also pairing's, which asks for it only while it is on)
            if (tokens != null) setEnabled(true)
        } else if (keptAccount()?.contentEquals(account) == false) {
            PsLog.i(TAG, "a console was paired with another PSN account: the kept sign-in of the old one goes")
            signOut()
        }
        return PsAccountId.toBase64(account) to (fresh != null && tokens != null)
    }

    /** The 8-byte account id of the kept sign-in's PSN user; null without one (or a record from before it was kept). */
    private fun keptAccount(): ByteArray? =
        prefs.getString(ACCOUNT, null)?.let { runCatching { PsAccountId.fromUserId(it) }.getOrNull() }

    private fun consoleKeys() = prefs.all.keys.filter { it.startsWith(CONSOLE) }

    companion object {
        private const val TAG = "PsRemote"
        private const val SEALED = "sealed"
        private const val ACCOUNT = "account"
        private const val ENABLED = "enabled"
        private const val PENDING = "pending_session"
        private const val CONSOLE = "console/"
        /** The plain keys of builds before sealing. */
        private val LEGACY = listOf("access", "refresh", "expires", "duid")

        /** How the record is sealed when not the platform's (platformSeal); tests replace the Keystore, which Robolectric does not have. */
        @Volatile internal var seal: PsnSeal? = null

        @Volatile private var instance: PsnTokenStore? = null
        fun get(context: Context): PsnTokenStore = instance ?: synchronized(this) { instance ?: PsnTokenStore(context).also { instance = it } }

        internal fun encode(t: PsnTokens): String = JsonObject().apply {
            addProperty("access", t.access); addProperty("refresh", t.refresh); addProperty("expires", t.expiresAtMs)
            addProperty("duid", t.duid); addProperty("account", t.account)
        }.toString()

        internal fun decode(s: String): PsnTokens {
            val o = JsonParser.parseString(s).asJsonObject
            return PsnTokens(o.get("access").asString, o.get("refresh").asString, o.get("expires").asLong, o.get("duid").asString,
                o.get("account")?.asString.orEmpty())
        }
    }
}
