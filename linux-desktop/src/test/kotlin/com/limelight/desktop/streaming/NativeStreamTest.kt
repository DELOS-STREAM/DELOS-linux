// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.HdrSupport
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
    @org.junit.Before fun loadNativeBridge() {
        assertTrue(com.limelight.desktop.nativeapi.NativeMoonlightCore.load())
    }

    @Test fun thePcGetsTheResolutionScalePreference() {
        val directory = java.nio.file.Files.createTempDirectory("delos-scale").toFile()
        try {
            val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
            val prefs = com.limelight.shell.platform.JsonSharedPreferences(java.io.File(directory, "prefs.json"))

            val defaultRequest = NativeStream.streamRequest(
                PreferenceConfiguration.readPreferences(context, com.limelight.shell.platform.JsonSharedPreferences(java.io.File(directory, "prefs.json"))), attachedPads = 0)
            assertEquals(100, defaultRequest.resolutionScalePercent)

            for (value in listOf(20, 24, 75, 100, 150, 200)) {
                prefs.edit().putInt("seekbar_resolution_scale_factor", value).apply()
                val request = NativeStream.streamRequest(
                    PreferenceConfiguration.readPreferences(context, com.limelight.shell.platform.JsonSharedPreferences(java.io.File(directory, "prefs.json"))), attachedPads = 0)
                assertEquals(value, request.resolutionScalePercent)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun thePcGetsTheStreamsOwnSettings() {
        val prefs = PreferenceConfiguration().apply {
            resolutionScaleFactor = 100
            width = 1280; height = 800; fps = 90f; bitrate = 35_000
            audioConfiguration = MoonBridge.AudioConfiguration(6, 0x3f)
            playHostAudio = true
            useVirtualDisplay = true
            multiController = true
        }
        val request = NativeStream.streamRequest(prefs, attachedPads = 2)
        assertEquals(listOf(1280, 800, 90, 35_000, 6, 0x3f), listOf(request.width, request.height, request.framesPerSecond,
            request.bitrateKbps, request.audioChannels, request.audioChannelMask))
        assertTrue(request.localAudio)
        assertTrue(request.virtualDisplay)
        // Both attached pads are present for the PC from the launch, with multi-controller (Android's default)
        assertEquals(0b11, request.controllerMask)
    }

    @Test fun warpAsksThePcForTwiceOrFourTimesTheFrameRate() {
        // Warp Drive and Warp 2 (StreamDisplayPlanner.java:313): the connection's frame rate grows, the launch's mode keeps the setting's,
        // and the window shows the newest frame (minimum latency)
        val directory = java.nio.file.Files.createTempDirectory("delos-warp").toFile()
        try {
            val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
            val cases = mapOf("balanced" to 60, "warp" to 120, "warp2" to 240)
            for ((pacing, streamFps) in cases) {
                val prefs = com.limelight.shell.platform.JsonSharedPreferences(java.io.File(directory, "prefs-$pacing.json"))
                prefs.edit().putString("frame_pacing", pacing).putString("list_fps", "60").apply()
                val config = PreferenceConfiguration.readPreferences(context, prefs)
                val request = NativeStream.streamRequest(config, attachedPads = 0)
                assertEquals(60 to streamFps, request.framesPerSecond to request.streamFramesPerSecond, "frame_pacing=$pacing")
                if (pacing != "balanced") assertEquals(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, config.framePacing)
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun theSurroundSettingAsksThePcForItsChannels() {
        // list_audio_config as on Android: 7.1 asks for eight channels with the 7.1 speaker mask, 5.1 for six, stereo for two
        val directory = java.nio.file.Files.createTempDirectory("delos-surround").toFile()
        try {
            val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
            val cases = mapOf("71" to (8 to 0x63F), "51" to (6 to 0x3F), "2" to (2 to 0x3))
            for ((value, expected) in cases) {
                val prefs = com.limelight.shell.platform.JsonSharedPreferences(java.io.File(directory, "prefs-$value.json"))
                prefs.edit().putString("list_audio_config", value).apply()
                val request = NativeStream.streamRequest(PreferenceConfiguration.readPreferences(context, prefs), attachedPads = 0)
                assertEquals(expected, request.audioChannels to request.audioChannelMask, "list_audio_config=$value")
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun autoSurroundAsksForWhatTheDefaultOutputPlays() {
        // list_audio_config=auto (DelosStreamActivity.java:754): the default sink's channels decide, as SurroundAuto.decide on Android
        val directory = java.nio.file.Files.createTempDirectory("delos-surround-auto").toFile()
        try {
            val context = com.limelight.shell.platform.Context(directory, directory, com.limelight.shell.platform.ShellText("en"))
            val prefs = com.limelight.shell.platform.JsonSharedPreferences(java.io.File(directory, "prefs.json"))
            prefs.edit().putString("list_audio_config", "auto").apply()
            val config = PreferenceConfiguration.readPreferences(context, prefs)
            val cases = mapOf(8 to (8 to 0x63F), 12 to (8 to 0x63F), 6 to (6 to 0x3F), 2 to (2 to 0x3), 0 to (2 to 0x3))
            for ((sinkChannels, expected) in cases) {
                val request = NativeStream.streamRequest(config, attachedPads = 0, outputChannels = sinkChannels)
                assertEquals(expected, request.audioChannels to request.audioChannelMask, "sink channels $sinkChannels")
            }
            // A fixed choice ignores the output
            prefs.edit().putString("list_audio_config", "51").apply()
            val fixed = NativeStream.streamRequest(PreferenceConfiguration.readPreferences(context, prefs), attachedPads = 0, outputChannels = 2)
            assertEquals(6 to 0x3F, fixed.audioChannels to fixed.audioChannelMask)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun aConsoleStreamNeverRunsPhaseLock() {
        val phaseLock = PreferenceConfiguration().apply { framePacing = PreferenceConfiguration.FRAME_PACING_PHASE_LOCK }
        assertEquals(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, NativeStream.consolePreferences(phaseLock).framePacing)
        // Nor the FPS limit, which would ask a console for a rate it does not have
        val capped = PreferenceConfiguration().apply { framePacing = PreferenceConfiguration.FRAME_PACING_CAP_FPS }
        assertEquals(PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS, NativeStream.consolePreferences(capped).framePacing)
        // Every other mode, Fast V-Sync included, stays as the console's settings have it
        for (mode in listOf(PreferenceConfiguration.FRAME_PACING_BALANCED,
            PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS, PreferenceConfiguration.FRAME_PACING_FAST_VSYNC)) {
            val prefs = PreferenceConfiguration().apply { framePacing = mode }
            assertEquals(mode, NativeStream.consolePreferences(prefs).framePacing)
        }
    }

    @Test fun pyroWaveIsOfferedWhenChosenAndDecodableInHdr10WithTheHdrWindow() {
        val prefs = PreferenceConfiguration().apply { videoFormat = PreferenceConfiguration.FormatOption.PYROWAVE }
        val usual = MoonBridge.VIDEO_FORMAT_H264 or MoonBridge.VIDEO_FORMAT_H265
        // The usual codecs stay as the PC's fallback; 4:2:0 always, 4:4:4 when chosen
        assertEquals(usual or MoonBridge.VIDEO_FORMAT_PYROWAVE, NativeStream.supportedVideoFormats(prefs, pyroWave = true))
        assertEquals(usual, NativeStream.supportedVideoFormats(prefs, pyroWave = false))
        assertEquals(listOf(com.limelight.R.string.stream_warn_pyrowave_unavailable), NativeStream.startWarnings(prefs, false, pyroWave = false))
        prefs.pyroWaveChroma444 = true
        assertEquals(usual or MoonBridge.VIDEO_FORMAT_PYROWAVE or MoonBridge.VIDEO_FORMAT_PYROWAVE_444,
            NativeStream.supportedVideoFormats(prefs, pyroWave = true))
        // HDR on without the HDR stream window (an SDR display): the stream is SDR, 4:4:4 stays (DelosStreamActivity's willStreamHdr)
        prefs.enableHdr = true
        assertEquals(usual or MoonBridge.VIDEO_FORMAT_PYROWAVE or MoonBridge.VIDEO_FORMAT_PYROWAVE_444,
            NativeStream.supportedVideoFormats(prefs, hdr = HdrSupport.NONE, pyroWave = true))
        // With it: PyroWave's HDR10, 4:2:0 only (PyroWaveFormats), and the player is told that 4:4:4 gave way
        val hdr = HdrSupport(hdr10 = true, main10Hevc = true, main10Av1 = true, report = "")
        assertEquals(usual or MoonBridge.VIDEO_FORMAT_H265_MAIN10 or MoonBridge.VIDEO_FORMAT_PYROWAVE or MoonBridge.VIDEO_FORMAT_PYROWAVE_HDR10,
            NativeStream.supportedVideoFormats(prefs, hdr = hdr, pyroWave = true))
        assertEquals(listOf(com.limelight.R.string.stream_warn_pyrowave_444_hdr), NativeStream.startWarnings(prefs, false, hdr, pyroWave = true))
        // PyroWave makes its own HDR10: no Main10 decoder is needed for the window, nor is the player told of one
        val noMain10 = HdrSupport(hdr10 = true, main10Hevc = false, main10Av1 = false, report = "")
        assertTrue(NativeStream.hdrWindowWanted(prefs, noMain10, pyroWaveHdr = true))
        assertFalse(NativeStream.hdrWindowWanted(prefs, noMain10, pyroWaveHdr = false))
        assertFalse(NativeStream.hdrWindowWanted(prefs, HdrSupport.NONE, pyroWaveHdr = true))
        assertEquals(listOf(com.limelight.R.string.stream_warn_pyrowave_444_hdr), NativeStream.startWarnings(prefs, false, noMain10, pyroWave = true))
        assertEquals("PyroWave", NativeStream.codecName(MoonBridge.VIDEO_FORMAT_PYROWAVE_444))
    }

    @Test fun pyroWaveNeverRunsFastVsyncOrPhaseLock() {
        val pacing = com.limelight.desktop.nativeapi.WindowPacingMode
        for (mode in listOf(PreferenceConfiguration.FRAME_PACING_FAST_VSYNC, PreferenceConfiguration.FRAME_PACING_PHASE_LOCK)) {
            assertEquals(PreferenceConfiguration.FRAME_PACING_MIN_LATENCY, pacing.forCodec(mode, pyroWave = true))
            assertEquals(mode, pacing.forCodec(mode, pyroWave = false))
        }
        assertEquals(PreferenceConfiguration.FRAME_PACING_BALANCED, pacing.forCodec(PreferenceConfiguration.FRAME_PACING_BALANCED, pyroWave = true))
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

    @Test fun av1IsOfferedOnlyWhenForcedAndDecodableAndHdrFallsBackToSdrWithAWarning() {
        val prefs = PreferenceConfiguration().apply { videoFormat = PreferenceConfiguration.FormatOption.FORCE_AV1 }
        val h264AndHevc = MoonBridge.VIDEO_FORMAT_H264 or MoonBridge.VIDEO_FORMAT_H265
        assertEquals(h264AndHevc or MoonBridge.VIDEO_FORMAT_AV1_MAIN8, NativeStream.supportedVideoFormats(prefs, av1Decodable = true))
        assertEquals(h264AndHevc, NativeStream.supportedVideoFormats(prefs, av1Decodable = false))
        assertEquals(listOf(com.limelight.R.string.stream_warn_no_av1_decoder), NativeStream.startWarnings(prefs, av1Decodable = false))
        assertEquals(emptyList<Int>(), NativeStream.startWarnings(prefs, av1Decodable = true))
        // AV1 is not offered unless forced (Android's findAv1Decoder)
        prefs.videoFormat = PreferenceConfiguration.FormatOption.AUTO
        assertEquals(h264AndHevc, NativeStream.supportedVideoFormats(prefs, av1Decodable = true))
        // HDR without an HDR display (no HDR stream window here): no 10-bit format is offered and the player is told
        prefs.enableHdr = true
        assertEquals(h264AndHevc, NativeStream.supportedVideoFormats(prefs, av1Decodable = true))
        assertEquals(listOf(com.limelight.R.string.stream_warn_display_no_hdr10), NativeStream.startWarnings(prefs, av1Decodable = false))
        assertEquals("AV1", NativeStream.codecName(MoonBridge.VIDEO_FORMAT_AV1_MAIN8))
    }

    @Test fun anHdrDisplayAndAMain10DecoderGetTheTenBitFormatsAsOnAndroid() {
        val prefs = PreferenceConfiguration().apply {
            enableHdr = true; videoFormat = PreferenceConfiguration.FormatOption.AUTO
            resolutionScaleFactor = 100
            width = 1920; height = 1080; fps = 60f; bitrate = 40_000
        }
        val hdr = HdrSupport(hdr10 = true, main10Hevc = true, main10Av1 = true, report = "")
        val h264AndHevc = MoonBridge.VIDEO_FORMAT_H264 or MoonBridge.VIDEO_FORMAT_H265
        assertEquals(h264AndHevc or MoonBridge.VIDEO_FORMAT_H265_MAIN10, NativeStream.supportedVideoFormats(prefs, av1Decodable = true, hdr = hdr))
        assertEquals(emptyList<Int>(), NativeStream.startWarnings(prefs, av1Decodable = true, hdr = hdr))
        // AV1 Main10 only with AV1 forced, as AV1 itself
        prefs.videoFormat = PreferenceConfiguration.FormatOption.FORCE_AV1
        assertEquals(h264AndHevc or MoonBridge.VIDEO_FORMAT_H265_MAIN10 or MoonBridge.VIDEO_FORMAT_AV1_MAIN8 or MoonBridge.VIDEO_FORMAT_AV1_MAIN10,
            NativeStream.supportedVideoFormats(prefs, av1Decodable = true, hdr = hdr))
        // H.264 forced: no 10-bit format, so no HDR stream window either
        prefs.videoFormat = PreferenceConfiguration.FormatOption.FORCE_H264
        assertEquals(MoonBridge.VIDEO_FORMAT_H264, NativeStream.supportedVideoFormats(prefs, hdr = hdr))
        assertFalse(NativeStream.hdrCodecOffered(prefs, hdr))
        // HDR switched off: the PC gets 8-bit formats whatever the display shows
        prefs.videoFormat = PreferenceConfiguration.FormatOption.AUTO
        assertTrue(NativeStream.hdrCodecOffered(prefs, hdr))
        prefs.enableHdr = false
        assertEquals(h264AndHevc, NativeStream.supportedVideoFormats(prefs, hdr = hdr))
        assertEquals(emptyList<Int>(), NativeStream.startWarnings(prefs, av1Decodable = true, hdr = hdr))
        assertFalse(NativeStream.streamRequest(prefs, attachedPads = 0).hdr)
        assertTrue(NativeStream.streamRequest(prefs, attachedPads = 0, hdr = true).hdr)
    }

    @Test fun anHdrDisplayWithoutAMain10DecoderStreamsSdrWithTheDecoderWarning() {
        val prefs = PreferenceConfiguration().apply { enableHdr = true }
        val noMain10 = HdrSupport(hdr10 = true, main10Hevc = false, main10Av1 = false, report = "")
        assertEquals(listOf(com.limelight.R.string.stream_warn_decoder_no_hdr10), NativeStream.startWarnings(prefs, av1Decodable = false, hdr = noMain10))
        assertEquals(MoonBridge.VIDEO_FORMAT_H264 or MoonBridge.VIDEO_FORMAT_H265, NativeStream.supportedVideoFormats(prefs, hdr = noMain10))
        assertFalse(NativeStream.hdrCodecOffered(prefs, noMain10))
    }

    @Test fun thePresentersProbeLineDecidesHdr10AndDelosHdrOverridesIt() {
        val line = "2|driver=wayland device=AMD hdr10=yes dmabuf=yes"
        val found = HdrSupport.parse(line, main10Hevc = true, main10Av1 = false, override = null)
        assertTrue(found.hdr10)
        assertTrue(found.streamable)
        assertEquals("driver=wayland device=AMD hdr10=yes dmabuf=yes", found.report)
        // An SDR surface (an X11 session, HDR off in the display settings)
        assertFalse(HdrSupport.parse("1|driver=x11 hdr10=no", true, false, null).hdr10)
        // No presenter at all, a broken line
        assertFalse(HdrSupport.parse(null, true, true, null).streamable)
        assertFalse(HdrSupport.parse("garbage", true, true, null).hdr10)
        // DELOS_HDR=force takes a working presenter's surface as HDR10; =off never offers HDR
        assertTrue(HdrSupport.parse("1|driver=x11", true, false, "force").hdr10)
        assertFalse(HdrSupport.parse("0|no Vulkan", true, false, "force").hdr10)
        assertEquals(HdrSupport.NONE, HdrSupport.parse(line, true, true, "off"))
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

    @Test fun theReceiveRateJitterAndHostTimeAreThoseOfTheLastWindow() {
        val window = StatsWindow()
        window.next(0L, 0, 0, NativeMoonlightConnection.VideoStats(0, 0, 0, 0))
        // One second: 60 frames of 50 000 bytes (24 Mb/s); 58 gaps alternating 15 and 18 ms around 16.5 (σ 1.5 ms); 30 frames whose
        // PC took 4.5 ms each (45 tenths)
        val gaps = (0 until 58).map { if (it % 2 == 0) 15_000L else 18_000L }
        val stats = NativeMoonlightConnection.VideoStats(0, 0, 60, 0, receivedBytes = 3_000_000, arrivalGaps = 58,
            arrivalGapMicros = gaps.sum(), arrivalGapSquares = gaps.sumOf { it * it },
            hostLatencyFrames = 30, hostLatencyTenthsMs = 30 * 45)
        val second = window.next(1_000_000_000L, 60, 60, stats)!!
        assertEquals(24f, second.receiveMbps!!, 1e-4f)
        assertEquals(1.5f, second.jitterMs!!, 1e-4f)
        assertEquals(4.5f, second.hostMs!!, 1e-4f)
        // A window without frames: no rate, no jitter, no PC time (unavailable, not zero)
        val idle = window.next(2_000_000_000L, 60, 60, stats)!!
        assertNull(idle.receiveMbps)
        assertNull(idle.jitterMs)
        assertNull(idle.hostMs)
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

    /** A PC player with only a keyboard opens the stream menu with Ctrl+Alt+Shift+M (DELOS-STREAM/DELOS-linux#8, B1). */
    @Test fun ctrlAltShiftMOpensTheMenuAndThePcNeverSeesM() {
        val actions = mutableListOf<Int>()
        val combos = StreamKeyCombos { actions += it }
        for (code in listOf(ShellKeys.KEYCODE_CTRL_LEFT, ShellKeys.KEYCODE_ALT_LEFT, ShellKeys.KEYCODE_SHIFT_RIGHT)) {
            assertFalse(combos.onKey(code, true, StreamKeyCombos.modifierMaskOf(code)))
        }
        assertEquals(StreamKeyCombos.MODIFIER_CTRL or StreamKeyCombos.MODIFIER_ALT or StreamKeyCombos.MODIFIER_SHIFT, combos.modifiers)
        assertTrue(combos.onKey(com.limelight.shell.settings.StreamMenuKeyboard.KEY, true, 0))
        assertTrue(combos.onKey(com.limelight.shell.settings.StreamMenuKeyboard.KEY, false, 0))
        for (code in listOf(ShellKeys.KEYCODE_CTRL_LEFT, ShellKeys.KEYCODE_ALT_LEFT, ShellKeys.KEYCODE_SHIFT_RIGHT)) {
            assertFalse(combos.onKey(code, false, StreamKeyCombos.modifierMaskOf(code)))
        }
        assertEquals(listOf(ShellKeys.KEYCODE_M), actions)
        assertEquals(0, combos.modifiers)
        // The Delos keyboard's latched Ctrl holds for the keys after it, as StreamKeyHandler's modifier flags do
        assertFalse(combos.onKey(ShellKeys.KEYCODE_CTRL_LEFT, true, StreamKeyCombos.modifierMaskOf(ShellKeys.KEYCODE_CTRL_LEFT)))
        assertFalse(combos.onKey(ShellKeys.KEYCODE_C, true, StreamKeyCombos.modifierMaskOf(ShellKeys.KEYCODE_C)))
        assertEquals(StreamKeyCombos.MODIFIER_CTRL, combos.modifiers)
    }
    @Test fun decodedFramesAreIndependentOfDeliveryAndDecodeWaitIsNotCodecWork() {
        val window = StatsWindow()
        fun counters(frames: Long) = NativeMoonlightConnection.VideoStats(
            decodeNanos = frames * 101_000_000L, decodedUnits = frames, receivedUnits = frames, lostFrames = 0,
            decodeQueueNanos = frames * 100_000_000L, decodeWorkNanos = frames * 1_000_000L, outputFrames = frames)
        assertNull(window.next(0L, 0, 0, counters(0)))
        val sample = window.next(1_000_000_000L, 45, 44, counters(60))!!
        assertEquals(60f, sample.receivedFps)
        assertEquals(60f, sample.incomingFps)
        assertEquals(44f, sample.renderingFps)
        assertEquals(101f, sample.decodeMs)
        assertEquals(100f, sample.decodeQueueMs)
        assertEquals(1f, sample.decodeWorkMs)
        assertEquals(0f, sample.lossPercent)
        val idle = window.next(2_000_000_000L, 45, 44, counters(60))!!
        assertNull(idle.decodeWorkMs)
        assertNull(idle.decodeQueueMs)
    }
}
