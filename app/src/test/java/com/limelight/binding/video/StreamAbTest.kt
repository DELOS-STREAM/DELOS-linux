package com.limelight.binding.video

import com.limelight.preferences.PreferenceConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamAbTest {
    private val off = StreamAb.Config(armed = false, legacyPacing = false, framePacing = -1, seconds = 0)

    @Test fun noExtrasChangeNothing() {
        assertNull(StreamAb.parse(off, null, null, null))
    }

    @Test fun theLegacyPresentationArmsTheMeasurementWithTheStoredPacing() {
        assertEquals(StreamAb.Config(armed = true, legacyPacing = true, framePacing = -1, seconds = 60),
            StreamAb.parse(off, "legacy", null, 60))
    }

    @Test fun aLaterLaunchKeepsWhatItDoesNotName() {
        val legacy = StreamAb.parse(off, "legacy", "balanced", 30)!!
        assertEquals(PreferenceConfiguration.FRAME_PACING_BALANCED, legacy.framePacing)
        // The next run only switches the presentation: same pacing mode, same length
        assertEquals(StreamAb.Config(armed = true, legacyPacing = false, framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED, seconds = 30),
            StreamAb.parse(legacy, "new", null, null))
    }

    @Test fun offDisarmsEverything() {
        val armed = StreamAb.parse(off, "legacy", "smoothness", 30)!!
        assertEquals(off, StreamAb.parse(armed, "off", null, null))
    }

    @Test fun anUnknownValueIsIgnoredAsAWhole() {
        assertNull(StreamAb.parse(off, "older", null, 30))
        assertNull(StreamAb.parse(off, "new", "fastest", 30))
    }

    @Test fun everyStoredPacingNameRoundTrips() {
        for (name in listOf("latency", "balanced", "cap-fps", "smoothness", "fast-vsync", "phase-lock")) {
            assertEquals(name, StreamAb.framePacingName(PreferenceConfiguration.parseFramePacing(name)))
        }
        assertEquals(PreferenceConfiguration.FRAME_PACING_UNKNOWN, PreferenceConfiguration.parseFramePacing("warp"))
    }

    @Test fun aNegativeLengthMeansUntilTheUserEndsIt() {
        assertEquals(0, StreamAb.parse(off, "new", null, -5)!!.seconds)
    }
}
