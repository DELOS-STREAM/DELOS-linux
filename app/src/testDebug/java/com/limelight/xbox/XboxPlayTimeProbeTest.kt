package com.limelight.xbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XboxPlayTimeProbeTest {
    private fun varint(value: Long): ByteArray {
        var rest = value
        val out = ArrayList<Byte>()
        do {
            val more = rest ushr 7 != 0L
            out += ((rest and 0x7F) or if (more) 0x80 else 0).toByte()
            rest = rest ushr 7
        } while (more)
        return out.toByteArray()
    }
    private fun number(n: Int, value: Long) = varint(n * 8L) + varint(value)
    private fun inside(n: Int, bytes: ByteArray) = varint(n * 8L + 2) + varint(bytes.size.toLong()) + bytes

    private val plan = inside(1, "GPULTIMATE".toByteArray()) + number(2, 592 * 60) + number(3, 1_798_473_600) + number(4, 36_000) + number(5, 4)
    private val answer = inside(3, inside(1, Secrets.USER_ID.toByteArray()) + inside(2, inside(2, plan) + inside(3, number(2, -1))))

    @Test fun theTimeOfThePlanIsReadAndNobodyIsNamed() {
        val lines = XboxPlayTimeProbe.read(answer)
        assertEquals("monthly plan: program GPULTIMATE, 592 min left of 600 min, reset monthly, updated 2026-12-28T16:00:00Z", lines[0])
        assertEquals("bought: program none, unlimited left of not stated, reset not stated, updated not stated", lines[1])
        assertTrue(lines[2], lines[2].startsWith("Shape: {3={1=") && "4=36000" in lines[2])
        assertFalse(lines.toString(), Secrets.USER_ID in lines.toString())
    }

    @Test fun aRefusedCountryIsAskedForAgainWithAnother() {
        val lines = ArrayList<String>()
        val log = XboxLog { lines += it }
        val clock = FakeClock()
        val tokens = XboxTokens(FakeService(clock), clock, FakeStore().apply { refreshToken = Secrets.REFRESH }, log)
        val asked = ArrayList<String>()
        val shown = XboxPlayTimeProbe(XboxPlayTime(tokens, log) { url, _ ->
            asked += url.substringAfter('?')
            if (asked.size == 1) 400 to "{\"code\":\"BadMarket\"}".toByteArray() else 200 to answer.copyOf(answer.size - 1)
        }, log).lines("CZ")
        assertEquals(listOf("market=CZ&offering=xgpuweb", "market=US&offering=xgpuweb"), asked)
        assertEquals(listOf("HTTP 400, code BadMarket", "HTTP 200, ${answer.size - 1} bytes", "the answer is no protocol buffer"), shown)
        for (secret in Secrets.all) assertFalse(lines.any { secret in it })
    }
}
