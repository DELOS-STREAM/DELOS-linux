package com.limelight.xbox

import com.google.gson.JsonObject
import com.limelight.online.HttpsAnswer

/** A console of the account (4.1). [id] and [name] are personal: shown, never logged. */
internal class XboxConsole(val id: String, val name: String, val type: String, val power: String, val awayWarning: Boolean, val wirelessWarning: Boolean) {
    /** Everything about it that may be logged. */
    override fun toString() = "$type, power $power, outOfHomeWarning $awayWarning, wirelessWarning $wirelessWarning"
}

/** The calls to a region host (3.1) and the console lists (4.1). Blocking. */
internal class XboxApi(private val http: XboxHttp, private val tokens: XboxTokens, val identity: XboxIdentity, private val log: XboxLog,
                       val offering: XboxOffering = XboxOffering.HOME) {
    /** The region host in use; set by [consoles], of a cloud by [cloudBase]. */
    var base: String? = null
        private set

    private fun request(step: String, method: String, url: String, body: JsonObject?, token: String, limitMs: Long) = XboxRequest(step, method, url, mapOf(
        "Authorization" to "Bearer $token", "Accept" to XboxRequest.JSON, "Content-Type" to XboxRequest.JSON,
        "X-Gssv-Client" to XboxConstants.STREAMING_CLIENT, "X-MS-Device-Info" to identity.deviceInfo), body?.toString(), limitMs = limitMs)

    /** The same account at another offering. */
    fun at(other: XboxOffering): XboxApi = if (other == offering) this else XboxApi(http, tokens, identity, log, other)

    /** The cloud region in use, for the report. */
    var region: XboxRegion? = null
        private set

    /** The chosen region refused this start: the service's own plays. */
    private var home = false

    /** The host of the cloud's region that plays (2.4, [XboxRegions]); from now on the one in use. */
    fun cloudBase(): String = (if (home) tokens.home(offering) else tokens.region(offering)).also { region = it; base = it.base }.base

    /** [cloudBase], and the service's own region where the player chose another one: a session may stand in either. */
    fun cloudBases(): List<String> = listOf(cloudBase(), tokens.home(offering).base).distinct()

    /**
     * The region in use refused a start: the service's default is in use from now on, and the one that refused is returned. Null when that was the
     * default. Whether the refusal was the region's own shows only when the default starts ([XboxTokens.refuse]).
     */
    fun leaveRegion(): XboxRegion? {
        val refusing = region?.takeUnless { it.default } ?: return null
        home = true
        cloudBase()
        return refusing.takeIf { region?.name != it.name }
    }

    private class Owner(val signIn: Int, val account: String?, val grant: XboxGrant)
    @Volatile private var owner: Owner? = null

    /**
     * A session was started: from now on every call here is made for the account that is signed in now, also after it signed out or another one
     * signed in. Its last grant, good for hours, then ends the session; it is kept in memory only.
     */
    fun keepAccount() { owner = Owner(tokens.signIn, tokens.account, tokens.streaming(offering)) }

    /** Null when a renewed one is wanted ([anyway]) and the account is no longer there to renew it. */
    private fun grant(anyway: Boolean = false): XboxGrant? {
        val mine = owner ?: return tokens.streaming(offering, anyway)
        fun there() = tokens.belongs(mine.signIn, mine.account)
        if (there()) try {
            val now = tokens.streaming(offering, anyway)
            if (there()) return now.also { owner = Owner(mine.signIn, mine.account ?: tokens.account, it) }
        } catch (e: XboxException) {
            if (e.failure != XboxFailure.SIGNED_OUT) throw e
        }
        return mine.grant.takeUnless { anyway }
    }

    /** One call to a region host; a refused token (401, 403) is renewed and the call repeated once. */
    fun send(step: String, method: String, url: String, body: JsonObject? = null, limitMs: Long = 15_000): HttpsAnswer {
        val answer = http.call(request(step, method, url, body, grant()!!.token, limitMs), log)
        if (answer.code != 401 && answer.code != 403) return answer
        val renewed = grant(anyway = true) ?: return answer
        log.line("$step: HTTP ${answer.code}, renewed the token once")
        return http.call(request(step, method, url, body, renewed.token, limitMs), log)
    }

    /**
     * The account's consoles: from the default region, else from the first other region that has some (that region is kept), else from
     * Xbox's device list.
     */
    fun consoles(): List<XboxConsole> {
        val regions = tokens.streaming(offering).regions.sortedByDescending { it.default }
        base = regions.first().base
        for ((index, region) in regions.withIndex()) {
            val step = "console list"
            val found = try {
                read(send(step, "GET", "${region.base}/v6/servers/home?mr=50").objectOrFail(step, log), "results", "serverId")
            } catch (e: XboxException) {
                // The default region's failure is the list's; another region is only a further try
                if (index == 0) throw e
                continue
            }
            if (found.isNotEmpty()) {
                base = region.base
                log.line("console list: ${found.size} from ${if (region.default) "the default region" else "another region"}")
                return found.also(::note)
            }
        }
        val step = "device list"
        val answer = http.call(XboxRequest(step, "GET", XboxConstants.DEVICE_LIST_URL,
            mapOf("Authorization" to tokens.web().authorization, "x-xbl-contract-version" to "2", "Accept" to XboxRequest.JSON)), log)
        return read(answer.objectOrFail(step, log), "result", "id").also { log.line("device list: ${it.size}") }.also(::note)
    }

    private fun note(consoles: List<XboxConsole>) = consoles.forEachIndexed { i, console -> log.line("console ${i + 1}: $console") }

    private fun read(o: JsonObject, list: String, id: String): List<XboxConsole> = o.children(list).mapNotNull { c ->
        log.hide(c.text(id), c.text("deviceName"), c.text("serverName"), c.text("name"))
        val nameKey = NAME_KEYS.firstOrNull { !c.text(it).isNullOrBlank() }
        log.line("a console's name is in ${nameKey ?: "no known field"}")
        XboxConsole(c.text(id) ?: return@mapNotNull null, nameKey?.let(c::text) ?: "XBOX",
            XboxLog.code(c.text("consoleType")) ?: "unknown", XboxLog.code(c.text("powerState")) ?: "unknown",
            c.flag("outOfHomeWarning"), c.flag("wirelessWarning"))
    }

    private companion object {
        val NAME_KEYS = listOf("deviceName", "serverName", "name")
    }
}
