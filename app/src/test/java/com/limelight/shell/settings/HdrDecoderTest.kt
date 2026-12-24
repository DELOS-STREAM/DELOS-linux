package com.limelight.shell.settings

import android.media.MediaCodecInfo.CodecProfileLevel
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrDecoderTest {
    @Test fun aDecoderThatListsOnlyTheHdrProfileShowsTheHdrRow() {
        assertTrue(hdrDecoder(listOf(CodecProfileLevel.HEVCProfileMain, CodecProfileLevel.HEVCProfileMain10HDR10)))
        assertTrue(hdrDecoder(listOf(CodecProfileLevel.HEVCProfileMain10HDR10Plus)))
        assertTrue(hdrDecoder(listOf(CodecProfileLevel.HEVCProfileMain, CodecProfileLevel.HEVCProfileMain10)))
    }

    @Test fun eightBitsAreNotEnough() {
        assertFalse(hdrDecoder(listOf(CodecProfileLevel.HEVCProfileMain, CodecProfileLevel.HEVCProfileMainStill)))
        assertFalse(hdrDecoder(emptyList()))
    }
}
