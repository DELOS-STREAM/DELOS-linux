package com.limelight.ps.remote

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.limelight.ps.PsHex
import com.limelight.ps.PsTarget
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The internet registration (spec 9.9) against docs/research/ps-remote-play-internet-test-vectors.json. */
class PsInternetRegistrationTest {
    private val v: JsonObject = JsonParser.parseString(javaClass.classLoader!!.getResource("ps-remote-play-internet-test-vectors.json")!!.readText()).asJsonObject
    private fun hex(o: JsonObject, k: String) = PsHex.decode(o.get(k).asString)

    private fun check(name: String, target: PsTarget) {
        val t = v.getAsJsonObject(name)
        val custom = hex(t, "custom_data1")
        val data1 = hex(t, "data1")
        val data2 = hex(t, "data2")
        assertArrayEquals("$name E", hex(t, "encrypted_custom_data1"), PsInternetRegistrationRequest.encryptedCustomData1(target, custom, data1, data2))
        assertArrayEquals("$name bright", hex(t, "bright"), PsInternetRegistrationRequest.bright(target, custom, data1, data2, t.get("key0_off").asInt))
        assertArrayEquals("$name aeropause", hex(t, "aeropause"), PsInternetRegistrationRequest.aeropause(target, hex(t, "ambassador"), t.get("key1_off").asInt))
    }

    @Test fun ps5Vectors() = check("psn_regist_ps5", PsTarget.PS5_1)

    @Test fun ps4Vectors() = check("psn_regist_ps4", PsTarget.PS4_10)

    @Test fun requestCarriesTheClientAddressAndTheInternetKeys() {
        val amb = ByteArray(16) { it.toByte() }
        val r = PsInternetRegistrationRequest(PsTarget.PS5_1, PsHex.decode("0102030405060708"), ByteArray(16) { 1 }, ByteArray(16) { 2 },
            ByteArray(16) { 3 }, "192.168.1.20", amb)
        val text = String(r.bytes(), Charsets.ISO_8859_1)
        assertTrue(text.contains("HOST: 192.168.1.20\r\n"))
        assertTrue(text.startsWith("POST /sie/ps5/rp/sess/rgst HTTP/1.1\r\n"))
        // The crypt is the internet one: bright from customData1, the ambassador as given
        assertArrayEquals(PsInternetRegistrationRequest.bright(PsTarget.PS5_1, ByteArray(16) { 1 }, ByteArray(16) { 2 }, ByteArray(16) { 3 }, r.key0Off), r.crypt.bright)
        assertArrayEquals(amb, r.crypt.ambassador)
        // The aeropause is in the filler at the PS5 places (3.4)
        val payload = r.payload()
        val aero = r.aeropause()
        assertArrayEquals(aero.copyOfRange(8, 16), payload.copyOfRange(0xC7, 0xCF))
        assertArrayEquals(aero.copyOfRange(0, 8), payload.copyOfRange(0x191, 0x199))
        // The console's answer decrypts with the same crypt
        val answer = "PS5-RegistKey: 0a0b0c0d\r\nRP-Key: 000102030405060708090a0b0c0d0e0f\r\nPS5-Mac: 112233445566\r\nPS5-Nickname: PS5-123\r\n"
        val parsed = r.parseBody(r.crypt.encrypt(0, answer.toByteArray()))
        assertNotNull(parsed)
        assertEquals("PS5-123", parsed!!.nickname)
        assertArrayEquals(PsHex.decode("000102030405060708090a0b0c0d0e0f"), parsed.morning)
    }
}
