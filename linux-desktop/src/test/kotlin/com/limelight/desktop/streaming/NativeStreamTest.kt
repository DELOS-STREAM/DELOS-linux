// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.ShellKeys
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeStreamTest {
    @Test fun theEngineIsTheDefaultAndTheWorkerOnlyOnRequest() {
        assertEquals(StreamEngine.NATIVE, StreamEngine.selected(property = null, environment = null))
        assertEquals(StreamEngine.NATIVE, StreamEngine.selected(property = null, environment = "native"))
        assertEquals(StreamEngine.WORKER, StreamEngine.selected(property = null, environment = " Worker "))
        // The JVM property wins over the environment, both ways
        assertEquals(StreamEngine.WORKER, StreamEngine.selected(property = "worker", environment = "native"))
        assertEquals(StreamEngine.NATIVE, StreamEngine.selected(property = "native", environment = "worker"))
    }

    @Test fun thePcGetsTheStreamsOwnSettings() {
        val prefs = PreferenceConfiguration().apply {
            width = 1280; height = 800; fps = 90f; bitrate = 35_000
            audioConfiguration = MoonBridge.AudioConfiguration(6, 0x3f)
            playHostAudio = true
            useVirtualDisplay = true
        }
        val request = NativeStream.streamRequest(prefs)
        assertEquals(listOf(1280, 800, 90, 35_000, 6, 0x3f), listOf(request.width, request.height, request.framesPerSecond,
            request.bitrateKbps, request.audioChannels, request.audioChannelMask))
        assertTrue(request.localAudio)
        assertTrue(request.virtualDisplay)
    }

    @Test fun hevcIsOfferedUnlessH264IsForced() {
        val prefs = PreferenceConfiguration().apply { videoFormat = PreferenceConfiguration.FormatOption.AUTO }
        val both = NativeMoonlightConnection.VIDEO_FORMAT_H264 or NativeMoonlightConnection.VIDEO_FORMAT_H265
        assertEquals(both, NativeStream.supportedVideoFormats(prefs))
        prefs.videoFormat = PreferenceConfiguration.FormatOption.FORCE_HEVC
        assertEquals(both, NativeStream.supportedVideoFormats(prefs))
        prefs.videoFormat = PreferenceConfiguration.FormatOption.FORCE_H264
        assertEquals(NativeMoonlightConnection.VIDEO_FORMAT_H264, NativeStream.supportedVideoFormats(prefs))
        assertEquals("HEVC", NativeStream.codecName(NativeMoonlightConnection.VIDEO_FORMAT_H265))
        assertEquals("H.264", NativeStream.codecName(NativeMoonlightConnection.VIDEO_FORMAT_H264))
    }

    @Test fun theStatisticsAreRatesOfTheLastWindow() {
        val window = StatsWindow()
        // The first call only starts the window: no rate exists yet, so there is none (not a window of zeros)
        assertNull(window.next(0L, 0, 0, NativeMoonlightConnection.VideoStats(0, 0, 0, 0)))
        // Two seconds: 120 frames decoded, 110 drawn, 4 ms of decoding each, 2 of 120 frames lost
        val second = window.next(2_000_000_000L, 120, 110, NativeMoonlightConnection.VideoStats(480_000_000L, 120, 118, 2))!!
        assertEquals(60f, second.incomingFps)
        assertEquals(55f, second.renderingFps)
        assertEquals(4f, second.decodeMs)
        assertEquals(2f * 100f / 120f, second.lossPercent)
        // A window without new frames reports nothing new, not the stream's totals; what it cannot measure is unavailable
        val idle = window.next(3_000_000_000L, 120, 110, NativeMoonlightConnection.VideoStats(480_000_000L, 120, 118, 2))!!
        assertEquals(listOf(0f, 0f), listOf(idle.incomingFps, idle.renderingFps))
        assertNull(idle.decodeMs)
        assertNull(idle.handOffMs)
        assertNull(idle.lossPercent)
    }

    @Test fun aSlowStopIsReportedWhileItRunsAndWithItsTime() {
        val warnings = java.util.concurrent.CopyOnWriteArrayList<String>()
        slowStopWarning(100, { warnings += it }) { Thread.sleep(400) }
        assertEquals(2, warnings.size, warnings.toString())
        assertTrue(warnings[0].contains("takes longer than 100 ms"))
        assertTrue(warnings[1].startsWith("Stopping the connection took "))
        warnings.clear()
        slowStopWarning(1_000, { warnings += it }) {}
        Thread.sleep(50)
        assertTrue(warnings.isEmpty(), "a quick stop says nothing")
    }

    @Test fun ctrlAltShiftQLeavesOnceTheModifiersAreUpAndThePcNeverSeesQ() {
        val actions = mutableListOf<Int>()
        val combos = StreamKeyCombos { actions += it }
        val ctrl = StreamKeyCombos.modifierMask(KeyEvent.VK_CONTROL)
        val alt = StreamKeyCombos.modifierMask(KeyEvent.VK_ALT)
        val shift = StreamKeyCombos.modifierMask(KeyEvent.VK_SHIFT)
        // The modifiers themselves reach the PC
        assertFalse(combos.onKey(ShellKeys.KEYCODE_CTRL_LEFT, true, ctrl))
        assertFalse(combos.onKey(ShellKeys.KEYCODE_ALT_LEFT, true, alt))
        assertFalse(combos.onKey(ShellKeys.KEYCODE_SHIFT_LEFT, true, shift))
        // Q is the client's, down and up; another key down meanwhile is eaten
        assertTrue(combos.onKey(ShellKeys.KEYCODE_Q, true, 0))
        assertTrue(combos.onKey(ShellKeys.KEYCODE_A, true, 0))
        assertTrue(combos.onKey(ShellKeys.KEYCODE_Q, false, 0))
        assertTrue(actions.isEmpty())
        // The releases pass; the action runs with the last one
        assertFalse(combos.onKey(ShellKeys.KEYCODE_CTRL_LEFT, false, ctrl))
        assertFalse(combos.onKey(ShellKeys.KEYCODE_ALT_LEFT, false, alt))
        assertTrue(actions.isEmpty())
        assertFalse(combos.onKey(ShellKeys.KEYCODE_SHIFT_LEFT, false, shift))
        assertEquals(listOf(ShellKeys.KEYCODE_Q), actions)
        // Without all three modifiers Q is an ordinary key for the PC
        assertFalse(combos.onKey(ShellKeys.KEYCODE_CTRL_LEFT, true, ctrl))
        assertFalse(combos.onKey(ShellKeys.KEYCODE_Q, true, 0))
        assertEquals(1, actions.size)
    }
}
