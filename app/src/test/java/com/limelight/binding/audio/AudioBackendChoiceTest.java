package com.limelight.binding.audio;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AudioBackendChoiceTest {
    private static boolean unexpectedOpen() {
        throw new AssertionError("AAudio must not be opened for an incompatible setting");
    }

    @Test public void disabledUsesAudioTrack() {
        assertFalse(AudioBackendChoice.useAAudio(false, 2, false, 29, AudioBackendChoiceTest::unexpectedOpen));
    }

    @Test public void enabledStereoUsesAAudioWhenOpenSucceeds() {
        assertTrue(AudioBackendChoice.useAAudio(true, 2, false, 26, () -> true));
    }

    @Test public void surroundAlwaysUsesAudioTrack() {
        for (int channels : new int[]{6, 8}) {
            assertFalse(AudioBackendChoice.useAAudio(true, channels, false, 29, AudioBackendChoiceTest::unexpectedOpen));
        }
    }

    @Test public void effectsAndOlderAndroidKeepAudioTrack() {
        assertFalse(AudioBackendChoice.useAAudio(true, 2, true, 29, AudioBackendChoiceTest::unexpectedOpen));
        assertFalse(AudioBackendChoice.useAAudio(true, 2, false, 25, AudioBackendChoiceTest::unexpectedOpen));
    }

    @Test public void failedAAudioOpenFallsBackToAudioTrack() {
        assertFalse(AudioBackendChoice.useAAudio(true, 2, false, 29, () -> false));
    }

    @Test public void aRouteChangeFallsBackWithoutWriting() {
        assertEquals(AudioBackendChoice.Step.FALL_BACK, AudioBackendChoice.aaudioWrite(true, 0, AudioBackendChoiceTest::unexpectedOpen));
    }

    @Test public void audioAheadOfThePictureIsSkipped() {
        assertEquals(AudioBackendChoice.Step.SKIPPED, AudioBackendChoice.aaudioWrite(false, AudioBackendChoice.MAX_PENDING_MS, AudioBackendChoiceTest::unexpectedOpen));
    }

    @Test public void aFailedStreamFallsBackAndAWorkingOneWrites() {
        assertEquals(AudioBackendChoice.Step.FALL_BACK, AudioBackendChoice.aaudioWrite(false, 0, () -> false));
        assertEquals(AudioBackendChoice.Step.WRITTEN, AudioBackendChoice.aaudioWrite(false, 10, () -> true));
    }
}
