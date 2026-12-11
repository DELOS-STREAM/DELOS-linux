package com.limelight.binding.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class SurroundAutoTest {
    @Test fun aMultichannelOutputGetsItsChannels() {
        assertEquals(AudioReading(8, false), SurroundAuto.decide(8, false, false))
        assertEquals(AudioReading(8, false), SurroundAuto.decide(12, false, false))
        assertEquals(AudioReading(6, false), SurroundAuto.decide(6, false, false))
        assertEquals(AudioReading(6, false), SurroundAuto.decide(7, false, false))
    }

    @Test fun spatialAudioGetsSurroundOnAStereoOutput() {
        assertEquals(AudioReading(8, true), SurroundAuto.decide(2, spatializes71 = true, spatializes51 = true))
        // A spatializer that takes only 5.1 gets 5.1, not 7.1
        assertEquals(AudioReading(6, true), SurroundAuto.decide(2, spatializes71 = false, spatializes51 = true))
        // A 6-channel receiver with a 7.1-capable spatializer still gets 7.1 (the system renders it)
        assertEquals(AudioReading(8, true), SurroundAuto.decide(6, spatializes71 = true, spatializes51 = true))
        // An 8-channel output whose spatializer takes only 5.1 plays 7.1 directly, not spatialized
        assertEquals(AudioReading(8, false), SurroundAuto.decide(8, spatializes71 = false, spatializes51 = true))
    }

    @Test fun anythingElseStaysStereo() {
        assertEquals(AudioReading(2, false), SurroundAuto.decide(2, false, false))
        // An output that does not report its channels and no spatializer: stereo keeps the low-latency path
        assertEquals(AudioReading(2, false), SurroundAuto.decide(0, false, false))
    }

    @Test fun theReadingNamesTheLayoutAndSpatialAudio() {
        assertEquals("7.1 spatial", AudioReading(8, true).text("spatial"))
        assertEquals("5.1", AudioReading(6, false).text("spatial"))
        assertEquals("2.0", AudioReading(2, false).text("spatial"))
        assertEquals("4", AudioReading(4, false).text("spatial"))
    }

    @Test fun theSettingPreviewSaysWhatAutoGivesNow() {
        assertEquals("7.1 · spatial audio", SurroundAuto.decide(2, true, true).preview("spatial audio", "stereo"))
        assertEquals("5.1", SurroundAuto.decide(6, false, false).preview("spatial audio", "stereo"))
        assertEquals("7.1", SurroundAuto.decide(8, false, false).preview("spatial audio", "stereo"))
        assertEquals("stereo", SurroundAuto.decide(2, false, false).preview("spatial audio", "stereo"))
    }
}
