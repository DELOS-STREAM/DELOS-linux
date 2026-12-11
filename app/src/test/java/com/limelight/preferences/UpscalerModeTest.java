package com.limelight.preferences;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.limelight.R;

import org.junit.Test;

public class UpscalerModeTest {
    @Test
    public void theRemovedSgsrModesAndUnknownValuesReadAsPearl() {
        for (String stored : new String[]{"standard", "high", "temporal", "temporal-quality", null, "", "Sharpen", "unknown-future-mode"}) {
            assertEquals(stored, UpscalerMode.PEARL, UpscalerMode.fromValue(stored));
        }
        assertEquals(UpscalerMode.SHARPEN_ONLY, UpscalerMode.fromValue("sharpen"));
    }

    @Test
    public void indicesAreTheStreamMenuPositions() {
        UpscalerMode[] expected = {UpscalerMode.PEARL, UpscalerMode.SHARPEN_ONLY};
        for (int i = 0; i < expected.length; i++) {
            assertEquals(i, expected[i].index());
            assertEquals(expected[i], UpscalerMode.fromIndex(i));
        }
        assertEquals(expected.length, UpscalerMode.values().length);
    }

    @Test
    public void indexIsClampedIntoTheList() {
        assertEquals(UpscalerMode.PEARL, UpscalerMode.fromIndex(-4));
        assertEquals(UpscalerMode.SHARPEN_ONLY, UpscalerMode.fromIndex(99));
    }

    @Test
    public void valueRoundTripsAndValuesAreDistinct() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (UpscalerMode mode : UpscalerMode.values()) {
            assertEquals(mode, UpscalerMode.fromValue(mode.value()));
            assertTrue(seen.add(mode.value()));
        }
    }

    @Test
    public void onlySharpenOnlyKeepsTheStreamSize() {
        for (UpscalerMode mode : UpscalerMode.values()) {
            assertEquals(mode != UpscalerMode.SHARPEN_ONLY, mode.scales());
        }
        assertEquals(R.string.sgsr_quality_sharpen, UpscalerMode.SHARPEN_ONLY.labelRes());
    }
}
