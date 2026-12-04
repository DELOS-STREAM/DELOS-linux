package com.limelight.ps

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The controller events and state the console gets (8.2, 8.3) and the AV header layouts it sends (5.6). */
class PsFeedbackAvTest {
    @Test fun eventsComeInTheConsolesOrder() {
        val old = PsControllerState(buttons = PsButton.CROSS.mask or PsButton.L3.mask, l2 = 10, touches = listOf(PsTouch(1, 5, 5), PsTouch(2, 9, 9)))
        val new = PsControllerState(buttons = PsButton.CIRCLE.mask or PsButton.PS.mask, l2 = 300, r2 = 40,
            touches = listOf(PsTouch(2, 10, 9), PsTouch(3, 0x1234, -5)))
        val events = PsFeedback.events(old, new).map { it.toList() }
        val expected = listOf(
            PsButton.CROSS.event(false), PsButton.L3.event(false),
            PsFeedback.touchEvent(false, 1, 5, 5), PsFeedback.touchEvent(true, 2, 10, 9), PsFeedback.touchEvent(true, 3, 0xFFF, 0),
            PsButton.CIRCLE.event(true), PsButton.PS.event(true),
            byteArrayOf(0x80.toByte(), 0x86.toByte(), 0xFF.toByte()), byteArrayOf(0x80.toByte(), 0x87.toByte(), 40),
        ).map { it.toList() }
        assertEquals(expected, events)
        assertEquals(emptyList<List<Byte>>(), PsFeedback.events(new, new).map { it.toList() })
    }

    @Test fun valueAndToggleButtonsHaveTheirOwnEvents() {
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x80.toByte(), 0xFF.toByte()), PsButton.DPAD_UP.event(true))
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x80.toByte(), 0), PsButton.DPAD_UP.event(false))
        assertArrayEquals(byteArrayOf(0x80.toByte(), (0x8E + 0x20).toByte()), PsButton.PS.event(true))
        assertArrayEquals(byteArrayOf(0x80.toByte(), 0x8E.toByte()), PsButton.PS.event(false))
    }

    @Test fun orientationKeepsTheLargestComponentsIndexAndSign() {
        for (largest in 0 until 4) for (sign in listOf(1f, -1f)) {
            val q = FloatArray(4) { 0.1f }.also { it[largest] = 0.98f * sign }
            val packed = PsFeedback.orientation(q[0], q[1], q[2], q[3])
            assertEquals(largest, (packed shr 1) and 3)
            assertEquals(if (sign < 0) 1 else 0, packed and 1)
        }
    }

    @Test fun stateHasTheV9OrV12LengthAndClampsMotion() {
        val v9 = PsFeedback.state(PsControllerState(gyroX = 100f, accelY = -100f), false)
        val v12 = PsFeedback.state(PsControllerState(), true)
        assertEquals(25, v9.size)
        assertEquals(28, v12.size)
        assertEquals(0xFF, v9[1].toInt() and 0xFF)   // gyro x past the range: full scale
        assertEquals(0, v9[9].toInt() or v9[10].toInt())   // accel y below the range: zero
        assertArrayEquals(byteArrayOf(0, 0, 1), v12.copyOfRange(25, 28))
    }

    @Test fun avPayloadOffsetsAndShortPackets() {
        assertEquals(0x18, PsAvParser.payloadOffset(byteArrayOf(0x12), false))
        assertEquals(0x15, PsAvParser.payloadOffset(byteArrayOf(0x02), true))
        assertEquals(0x16, PsAvParser.payloadOffset(byteArrayOf(0x13), false))
        assertEquals(0x17, PsAvParser.payloadOffset(byteArrayOf(0x13), true))
        assertEquals(0x13, PsAvParser.payloadOffset(byteArrayOf(0x03), false))
        assertEquals(0x14, PsAvParser.payloadOffset(byteArrayOf(0x03), true))
        assertNull(PsAvParser.parse(ByteArray(0x14), 0x14, false, null, 0))
        assertNull("header longer than the datagram", PsAvParser.parse(ByteArray(0x15).also { it[0] = 0x12 }, 0x15, false, null, 0))
        val audio = ByteArray(0x20).also { it[0] = 0x03; it[0x13] = 7 }
        val packet = PsAvParser.parse(audio, audio.size, true, null, 0)!!
        assertEquals(false, packet.video)
        assertEquals("v12 audio carries its marker before the payload", 7, packet.audioMarker)
        assertEquals(0x20 - 0x14, packet.payload.size)
    }
}
