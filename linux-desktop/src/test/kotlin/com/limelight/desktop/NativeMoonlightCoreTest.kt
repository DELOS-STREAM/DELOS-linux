// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeStreamRenderer
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeMoonlightCoreTest {
    @Test fun sharedMoonBridgeApiLoadsAndRejectsAnUnpreparedStart() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name") == "Linux")
        assertTrue(NativeMoonlightCore.load())
        assertTrue(MoonBridge.getStageName(0).isNotBlank())
        val result = MoonBridge.startConnection(
            "localhost", "7.1.0", null, null, 1, 1280, 720, 60, 10_000, 1392,
            0, 0, 1, 6000, ByteArray(16), ByteArray(16), 0, 0, 0,
        )
        assertEquals(-2, result)
        // No connection was claimed or opened; the static stop must be harmless.
        MoonBridge.stopConnection()
    }

    @Test fun nativeConnectionConfigurationSmokeDoesNotContactAHost() {
        val result = NativeMoonlightCore.connectionSmoke()
        assertTrue(result.contains("SERVER_INFORMATION"))
        assertTrue(result.contains("STREAM_CONFIGURATION"))
        assertTrue(result.contains("no host contacted"))
    }

    @Test fun nativeCallbacksRepeatRendererSetupStartAndCleanupWithoutAHost() {
        val events = mutableListOf<String>()
        val listener = object : NativeConnectionListener {
            override fun onStageStarting(stage: Int) { events += "starting:$stage" }
            override fun onStageComplete(stage: Int) { events += "complete:$stage" }
            override fun onStageFailed(stage: Int, errorCode: Int) { events += "failed:$stage:$errorCode" }
            override fun onConnectionStarted() { events += "connected" }
            override fun onConnectionTerminated(errorCode: Int) { events += "terminated:$errorCode" }
            override fun onStatusUpdate(status: Int) { events += "status:$status" }
            override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) { events += "rumble:$controllerNumber:$lowFrequency:$highFrequency" }
            override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) { events += "trigger-rumble:$controllerNumber:$left:$right" }
            override fun onControllerHaptics(controllerNumber: Int, pcm: ByteArray, frames: Int) {
                events += "haptics:$controllerNumber:$frames:" + pcm.take(frames * 4).joinToString(",")
            }
            override fun onAudioSetup(sampleRate: Int, channels: Int) { events += "audio-setup:$sampleRate:$channels" }
            // As the shared AudioBacklog while the network is steady; the smoke fails when the bridge does not pass the answer on
            override fun onAudioArrived(pendingMs: Int): Boolean = pendingMs < 40
            override fun onAudioPacket(pcm: ShortArray, backlogMs: Float, blockMs: Float, ranDry: Boolean): ShortArray {
                events += "audio:$backlogMs:$blockMs:$ranDry:" + pcm.joinToString(",")
                // The first call gives back a shorter packet, the next one a longer one
                return if (pcm.size == 6) pcm.copyOfRange(2, 6) else ShortArray(8) { 7 }
            }
        }
        val renderer = object : NativeStreamRenderer {
            override fun setupVideo(format: Int, width: Int, height: Int, frameRate: Int): LongArray {
                events += "video-setup:$format:$width:$height:$frameRate"
                // Four slots' luma, Cb and Cr addresses, then the luma and the chroma row bytes
                return longArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, width.toLong(), width / 2L)
            }
            override fun startVideo() { events += "video-start" }
            override fun stopVideo() { events += "video-stop" }
            override fun cleanupVideo() { events += "video-cleanup" }
            override fun onVideoFramePresented(slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean, colorSpace: Int,
                                               fullRange: Boolean): Boolean {
                events += "video-frame:$frameNumber"
                return true
            }
            override fun onGpuFramePresented(slot: Int, generation: Long, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long) = false
        }
        repeat(5) { assertTrue(NativeMoonlightCore.callbackSmoke(listener, renderer)) }
        assertTrue(events.containsAll(listOf("starting:4", "complete:4", "connected", "status:1", "rumble:0:1000:2000", "trigger-rumble:0:3000:4000", "haptics:1:2:2,1,4,3,-1,-1,-1,127",
            "audio-setup:48000:2", "audio:25.5:5.0:false:1,-1,2,-2,3,-3", "audio:-1.0:5.0:true:2,-2,3,-3", "audio:0.0:5.0:false:7,7,7,7,7,7,7,7", "video-start", "video-frame:7", "video-stop", "video-cleanup", "failed:6:-42", "terminated:0")))
        assertEquals(5, events.count { it == "video-setup:${NativeMoonlightConnection.VIDEO_FORMAT_H264}:1280:720:60" })
        assertEquals(5, events.count { it == "video-start" })
        assertEquals(5, events.count { it == "video-stop" })
        assertEquals(5, events.count { it == "video-cleanup" })
    }
}
