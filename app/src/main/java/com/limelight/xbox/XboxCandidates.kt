package com.limelight.xbox

/** One ICE candidate as text ("candidate:…", without the "a=") and the media section it came with. Holds addresses: never logged whole. */
internal class XboxCandidate(val text: String, val mid: String = "0") {
    private val parts = text.removePrefix("candidate:").trim().split(Regex("\\s+"))
    val transport: String get() = parts.getOrElse(2) { "" }.lowercase()
    val priority: Long get() = parts.getOrNull(3)?.toLongOrNull() ?: 0
    val address: String get() = parts.getOrElse(4) { "" }
    val port: Int get() = parts.getOrNull(5)?.toIntOrNull() ?: 0
    val type: String get() = parts.getOrNull(7)?.takeIf { parts[6] == "typ" }.orEmpty()
    val valid: Boolean get() = text.startsWith("candidate:") && address.isNotEmpty() && port in 1..65535 && type.isNotEmpty()

    /** The cloud's first candidate may be one that carries no media (5.4, step 3): then another one follows. */
    val placeholder: Boolean get() = priority <= 1000 && XboxAddress.ipv4(address)?.let { (a, b) -> a == 13 && b in 104..107 } == true

    /** What may be logged: the type and the kind of address, without the address. */
    val kind: String get() = "${XboxLog.code(type) ?: "unknown"} ${if (transport == "tcp") "TCP " else ""}${XboxAddress.kind(address)}"
}

/** Reads IP addresses from text without ever asking a name server. */
internal object XboxAddress {
    /** The eight groups of an IPv6 address, or null when [text] is none. */
    fun groups(text: String): List<Int>? {
        val bare = text.substringBefore('%').lowercase()
        if (':' !in bare) return null
        val halves = bare.split("::")
        if (halves.size > 2) return null
        // An IPv4 address may only be the end of the whole
        fun read(half: String, last: Boolean): List<Int>? {
            if (half.isEmpty()) return emptyList()
            return half.split(':').flatMapIndexed { i, group ->
                val v4 = if (last && '.' in group && i == half.count { it == ':' }) ipv4(group) else null
                when {
                    v4 != null -> listOf(v4[0] shl 8 or v4[1], v4[2] shl 8 or v4[3])
                    group.length in 1..4 && group.all { it.isDigit() || it in 'a'..'f' } -> listOf(group.toInt(16))
                    else -> return null
                }
            }
        }
        val head = read(halves[0], last = halves.size == 1) ?: return null
        if (halves.size == 1) return head.takeIf { it.size == 8 }
        val tail = read(halves[1], last = true) ?: return null
        val gap = 8 - head.size - tail.size
        return if (gap < 1) null else head + List(gap) { 0 } + tail
    }

    fun ipv4(text: String): List<Int>? = text.split('.').map { part -> part.takeIf { it.length in 1..3 && it.all(Char::isDigit) }?.toInt()?.takeIf { it <= 255 } ?: return null }
        .takeIf { it.size == 4 }

    /** The IPv4 address and UDP port inside a Teredo address (2001:0::/32, RFC 4380 section 4); null for any other address. */
    fun teredo(text: String): Pair<String, Int>? {
        val g = groups(text) ?: return null
        if (g[0] != 0x2001 || g[1] != 0) return null
        val port = g[5] xor 0xFFFF
        val high = g[6] xor 0xFFFF
        val low = g[7] xor 0xFFFF
        return "${high shr 8}.${high and 0xFF}.${low shr 8}.${low and 0xFF}" to port
    }

    fun kind(text: String): String {
        ipv4(text)?.let { (a, b) ->
            return when {
                a == 10 || a == 192 && b == 168 || a == 172 && b in 16..31 -> "IPv4 local network"
                a == 169 && b == 254 -> "IPv4 link-local"
                a == 127 -> "IPv4 loopback"
                a == 100 && b in 64..127 -> "IPv4 carrier network"
                else -> "IPv4 internet"
            }
        }
        val g = groups(text) ?: return "name"
        return when {
            g[0] == 0x2001 && g[1] == 0 -> "IPv6 Teredo"
            g[0] and 0xFFC0 == 0xFE80 -> "IPv6 link-local"
            g[0] and 0xFE00 == 0xFC00 -> "IPv6 local network"
            else -> "IPv6 internet"
        }
    }

