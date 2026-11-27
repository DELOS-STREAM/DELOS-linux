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
        val listener = object : NativeConnectionListener {
            override fun onStageStarting(stage: Int) { events += "starting:$stage" }
            override fun onStageComplete(stage: Int) { events += "complete:$stage" }
            override fun onStageFailed(stage: Int, errorCode: Int) { events += "failed:$stage:$errorCode" }
            override fun onConnectionStarted() { events += "connected" }
            override fun onConnectionTerminated(errorCode: Int) { events += "terminated:$errorCode" }
            override fun onStatusUpdate(status: Int) { events += "status:$status" }
            override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) { events += "rumble:$controllerNumber:$lowFrequency:$highFrequency" }
            override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) { events += "trigger-rumble:$controllerNumber:$left:$right" }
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
        }
        assertTrue(NativeMoonlightCore.callbackSmoke(listener, renderer))
        assertTrue(events.containsAll(listOf("starting:4", "complete:4", "connected", "status:1", "rumble:0:1000:2000", "trigger-rumble:0:3000:4000", "video-start", "video-frame:7", "video-stop", "video-cleanup", "failed:6:-42", "terminated:0")))
    }
}
