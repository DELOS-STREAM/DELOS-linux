package com.limelight.ps

import androidx.test.core.app.ApplicationProvider
import com.limelight.console.ConsoleAudioOrder
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PsMediaBehaviorTest {
    private fun packet(frame: Int, unit: Int, total: Int, fec: Int, payload: ByteArray) =
        PsAvPacket(true, unit, frame, unit, total, fec, 0, 0, 0, 0, payload)

    @Test fun missingSourceIsRecoveredAndAnUnrecoverableFrameIsReported() {
        val a = PsFrameAssembler()
        val sources = listOf(byteArrayOf(0, 0, 11, 12), byteArrayOf(0, 0, 21, 22))
        assertTrue(a.add(packet(7, 0, 3, 1, sources[0])).isEmpty())
        val recovered = a.add(packet(7, 2, 3, 1, PsFec.encode(sources, 1).single())).single() as PsFrameAssembler.Result.Frame
        assertTrue(recovered.recovered)
        assertArrayEquals(byteArrayOf(11, 12, 21, 22), recovered.data)
        a.add(packet(8, 0, 4, 1, sources[0]))
        val results = a.add(packet(9, 0, 1, 0, sources[0]))
        val lost = results.filterIsInstance<PsFrameAssembler.Result.Lost>().single()
        assertEquals(8, lost.from)
        assertEquals(8, lost.to)
        assertEquals(9, (results.last() as PsFrameAssembler.Result.Frame).index)
        assertTrue(a.visibleLoss.get() > 0)
    }

    @Test fun frameCounterWrapDoesNotReportSixtyFiveThousandLostFrames() {
        val a = PsFrameAssembler()
        for (index in listOf(65534, 65535, 0, 1)) {
            val frame = a.add(packet(index, 0, 1, 0, byteArrayOf(0, 0, 42))).single() as PsFrameAssembler.Result.Frame
            assertEquals(index, frame.index)
            assertFalse(frame.recovered)
            assertNull(a.takeLoss())
        }
        a.add(packet(4, 0, 1, 0, byteArrayOf(0, 0, 42)))
        assertEquals(2 to 3, a.takeLoss())
        assertNull(a.takeLoss())
    }

    @Test fun aFrameThatCameInPartIsCountedAsLostOnce() {
        val a = PsFrameAssembler()
        val unit = byteArrayOf(0, 0, 42)
        a.add(packet(1, 0, 1, 0, unit))
        a.add(packet(2, 0, 4, 1, unit)) // three of its four never come, and a whole frame after it
        assertEquals(1, a.add(packet(4, 0, 1, 0, unit)).count { it is PsFrameAssembler.Result.Lost })
        assertEquals("all since the last whole frame", 2 to 3, a.takeLoss())
        assertEquals("only the third one never came at all", 1, a.neverCame)
        // The console lowers its bitrate by this figure
        assertEquals(3 + 1, a.visibleLoss.get())
    }

    @Test fun aLateUnitOfAnOldFrameIsNoLoss() {
        val a = PsFrameAssembler()
        val unit = byteArrayOf(0, 0, 42)
        for (index in listOf(65535, 0, 1)) a.add(packet(index, 0, 2, 1, unit))
        assertTrue("the parity of a frame two before", a.add(packet(65535, 1, 2, 1, unit)).isEmpty())
        assertEquals(2, (a.add(packet(2, 0, 2, 1, unit)).single() as PsFrameAssembler.Result.Frame).index)
        assertNull(a.takeLoss())
        assertEquals(0, a.visibleLoss.get())
    }

    @Test fun reorderedAudioPlaysAcrossWrapWithExactlyOneConcealedUnit() {
        val queue = linkedMapOf(1 to 4, 65535 to 2, 65534 to 1, 2 to 5)
        var next = ConsoleAudioOrder.oldest(queue.keys)
        val played = ArrayList<Int?>()
        repeat(5) {
            if (!queue.containsKey(next)) next = ConsoleAudioOrder.afterGap(next, queue.keys)
            played += queue.remove(next)
            next = (next + 1) and 0xFFFF
        }
        assertEquals(listOf(1, 2, null, 4, 5), played)
        assertTrue(queue.isEmpty())
        assertEquals("long gaps skip rather than conceal indefinitely", 20, ConsoleAudioOrder.afterGap(10, setOf(21, 20)))
    }

    @Test fun aRepeatedUnitFillsOnlyAHoleThatIsStillToBePlayed() {
        fun wants(next: Int, index: Int, vararg queued: Int) = ConsoleAudioOrder.wantsRepeat(next, index and 0xFFFF, queued.toSet(), 6)
        assertTrue("lost and next to play", wants(10, 10))
        assertTrue("lost behind a queued one, across the wrap", wants(65535, 0, 65535))
        assertFalse("already played", wants(10, 9))
        assertFalse("played before the wrap", wants(0, -1))
        assertFalse("already here", wants(10, 11, 11))
        assertFalse("before playback older sound must not fill the start depth", wants(-1, 5))
        assertFalse("a full buffer drops its oldest units", wants(10, 10, 11, 12, 13, 14, 15, 16))
    }

    @Test fun streamInfoParameterSetsPrecedeKeyframesAndLossWaitsForANewKeyframe() {
        val connection = PsConnection(ApplicationProvider.getApplicationContext(), "test-console", PreferenceConfiguration())
        val renderer = mock(VideoDecoderRenderer::class.java)
        val submitted = ArrayList<Pair<Int, ByteArray>>()
        doAnswer { call ->
            submitted += call.getArgument<Int>(2) to call.getArgument<ByteArray>(0).copyOf(call.getArgument(1))
            MoonBridge.DR_OK
        }.`when`(renderer).submitDecodeUnit(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyChar(), anyLong(), anyLong())
        val sps = byteArrayOf(0, 0, 0, 1, 0x67, 0x42)
        val pps = byteArrayOf(0, 0, 0, 1, 0x68, 0x11)
        val idr = byteArrayOf(0, 0, 0, 1, 0x65, 0x11)
        val predicted = byteArrayOf(0, 0, 0, 1, 0x41, 0xC0.toByte())
        val type = Class.forName("com.limelight.ps.PsConnection\$VideoFeeder")
        val feeder = type.declaredConstructors.single().apply { isAccessible = true }
            .newInstance(connection, renderer, false, sps + pps + ByteArray(8), 2)
        val submit = type.getDeclaredMethod("submit", ByteArray::class.java, Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType).apply { isAccessible = true }
        fun feed(frame: ByteArray, n: Int) { submit.invoke(feeder, frame, n, 1L, 2L) }
        feed(predicted, 1)
        assertTrue(submitted.isEmpty())
        feed(idr, 2)
        assertEquals(listOf(MoonBridge.BUFFER_TYPE_SPS, MoonBridge.BUFFER_TYPE_PPS, MoonBridge.BUFFER_TYPE_PICDATA), submitted.map { it.first })
        assertArrayEquals(sps, submitted[0].second)
        // Annex-B trailing zero bytes belong to the final NAL; they must not create a spurious parameter set.
        assertArrayEquals(pps + ByteArray(8), submitted[1].second)
        feed(predicted, 3)
        assertEquals(4, submitted.size)
        type.getDeclaredMethod("lost").apply { isAccessible = true }.invoke(feeder)
        feed(predicted, 4)
        assertEquals("dependent pictures are dropped after loss", 4, submitted.size)
        assertEquals(1, connection.consoleStats().keyframeWaits)
        feed(idr, 5)
        assertEquals(7, submitted.size)
        val stream = mock(PsStream::class.java)
        PsConnection::class.java.getDeclaredField("stream").apply { isAccessible = true }.set(connection, stream)
        doReturn(MoonBridge.DR_NEED_IDR).`when`(renderer)
            .submitDecodeUnit(any(), anyInt(), anyInt(), anyInt(), anyInt(), anyChar(), anyLong(), anyLong())
        feed(predicted, 6)
        verify(stream).requestKeyframe()
        clearInvocations(renderer)
        feed(predicted, 7)
        verifyNoInteractions(renderer)
    }
}
