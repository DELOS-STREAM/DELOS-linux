// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The DELOS output's live controls and sizes on the desktop, without a GL (the GL passes: LinuxPearlGlTest). */
class LinuxDelosOutputTest {
    private fun prefs(enabled: Boolean = false) = PreferenceConfiguration().apply {
        upscalerEnabled = enabled
        upscalerMode = UpscalerMode.PEARL
        upscalerSharpness = 0
        supersamplingLevel = 1
    }

    @Test fun theMenuControlsWriteTheStreamsSettingsAsAndroidsDecoderDoes() {
        val prefs = prefs()
        val stage = LinuxDelosOutput(prefs) {}
        assertEquals(UpscalerStatus.OFF, stage.upscalingStatus)
        stage.setUpscalingEnabled(true)
        stage.setUpscalingMode(UpscalerMode.SHARPEN_ONLY.index())
        stage.setUpscalingSharpness(140)
        stage.setSupersamplingLevel(5)
        // The stream menu reads these back (StreamMenu: prefs.upscalerMode, prefs.upscalerSharpness) and saves them (upscalerSaveValues)
        assertTrue(prefs.upscalerEnabled)
        assertEquals(UpscalerMode.SHARPEN_ONLY, prefs.upscalerMode)
        assertEquals(100, prefs.upscalerSharpness)
        assertEquals(2, prefs.supersamplingLevel)
        // Requested, nothing drawn yet: starting, as Android's stage before its first frame
        assertEquals(UpscalerStatus.STARTING, stage.upscalingStatus)
        stage.setUpscalingEnabled(false)
        assertEquals(UpscalerStatus.OFF, stage.upscalingStatus)
        assertNull(stage.scaleDescription)
    }

    @Test fun theBridgesFramesGiveDelosPearlTheStreamsQp() {
        // An x265 clip as the bridge hands it over (MediaCodecDecoderRenderer.submitDecodeUnit's streamQp.add): its key frame
        // with its parameter sets, QP 30 (StreamQpTest's fixture, checked against FFmpeg's trace_headers)
        val stream = java.io.File("../app/src/test/resources/streamqp/x265.hevc").readBytes()
        val stage = LinuxDelosOutput(prefs()) {}
        stage.addPicture(stream, stream.size, 16_667L) // before a stream: nothing to read into
        assertNull(stage.streamQp)
        stage.startStream(160, 90, 60, MoonBridge.VIDEO_FORMAT_H265)
        stage.addPicture(stream, stream.size, 33_333L)
        val frame = stage.streamQp!!.frame()
        assertTrue(StreamQp.known(frame))
        assertEquals(30, StreamQp.qp(frame))
        assertEquals(StreamQpParser.TYPE_INTRA, StreamQp.type(frame))
        // The windows draw the frame at its presentation time in nanoseconds: Pearl finds the drawn picture's own record by it
        assertEquals(frame, stage.streamQp!!.drawn(33_333_000L))
        assertEquals(0L, stage.streamQp!!.drawn(16_667_000L))
    }

    @Test fun theSharpnessIsAndroidsEffectiveSharpness() {
        assertEquals(0, LinuxDelosOutput.effectiveSharpness(false, UpscalerMode.PEARL, 80))
        assertEquals(80, LinuxDelosOutput.effectiveSharpness(true, UpscalerMode.PEARL, 80))
        assertEquals(50, LinuxDelosOutput.effectiveSharpness(true, UpscalerMode.SHARPEN_ONLY, 0))
        assertEquals(100, LinuxDelosOutput.effectiveSharpness(true, UpscalerMode.SHARPEN_ONLY, 100))
    }

    @Test fun supersamplingAppliesToAPictureShownAtItsOwnSizeAndNeverToSharpenOnly() {
        val stage = LinuxDelosOutput(prefs()) {}
        stage.place(1280, 720, 1280, 800)
        assertFalse(stage.isSupersamplingMode())
        stage.place(1280, 720, 1280, 720)
        assertTrue(stage.isSupersamplingMode())
        stage.setUpscalingMode(UpscalerMode.SHARPEN_ONLY.index())
        assertFalse(stage.isSupersamplingMode())
    }

    @Test fun anOffStageDrawsNothing() {
        val stage = LinuxDelosOutput(prefs(enabled = false)) {}
        assertNull(stage.render(1, 1280, 720, false, 1280, 800, 1L, 1L))
        assertFalse(stage.active)
    }

    @Test fun theDesktopGlslIsAndroidsWithItsOwnVersionLine() {
        val source = LinuxGlPrograms.asset(LinuxPearl.UPSCALE)
        val desktop = LinuxGlPrograms.desktop(source, LinuxGlPrograms.desktopVersion(4, 6))
        assertTrue(desktop.startsWith("#version 430\n"))
        assertEquals(source.substringAfter('\n'), desktop.substringAfter('\n'))
        assertEquals("#version 410", LinuxGlPrograms.desktopVersion(4, 1))
        for (name in listOf(LinuxPearl.DEBLOCK, LinuxPearl.MEAN, LinuxPearl.NET_FEATURES, LinuxPearl.NET_CONTEXT, LinuxPearl.NET_HEADS,
                LinuxPearl.MIX, LinuxPearl.SMOOTH, LinuxPearl.DETAIL, LinuxPearl.UPSCALE, "delos/sharpen_only.frag")) {
            assertTrue(LinuxGlPrograms.desktop(LinuxGlPrograms.asset(name), "#version 430").startsWith("#version 430\n"), name)
        }
        assertFailsWith<IllegalArgumentException> { LinuxGlPrograms.desktop("#version 330 core\nvoid main(){}", "#version 430") }
    }
}
