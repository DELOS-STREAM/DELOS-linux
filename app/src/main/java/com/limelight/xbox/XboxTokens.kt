package com.limelight.xbox

import com.google.gson.JsonObject

/** A region host of the streaming service (2.4). */
internal class XboxRegion(val name: String, val base: String, val default: Boolean)

/** The streaming service's token for one offering and the regions it is good for. */
internal class XboxGrant(val token: String, val expiresAt: Long, val regions: List<XboxRegion>)

/** A token of Xbox Live for one relying party. */
internal class XboxLiveToken(val token: String, val userHash: String, val gamertag: String?)

/**
 * The signed-in account: owns the token chain (2.2, steps 3 to 6) and its renewal (2.3). Everything but the refresh token lives in memory
 * only. Calls are blocking and one at a time.
 */
internal class XboxTokens(private val http: XboxHttp, private val clock: XboxClock, private val store: XboxStore, private val log: XboxLog) {
    // Also here, for a device whose Keystore cannot seal: the sign-in then lasts as long as the app
    private var refresh: String? = store.refreshToken
    private var access: XboxAccessToken? = null
    private var grant: XboxGrant? = null

    val signedIn: Boolean @Synchronized get() = refresh != null

    /** Takes the tokens of a finished sign-in. */
    @Synchronized
    fun signIn(token: XboxAccessToken) {
        grant = null
        accept(token)
    }

    /** Forgets the sign-in, here and on the device. The returned function takes it back, unless someone has signed in since. */
    @Synchronized
    fun signOut(): () -> Unit {
        val gone = refresh
        refresh = null
        access = null
        grant = null
        store.refreshToken = null
        return { restore(gone) }
    }

    @Synchronized
    private fun restore(token: String?) {
        if (token == null || refresh != null) return
        refresh = token
        store.refreshToken = token
    }

    private fun accept(token: XboxAccessToken) {
        log.hide(token.access, token.refresh)
        access = token
        token.refresh?.let { refresh = it; store.refreshToken = it }
    }

    /** A Microsoft access token, renewed when it has under a minute left or [anyway]. */
    private fun accessToken(anyway: Boolean = false): String {
        access?.takeIf { !anyway && clock.now() + MARGIN_MS < it.expiresAt }?.let { return it.access }
        val step = "token renewal"
        val asked = clock.now()
        val answer = http.call(XboxRequest.form(step, XboxConstants.TOKEN_URL, "grant_type" to "refresh_token", "client_id" to XboxConstants.CLIENT_ID,
            "refresh_token" to kept(step), "scope" to XboxConstants.SCOPE), log)
        if (!answer.ok && errorCode(answer.body) == "invalid_grant") {
            // Microsoft no longer accepts the kept sign-in: it goes. Any other refusal keeps it
            log.line("$step: HTTP ${answer.code} invalid_grant, signed out")
            signOut()
            throw XboxException(XboxFailure.SIGNED_OUT, step, answer.code, "invalid_grant")
        }
        answer.objectOrFail(step, log)
        val token = XboxSignIn.readToken(answer.body, asked) ?: throw XboxException(XboxFailure.UNREADABLE, step, answer.code)
        accept(token)
        return token.access
    }

    private fun kept(step: String) = refresh ?: throw XboxException(XboxFailure.SIGNED_OUT, step)

    private fun liveToken(party: String): XboxLiveToken {
        fun user(ticket: String) = http.call(XboxRequest.json("user token", XboxConstants.USER_TOKEN_URL, CONTRACT, json(
            "RelyingParty" to "http://auth.xboxlive.com", "TokenType" to "JWT",
            "Properties" to json("AuthMethod" to "RPS", "SiteName" to "user.auth.xboxlive.com", "RpsTicket" to "d=$ticket"))), log)

        var answer = user(accessToken())
        if (answer.code == 401) answer = user(accessToken(anyway = true))
        val user = readLiveToken(answer.objectOrFail("user token", log), "user token")
        val step = if (party == XboxConstants.WEB_PARTY) "web token" else "streaming token"
        return readLiveToken(http.call(XboxRequest.json(step, XboxConstants.XSTS_URL, CONTRACT, json(
            "RelyingParty" to party, "TokenType" to "JWT",
            "Properties" to json("SandboxId" to "RETAIL", "UserTokens" to listOf(user.token)))), log).objectOrFail(step, log), step)
    }

