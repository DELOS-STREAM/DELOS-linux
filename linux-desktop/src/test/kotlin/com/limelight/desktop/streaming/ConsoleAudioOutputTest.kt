// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.NativePsMedia
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** A console's decoded packets in front of an output that says how much sound it still holds. */
class ConsoleAudioOutputTest {
    private val played = ArrayList<ShortArray>()
    private var queue: FloatArray? = null
    private val frames = 480

    private fun output() = ConsoleAudioOutput { _, _ ->
        object : NativePsMedia.PcmSink {
            override fun play(pcm: ShortArray, frames: Int, blocking: Boolean): Boolean {
                assertEquals(pcm.size, frames * 2)
                return played.add(pcm)
            }
            override fun queue() = queue
            override fun close() {}
        }
    }.also { assertEquals(0, it.setup(MoonBridge.AUDIO_CONFIGURATION_STEREO, 48_000, frames)) }

    @Test fun anOutputAboutToRunDryGetsALongerPacketAndNoneBeforeThatIsHeardAgain() {
        val output = output()
        val packet = ShortArray(frames * 2) { 1000 }
        queue = floatArrayOf(3f, 5f)
        output.playDecodedAudio(packet)
        assertTrue("${played.last().size / 2} frames", played.last().size / 2 - frames in 96..240)
        output.playDecodedAudio(packet)
        assertSame("one packet at a time", packet, played.last())
    }

    @Test fun enoughSoundOrAnUnknownAmountLeavesThePacketAlone() {
        val output = output()
        val packet = ShortArray(frames * 2) { 1000 }
        for (state in listOf(floatArrayOf(6f, 5f), floatArrayOf(40f, 5f), null)) {
            queue = state
            output.playDecodedAudio(packet)
            assertSame(packet, played.last())
        }
    }
}
