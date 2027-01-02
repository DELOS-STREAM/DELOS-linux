// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.NativePsMedia
import com.limelight.ps.PsDesktopPlatform
import com.limelight.ps.PsMicrophone
import com.limelight.ps.PsOpus
import com.limelight.ps.PsOpusEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.sin

/** A PlayStation stream's sound in the core bridge: ps_opus.c (shared with Android) and the PCM output, as PsConnection uses them. */
class LinuxPsMediaTest {
    init {
        PsDesktopPlatform.loadNative = { check(NativeMoonlightCore.load()) }
    }

    @Test fun theMicrophoneEncoderMakesTheConsolesPacketAndTheDecoderPlaysAndConcealsIt() {
        val pcm = ShortArray(PsMicrophone.FRAME) { (sin(it * 2 * Math.PI * 440 / 48_000) * 8000).toInt().toShort() }
        val packet = ByteArray(256)
        val length = PsOpusEncoder(48_000, 32_000).use { it.encode(pcm, PsMicrophone.FRAME, packet) }
        assertEquals("the only packet size the console takes", PsMicrophone.PACKET, length)
        PsOpus(48_000, 1).use { opus ->
            val out = ShortArray(PsMicrophone.FRAME)
            assertEquals(PsMicrophone.FRAME, opus.decode(packet.copyOf(length), out, PsMicrophone.FRAME))
            assertEquals("a lost packet is concealed", PsMicrophone.FRAME, opus.decode(null, out, PsMicrophone.FRAME))
        }
    }

    @Test fun pcmPlaysOnTheAudioServerWithABlockingWrite() {
        val output = NativePsMedia.openPcm(48_000, 2)
        assumeTrue("no PulseAudio-protocol server here", output != null)
        output!!.use {
            val frame = ShortArray(480 * 2)
            val started = System.nanoTime()
            repeat(20) { assertTrue(output.play(frame, 480, blocking = true)) }
            // 200 ms of sound written into a 30 ms buffer: the writes waited for the device
            assertTrue((System.nanoTime() - started) / 1_000_000 >= 100)
            val (queuedMs, blockMs) = output.queue()!!
            assertTrue("$queuedMs ms wait, $blockMs ms at once", queuedMs in 1f..120f && blockMs in 1f..60f)
        }
    }
}
