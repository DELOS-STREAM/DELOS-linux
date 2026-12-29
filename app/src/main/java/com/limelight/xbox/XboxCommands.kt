package com.limelight.xbox

import com.google.gson.JsonObject

/**
 * Questions and commands to a console of the account over Xbox's web API (4.2), without a session. Each returns when the service accepted it, else
 * throws [XboxException]; none is repeated by itself but for a token that had to be renewed. The calls are those of the MIT-licensed
 * xbox-webapi-python (`smartglass`). Blocking.
 */
internal class XboxCommands(private val http: XboxHttp, private val tokens: XboxTokens, private val log: XboxLog, private val uuid: () -> String) {
    /** Turns the console [id] off, which with its power mode Sleep puts it to sleep. */
    fun turnOff(id: String) { command(TURN_OFF, id, "Power", "TurnOff", emptyList<String>()) }

    /**
     * Has the console [id] open the game [product]: one that is installed starts, for another one the console shows its page in the Store, where the
     * player decides. [wanted] is asked right before the command goes out. The operation's id for its status, null when the answer names none.
     */
    fun open(id: String, product: String, wanted: () -> Boolean = { true }): String? {
        log.hide(product)
        return command(OPEN, id, "Shell", "ActivateApplicationWithOneStoreProductId", listOf(json("oneStoreProductId" to product)), wanted)?.text("opId")
    }

    /** What is installed on the console [id], for every account on it, as the service lists it; null: asked without naming a console. */
    fun installed(id: String?): List<JsonObject> {
        id?.let { log.hide(it) }
        return ask(INSTALLED) { XboxRequest(INSTALLED, "GET", XboxConstants.INSTALLED_URL + id?.let { "?deviceId=${java.net.URLEncoder.encode(it, "UTF-8")}" }.orEmpty(), XboxConstants.COMMAND_HEADERS + it) }
            ?.children("result") ?: throw XboxException(XboxFailure.UNREADABLE, INSTALLED, 200)
    }

    /** The product ids of the games among [installed]. */
    fun games(id: String): Set<String> {
        val entries = installed(id)
        // isGame is in none of them (the owner's Series X, 2026-12-29); add-ons and apps have a type of their own
        val games = entries.filter { it.text("contentType").equals("Game", ignoreCase = true) }.mapNotNullTo(HashSet()) { it.text("oneStoreProductId")?.uppercase()?.ifEmpty { null } }
        log.line("$INSTALLED: ${entries.size} entries, ${games.size} games")
        return games
    }

    private fun command(step: String, id: String, type: String, command: String, parameters: List<Any>, wanted: () -> Boolean = { true }): JsonObject? {
        log.hide(id)
        val body = json("destination" to "Xbox", "type" to type, "command" to command, "sessionId" to uuid(), "sourceId" to "com.microsoft.smartglass", "parameters" to parameters, "linkedXboxId" to id)
        return ask(step) {
            if (!wanted()) throw XboxException(XboxFailure.CANCELLED, step)
            XboxRequest.json(step, XboxConstants.COMMANDS_URL, XboxConstants.COMMAND_HEADERS + it, body)
        }
    }

    /** Sends the request of [step], made with the headers of the sign-in. The log gets the status and the names, numbers and codes of the answer. */
    fun ask(step: String, request: (Map<String, String>) -> XboxRequest): JsonObject? {
        fun send(anyway: Boolean) = http.call(request(mapOf("Authorization" to tokens.web(anyway).authorization, "Accept" to XboxRequest.JSON)), log)
        var answer = send(anyway = false)
        if (answer.code == 401) {
            log.line("$step: HTTP 401, renewing the token once")
            answer = send(anyway = true)
        }
        if (!answer.ok) answer.objectOrFail(step, log)
        // The answer to a command that was taken may be empty; one with a text may still say that the command was not
        // It also describes the console: a name of one word would pass for a code
        val o = parseObject(answer.body)?.apply { remove("destination") }
        log.hide(o?.text("opId"), o?.text("agentUserId"))
        log.line("$step: HTTP ${answer.code} ${o?.let(XboxLog::fields).orEmpty()}")
        val status = o?.child("status")?.text("errorCode")
        if (status != null && !status.equals("OK", ignoreCase = true)) throw XboxException(XboxFailure.REFUSED, step, answer.code, XboxLog.code(status))
        return o
    }

    companion object {
        const val TURN_OFF = "turn off"
        const val OPEN = "open on console"
        const val INSTALLED = "installed list"
    }
}
