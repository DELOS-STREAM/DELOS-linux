package com.limelight.binding.input.razer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RazerHapticsTest {
    private fun bytes(vararg values: Int): ByteArray = ByteArray(RazerHaptics.REPORT_SIZE).also { out ->
        values.forEachIndexed { i, v -> out[i] = v.toByte() }
    }

    // rumblebridge frames.stream_frame(128, 128, 30, 10, 35), the frame that vibrated the XL on the Mac and the Odin
    private val on = bytes(0x02, 0x13, 0x00, 0x01, 0x0e, 0x3d, 0x7c, 0x53, 0xe2, 0x9f, 0x14, 0xf8, 0xa2, 0xfa, 0x37, 0xd1, 0xbe, 0x8d, 0xf4, 0x60)
    private val off = bytes(0x02, 0x13, 0x00, 0x01, 0x0e, 0x3d, 0x01, 0x18, 0x08, 0xc0, 0x46, 0x02, 0x32, 0x00, 0xa0, 0x05, 0x00, 0x28, 0x01, 0x40)

    @Test
    fun mediumRumbleMatchesTheFrameThatVibratedTheXl() {
        assertArrayEquals(on, RazerHaptics.report(128, 128))
    }

    @Test
    fun silentFrameMatchesTheStopFrameThatWasTested() {
        assertArrayEquals(off, RazerHaptics.silentReport())
    }

    @Test
    fun oneMotorShakesBothChannels() {
        // Only the heavy motor: both channels at full strength, the heavy frequency on both
        assertArrayEquals(bytes(0x02, 0x13, 0x00, 0x01, 0x0e, 0x3d, 0xfc, 0x57, 0xe2, 0xbf, 0x15, 0xf8, 0xa3, 0xf8, 0xaf, 0xc5, 0x7e, 0x2b, 0xf1, 0x40),
            RazerHaptics.report(255, 0))
        // Only the light motor: both channels at full strength, the light frequency on both
        assertArrayEquals(bytes(0x02, 0x13, 0x00, 0x01, 0x0e, 0x3d, 0xfd, 0x1f, 0xe8, 0xff, 0x47, 0xfa, 0x33, 0xfa, 0x3f, 0xd1, 0xfe, 0x8f, 0xf4, 0x60),
            RazerHaptics.report(0, 255))
    }

    @Test
    fun everyReportIsAFullFrameReportAndNothingElse() {
        for (left in 0..255 step 17) for (right in 0..255 step 17) {
            val report = RazerHaptics.report(left, right)
            assertEquals(64, report.size)
            assertEquals(0x02, report[0].toInt())
            assertEquals(0x13, report[1].toInt())
            assertEquals(0x0e, report[4].toInt())
            // 117 bits after the 5-byte header: the frame ends in byte 19, the rest stays zero
            for (i in 20 until 64) assertEquals(0, report[i].toInt())
        }
    }

    @Test
    fun hostStrengthMapsToSixBitAmplitude() {
        assertEquals(0, RazerHaptics.amplitude(0))
        assertEquals(255, RazerHaptics.amplitude(0xFFFF.toShort()))
        assertEquals(128, RazerHaptics.amplitude((128 * 257).toShort()))
        assertEquals(63, RazerHaptics.frameAmplitude(255))
        assertEquals(31, RazerHaptics.frameAmplitude(128))
        // Below one step of the pad's 6-bit amplitude nothing would play: it counts as silence
        assertFalse(RazerHaptics.audible(4, 4))
        assertTrue(RazerHaptics.audible(5, 0))
    }

    @Test
    fun kishiIdsAndHapticsInterfaces() {
        assertTrue(RazerHaptics.isKishi(0x1532, 0x0724))
        assertTrue(RazerHaptics.isKishi(0x1532, 0x0728))
        assertTrue(RazerHaptics.isKishi(0x1532, 0x0729))
        assertFalse(RazerHaptics.isKishi(0x1532, 0x0a00))
        assertFalse(RazerHaptics.isKishi(0x054c, 0x0729))
        assertEquals(4, RazerHaptics.hapticsInterface(0x0724))
        assertEquals(4, RazerHaptics.hapticsInterface(0x0729))
        assertEquals(2, RazerHaptics.hapticsInterface(0x0728))
    }

    @Test
    fun echoIsInputReportOneWithTheFrameCommand() {
        val echo = on.copyOf().also { it[0] = 0x01 }
        assertTrue(RazerHaptics.isEcho(echo, 64))
        assertFalse(RazerHaptics.isEcho(on, 64))
        assertFalse(RazerHaptics.isEcho(echo, 4))
    }

    @Test
    fun everyClickIsOneFrameTheSameOnBothGrips() {
        // A tick: the first two keyframes at full strength, ~131 Hz, both grips alike
        val full = RazerPair(63, 35)
        assertArrayEquals(RazerHaptics.report(arrayOf(full, full), arrayOf(full, full)), RazerHaptics.clickReport(RazerClickKind.TICK, true))
        // A firm click: a fading third keyframe and a ~59 Hz body as a second band
        val body = RazerPair(63, 10)
        val firm = arrayOf(arrayOf(full, full, RazerPair(31, 35)), arrayOf(body, body))
        assertArrayEquals(RazerHaptics.report(firm, firm), RazerHaptics.clickReport(RazerClickKind.FIRM, true))
        // A soft click: weaker and deeper, three fading keyframes at ~59 Hz
        val soft = arrayOf(RazerPair(44, 10), RazerPair(44, 10), RazerPair(22, 10))
        assertArrayEquals(RazerHaptics.report(soft, soft), RazerHaptics.clickReport(RazerClickKind.SOFT, true))
    }

    @Test
    fun aSwipeSweepsItsPitchUpGently() {
        val keys = RazerHaptics.SWIPE_KEYFRAMES
        assertEquals(RazerHaptics.PAIRS_PER_CHANNEL, keys.size)
        assertTrue(keys.toList().zipWithNext().all { (a, b) -> a.frequency < b.frequency })
        assertTrue(keys.all { it.amplitude in 1 until RazerHaptics.MAX_FRAME_AMPLITUDE })
        assertArrayEquals(RazerHaptics.report(keys, keys), RazerHaptics.clickReport(RazerClickKind.SWIPE, true))
    }

    @Test
    fun aKishiWithoutSensaGetsOneFrameOfRumbleOnBothGrips() {
        // The V3 Pro's actuators are not measured: one frame of the proven shape, the heavy frequency on both grips
        assertArrayEquals(RazerHaptics.report(255, 0), RazerHaptics.clickReport(RazerClickKind.TICK, false))
        assertArrayEquals(RazerHaptics.report(255, 0), RazerHaptics.clickReport(RazerClickKind.FIRM, false))
        assertArrayEquals(RazerHaptics.report(176, 0), RazerHaptics.clickReport(RazerClickKind.SOFT, false))
        assertArrayEquals(RazerHaptics.report(128, 0), RazerHaptics.clickReport(RazerClickKind.SWIPE, false))
    }
}
