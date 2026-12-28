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
    // ConsoleDecodeUnits: PsConnection hands a keyframe's parameter sets over one by one; the engine's decoder takes them in front of the picture

    @Test fun parameterSetsAreHeldAndGoInFrontOfTheirPicture() {
        val units = ConsoleDecodeUnits()
        assertNull(units.add(byteArrayOf(0, 0, 1, 0x40, 1), 5, MoonBridge.BUFFER_TYPE_VPS))
        assertNull(units.add(byteArrayOf(0, 0, 1, 0x42, 2, 99), 5, MoonBridge.BUFFER_TYPE_SPS))
        val picture = units.add(byteArrayOf(0, 0, 1, 0x26, 7), 5, MoonBridge.BUFFER_TYPE_PICDATA)
        assertArrayEquals(byteArrayOf(0, 0, 1, 0x40, 1, 0, 0, 1, 0x42, 2, 0, 0, 1, 0x26, 7), picture)
        // The next picture carries no parameter sets of the last keyframe
        assertArrayEquals(byteArrayOf(0, 0, 1, 2, 5), units.add(byteArrayOf(0, 0, 1, 2, 5), 5, MoonBridge.BUFFER_TYPE_PICDATA))
    }

    @Test fun aPictureAloneIsPassedOnWithoutACopyAndOnlyItsLengthCounts() {
        val units = ConsoleDecodeUnits()
        val frame = byteArrayOf(0, 0, 1, 2, 5)
        assertSame(frame, units.add(frame, frame.size, MoonBridge.BUFFER_TYPE_PICDATA))
        assertArrayEquals(byteArrayOf(0, 0, 1), units.add(frame, 3, MoonBridge.BUFFER_TYPE_PICDATA))
    }

    @Test fun clearForgetsParameterSetsOfAnAbandonedKeyframe() {
        val units = ConsoleDecodeUnits()
        units.add(byteArrayOf(0, 0, 1, 0x42), 4, MoonBridge.BUFFER_TYPE_SPS)
        units.clear()
        assertArrayEquals(byteArrayOf(0, 0, 1, 2), units.add(byteArrayOf(0, 0, 1, 2), 4, MoonBridge.BUFFER_TYPE_PICDATA))
    }

    // ConsolePadSink: what SDL forwards reaches the console as Android's ControllerHandler hands it to PsConnection

    private val data = Files.createTempDirectory("delos-ps-pad").toFile()
    private val console = PsConnection(Context(data, data, ShellText("en")), "no-console", PreferenceConfiguration())
    private val sink = ConsolePadSink(console)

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
    }

    @Test fun aButtonDelosHoldsStandsBesideWhatThePadHolds() {
        // The stream menu's XBOX button (StreamInput.tapGuide), here seen on the PlayStation's pad
        sink.controllerArrival(0, 1, MoonBridge.LI_CTYPE_PS.toInt(), 0, 0)
        sink.controllerInput(0, 1, ControllerPacket.A_FLAG, 200, 0, 1000, 0, 0, 0)
        sink.press(ControllerPacket.SPECIAL_BUTTON_FLAG)
        assertEquals(PsButton.CROSS.mask or PsButton.PS.mask, state().buttons)
        sink.controllerInput(0, 1, 0, 200, 0, 1000, 0, 0, 0)
        assertEquals("the pad's own change does not let go of it", PsButton.PS.mask, state().buttons)
        sink.press(0)
        assertEquals(0, state().buttons)
        assertEquals("the pad stays as it is", listOf(200, 1000), listOf(state().l2, state().lx.toInt()))
    }

    @Test fun aNewPictureSizeInTheSameStreamIsDecoded() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name") == "Linux")
        fun keyframe(size: String): ByteArray {
            val file = Files.createTempFile("delos-size", ".h264")
            val process = ProcessBuilder("ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc2=size=$size:rate=30",
                "-frames:v", "1", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "ultrafast", "-f", "h264", file.toString()).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(output, 0, process.waitFor())
            return Files.readAllBytes(file).also { Files.delete(file) }
        }
        val sizes = java.util.Collections.synchronizedList(ArrayList<Pair<Int, Int>>())
        val renderer = com.limelight.desktop.nativeapi.FfmpegVideoRenderer(selectedPresentation = "compose")
        val listener = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(com.limelight.desktop.nativeapi.NativeConnectionListener::class.java)) { _, _, _ -> null }
            as com.limelight.desktop.nativeapi.NativeConnectionListener
        val decoder = ConsoleVideoDecoder(listener, renderer) { "compose" }
        try {
            assertEquals(0, decoder.setup(MoonBridge.VIDEO_FORMAT_H264, 640, 360, 30))
            var number = 1
            for ((width, height) in listOf(640 to 360, 320 to 180)) {
                if (width != 640) decoder.changeSize(width, height)
                val frame = keyframe("${width}x$height")
                // The decoder may hold a frame back until the next one
                val until = System.nanoTime() + 10_000_000_000L
                while (renderer.frame.value?.width != width && System.nanoTime() < until) {
                    val now = System.nanoTime() / 1000
                    decoder.submitDecodeUnit(frame, frame.size, MoonBridge.BUFFER_TYPE_PICDATA, number++, MoonBridge.FRAME_TYPE_IDR, 0.toChar(), now, now)
                    Thread.sleep(20)
                }
                sizes += (renderer.frame.value?.width ?: 0) to (renderer.frame.value?.height ?: 0)
            }
            assertEquals(listOf(640 to 360, 320 to 180), sizes)
        } finally {
            decoder.cleanup()
        }
    }
}
