package com.limelight.xbox

/**
 * What decides whether DELOS can offer "Play from the console" (decisions 55 to 57), asked of the account's own console over Xbox's web API: what is
 * installed, a game's start, and how a command went. Debug builds only; every call is one press on the test screen, and none is repeated by itself
 * but for a token that had to be renewed. The calls are those of [XboxCommands]. Blocking.
 */
internal class XboxConsoleProbe(http: XboxHttp, tokens: XboxTokens, private val log: XboxLog, uuid: () -> String) {
    private val commands = XboxCommands(http, tokens, log, uuid)

    /**
     * Something on the console. [product]: its id in the Store. [name] and [product] are shown, never logged. [flag]: isGame as the service sent it,
     * [ABSENT] without one; [type]: its contentType; [has]: which other ids it carries.
     */
    class Installed(val product: String?, val name: String, val flag: String, val type: String, val bytes: Long, val has: List<String>) {
        val facts get() = "$type, isGame $flag, ${bytes / 100_000_000 / 10.0} GB, ${has.ifEmpty { listOf("no id") }.joinToString(" + ")}"
    }

    /**
     * Everything installed on the console [id], or the refusal as [XboxException]; null: the same question without a console, which the list allows.
     * [catalogue]: the ids of the library's games. The log gets counts and the names of the fields.
     */
    fun installed(id: String?, catalogue: Set<String>): List<Installed> {
        val entries = commands.installed(id)
        val found = entries.map { e ->
            val flag = e.get("isGame")
            Installed(e.text("oneStoreProductId")?.uppercase()?.ifEmpty { null }, e.text("name").orEmpty(),
                if (flag == null) ABSENT else if (flag.isJsonNull) "null" else XboxLog.code(flag.toString().trim('"')) ?: "unreadable",
                XboxLog.code(e.text("contentType")) ?: ABSENT, e.long("sizeInBytes") ?: 0,
                listOf("oneStoreProductId", "titleId", "aumid").filter { name -> !e.text(name).isNullOrEmpty() })
        }
        val asked = if (id == null) "without a console" else "of the console"
        counts(found, catalogue).forEach { log.line("$LIST $asked: $it") }
        log.line("$LIST $asked: fields ${entries.flatMapTo(sortedSetOf()) { it.keySet() }.mapNotNull(XboxLog::code).joinToString(" ").ifEmpty { "none" }}")
        return found
    }

    /** Asks the console [id] to open the game [product], installed or not; the operation's id for [status], null when the answer names none. */
    fun open(id: String, product: String): String? = commands.open(id, product)

    /** How the operation [operation] on the console [id] went so far, in the service's own words. */
    fun status(id: String, operation: String): List<String> {
        log.hide(id, operation)
        val o = commands.ask(STATUS) { XboxRequest(STATUS, "GET", "$HOST/opStatus", mapOf("x-xbl-contract-version" to "3", "x-xbl-opId" to operation, "x-xbl-deviceId" to id) + it) }
        return o?.children("opStatusList").orEmpty().map { node ->
            listOf("operationStatus", "succeeded", "consoleStatusCode", "xccsErrorCode", "hResult").mapNotNull { name ->
                node.get(name)?.takeIf { it.isJsonPrimitive }?.asString?.let(XboxLog::code)?.let { "$name $it" }
            }.joinToString(", ")
        }.onEach { log.line("$STATUS: $it") }
    }

    companion object {
        const val LIST = XboxCommands.INSTALLED
        const val OPEN = XboxCommands.OPEN
        const val STATUS = "operation"
        private const val HOST = "https://xccs.xboxlive.com"

        const val ABSENT = "absent"

        /** What tells games from the rest, in numbers alone; [catalogue]: the ids of the library's games, empty when it was never opened. */
        fun counts(found: List<Installed>, catalogue: Set<String>): List<String> {
            fun by(what: (Installed) -> String) = found.groupingBy(what).eachCount().toSortedMap().entries.joinToString(", ") { "${it.value} ${it.key}" }.ifEmpty { "none" }
            return listOf("${found.size} entries", "contentType: ${by { it.type }}", "isGame: ${by { it.flag }}",
                "${found.count { it.product != null }} with a product id, ${found.count { it.bytes > 1_000_000_000 }} over 1 GB",
                if (catalogue.isEmpty()) "library not loaded: open it once in DELOS, then look again" else "${found.count { it.product in catalogue }} in our library of ${catalogue.size} by product id")
        }
    }
}
