package com.limelight.ps

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.preferences.PreferenceConfiguration
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress

/** Discovery, account id, sign-in redirect, registration answers and the PlayStation settings file. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(shadows = [com.limelight.shadows.ShadowMoonBridge::class])
class PsSmallPartsTest {
    private val address = InetAddress.getByName("192.168.0.20")

    @Test fun discoveryReadsAPs4InRestModeAndRefusesGarbage() {
        val text = "HTTP/1.1 620 Server Standby\r\nhost-id:AABBCCDDEEFF\r\nhost-type:PS4\r\nhost-name:Living room\r\n" +
            "device-discovery-protocol-version:00020020\r\nsystem-version:09500000\r\nrunning-app-name:Game\r\n\u0000"
        val host = PsDiscovery.parse(address, text.toByteArray())!!
        assertFalse(host.ps5)
        assertTrue(host.standby)
        assertFalse(host.awake)
        assertEquals("Living room", host.name)
        assertEquals("Game", host.runningApp)
        assertEquals(9295, host.requestPort)
        assertNull(PsDiscovery.parse(address, "garbage".toByteArray()))
        assertNull(PsDiscovery.parse(address, ByteArray(0)))
        // A PS5 recognised by its host type alone, without the protocol line
        assertTrue(PsDiscovery.parse(address, "HTTP/1.1 200 Ok\nhost-type:ps5\n".toByteArray())!!.ps5)
    }

    @Test fun wakeMessageCarriesTheKeyAsDecimalAndTheProtocolOfTheConsole() {
        val key = "0a0b0c0d".toByteArray() + byteArrayOf(0, 1, 2)
        assertEquals("168496141", PsDiscovery.credential(key))
        val ps5 = String(PsDiscovery.wakeMessage(true, key), Charsets.US_ASCII)
        assertTrue(ps5.startsWith("WAKEUP * HTTP/1.1\n"))
        assertTrue(ps5.contains("user-credential:168496141\n"))
        assertTrue(ps5.contains("device-discovery-protocol-version:${PsDiscovery.PS5_PROTOCOL}\n"))
        assertTrue(ps5.endsWith("\u0000"))
        assertTrue(String(PsDiscovery.searchMessage(false), Charsets.US_ASCII).contains(PsDiscovery.PS4_PROTOCOL))
    }

    @Test fun accountIdIsTheUserIdLittleEndianAndBase64RoundTrips() {
        val id = PsAccountId.fromUserId("18446744073709551615")
        assertArrayEquals(ByteArray(8) { -1 }, id)
        val one = PsAccountId.fromUserId("1")
        assertEquals(1, one[0].toInt())
        assertArrayEquals(one, PsAccountId.fromBase64(" " + PsAccountId.toBase64(one) + "\n"))
        assertNull(PsAccountId.fromBase64("AAAA"))
        assertNull(PsAccountId.fromBase64("not base64!"))
    }

    @Test fun signInCodeComesOnlyFromTheRedirect() {
        assertEquals("a+b/c", PsOAuth.codeFrom("${PsOAuth.REDIRECT}?state=1&code=a%2Bb%2Fc#x"))
        assertNull(PsOAuth.codeFrom("https://evil.example/?code=abc"))
        assertNull(PsOAuth.codeFrom("${PsOAuth.REDIRECT}?error=denied"))
        val url = PsOAuth.authorizeUrl()
        assertTrue(url.contains("redirect_uri=" + java.net.URLEncoder.encode(PsOAuth.REDIRECT, "UTF-8")))
        assertFalse("spaces are %20, never +", url.contains("+"))
    }

    @Test fun registrationErrorsMapTheirCodes() {
        assertEquals(PsRegistError.IN_USE, PsRegistError.of(0x80108b10))
        assertEquals(PsRegistError.UNKNOWN, PsRegistError.of(1))
    }

    private fun request(target: PsTarget) = PsRegistrationRequest(target, PsAccountId.fromUserId("1234567890"), 12345678, ByteArray(16) { it.toByte() })

    @Test fun registrationAnswerGivesTheKeysOrNothing() {
        val r = request(PsTarget.PS5_1)
        val body = "PS5-RegistKey:3132333435363738\r\nRP-Key:00112233445566778899aabbccddeeff\r\nPS5-Mac:a0b1c2d3e4f5\r\n" +
            "PS5-Nickname:PS5-113\r\nRP-KeyType:2\r\n"
        val console = r.parseBody(r.crypt.encrypt(0, body.toByteArray(Charsets.ISO_8859_1)))
        assertNotNull(console)
        assertEquals("PS5-113", console!!.nickname)
        assertEquals(2, console.keyType)
        assertEquals(16, console.morning.size)
        assertEquals(6, console.mac.size)
        // A short RP-Key, a missing key or a PS4 prefix on a PS5 answer are refused
        val short = body.replace("00112233445566778899aabbccddeeff", "0011")
        assertNull(r.parseBody(r.crypt.encrypt(0, short.toByteArray(Charsets.ISO_8859_1))))
        val ps4Keys = body.replace("PS5-", "PS4-")
        assertNull(r.parseBody(r.crypt.encrypt(0, ps4Keys.toByteArray(Charsets.ISO_8859_1))))
    }

    @Test fun registrationRequestHasTheHeaderOfItsTarget() {
        val ps5 = String(request(PsTarget.PS5_1).bytes(), Charsets.ISO_8859_1)
        assertTrue(ps5.startsWith("POST ${PsTarget.PS5_1.registPath} HTTP/1.1\r\n"))
        assertTrue(ps5.contains("RP-Version: ${PsTarget.PS5_1.rpVersion}\r\n"))
        val ps4old = String(request(PsTarget.PS4_8).bytes(), Charsets.ISO_8859_1)
        assertFalse("PS4 8.0 sends no RP-Version", ps4old.contains("RP-Version"))
        assertTrue(request(PsTarget.PS4_8).innerHeader().startsWith("Client-Type: Windows"))
        assertTrue(request(PsTarget.PS4_10).innerHeader().contains(PsRegistrationRequest.CLIENT_TYPE))
        for (t in PsTarget.entries) assertEquals(16, request(t).aeropause().size)
    }

    private fun prefs(): android.content.SharedPreferences {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(PsPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
        return PsPrefs.prefs(context)
    }

    @Test fun settingsStartWithConsoleDefaults() {
        val p = prefs()
        assertEquals("1920x1080", p.getString("list_resolution", null))
        assertEquals("forceh265", p.getString("video_format", null))
        val bitrate = p.getInt("seekbar_bitrate_kbps", 0)
        assertTrue(bitrate in PsPrefs.MIN_BITRATE_KBPS..PsPrefs.MAX_BITRATE_KBPS)
        assertEquals("fallback", p.getString("list_device_vibration", null))
        assertTrue(PsPrefs.autoBitrate(p))
        assertEquals(PsPrefs.GYRO_AIM_H_DEFAULT to PsPrefs.GYRO_AIM_V_DEFAULT, PsPrefs.gyroAim(p))
        assertEquals(2 to 6, PsPrefs.audioBuffer(p))
        assertEquals(2, PsPrefs.videoQueue(p))
    }

    @Test fun theInternetRouteKeepsTheChosenSizeWithFasterRecoveryAndOneMoreFrameOfBuffer() {
        val p = prefs()
        // The chosen size on every route (owner, 2026-12-12); only a PS4 stops at 720p
        assertEquals(1920 to 1080, PsConnection.streamSize(1080, ps5 = true))
        assertEquals(960 to 540, PsConnection.streamSize(540, ps5 = true))
        assertEquals(1280 to 720, PsConnection.streamSize(1080, ps5 = false))
        // A lost frame asks for a keyframe at once over the internet, even with the setting off
        assertTrue(PsPrefs.keyframeOnLoss(p, internet = true))
        assertFalse(PsPrefs.keyframeOnLoss(p, internet = false))
        p.edit().putBoolean(PsPrefs.KEYFRAME_ON_LOSS, true).commit()
        assertTrue(PsPrefs.keyframeOnLoss(p, internet = false))
        // One more frame of video and audio buffer over the internet, on top of the chosen size
        assertEquals(3, PsPrefs.videoQueue(p, internet = true))
        assertEquals(3 to 7, PsPrefs.audioBuffer(p, internet = true))
        p.edit().putString(PsPrefs.VIDEO_QUEUE, "many").putString(PsPrefs.AUDIO_BUFFER, "high").commit()
        assertEquals(9, PsPrefs.videoQueue(p, internet = true))
        assertEquals(8, PsPrefs.videoQueue(p, internet = false))
        assertEquals(7 to 13, PsPrefs.audioBuffer(p, internet = true))
    }

    @Test fun settingsClampAndUnlock() {
        val p = prefs()
        PsPrefs.setGyroAim(p, horizontal = true, percent = 1000)
        PsPrefs.setGyroAim(p, horizontal = false, percent = 1)
        assertEquals(PsPrefs.GYRO_AIM_MAX to PsPrefs.GYRO_AIM_MIN, PsPrefs.gyroAim(p))
        assertEquals(PsPrefs.MAX_BITRATE_KBPS, PsPrefs.maxBitrateKbps(p))
        p.edit().putBoolean(PsPrefs.UNLOCK_BITRATE, true).putString(PsPrefs.AUDIO_BUFFER, "high").putString(PsPrefs.VIDEO_QUEUE, "many").commit()
        assertEquals(PsPrefs.UNLOCKED_MAX_BITRATE_KBPS, PsPrefs.maxBitrateKbps(p))
        assertEquals(6 to 12, PsPrefs.audioBuffer(p))
        assertEquals(8, PsPrefs.videoQueue(p))
        p.edit().putString(PsPrefs.AUDIO_BUFFER, "normal").putString(PsPrefs.VIDEO_QUEUE, "normal").commit()
        assertEquals(3 to 8, PsPrefs.audioBuffer(p))
        assertEquals(4, PsPrefs.videoQueue(p))
    }

    @Test fun aStoredPhaseLockStreamsWithTheDefaultPacing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun streamed(mode: String): Int {
            prefs().edit().putString("frame_pacing", mode).commit()
            // The settings screen and the stream open the file the same way; the stream parses it as readPreferences does
            val stored = PsPrefs.prefs(context).getString("frame_pacing", "latency")!!
            return PsPrefs.framePacing(PreferenceConfiguration.parseFramePacing(stored))
        }
        assertEquals(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, streamed("phase-lock"))
        assertNull(PsPrefs.prefs(context).getString("frame_pacing", null))
        assertEquals(PreferenceConfiguration.FRAME_PACING_FAST_VSYNC, streamed("fast-vsync"))
        assertEquals(PreferenceConfiguration.FRAME_PACING_BALANCED, streamed("balanced"))
        // A debug A/B override is not stored: the stream itself replaces it
        assertEquals(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, PsPrefs.framePacing(PreferenceConfiguration.FRAME_PACING_PHASE_LOCK))
        assertEquals(PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS, PsPrefs.framePacing(PreferenceConfiguration.FRAME_PACING_CAP_FPS))
    }

    /** What 1.7 offered on a console and only a PC can do: the file of either model gets the mode the stream always ran as. */
    @Test fun aStoredPcPacingBecomesTheOneTheStreamRanAs() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pc = context.getSharedPreferences("a_pc_profile", Context.MODE_PRIVATE)
        for (ps5 in listOf(true, false)) for ((stored, now) in mapOf("warp" to "latency", "warp2" to "latency", "cap-fps" to "smoothness",
            "latency" to "latency", "balanced" to "balanced", "smoothness" to "smoothness", "fast-vsync" to "fast-vsync")) {
            pc.edit().putString("frame_pacing", stored).commit()
            PsPrefs.prefs(context, ps5).edit().putString("frame_pacing", stored).commit()
            repeat(2) { assertEquals("$stored, PS5 $ps5", now, PsPrefs.prefs(context, ps5).getString("frame_pacing", null)) }
            assertEquals("nothing is asked of a PC", 0, PreferenceConfiguration.readPreferences(context, PsPrefs.prefs(context, ps5)).framePacingWarpFactor)
            assertEquals("a PC keeps its own", stored, pc.getString("frame_pacing", null))
        }
        // A mode the player chooses after that stays
        PsPrefs.prefs(context).edit().putString("frame_pacing", "balanced").commit()
        assertEquals("balanced", PsPrefs.prefs(context).getString("frame_pacing", null))
    }

    /** The first PS4 file is a copy of the PS5's, which may still hold an old mode. */
    @Test fun thePs4sFirstFileTakesTheReplacedPacing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        PsPrefs.prefs(context).edit().putString("frame_pacing", "cap-fps").commit()
        context.getSharedPreferences(PsPrefs.FILE_PS4, Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals("smoothness", PsPrefs.prefs(context, ps5 = false).getString("frame_pacing", null))
    }

    @Test fun bitrateCeilingsGrowWithTheSize() {
        val heights = listOf(360, 540, 720, 1080)
        val auto = heights.map(PsPrefs::autoCeilingKbps)
        val ideal = heights.map(PsPrefs::idealBitrateKbps)
        assertEquals(auto.sorted(), auto)
        assertEquals(ideal.sorted(), ideal)
        heights.indices.forEach { assertTrue(ideal[it] <= auto[it]) }
        assertEquals(PsPrefs.MAX_BITRATE_KBPS, PsPrefs.autoCeilingKbps(2160))
    }

    @Test fun theOldSingleGyroSensitivityMovesToBothAxes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(PsPrefs.FILE, Context.MODE_PRIVATE).edit().clear().putString("ps_gyro_aim_sensitivity", "high").commit()
        val p = PsPrefs.prefs(context)
        assertFalse(p.contains("ps_gyro_aim_sensitivity"))
        assertEquals(PsPrefs.GYRO_AIM_H_DEFAULT * 2 to PsPrefs.GYRO_AIM_MAX, PsPrefs.gyroAim(p))
    }

    @Test fun theTargetFollowsTheDiscoveryAnswerAndTheRpVersion() {
        // A PS5 by its protocol; a PS4 by its firmware (8.0 from 8.00, 9.0 from 7.00, else 8.0's older keys)
        assertEquals(PsTarget.PS5_1, PsTarget.fromDiscovery(PsDiscovery.PS5_PROTOCOL, "1000"))
        assertEquals(PsTarget.PS4_10, PsTarget.fromDiscovery("00020020", "08000000"))
        assertEquals(PsTarget.PS4_9, PsTarget.fromDiscovery("00020020", "07500000"))
        assertEquals(PsTarget.PS4_8, PsTarget.fromDiscovery("00020020", "06000000"))
        assertEquals(PsTarget.PS4_8, PsTarget.fromDiscovery(null, null))
        assertEquals(PsTarget.PS5_1, PsTarget.fromRpVersion(" 1.0 ", ps5 = true))
        assertNull(PsTarget.fromRpVersion("1.0", ps5 = false))
        assertEquals(PsTarget.PS4_8, PsTarget.fromRpVersion("8.0", ps5 = false))
        assertEquals(PsTarget.PS4_9, PsTarget.fromRpVersion("9.0", ps5 = false))
        assertEquals(PsTarget.PS4_9, PsTarget.fromRpVersion("5.0", ps5 = false))
        assertEquals(PsTarget.PS4_10, PsTarget.fromRpVersion("10.0", ps5 = false))
        assertNull(PsTarget.fromRpVersion("11.0", ps5 = true))
    }
}
