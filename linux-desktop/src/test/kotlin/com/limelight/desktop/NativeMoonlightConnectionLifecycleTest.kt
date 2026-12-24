// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeStreamRenderer
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.LinuxPendingSession
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.nvstream.StreamConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class NativeMoonlightConnectionLifecycleTest {
    @Test
    fun intentionalShutdownIsIdempotentAndKeepsItsSessionIdentity() {
        val sessionId = "lifecycle-test-session"
        val session = LinuxPendingSession(
            app = LinuxGameStreamTransport.GameStreamApp(41, 0, "Fixture app", "fixture", false),
            verb = "launch",
            sessionUrl = null,
            serverAppVersion = "test",
            serverGfeVersion = null,
            serverCodecModeSupport = 1,
            request = LinuxStreamRequest(),
            remoteInputKey = ByteArray(16),
            remoteInputKeyId = 0,
            remoteInputIv = ByteArray(16),
        )
        val listener = object : NativeConnectionListener {
            override fun onStageStarting(stage: Int) = Unit
            override fun onStageComplete(stage: Int) = Unit
            override fun onStageFailed(stage: Int, errorCode: Int) = Unit
            override fun onConnectionStarted() = Unit
            override fun onConnectionTerminated(errorCode: Int) = Unit
            override fun onStatusUpdate(status: Int) = Unit
            override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) = Unit
            override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) = Unit
        }
        val renderer = object : NativeStreamRenderer {
            override fun setupVideo(format: Int, width: Int, height: Int, frameRate: Int) = LongArray(14)
            override fun startVideo() = Unit
            override fun stopVideo() = Unit
            override fun cleanupVideo() = Unit
            override fun onVideoFramePresented(slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean, colorSpace: Int,
                                               fullRange: Boolean) = true
            override fun onGpuFramePresented(slot: Int, generation: Long, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long) = false
        }
        val connection = NativeMoonlightConnection(session, sessionId = sessionId, listener = listener, renderer = renderer)

        assertEquals(sessionId, connection.sessionId)
        assertFalse(connection.isActive())
        connection.close("test intentional disconnect")
        connection.close("duplicate cleanup")
        assertFalse(connection.isActive())
    }

    /** NvConnection.java:334-337: a VPN's or a mobile connection's packets are smaller; else the core decides by the PC's address. */
    @Test
    fun aRemoteConnectionUsesSmallerPackets() {
        assertEquals(1024 to StreamConfiguration.STREAM_CFG_REMOTE,
            NativeMoonlightConnection.packetSize(true) to NativeMoonlightConnection.streamingRemotely(true))
        assertEquals(1392 to StreamConfiguration.STREAM_CFG_AUTO,
            NativeMoonlightConnection.packetSize(false) to NativeMoonlightConnection.streamingRemotely(false))
    }
}
