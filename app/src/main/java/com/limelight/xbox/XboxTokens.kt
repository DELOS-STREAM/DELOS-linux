package com.limelight.xbox

import com.google.gson.JsonObject

/** A region host of the streaming service (2.4). */
internal class XboxRegion(val name: String, val base: String, val default: Boolean, val testHost: String? = null)

/** The streaming service's token for one offering and the regions it is good for. */
internal class XboxGrant(val token: String, val expiresAt: Long, val regions: List<XboxRegion>, val market: String? = null, val mayChooseRegion: Boolean = false)

/** A token of Xbox Live for one relying party. */
internal class XboxLiveToken(val token: String, val userHash: String, val gamertag: String?) {
    /** The `Authorization` value of Xbox's web API. */
    val authorization get() = "XBL3.0 x=$userHash;$token"
}

/**
 * The signed-in account: owns the token chain (2.2, steps 3 to 6) and its renewal (2.3). Everything but the refresh token lives in memory
 * only. Calls are blocking and one at a time.
 */
internal class XboxTokens(private val http: XboxHttp, private val clock: XboxClock, private val store: XboxStore, private val log: XboxLog) {
    // Also here, for a device whose Keystore cannot seal: the sign-in then lasts as long as the app
    @Volatile private var refresh: String? = store.refreshToken
    /** Counts the ends of a sign-in: what a call that ran through one brings back is nobody's. */
    @Volatile private var ends = 0
    private var access: XboxAccessToken? = null
    private val grants = java.util.EnumMap<XboxOffering, XboxGrant>(XboxOffering::class.java)

    /** Which sign-in this is, for [belongs]. */
    val signIn: Int get() = ends

    val account: String? get() = store.account

    /** Whether the tokens are still those of the sign-in [signIn], or again of its [account] ([XboxStore.account]). */
    fun belongs(signIn: Int, account: String?): Boolean = signIn == ends || account != null && account == store.account

    /** Never waits for a call that runs. */
    val signedIn: Boolean get() = refresh != null

    /** Takes the tokens of a finished sign-in. */
    @Synchronized
    fun signIn(token: XboxAccessToken) {
        // Nothing of the account before, also when the answer brought no refresh token to replace its own
        forget()
        accept(token, ends)
    }

    /**
     * Forgets the sign-in, here and on the device, at once: a login that runs can take many seconds, and the app may be closed before. The
     * returned function takes it back, unless someone has signed in since.
     */
    fun signOut(): () -> Unit {
        val gone = refresh
        drop()
        synchronized(this) { forget() }
        return { restore(gone) }
    }

    private fun drop() {
        ends++
        refresh = null
        store.refreshToken = null
        store.account = null
        XboxLeftSessions.forgetNameless(store)
    }

    private fun forget() {
        drop()
        access = null
        grants.clear()
    }

    @Synchronized
    private fun restore(token: String?) {
        if (token == null || refresh != null) return
        refresh = token
        store.refreshToken = token
    }

    /** [since]: [ends] when it was asked for. */
    private fun accept(token: XboxAccessToken, since: Int, step: String = "sign-in") {
        log.hide(token.access, token.refresh)
        if (since != ends) throw XboxException(XboxFailure.SIGNED_OUT, step)
        access = token
        renewed(token)
    }

    private fun renewed(token: XboxAccessToken) = token.refresh?.let { refresh = it; store.refreshToken = it }

    /** A Microsoft access token, renewed when it has under a minute left or [anyway]. */
    private fun accessToken(anyway: Boolean = false): String {
        access?.takeIf { !anyway && clock.now() + MARGIN_MS < it.expiresAt }?.let { return it.access }
        val step = "token renewal"
        val asked = clock.now()
        val since = ends
        val answer = http.call(XboxRequest.form(step, XboxConstants.TOKEN_URL, "grant_type" to "refresh_token", "client_id" to XboxConstants.CLIENT_ID,
            "refresh_token" to kept(step), "scope" to XboxConstants.SCOPE), log)
        if (!answer.ok && errorCode(answer.body) == "invalid_grant") {
            // Microsoft no longer accepts the kept sign-in: it goes. Any other refusal keeps it
            log.line("$step: HTTP ${answer.code} invalid_grant, signed out")
            if (since == ends) signOut()
            throw XboxException(XboxFailure.SIGNED_OUT, step, answer.code, "invalid_grant")
        }
        answer.objectOrFail(step, log)
        val token = XboxSignIn.readToken(answer.body, asked) ?: throw XboxException(XboxFailure.UNREADABLE, step, answer.code)
        accept(token, since, step)
        return token.access
    }

    private fun kept(step: String) = refresh ?: throw XboxException(XboxFailure.SIGNED_OUT, step)

    private fun liveToken(party: String, anyway: Boolean = false): XboxLiveToken {
        fun user(ticket: String) = http.call(XboxRequest.json("user token", XboxConstants.USER_TOKEN_URL, CONTRACT, json(
            "RelyingParty" to "http://auth.xboxlive.com", "TokenType" to "JWT",
            "Properties" to json("AuthMethod" to "RPS", "SiteName" to "user.auth.xboxlive.com", "RpsTicket" to "d=$ticket"))), log)

        var answer = user(accessToken(anyway))
        if (answer.code == 401 && !anyway) answer = user(accessToken(anyway = true))
        val user = readLiveToken(answer.objectOrFail("user token", log), "user token")
        val step = when (party) {
            XboxConstants.WEB_PARTY -> "web token"
            XboxConstants.STORE_PARTY -> "store token"
            else -> "streaming token"
        }
        return readLiveToken(http.call(XboxRequest.json(step, XboxConstants.XSTS_URL, CONTRACT, json(
            "RelyingParty" to party, "TokenType" to "JWT",
            "Properties" to json("SandboxId" to "RETAIL", "UserTokens" to listOf(user.token)))), log).objectOrFail(step, log), step)
    }

