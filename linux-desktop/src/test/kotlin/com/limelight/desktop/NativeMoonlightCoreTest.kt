// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeStreamRenderer
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMoonlightCoreTest {
    @Test fun nativeConnectionConfigurationSmokeDoesNotContactAHost() {
        val result = NativeMoonlightCore.connectionSmoke()
        assertTrue(result.contains("SERVER_INFORMATION"))
        assertTrue(result.contains("STREAM_CONFIGURATION"))
        assertTrue(result.contains("no host contacted"))
    }

    @Test fun nativeCallbacksDispatchLifecycleAndMediaWithoutAHost() {
        val events = mutableListOf<String>()
        var audioPayload = byteArrayOf()
        val listener = object : NativeConnectionListener {
            override fun onStageStarting(stage: Int) { events += "starting:$stage" }
            override fun onStageComplete(stage: Int) { events += "complete:$stage" }
            override fun onStageFailed(stage: Int, errorCode: Int) { events += "failed:$stage:$errorCode" }
            override fun onConnectionStarted() { events += "connected" }
            override fun onConnectionTerminated(errorCode: Int) { events += "terminated:$errorCode" }
            override fun onStatusUpdate(status: Int) { events += "status:$status" }
        }
        val renderer = object : NativeStreamRenderer {
            override fun setupVideo(format: Int, width: Int, height: Int, frameRate: Int): LongArray {
                events += "video-setup:$format:$width:$height:$frameRate"
                return longArrayOf(1, 2, 3, width.toLong() * 4)
            }
            override fun startVideo() { events += "video-start" }
            override fun stopVideo() { events += "video-stop" }
            override fun cleanupVideo() { events += "video-cleanup" }
            override fun onVideoFramePresented(slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean, colorSpace: Int) {
                events += "video-frame:$frameNumber"
            }
            override fun initAudio(audioConfiguration: Int, sampleRate: Int, channels: Int, streams: Int, coupledStreams: Int, samplesPerFrame: Int, mapping: ByteArray): Boolean =
                audioConfiguration == 0x000302CA && sampleRate == 48000 && channels == 2 && streams == 1 && coupledStreams == 1 && samplesPerFrame == 240 && mapping.contentEquals(byteArrayOf(0, 1))
            override fun startAudio() { events += "audio-start" }
            override fun stopAudio() { events += "audio-stop" }
            override fun cleanupAudio() { events += "audio-cleanup" }
            override fun submitAudioSample(data: ByteArray) { audioPayload = data }
        }
        assertTrue(NativeMoonlightCore.callbackSmoke(listener, renderer))
        assertTrue(events.containsAll(listOf("starting:4", "complete:4", "connected", "status:1", "video-start", "video-frame:7", "video-stop", "video-cleanup", "audio-start", "audio-stop", "audio-cleanup", "failed:6:-42", "terminated:0")))
        assertTrue(audioPayload.contentEquals(byteArrayOf(1, 2, 3)))
    }
}
