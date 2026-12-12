package com.limelight.ps.remote

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.Base64

/** A hole punch candidate (9.6, 9.7). */
data class PsCandidate(val type: Type, val addr: String, val port: Int, val mappedAddr: String = "0.0.0.0", val mappedPort: Int = 0) {
    enum class Type { STATIC, LOCAL, STUN, DERIVED }

    fun json(): JsonObject = JsonObject().apply {
        addProperty("type", type.name); addProperty("addr", addr); addProperty("mappedAddr", mappedAddr)
        addProperty("port", port); addProperty("mappedPort", mappedPort)
    }

    companion object {
        fun of(o: JsonObject): PsCandidate? = runCatching {
            PsCandidate(Type.valueOf(o.get("type").asString), o.get("addr").asString, o.get("port").asInt,
                o.get("mappedAddr")?.asString ?: "0.0.0.0", o.get("mappedPort")?.asInt ?: 0)
        }.getOrNull()
    }
}

/** A signalling message (9.6): OFFER, RESULT, ACCEPT or TERMINATE, as the console sent it or as we send it. */
data class PsnSessionMessage(
    val action: String,
    val reqId: Int,
    val error: Int = 0,
    val sid: Int = 0,
    val peerSid: Int = 0,
    val natType: Int = 0,
    val candidates: List<PsCandidate> = emptyList(),
    /** base64 of 20 bytes in an OFFER; empty in ACCEPT. */
    val localHashedId: String = "",
    val accountId: String = "",
) {
    val hashedId: ByteArray? get() = runCatching { Base64.getDecoder().decode(localHashedId) }.getOrNull()?.takeIf { it.size == 20 }

    /** The message JSON (the text after `body=`). */
    fun json(): String = JsonObject().apply {
        addProperty("action", action)
        addProperty("reqId", reqId)
        addProperty("error", error)
        add("connRequest", if (action == RESULT || action == TERMINATE) JsonObject() else JsonObject().apply {
            addProperty("sid", sid)
            addProperty("peerSid", peerSid)
            addProperty("skey", ZERO_SKEY)
            addProperty("natType", natType)
            add("candidate", JsonArray().apply { candidates.forEach { add(it.json()) } })
            addProperty("defaultRouteMacAddr", "")
            add("localPeerAddr", JsonObject().apply { addProperty("accountId", accountId); addProperty("platform", "REMOTE_PLAY") })
            addProperty("localHashedId", localHashedId)
        })
    }.toString()

    companion object {
        const val OFFER = "OFFER"
        const val RESULT = "RESULT"
        const val ACCEPT = "ACCEPT"
        const val TERMINATE = "TERMINATE"
        private val ZERO_SKEY = Base64.getEncoder().encodeToString(ByteArray(16))

        /** The payload string of a session message: `ver=1.0, type=text, body=<json>`. */
        fun payload(message: PsnSessionMessage) = "ver=1.0, type=text, body=${message.json()}"

        /**
         * Reads a payload the console sent; null when it is not a message. Sony's `"localPeerAddr":` without a value is repaired
         * (9.6, Receiving).
         */
        fun parse(payload: String): PsnSessionMessage? {
            val at = payload.indexOf("body=")
            if (at < 0) return null
            val text = repair(payload.substring(at + 5))
            val o = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull() ?: return null
            val action = o.get("action")?.takeIf { it.isJsonPrimitive }?.asString ?: return null
            val req = o.get("connRequest")?.takeIf { it.isJsonObject }?.asJsonObject
            fun int(name: String) = runCatching { req?.get(name)?.asInt }.getOrNull() ?: 0
            val candidates = req?.get("candidate")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { e -> e.takeIf { it.isJsonObject }?.asJsonObject?.let(PsCandidate::of) }.orEmpty()
            return PsnSessionMessage(action, runCatching { o.get("reqId").asInt }.getOrDefault(0), runCatching { o.get("error").asInt }.getOrDefault(0),
                int("sid"), int("peerSid"), int("natType"), candidates,
                runCatching { req?.get("localHashedId")?.asString }.getOrNull().orEmpty())
        }

        /** Inserts `{}` after `"localPeerAddr":` when no object follows. */
        internal fun repair(json: String): String {
            val key = "\"localPeerAddr\":"
            val out = StringBuilder()
            var from = 0
            while (true) {
                val at = json.indexOf(key, from)
                if (at < 0) { out.append(json, from, json.length); break }
                val end = at + key.length
                out.append(json, from, end)
                var i = end
                while (i < json.length && json[i] == ' ') i++
                if (i >= json.length || json[i] != '{') out.append("{}")
                from = end
            }
            return out.toString()
        }
    }
}
