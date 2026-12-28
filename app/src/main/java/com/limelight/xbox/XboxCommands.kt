package com.limelight.xbox

/** Commands to a console of the account over Xbox's web API (4.2), without a session. Blocking. */
internal class XboxCommands(private val http: XboxHttp, private val tokens: XboxTokens, private val log: XboxLog, private val uuid: () -> String) {
    /**
     * Turns the console [id] off, which with its power mode Sleep puts it to sleep. Returns when the service accepted it, else throws
     * [XboxException]. The log gets the status and the names, numbers and codes of the answer.
     */
    fun turnOff(id: String) {
        log.hide(id)
        val body = json("destination" to "Xbox", "type" to "Power", "command" to "TurnOff", "sessionId" to uuid(), "sourceId" to "com.microsoft.smartglass",
            "parameters" to emptyList<String>(), "linkedXboxId" to id)
        fun ask(anyway: Boolean) = http.call(XboxRequest.json(STEP, XboxConstants.COMMANDS_URL, XboxConstants.COMMAND_HEADERS + mapOf(
            "Authorization" to tokens.web(anyway).authorization, "Accept" to XboxRequest.JSON), body), log)

        var answer = ask(anyway = false)
        if (answer.code == 401) {
            log.line("$STEP: HTTP 401, renewing the token once")
            answer = ask(anyway = true)
        }
        if (!answer.ok) answer.objectOrFail(STEP, log)
        // The answer to a command that was taken may be empty; one with a text may still say that the command was not
        val o = parseObject(answer.body)
        log.line("$STEP: HTTP ${answer.code} ${o?.let(XboxLog::fields).orEmpty()}")
        val status = o?.child("status")?.text("errorCode")
        if (status != null && !status.equals("OK", ignoreCase = true)) throw XboxException(XboxFailure.REFUSED, STEP, answer.code, XboxLog.code(status))
    }

    companion object { const val STEP = "turn off" }
}
