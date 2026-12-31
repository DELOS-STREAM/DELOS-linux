package com.limelight.ps.remote

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.limelight.online.accountHttp
import com.limelight.online.fetch
import com.limelight.ps.PsException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64

/** A console of the PSN account (9.3). */
data class PsnConsole(val duid: String, val name: String, val remotePlay: Boolean)

/**
 * The PSN calls of internet play (9.3, 9.5, 9.6, 9.12). Every call asks [token] for the access token, so a call long after the start
 * (leaving the session after an hour's stream) uses a refreshed one, not the one the session began with. Blocking.
 */
class PsnApi(val token: () -> String, private val client: OkHttpClient = accountHttp, private val base: String = BASE) {

    private fun call(request: Request.Builder, what: String): JsonElement? {
        val r = client.fetch(request.header("Authorization", "Bearer ${token()}").build())
        if (r.code == 401) throw PsnSignInNeeded("$what: HTTP 401")
        if (!r.ok) throw PsException("$what: HTTP ${r.code}", httpStatus = r.code)
        return if (r.body.isBlank()) null else runCatching { JsonParser.parseString(r.body) }.getOrNull()
    }

    private fun post(url: String, json: String, what: String, userAgent: String? = null): JsonElement? =
        call(Request.Builder().url(url).post(json.toRequestBody(JSON)).apply { userAgent?.let { header("User-Agent", it) } }, what)

    /** The account's PS5 consoles (9.3). */
    fun consoles(): List<PsnConsole> {
        val o = call(Request.Builder().url("$base/api/cloudAssistedNavigation/v2/users/me/clients?platform=PS5&includeFields=device&limit=10&offset=0")
            .header("Accept-Language", "jp"), "PSN consoles")
        return parseConsoles(o)
    }

    /** Creates the remote play session (9.5); returns its id and our numeric account id. */
    fun createSession(pushContextId: String): Pair<String, String> {
        val o = post("$base/api/sessionManager/v1/remotePlaySessions", createSessionBody(pushContextId), "PSN session")
        return parseSession(o) ?: throw PsException("PSN session: no session id")
    }

    /** The start command for a PS5 (9.5): wakes the console and asks it to join [sessionId]. */
    fun startPs5(consoleDuid: String, accountId: String, sessionId: String, data1: ByteArray, data2: ByteArray) {
        post("$base/api/cloudAssistedNavigation/v2/users/me/commands", startBody(consoleDuid, accountId, sessionId, data1, data2), "PSN start",
            userAgent = "RpNetHttpUtilImpl")
    }

    /** Sends a session message to the console (9.6). */
    fun sendMessage(sessionId: String, accountId: String, consoleDuid: String, message: PsnSessionMessage) {
        post("$base/api/sessionManager/v1/remotePlaySessions/$sessionId/sessionMessage", messageBody(accountId, consoleDuid, message), "PSN message")
    }

    /** Leaves the session (9.12). */
    fun leave(sessionId: String) {
        call(Request.Builder().url("$base/api/sessionManager/v1/remotePlaySessions/$sessionId/members/me").delete(), "PSN leave")
    }

    /** The push server's host name (9.4 step 1). */
    fun pushServer(url: String = PUSH_SERVER_URL): String {
        val o = call(Request.Builder().url(url), "PSN push server")
        val host = (o as? JsonObject)?.get("fqdn")?.asString ?: throw PsException("PSN push server: no fqdn")
        if (!isPushHost(host)) throw PsException("PSN push server: not Sony's")
        return host
    }

