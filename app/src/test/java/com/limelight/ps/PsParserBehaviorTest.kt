package com.limelight.ps

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress

@RunWith(RobolectricTestRunner::class)
class PsParserBehaviorTest {
    private val loopback = InetAddress.getLoopbackAddress()

    @Test fun discoveryRecognizesProtocolsWithoutOptionalHeaders() {
        val ps4 = PsDiscovery.parse(loopback, "HTTP/1.1 620 Server Standby\r\ndevice-discovery-protocol-version:${PsDiscovery.PS4_PROTOCOL}\r\nhost-request-port:invalid\r\n".toByteArray())!!
        assertFalse(ps4.ps5)
        assertTrue(ps4.standby)
        assertFalse(ps4.awake)
        assertNull(ps4.name)
        assertNull(ps4.hostId)
        assertNull(ps4.runningApp)
        assertEquals(9295, ps4.requestPort)
        val ps5 = PsDiscovery.parse(loopback, "HTTP/1.1 200 OK\nDEVICE-DISCOVERY-PROTOCOL-VERSION:${PsDiscovery.PS5_PROTOCOL}\nhost-request-port:1234\n".toByteArray())!!
        assertTrue(ps5.ps5)
        assertTrue(ps5.awake)
        assertEquals(1234, ps5.requestPort)
        for (garbage in listOf("", "HTTP/1.0 200 OK", "HTTP/1.1 nope", "not a reply\nhost-type:PS5"))
            assertNull(garbage, PsDiscovery.parse(loopback, garbage.toByteArray()))
        val bytes = "HTTP/1.1 200 OK\nhost-type:PS4\n".toByteArray()
        assertFalse(PsDiscovery.parse(loopback, bytes + "host-type:PS5\n".toByteArray(), bytes.size)!!.ps5)
    }

    @Test fun wakeTextUsesTheMatchingProtocolAndStopsTheCredentialAtNul() {
        for (ps5 in listOf(false, true)) {
            assertEquals("WAKEUP * HTTP/1.1\nclient-type:vr\nauth-type:R\nmodel:w\napp-type:r\nuser-credential:4294967295\ndevice-discovery-protocol-version:${if (ps5) PsDiscovery.PS5_PROTOCOL else PsDiscovery.PS4_PROTOCOL}\n\u0000",
                PsDiscovery.wakeMessage(ps5, "ffffffff\u0000deadbeef".toByteArray()).toString(Charsets.US_ASCII))
        }
    }

    @Test fun registrationRequiresThePs5RegistrationKeyAndFullLengthMorning() {
        val r = PsRegistrationRequest(PsTarget.PS5_1, ByteArray(8), 12345678, ByteArray(16))
        val fields = "PS5-RegistKey:3132333435363738\r\nRP-Key:00112233445566778899aabbccddeeff\r\nPS5-Mac:001122334455\r\n"
        fun parse(text: String) = r.parseBody(r.crypt.encrypt(0, text.toByteArray(Charsets.ISO_8859_1)))
        assertNotNull(parse(fields))
        assertNull(parse(fields.substringAfter("\r\n")))
        assertNull(parse(fields.replace("00112233445566778899aabbccddeeff", "0011")))
        for (invalid in listOf("not-hex", "gg", "0g", "g0", "123")) {
            assertNull(parse(fields.replace("3132333435363738", invalid)))
        }
        assertNull(parse(fields.replace("00112233445566778899aabbccddeeff", "g0112233445566778899aabbccddeeff0")))
        assertNull(parse(fields.replace("PS5-Mac:001122334455", "PS5-Mac:00112233445g")))
        assertNull(parse(fields.replace("PS5-Mac:001122334455", "PS5-Mac:0011")))
    }

    @Test fun unknownProtobufFieldsDoNotHideKnownFieldsAndTruncatedVarintsFail() {
        val bytes = PsProtoWriter().uint(91, 123456).bytes(92, byteArrayOf(1, 2)).uint(1, PsMsg.HEARTBEAT.toLong()).toByteArray()
        assertEquals(PsMsg.HEARTBEAT.toLong(), PsProtoMessage(bytes).uint(1))
        for (truncated in listOf(byteArrayOf(0x80.toByte()), byteArrayOf(8, 0x80.toByte()), byteArrayOf(0x12, 0x80.toByte()))) {
            assertThrows(IndexOutOfBoundsException::class.java) { PsProtoMessage(truncated) }
        }
    }

    @Test fun redirectDecodesFormEscapesAndAccountIdUsesAllEightLittleEndianBytes() {
        assertEquals("a b+c%25", PsOAuth.codeFrom("${PsOAuth.REDIRECT}?code=a+b%2Bc%2525&state=x"))
        assertNull(PsOAuth.codeFrom("https://example.invalid/?code=abc"))
        assertArrayEquals(byteArrayOf(8, 7, 6, 5, 4, 3, 2, 1), PsAccountId.fromUserId("72623859790382856"))
    }

    private fun stream() = PsStream(loopback, PsTarget.PS5_1, "test", RpCrypt.session(PsTarget.PS5_1, ByteArray(16), ByteArray(16)), PsStreamRequest(), object : PsStreamListener {})

