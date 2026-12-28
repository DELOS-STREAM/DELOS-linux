package com.limelight.xbox

/**
 * The only way the Xbox code writes to a log. Callers write steps, states, HTTP statuses and error codes; as a second safety net every
 * value handed to [hide] (tokens, codes, names, ids, connection credentials) and everything that looks like one is replaced before a line
 * reaches [sink].
 */
internal class XboxLog(private val sink: (String) -> Unit) {
    // The longest first: a value that contains another one goes whole
    private val hidden = java.util.TreeSet(compareByDescending(String::length).thenBy { it })

    /** Never lets [values] into a line from now on. */
    fun hide(vararg values: String?) = synchronized(hidden) {
        // A one or two character name would only punch holes into every line; it is never written anyway
        for (value in values) if (value != null && value.length > 2) hidden += value
    }

    fun line(text: String) = sink(clean(text))

    /** [text] without anything secret. */
    fun clean(text: String): String {
        var result = text
        synchronized(hidden) { hidden.forEach { result = result.replace(it, REMOVED, ignoreCase = true) } }
        for (pattern in SECRET_LOOKS) result = pattern.replace(result, REMOVED)
        return result
    }

    companion object {
        const val REMOVED = "(removed)"

        private val SECRET_LOOKS = listOf(
            Regex("""(?i)\b(bearer|XBL3\.0)\s+\S+"""),
            // Ids of consoles, users and sessions
            Regex("""(?i)\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b"""),
            Regex("""(?i)\b[0-9A-F]{16}\b"""),
            // Tokens: long runs of Base64 or JWT characters
            Regex("""[A-Za-z0-9_\-+=.!*]{40,}"""),
            // Addresses
            Regex("""\b\d{1,3}(\.\d{1,3}){3}\b"""),
            Regex("""(?i)(?<![0-9a-z:])[0-9a-f]{0,4}(:[0-9a-f]{0,4}){3,7}(?![0-9a-z:])"""),
        )

        /**
         * The fields of [o] for a log: numbers, booleans and codes with their values, of every other text only its name; without [codes] of every
         * text only its name (an answer about a game, whose name may look like a code).
         */
        fun fields(o: com.google.gson.JsonObject, codes: Boolean = true): String = o.entrySet().joinToString(", ", "{", "}") { (name, value) ->
            (code(name) ?: "?") + when {
                value.isJsonObject -> " " + fields(value.asJsonObject, codes)
                value.isJsonArray -> " [${value.asJsonArray.size()}]"
                value.isJsonNull -> " null"
                value.asJsonPrimitive.isString -> " " + (code(value.asString).takeIf { codes } ?: "(text)")
                else -> " ${value.asString}"
            }
        }

        /** An error code as a service gives it, when it looks like one; never free text. */
        fun code(value: String?): String? = value?.takeIf { it.length <= 64 && it.isNotEmpty() && it.all { c -> c.isLetterOrDigit() || c == '_' || c == '.' || c == '-' } }
    }
}
