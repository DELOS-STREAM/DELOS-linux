package com.limelight.ps

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The reference rewrite after a lost picture (PsHevcRefs): headers built bit by bit after spec 7.3.2.2, 7.3.2.3 and 7.3.6.1. */
@RunWith(RobolectricTestRunner::class)
class PsHevcRefsTest {
    /** [fields] as (value, bit count), most significant bit first, zero-padded to whole bytes. */
    private fun bits(vararg fields: Pair<Int, Int>): ByteArray {
        val out = ArrayList<Int>()
        var position = 0
        for ((value, count) in fields) for (shift in count - 1 downTo 0) {
            if (position % 8 == 0) out.add(0)
            out[position / 8] = out[position / 8] or (((value shr shift) and 1) shl (7 - position % 8))
            position++
        }
        return ByteArray(out.size) { out[it].toByte() }
    }

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    // SPS: one temporal layer, a 1x1 picture, four POC LSB bits, no reference sets in the SPS
    private val sps = bits(0 to 4, 0 to 3, 1 to 1, 0 to 32, 0 to 32, 0 to 32,
        1 to 1, 1 to 1, 2 to 3, 2 to 3, 0 to 1, 1 to 1, 1 to 1,
        1 to 1, 0 to 1, 1 to 1, 1 to 1, 1 to 1,
        1 to 1, 1 to 1, 1 to 1, 1 to 1, 1 to 1, 1 to 1,
        0 to 1, 0 to 1, 0 to 1, 0 to 1, 1 to 1, 0 to 1)

    private fun usableRefs() = PsHevcRefs().apply {
        parameterSet(bytes(0, 0, 1, 66, 1) + PsHevcRefs.escape(sps), 33)
        parameterSet(bytes(0, 0, 1, 68, 1, 0xC0), 34)
    }

    private val idr get() = bytes(0, 0, 1, 38, 1) + bits(1 to 1, 0 to 1, 1 to 1, 3 to 3)

    /** A P slice of picture POC 3 listing two earlier pictures, 1 and 2 frames back, with [usedFirst] / [usedSecond] flags. */
    private fun pSlice(usedFirst: Int, usedSecond: Int) = bytes(0, 0, 1, 2, 1) + bits(1 to 1, 1 to 1, 2 to 3, 3 to 4,
        0 to 1, 3 to 3, 1 to 1, 1 to 1, usedFirst to 1, 1 to 1, usedSecond to 1)

    @Test fun aPictureReferencingALostOneIsRewrittenToAnOlderHeldPicture() {
        val refs = usableRefs()
        assertTrue(refs.usable)
        assertTrue(refs.process(mutableListOf(idr), 1))
        // Picture 3 references picture 2, which never arrived; picture 1 is listed as the older candidate
        val slices = mutableListOf(pSlice(1, 0))
        val original = slices[0].copyOf()
        assertTrue(refs.process(slices, 3))
        assertEquals(1, refs.rewritten)
        assertNotEquals(original.toList(), slices[0].toList())
        assertEquals(original.size, slices[0].size)
        // The rewritten slice now uses the second entry and no longer the first
        val again = PsHevcRefs().apply {
            parameterSet(bytes(0, 0, 1, 66, 1) + PsHevcRefs.escape(sps), 33)
            parameterSet(bytes(0, 0, 1, 68, 1, 0xC0), 34)
        }
        assertTrue(again.process(mutableListOf(idr), 1))
        val rewritten = mutableListOf(slices[0])
        assertTrue(again.process(rewritten, 3))
        assertEquals("the rewritten picture references a held picture", 0, again.rewritten)
    }

    @Test fun aPictureWithoutAnyHeldReferenceIsDropped() {
        val refs = usableRefs()
        assertTrue(refs.process(mutableListOf(idr), 1))
        assertTrue(refs.process(mutableListOf(pSlice(1, 0)), 3))
        // Picture 9 lists pictures 8 and 7: none of them reached the decoder
        assertFalse(refs.process(mutableListOf(pSlice(1, 0)), 9))
        assertEquals(1, refs.dropped)
    }

    @Test fun aReferenceTheDecoderHoldsPassesUnchanged() {
        val refs = usableRefs()
        assertTrue(refs.process(mutableListOf(idr), 1))
        val slice = pSlice(1, 0)
        val slices = mutableListOf(slice.copyOf())
        assertTrue(refs.process(slices, 2))
        assertArrayEquals(slice, slices[0])
        assertEquals(0, refs.rewritten)
    }

    @Test fun theConsoleRecoveringByItselfIsCountedAndPasses() {
        val refs = usableRefs()
        assertTrue(refs.process(mutableListOf(idr), 1))
        val slices = mutableListOf(pSlice(0, 1))
        assertTrue(refs.process(slices, 3))
        assertEquals(1, refs.consoleRecovered)
        assertEquals(0, refs.rewritten)
    }

    @Test fun missingOrUnfitParameterSetsLeaveEveryPictureAlone() {
        val refs = PsHevcRefs()
        refs.parameterSet(bytes(0, 0, 1, 66, 1), 33)
        assertFalse(refs.usable)
        val slices = mutableListOf(pSlice(1, 0))
        assertTrue(refs.process(slices, 5))
        // Two temporal sub-layers do not fit the rewrite
        val layered = sps.copyOf().also { it[0] = (it[0].toInt() or 0x02).toByte() }
        refs.parameterSet(bytes(0, 0, 1, 66, 1) + PsHevcRefs.escape(layered), 33)
        refs.parameterSet(bytes(0, 0, 1, 68, 1, 0xC0), 34)
        assertFalse(refs.usable)
    }

    @Test fun nonSliceNalsAndBPicturesPass() {
        val refs = usableRefs()
        assertTrue(refs.process(mutableListOf(bytes(0, 0, 1, 78, 1, 5)), 1))
        // A B slice (slice_type 0) is not rewritten
        val b = bytes(0, 0, 1, 2, 1) + bits(1 to 1, 1 to 1, 0 to 1, 3 to 4)
        val slices = mutableListOf(b.copyOf())
        assertTrue(refs.process(slices, 2))
        assertArrayEquals(b, slices[0])
    }

    @Test fun emulationPreventionRoundTrips() {
        val data = bytes(0, 0, 0, 0, 1, 0, 0, 2, 0, 0, 3, 4)
        val escaped = PsHevcRefs.escape(data)
        assertTrue(escaped.size > data.size)
        assertArrayEquals(data, PsHevcRefs.unescape(escaped, 0, escaped.size))
        assertArrayEquals(bytes(0, 0, 1, 0, 0, 2), PsHevcRefs.unescape(bytes(0x41, 0, 0, 3, 1, 0, 0, 3, 2), 1, 9))
    }
}