    @Test fun parkedSessionIsTakenOnceAndDifferentConsoleClosesIt() {
        val request = PsStreamRequest()
        val info = PsStreamInfo(1280, 720, byteArrayOf(1), null)
        val first = stream()
        val second = stream()
        try {
            PsSessionPark.closeAny()
            PsSessionPark.park("one", first, null, request, info, internet = true, network = HOTSPOT)
            assertEquals("one", PsSessionPark.waiting(Long.MAX_VALUE))
            val taken = PsSessionPark.take("one", HOTSPOT)!!
            assertSame(first, taken.stream)
            assertSame(request, taken.request)
            assertSame(info, taken.info)
            assertTrue(taken.internet)
            assertNull(PsSessionPark.take("one", HOTSPOT))
            PsSessionPark.park("one", first, null, request, info, internet = false, network = HOME)
            PsSessionPark.park("two", second, null, request, info, internet = false, network = HOME)
            assertFalse(first.alive)
            assertNull(PsSessionPark.take("different", HOME))
            assertFalse(second.alive)
            assertNull(PsSessionPark.waiting(Long.MAX_VALUE))
        } finally { PsSessionPark.closeAny(); first.close(); second.close() }
    }

    @Test fun theShellReturnsIntoAParkedSessionOnceAndOnlyWithTheScreenOnAndUnlocked() {
        // The screen went off during a stream: the shell resumes again and again while it stays off (Odin, 2026-12-14)
        val parked = stream()
        val again = stream()
        try {
            PsSessionPark.closeAny()
            PsSessionPark.park("one", parked, null, PsStreamRequest(), PsStreamInfo(1280, 720, byteArrayOf(1), null), internet = false, network = HOME)
            repeat(3) { assertNull(PsSessionPark.offerResume(Long.MAX_VALUE, interactive = false, locked = true)) }
            assertNull(PsSessionPark.offerResume(Long.MAX_VALUE, interactive = true, locked = true))
            assertEquals("one", PsSessionPark.offerResume(Long.MAX_VALUE, interactive = true, locked = false))
            // That return ended without a surface: no other one by itself, starting the console still takes the session back
            assertNull(PsSessionPark.offerResume(Long.MAX_VALUE, interactive = true, locked = false))
            assertEquals("one", PsSessionPark.waiting(Long.MAX_VALUE))
            // The stream ran and was left again: a new park returns once more
            PsSessionPark.park("one", again, null, PsStreamRequest(), PsStreamInfo(1280, 720, byteArrayOf(1), null), internet = false, network = HOME)
            assertEquals("one", PsSessionPark.offerResume(Long.MAX_VALUE, interactive = true, locked = false))
        } finally { PsSessionPark.closeAny(); parked.close(); again.close() }
    }

    @Test fun aSessionParkedOnAnotherNetworkIsClosedNotTakenBack() {
        // Streaming over a hotspot, DELOS in the background, the device moves to home Wi-Fi: the old path is gone
        val parked = stream()
        try {
            PsSessionPark.closeAny()
            PsSessionPark.park("one", parked, null, PsStreamRequest(), PsStreamInfo(1280, 720, byteArrayOf(1), null), internet = true, network = HOTSPOT)
            assertNull(PsSessionPark.take("one", HOME))
            assertFalse(parked.alive)
            // Without any network the session has no path either
            assertFalse(PsSessionPark.sameNetwork(HOME, null))
            assertFalse(PsSessionPark.sameNetwork(null, null))
            assertTrue(PsSessionPark.sameNetwork(HOME, HOME))
        } finally { PsSessionPark.closeAny(); parked.close() }
    }

    private companion object {
        const val HOTSPOT = "172.20.10.2"
        const val HOME = "192.168.0.50"
    }

    @Test fun explicitPreferencesSurviveDefaultInitializationAndLegacyMigrationRunsOnce() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val p = context.getSharedPreferences(PsPrefs.FILE, Context.MODE_PRIVATE)
        p.edit().clear().putString("list_resolution", "1280x720").putBoolean("checkbox_vibrate_fallback", false)
            .putBoolean(PsPrefs.AUTO_BITRATE, false).putString("ps_gyro_aim_sensitivity", "low").commit()
        PsPrefs.prefs(context)
        assertEquals("1280x720", p.getString("list_resolution", null))
        assertEquals("off", p.getString("list_device_vibration", null))
        assertFalse(PsPrefs.autoBitrate(p))
        assertEquals(50 to 90, PsPrefs.gyroAim(p))
        PsPrefs.setGyroAim(p, true, 150)
        PsPrefs.prefs(context)
        assertEquals(150 to 90, PsPrefs.gyroAim(p))
        p.edit().putString(PsPrefs.AUDIO_BUFFER, "unknown").putString(PsPrefs.VIDEO_QUEUE, "unknown").commit()
        assertEquals(2 to 6, PsPrefs.audioBuffer(p))
        assertEquals(2, PsPrefs.videoQueue(p))
        p.edit().clear().commit()
    }
}
