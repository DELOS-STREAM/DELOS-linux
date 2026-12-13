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
    fun everyClickFrameIsOneTheDriverAcceptsTheSameOnBothGrips() {
        val validator = SensaAnalyserTest()
        for (kind in RazerClickKind.values()) {
            for (sensa in listOf(true, false)) {
                val frames = RazerHaptics.clickFrames(kind, sensa)
                assertTrue("$kind", frames.isNotEmpty())
                for (frame in frames) {
                    val channels = validator.decode(frame)
                    assertTrue("$kind sensa $sensa", channels != null && channels[0] == channels[1])
                }
            }
            // A V3 Pro's click lasts as long as the XL's
            assertEquals("$kind", RazerHaptics.clickKeyframes(kind).size, RazerHaptics.clickFrames(kind, false).size)
        }
    }

    @Test
    fun theClicksDifferInLengthPitchAndEnvelope() {
        fun keys(kind: RazerClickKind) = RazerHaptics.clickKeyframes(kind).flatMap { frame -> frame.flatMap { it.toList() } }
        fun sounding(kind: RazerClickKind) = keys(kind).filter { it.amplitude > 0 }
        val full = RazerHaptics.MAX_FRAME_AMPLITUDE
        // A tick and a buzz take one frame, a click and a swipe two, a soft click three
        assertEquals(mapOf(RazerClickKind.TICK to 1, RazerClickKind.BUZZ to 1, RazerClickKind.FIRM to 2, RazerClickKind.SWIPE to 2, RazerClickKind.SOFT to 3),
            RazerClickKind.values().associateWith { RazerHaptics.clickKeyframes(it).size })
        // A tick: only the first two keyframes, at full strength, higher than any click, buzz or soft click
        assertTrue(RazerHaptics.clickKeyframes(RazerClickKind.TICK)[0].all { band -> band.size == 2 && band.all { it.amplitude == full } })
        val tickLowest = sounding(RazerClickKind.TICK).minOf { it.frequency }
        for (kind in listOf(RazerClickKind.FIRM, RazerClickKind.BUZZ, RazerClickKind.SOFT)) {
            assertTrue("$kind", sounding(kind).all { it.frequency < tickLowest })
        }
        // A buzz is full through the whole frame
        assertTrue(keys(RazerClickKind.BUZZ).all { it.amplitude == full })
        // A click's body is lower than its attack and rings on into the second frame
        val firm = RazerHaptics.clickKeyframes(RazerClickKind.FIRM)
        assertTrue(firm[0][1][0].frequency < firm[0][0][0].frequency && firm[1][0][0].amplitude == full)
        // A soft click is the lowest and gentlest, swelling up and back down
        val soft = keys(RazerClickKind.SOFT).map { it.amplitude }
        assertTrue(sounding(RazerClickKind.SOFT).all { it.frequency < firm[0][1][0].frequency && it.amplitude < 50 })
        val peak = soft.indexOf(soft.max())
        assertTrue(peak > 0 && peak < soft.size - 1 && soft.first() < soft.max() / 2 && soft.last() < soft.max() / 2)
        // A swipe's pitch rises keyframe by keyframe across both frames
        assertTrue(keys(RazerClickKind.SWIPE).zipWithNext().all { (a, b) -> a.frequency < b.frequency })
    }
}