    companion object {
        const val BASE = "https://web.np.playstation.com"
        const val PUSH_SERVER_URL = "https://mobile-pushcl.np.communication.playstation.net/np/serveraddr?version=2.1&fields=keepAliveStatus&keepAliveStatusType=3"
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val PUSH_HOST = Regex("([A-Za-z0-9-]+\\.)+playstation\\.net", RegexOption.IGNORE_CASE)

        /** Whether the access token may go to [host]: a plain name under Sony's domain (`44-234-166-159-pushcl.np.communication.playstation.net`). */
        fun isPushHost(host: String): Boolean = PUSH_HOST.matches(host)

        fun parseConsoles(o: JsonElement?): List<PsnConsole> {
            val clients = (o as? JsonObject)?.get("clients")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
            return clients.mapNotNull { e ->
                val c = e.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val duid = c.get("duid")?.asString ?: return@mapNotNull null
                val device = c.get("device")?.takeIf { it.isJsonObject }?.asJsonObject
                val features = device?.get("enabledFeatures")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asString }.orEmpty()
                PsnConsole(duid.lowercase(), device?.get("name")?.asString.orEmpty(), "remotePlay" in features)
            }
        }

        fun createSessionBody(pushContextId: String): String = JsonObject().apply {
            add("remotePlaySessions", JsonArray().apply { add(JsonObject().apply {
                add("members", JsonArray().apply { add(JsonObject().apply {
                    addProperty("accountId", "me"); addProperty("deviceUniqueId", "me"); addProperty("platform", "me")
                    add("pushContexts", JsonArray().apply { add(JsonObject().apply { addProperty("pushContextId", pushContextId) }) })
                }) })
            }) })
        }.toString()

        /** Session id and account id (number or string in the answer: both accepted, 9.5). */
        fun parseSession(o: JsonElement?): Pair<String, String>? = runCatching {
            val s = (o as JsonObject).getAsJsonArray("remotePlaySessions")[0].asJsonObject
            val account = s.getAsJsonArray("members")[0].asJsonObject.get("accountId").asJsonPrimitive
            s.get("sessionId").asString to (if (account.isNumber) account.asNumber.toString() else account.asString)
        }.getOrNull()?.takeIf { it.second.all(Char::isDigit) && it.second.isNotEmpty() }

        fun startBody(consoleDuid: String, accountId: String, sessionId: String, data1: ByteArray, data2: ByteArray): String {
            require(accountId.isNotEmpty() && accountId.all(Char::isDigit))
            val b64 = Base64.getEncoder()
            val initial = JsonObject().apply {
                // The account id is a number in initialParams; written as the digits PSN gave, never through a double
                add("accountId", com.google.gson.JsonPrimitive(com.google.gson.internal.LazilyParsedNumber(accountId)))
                addProperty("roomId", 0)
                addProperty("sessionId", sessionId)
                addProperty("clientType", "Windows")
                addProperty("data1", b64.encodeToString(data1))
                addProperty("data2", b64.encodeToString(data2))
            }.toString()
            return JsonObject().apply {
                add("commandDetail", JsonObject().apply {
                    addProperty("commandType", "remotePlay")
                    addProperty("duid", consoleDuid.lowercase())
                    addProperty("messageDestination", "SQS")
                    add("parameters", JsonObject().apply { addProperty("initialParams", initial) })
                    addProperty("platform", "PS5")
                })
            }.toString()
        }

        fun messageBody(accountId: String, consoleDuid: String, message: PsnSessionMessage): String = JsonObject().apply {
            addProperty("channel", "remote_play:1")
            addProperty("payload", PsnSessionMessage.payload(message))
            add("to", JsonArray().apply { add(JsonObject().apply {
                addProperty("accountId", accountId); addProperty("deviceUniqueId", consoleDuid.lowercase()); addProperty("platform", "PS5")
            }) })
        }.toString()

        /** customData1 (9.5): base64 of base64 text; the first 16 bytes of the inner value. */
        fun customData1(text: String): ByteArray? = runCatching {
            val inner = String(Base64.getDecoder().decode(text.trim()), Charsets.US_ASCII).trim()
            Base64.getDecoder().decode(inner)
        }.getOrNull()?.takeIf { it.size >= 16 }?.copyOf(16)
    }
}

/** The PSN token was refused: signing in again is needed (9.12). */
class PsnSignInNeeded(message: String) : Exception(message)
