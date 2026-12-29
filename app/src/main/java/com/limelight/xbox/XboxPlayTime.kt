package com.limelight.xbox

import okhttp3.Request
import java.io.IOException

/** The port to an answer in bytes: the status and the body, IOException without an answer. Blocking. */
internal fun interface XboxBytes {
    @Throws(IOException::class)
    fun get(url: String, headers: Map<String, String>): Pair<Int, ByteArray>
}

/** The hours of the account's plan in the cloud (parts/catalog.md 3.6): a protocol buffer, asked for with a Store token. Blocking. */
internal class XboxPlayTime(private val tokens: XboxTokens, private val log: XboxLog, private val wall: () -> Long = System::currentTimeMillis, private val http: XboxBytes = OkBytes) {
    /** The answers for [market], the last one being the good one if any is; a country the service does not know is refused with 400, then the USA's. */
    fun answers(market: String): List<Pair<Int, ByteArray>> {
        val headers = mapOf("Authorization" to tokens.store().authorization, "Accept" to "application/x-protobuf", "Calling-App-Name" to "Play Xbox",
            "Calling-App-Version" to "1.0", "MS-CV" to "${java.util.UUID.randomUUID().toString().replace("-", "").take(22)}.0")
        val found = ArrayList<Pair<Int, ByteArray>>()
        for (country in listOf(market, "US").distinct()) {
            found += try {
                http.get("$URL?market=$country&offering=${XboxOffering.CLOUD.id}", headers)
            } catch (e: IOException) {
                throw XboxException(if (Thread.currentThread().isInterrupted) XboxFailure.CANCELLED else XboxFailure.NO_NETWORK, STEP)
            }
            if (found.last().first != 400) break
        }
        return found
    }

    /** The hours of the plan; null when the service names none for this account. What was bought and the games with advertisements have times of their own, which say nothing of the plan. */
    fun time(market: String): CloudTime? {
        val (status, body) = answers(market).last()
        log.line("$STEP: HTTP $status")
        if (status != 200) throw XboxException(XboxFailure.REFUSED, STEP, status, errorCode(body.decodeToString()))
        val times = times(body) ?: throw XboxException(XboxFailure.UNREADABLE, STEP, status)
        val time = times.firstOrNull { it.kind == PLAN }?.fields ?: return null
        val left = time.number(2) ?: return null
        val most = time.number(4)
        val counted = time.number(3)?.takeIf { it > 0 }
        log.line("$STEP: $left s left of ${most ?: "?"} s, counted ${counted?.let { "${wall() / 1000 - it} s ago" } ?: "at no said time"}")
        return if (left < 0) CloudTime(0, null, unlimited = true) else CloudTime((left / 60).toInt(), most?.takeIf { it > 0 }?.let { (it / 60).toInt() }, resets = RESETS[time.number(5)], leftSeconds = left.toInt(), countedAt = counted)
    }

    /** One time of the answer: its [kind] ([PLAN], [BOUGHT] or [ADVERTISEMENTS]) and its [fields]. */
    class Time(val kind: Int, val fields: List<Field>)

    /** One field of a message: its [number] with a varint, or the bytes of a text or a message inside. */
    class Field(val number: Int, val value: Long?, val bytes: ByteArray?)

    companion object {
        private const val URL = "https://contentaccess.exp.xboxservices.com/all/v1"
        private const val STEP = "play time"
        private val RESETS = mapOf(2L to CloudReset.DAILY, 3L to CloudReset.WEEKLY, 4L to CloudReset.MONTHLY)
        const val PLAN = 2
        const val BOUGHT = 3
        const val ADVERTISEMENTS = 4

        fun List<Field>.number(n: Int): Long? = firstOrNull { it.number == n }?.value

        /** The times in [body], by the description's layout; null when it is no protocol buffer. */
        fun times(body: ByteArray): List<Time>? = fields(body)?.let { root ->
            root.filter { it.number == 3 }.mapNotNull { it.bytes?.let(::fields) }
                .flatMap { entry -> entry.filter { it.number == 2 }.mapNotNull { it.bytes?.let(::fields) } }
                .flatMap { data -> data.filter { it.number in PLAN..ADVERTISEMENTS }.mapNotNull { f -> f.bytes?.let(::fields)?.let { Time(f.number, it) } } }
        }

        /** The fields of a message; null when [data] is none. */
        fun fields(data: ByteArray): List<Field>? {
            var at = 0
            fun varint(): Long? {
                var value = 0L
                for (shift in 0 until 70 step 7) {
                    val b = data.getOrNull(at++)?.toLong() ?: return null
                    if (shift < 64) value = value or ((b and 0x7F) shl shift)
                    if (b and 0x80 == 0L) return value
                }
                return null
            }
            val found = ArrayList<Field>()
            while (at < data.size) {
                val key = varint() ?: return null
                val number = (key ushr 3).toInt()
                if (number !in 1..100_000) return null
                val size = when ((key and 7).toInt()) {
                    0 -> { found += Field(number, varint() ?: return null, null); continue }
                    1 -> 8L
                    2 -> varint() ?: return null
                    5 -> 4L
                    else -> return null
                }
                if (size < 0 || size > data.size - at) return null
                found += Field(number, null, data.copyOfRange(at, at + size.toInt()))
                at += size.toInt()
            }
            return found
        }
    }
}

private object OkBytes : XboxBytes {
    override fun get(url: String, headers: Map<String, String>): Pair<Int, ByteArray> =
        xboxClient.newCall(Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()).answer { it.code to it.body.bytes() }
}