    private fun readLiveToken(o: JsonObject, step: String): XboxLiveToken {
        val claims = o.child("DisplayClaims")?.children("xui")?.firstOrNull()
        // The names of the account come with the claims: kept out of the log
        log.hide(o.text("Token"), claims?.text("uhs"), claims?.text("gtg"), claims?.text("xid"))
        return XboxLiveToken(o.text("Token") ?: throw XboxException(XboxFailure.UNREADABLE, step), claims?.text("uhs").orEmpty(), claims?.text("gtg"))
    }

    /** The grant for playing from a console, renewed when it has under a minute left or [anyway] (a region host refused it). */
    @Synchronized
    fun streaming(anyway: Boolean = false): XboxGrant {
        grant?.takeIf { !anyway && clock.now() + MARGIN_MS < it.expiresAt }?.let { return it }
        val step = "streaming login"
        val token = liveToken(XboxConstants.STREAMING_PARTY).token
        val asked = clock.now()
        val o = http.call(XboxRequest.json(step, XboxConstants.HOME_LOGIN_URL, mapOf("x-gssv-client" to XboxConstants.STREAMING_CLIENT),
            json("token" to token, "offeringId" to XboxConstants.HOME_OFFERING)), log).objectOrFail(step, log)
        val fresh = readGrant(o, asked) ?: throw XboxException(XboxFailure.UNREADABLE, step, code = "no_token_or_region")
        log.hide(fresh.token)
        return fresh.also { grant = it }
    }

    /** The `Authorization` value of Xbox's web API. */
    @Synchronized
    fun webAuthorization(): String = liveToken(XboxConstants.WEB_PARTY).let { "XBL3.0 x=${it.userHash};${it.token}" }

    /** The account's name on XBOX, which the web party's token states; null when it does not. */
    @Synchronized
    fun gamertag(): String? = liveToken(XboxConstants.WEB_PARTY).gamertag

    /** A transfer token for one connection (2.2, step 6); a new refresh token in the answer replaces the kept one. */
    @Synchronized
    fun transferToken(): String {
        val step = "transfer token"
        val asked = clock.now()
        val answer = http.call(XboxRequest.form(step, XboxConstants.TRANSFER_TOKEN_URL, "client_id" to XboxConstants.CLIENT_ID,
            "grant_type" to "refresh_token", "refresh_token" to kept(step), "scope" to XboxConstants.TRANSFER_SCOPE), log)
        // A refusal for this one purpose does not say that the sign-in is over: the next renewal tells
        answer.objectOrFail(step, log)
        val token = XboxSignIn.readToken(answer.body, asked) ?: throw XboxException(XboxFailure.UNREADABLE, step, answer.code)
        log.hide(token.access, token.refresh)
        token.refresh?.let { refresh = it; store.refreshToken = it }
        return token.access
    }

    companion object {
        private const val MARGIN_MS = 60_000L
        private val CONTRACT = mapOf("x-xbl-contract-version" to "1")

        /** Reads a streaming login (2.4); null without a token or a region. */
        fun readGrant(o: JsonObject, askedAt: Long): XboxGrant? {
            val regions = o.child("offeringSettings")?.children("regions").orEmpty().mapNotNull { r ->
                // The token goes to this address: nothing but the service's own hosts
                val base = r.text("baseUri")?.trimEnd('/')?.takeIf(::isServiceHost) ?: return@mapNotNull null
                XboxRegion(r.text("name").orEmpty(), base, r.flag("isDefault"))
            }
            if (regions.isEmpty()) return null
            return XboxGrant(o.text("gsToken") ?: return null, askedAt + (o.long("durationInSeconds") ?: 14_400) * 1000, regions)
        }

        /** Whether [address] is an HTTPS address of the streaming service. */
        fun isServiceHost(address: String): Boolean = runCatching { java.net.URI(address) }.getOrNull()
            ?.let { it.scheme == "https" && it.userInfo == null && it.host?.endsWith(".xboxlive.com") == true } == true
    }
}
