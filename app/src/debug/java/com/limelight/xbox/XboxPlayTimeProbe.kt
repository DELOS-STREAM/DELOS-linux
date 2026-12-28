package com.limelight.xbox

import com.limelight.xbox.XboxPlayTime.Companion.fields
import com.limelight.xbox.XboxPlayTime.Companion.number
import com.limelight.xbox.XboxPlayTime.Field
import java.time.Instant

/**
 * Asks for the plan's play time in the cloud (parts/catalog.md 3.6), for the test screen: the answer is a protocol buffer whose layout is only
 * known from a description. Its times are read by that, and its shape is told as well, in case it differs. Nothing personal is in the lines:
 * texts appear by their length, long numbers not at all.
 */
internal class XboxPlayTimeProbe(private val time: XboxPlayTime, private val log: XboxLog) {
    fun lines(market: String): List<String> = time.answers(market).flatMap { (status, body) ->
        if (status == 200) listOf("HTTP 200, ${body.size} bytes") + read(body) else listOf("HTTP $status, code ${errorCode(body.decodeToString()) ?: "none"}")
    }.onEach { log.line("play time: $it") }

    companion object {
        private const val DEPTH = 6
        private val KINDS = mapOf(XboxPlayTime.PLAN to "monthly plan", XboxPlayTime.BOUGHT to "bought", XboxPlayTime.ADVERTISEMENTS to "with advertisements")
        private val RESETS = mapOf(1L to "never", 2L to "daily", 3L to "weekly", 4L to "monthly")

        fun read(body: ByteArray): List<String> {
            val root = fields(body) ?: return listOf("the answer is no protocol buffer")
            val times = XboxPlayTime.times(body).orEmpty().map { "${KINDS[it.kind]}: ${time(it.fields)}" }
            return times.ifEmpty { listOf("no play time where the description has it") } + "Shape: ${shape(root)}"
        }

        private fun time(fields: List<Field>): String {
            fun number(n: Int) = fields.number(n)
            val program = fields.firstOrNull { it.number == 1 }?.run { value?.toString() ?: XboxLog.code(bytes?.decodeToString()) }
            val updated = number(3)?.let { if (it in 1..99_999_999_999) Instant.ofEpochSecond(it).toString() else "$it" }
            return "program ${program ?: "none"}, ${minutes(number(2))} left of ${minutes(number(4))}, reset ${number(5)?.let { RESETS[it] ?: "$it" } ?: "not stated"}, updated ${updated ?: "not stated"}"
        }

        private fun minutes(seconds: Long?) = when (seconds) {
            null -> "not stated"
            -1L -> "unlimited"
            else -> "${seconds / 60} min"
        }

        /** Field numbers with their plain numbers; what is inside another one in brackets, a text by its length. */
        private fun shape(fields: List<Field>, depth: Int = 0): String = fields.joinToString(" ", "{", "}") { f ->
            "${f.number}=" + when {
                f.value != null -> if (f.value in -1..99_999_999_999) "${f.value}" else "(long)"
                else -> f.bytes!!.takeIf { it.isNotEmpty() && depth < DEPTH }?.let(::fields)?.let { shape(it, depth + 1) } ?: "(${f.bytes.size} bytes)"
            }
        }
    }
}