    /** Learns which account this is, when that is not known yet ([XboxStore.account]). */
    @Synchronized
    fun learnAccount() { if (store.account == null) web() }

    private fun readLiveToken(o: JsonObject, step: String): XboxLiveToken {
        val claims = o.child("DisplayClaims")?.children("xui")?.firstOrNull()
        claims?.text("xid")?.let { id -> store.account = java.security.MessageDigest.getInstance("SHA-256").digest("delos-xbox-$id".toByteArray()).take(16).joinToString("") { "%02x".format(it) } }
        // The names of the account come with the claims: kept out of the log
        log.hide(o.text("Token"), claims?.text("uhs"), claims?.text("gtg"), claims?.text("xid"))
        return XboxLiveToken(o.text("Token") ?: throw XboxException(XboxFailure.UNREADABLE, step), claims?.text("uhs").orEmpty(), claims?.text("gtg"))
    }

    /** The grant of [offering], renewed when it has under a minute left or [anyway] (a region host refused it). Each login stands alone (2.4). */
    @Synchronized
    fun streaming(offering: XboxOffering = XboxOffering.HOME, anyway: Boolean = false): XboxGrant {
        grants[offering]?.takeIf { !anyway && clock.now() + MARGIN_MS < it.expiresAt }?.let { return it }
        val step = offering.loginStep
        val token = liveToken(XboxConstants.STREAMING_PARTY).token
        val asked = clock.now()
        val o = http.call(XboxRequest.json(step, offering.loginUrl, mapOf("x-gssv-client" to XboxConstants.STREAMING_CLIENT),
            json("token" to token, "offeringId" to offering.id)), log).objectOrFail(step, log)
        val fresh = readGrant(o, asked) ?: throw XboxException(XboxFailure.UNREADABLE, step, code = "no_token_or_region")
        log.hide(fresh.token)
        return fresh.also { grants[offering] = it }
    }

    /** The account's name on XBOX, which the web party's token states; null when it does not. */
    @Synchronized
    fun gamertag(): String? = liveToken(XboxConstants.WEB_PARTY).gamertag

    /** A token for Xbox's web API; [anyway]: from a renewed sign-in, after the API refused the one before. */
    @Synchronized
    fun web(anyway: Boolean = false): XboxLiveToken = liveToken(XboxConstants.WEB_PARTY, anyway)

    /** A token for the Store's services. */
    @Synchronized
    fun store(): XboxLiveToken = liveToken(XboxConstants.STORE_PARTY)

    /** The region of [offering] that plays: the chosen one, else the service's default. */
    fun region(offering: XboxOffering): XboxRegion = XboxRegions.of(streaming(offering).regions, store.server, clock.now())

    /** The service's own region of [offering]: the lists are the same everywhere, and a chosen region that refuses must not take them away. */
    fun home(offering: XboxOffering): XboxRegion = streaming(offering).regions.run { firstOrNull { it.default } ?: first() }

    fun refuse(region: XboxRegion) = XboxRegions.refuse(region, clock.now())

    /** A transfer token for one connection (2.2, step 6); a new refresh token in the answer replaces the kept one. */
    @Synchronized
    fun transferToken(): String {
        val step = "transfer token"
        val asked = clock.now()
        val since = ends
        val answer = http.call(XboxRequest.form(step, XboxConstants.TRANSFER_TOKEN_URL, "client_id" to XboxConstants.CLIENT_ID,
            "grant_type" to "refresh_token", "refresh_token" to kept(step), "scope" to XboxConstants.TRANSFER_SCOPE), log)
        // A refusal for this one purpose does not say that the sign-in is over: the next renewal tells
        answer.objectOrFail(step, log)
        val token = XboxSignIn.readToken(answer.body, asked) ?: throw XboxException(XboxFailure.UNREADABLE, step, answer.code)
        log.hide(token.access, token.refresh)
        if (since != ends) throw XboxException(XboxFailure.SIGNED_OUT, step)
        renewed(token)
        return token.access
    }

    companion object {
        private const val MARGIN_MS = 60_000L
        /** A name in the public DNS: no address, no port. */
        private val HOST_NAME = Regex("""(?=.*[A-Za-z])([A-Za-z0-9-]{1,63}\.)+[A-Za-z]{2,}""")
        private val CONTRACT = mapOf("x-xbl-contract-version" to "1")

        /** Reads a streaming login (2.4); null without a token or a region. */
        fun readGrant(o: JsonObject, askedAt: Long): XboxGrant? {
            val regions = o.child("offeringSettings")?.children("regions").orEmpty().mapNotNull { r ->
                // The token goes to this address: nothing but the service's own hosts
                val base = r.text("baseUri")?.trimEnd('/')?.takeIf(::isServiceHost) ?: return@mapNotNull null
                XboxRegion(r.text("name").orEmpty(), base, r.flag("isDefault"),
                    r.text("networkTestHostname")?.takeIf { HOST_NAME.matches(it) })
            }
            if (regions.isEmpty()) return null
            return XboxGrant(o.text("gsToken") ?: return null, askedAt + (o.long("durationInSeconds") ?: 14_400) * 1000, regions, o.text("market"),
                o.child("offeringSettings")?.flag("allowRegionSelection") == true)
        }

        /** Whether [address] is an HTTPS address of the streaming service. */
        fun isServiceHost(address: String): Boolean = runCatching { java.net.URI(address) }.getOrNull()
            ?.let { it.scheme == "https" && it.userInfo == null && it.host?.endsWith(".xboxlive.com") == true } == true
    }
}
