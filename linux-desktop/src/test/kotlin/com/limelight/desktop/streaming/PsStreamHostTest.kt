// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsButton
import com.limelight.ps.PsConnection
import com.limelight.ps.PsControllerState
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.nio.file.Files

/** A PlayStation stream on DELOS for Linux: the console's frames as the engine's decode units, and the SDL pads as the console's controller. */
class PsStreamHostTest {
    // PsDecodeUnits: PsConnection hands a keyframe's parameter sets over one by one; the engine's decoder takes them in front of the picture

    @Test fun parameterSetsAreHeldAndGoInFrontOfTheirPicture() {
        val units = PsDecodeUnits()
        assertNull(units.add(byteArrayOf(0, 0, 1, 0x40, 1), 5, MoonBridge.BUFFER_TYPE_VPS))
        assertNull(units.add(byteArrayOf(0, 0, 1, 0x42, 2, 99), 5, MoonBridge.BUFFER_TYPE_SPS))
        val picture = units.add(byteArrayOf(0, 0, 1, 0x26, 7), 5, MoonBridge.BUFFER_TYPE_PICDATA)
        assertArrayEquals(byteArrayOf(0, 0, 1, 0x40, 1, 0, 0, 1, 0x42, 2, 0, 0, 1, 0x26, 7), picture)
        // The next picture carries no parameter sets of the last keyframe
        assertArrayEquals(byteArrayOf(0, 0, 1, 2, 5), units.add(byteArrayOf(0, 0, 1, 2, 5), 5, MoonBridge.BUFFER_TYPE_PICDATA))
    }

    @Test fun aPictureAloneIsPassedOnWithoutACopyAndOnlyItsLengthCounts() {
        val units = PsDecodeUnits()
        val frame = byteArrayOf(0, 0, 1, 2, 5)
        assertSame(frame, units.add(frame, frame.size, MoonBridge.BUFFER_TYPE_PICDATA))
        assertArrayEquals(byteArrayOf(0, 0, 1), units.add(frame, 3, MoonBridge.BUFFER_TYPE_PICDATA))
    }

    @Test fun clearForgetsParameterSetsOfAnAbandonedKeyframe() {
        val units = PsDecodeUnits()
        units.add(byteArrayOf(0, 0, 1, 0x42), 4, MoonBridge.BUFFER_TYPE_SPS)
        units.clear()
        assertArrayEquals(byteArrayOf(0, 0, 1, 2), units.add(byteArrayOf(0, 0, 1, 2), 4, MoonBridge.BUFFER_TYPE_PICDATA))
    }

    // PsPadSink: what SDL forwards reaches the console as Android's ControllerHandler hands it to PsConnection

    private val data = Files.createTempDirectory("delos-ps-pad").toFile()
    private val console = PsConnection(Context(data, data, ShellText("en")), "no-console", PreferenceConfiguration())
    private val sink = PsPadSink(console)

    private fun state(): PsControllerState =
        PsConnection::class.java.getDeclaredField("pad").apply { isAccessible = true }.get(console) as PsControllerState

    @Test fun aDualSenseKeepsItsButtonsTriggersAndSticks() {
        sink.controllerArrival(0, 1, MoonBridge.LI_CTYPE_PS.toInt(), 0, 0)
        sink.controllerInput(0, 1, ControllerPacket.A_FLAG or ControllerPacket.BACK_FLAG or ControllerPacket.SPECIAL_BUTTON_FLAG, 200, 255,
            1000, 2000, -32768, 32767)
        val s = state()
        assertEquals(PsButton.CROSS.mask or PsButton.SHARE.mask or PsButton.PS.mask, s.buttons)
        assertEquals("a trigger past 127 stays a full byte", 200, s.l2)
        assertEquals(255, s.r2)
        assertEquals(1000, s.lx.toInt())
        assertEquals("the console's y points down", -2000, s.ly.toInt())
        assertEquals(-32768, s.rx.toInt())
        assertEquals(-32767, s.ry.toInt())
    }

    @Test fun theDecksSelectIsATouchpadClickOnATapNotCreate() {
        // The Steam Deck's own controls are no PlayStation pad: Select is tap = touchpad, hold = Create (PsConnection.handheldSelect)
        sink.controllerArrival(0, 1, MoonBridge.LI_CTYPE_XBOX.toInt(), 0, 0)
        sink.controllerInput(0, 1, ControllerPacket.BACK_FLAG, 0, 0, 0, 0, 0, 0)
        assertEquals("Select alone is not Create", 0, state().buttons and PsButton.SHARE.mask)
        sink.controllerInput(0, 1, 0, 0, 0, 0, 0, 0, 0)
        assertEquals(PsButton.TOUCHPAD.mask, state().buttons and PsButton.TOUCHPAD.mask)
        // Guide, which the Deck's L4 or a held Guide tap sends, is the PS button
        sink.controllerInput(0, 1, ControllerPacket.SPECIAL_BUTTON_FLAG, 0, 0, 0, 0, 0, 0)
        assertEquals(PsButton.PS.mask, state().buttons and PsButton.PS.mask)
    }

    @Test fun touchpadContactsAndMotionReachTheConsolesController() {
        sink.controllerArrival(0, 1, MoonBridge.LI_CTYPE_PS.toInt(), 0, 0)
        sink.controllerTouch(0, MoonBridge.LI_TOUCH_EVENT_DOWN.toInt(), 1, 0.5f, 1f, 1f)
        assertEquals(1, state().touches.size)
        sink.controllerTouch(0, MoonBridge.LI_TOUCH_EVENT_UP.toInt(), 1, 0.5f, 1f, 0f)
        assertEquals(0, state().touches.size)
        sink.controllerMotion(0, MoonBridge.LI_MOTION_TYPE_ACCEL.toInt(), 0f, 9.80665f, 0f)
        assertEquals("m/s² become g", 1f, state().accelY, 1e-4f)
        sink.controllerMotion(0, MoonBridge.LI_MOTION_TYPE_GYRO.toInt(), 90f, -45f, 0f)
        assertEquals("deg/s become rad/s", kotlin.math.PI.toFloat() / 2, state().gyroX, 1e-4f)
        assertEquals(-kotlin.math.PI.toFloat() / 4, state().gyroY, 1e-4f)
        sink.controllerMotion(0, MoonBridge.LI_MOTION_TYPE_GYRO.toInt(), 0f, 0f, 0f)
        assertEquals("stop zero reaches the console exactly", 0f, state().gyroX, 0f)
    }
}