    /** Whether [text] is an IPv6 address that reaches beyond this link. */
    fun routedIpv6(text: String): Boolean = groups(text)?.let { it[0] and 0xFFC0 != 0xFE80 && it.any { group -> group != 0 } } == true
}

/** The exchange format of candidates and what DELOS does with the console's (5.4). */
internal object XboxCandidates {
    const val END = "a=end-of-candidates"
    /** The port a console listens on besides the one it announces. */
    private const val CONSOLE_PORT = 9002

    /** The console's candidates in an `exchangeResponse`, and whether they are all. */
    class Batch(val candidates: List<XboxCandidate>, val complete: Boolean)

    /** The body that carries our candidates: each entry is itself JSON text; the last one says that these are all. */
    fun body(candidates: List<XboxCandidate>, usernameFragment: String): String {
        fun entry(text: String, mid: String) = json("candidate" to text, "sdpMid" to mid, "sdpMLineIndex" to (mid.toIntOrNull() ?: 0),
            "usernameFragment" to usernameFragment).toString()
        return json("messageType" to "iceCandidate",
            "candidate" to candidates.map { entry(it.text, it.mid) } + entry(END, candidates.firstOrNull()?.mid ?: "0")).toString()
    }

    /** Reads an `exchangeResponse` text; null when it is not a list of candidates. */
    fun read(exchange: String): Batch? {
        val entries = runCatching { com.google.gson.JsonParser.parseString(exchange).asJsonArray }.getOrNull() ?: return null
        var complete = false
        val found = entries.mapNotNull { element ->
            // Seen as objects; an entry that is JSON text, as we send them, is read as well
            val o = element as? com.google.gson.JsonObject ?: runCatching { parseObject(element.asString) }.getOrNull() ?: return@mapNotNull null
            val text = o.text("candidate").orEmpty().trim().removePrefix("a=")
            if (text.startsWith("end-of-candidates")) { complete = true; return@mapNotNull null }
            XboxCandidate(text, o.text("sdpMid")?.ifEmpty { null } ?: o.long("sdpMLineIndex")?.toString() ?: "0").takeIf { it.valid }
        }
        return Batch(found, complete)
    }

    /**
     * The candidates to try for the ones the console sent: TCP ones go; a Teredo address also gives the console's own IPv4 address on the
     * port inside it and on [CONSOLE_PORT]; the Teredo address itself stays only when this device has IPv6 ([ipv6]).
     */
    fun expand(remote: List<XboxCandidate>, ipv6: Boolean): List<XboxCandidate> {
        val result = LinkedHashMap<String, XboxCandidate>()
        fun add(c: XboxCandidate) = result.putIfAbsent("${c.address} ${c.port}", c)
        for (c in remote) {
            if (c.transport != "udp" || " tcptype " in c.text) continue
            val inner = XboxAddress.teredo(c.address)
            if (inner == null || ipv6) add(c)
            if (inner == null) continue
            val (address, port) = inner
            if (port != 0) add(host("teredo1", address, port, c.priority, c.mid))
            add(host("teredo2", address, CONSOLE_PORT, c.priority - 1, c.mid))
        }
        return result.values.toList()
    }

    /** Host candidates from the session's configuration (5.4, step 4): the console's own addresses. */
    fun fromConfiguration(serverDetails: com.google.gson.JsonObject): List<XboxCandidate> {
        val result = ArrayList<XboxCandidate>()
        serverDetails.text("ipV4Address")?.takeIf { XboxAddress.ipv4(it) != null }?.let { address ->
            serverDetails.long("ipV4Port")?.toInt()?.takeIf { it in 1..65535 }?.let { result += host("config1", address, it, CONFIGURED_PRIORITY, "0") }
            result += host("config2", address, CONSOLE_PORT, CONFIGURED_PRIORITY - 1, "0")
        }
        serverDetails.text("ipV6Address")?.takeIf { XboxAddress.groups(it) != null }?.let { address ->
            serverDetails.long("ipV6Port")?.toInt()?.takeIf { it in 1..65535 }?.let { result += host("config3", address, it, CONFIGURED_PRIORITY - 2, "0") }
        }
        return result
    }

    private const val CONFIGURED_PRIORITY = 2_113_929_216L

    private fun host(foundation: String, address: String, port: Int, priority: Long, mid: String) =
        XboxCandidate("candidate:$foundation 1 UDP ${priority.coerceIn(1, Int.MAX_VALUE.toLong())} $address $port typ host", mid)
}
