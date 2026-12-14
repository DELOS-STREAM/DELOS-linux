package com.limelight.preferences;

import androidx.annotation.StringRes;

import com.limelight.R;

/**
 * The modes of the upscaler (setting {@code list_sgsr_quality}). One definition for the stored value, the
 * stream menu's Mode row and the renderers: the declaration order is the stream menu's row order and the
 * {@link #index()} the renderers' mode number.
 */
public enum UpscalerMode {
    /** DELOS Pearl: deblocking, edge-adaptive upscale and gated sharpening (Pearl; #116, owner 2026-12-06: the one upscaler). */
    PEARL("pearl", R.string.sgsr_quality_pearl),
    /** No scaling: the stream keeps its resolution and only a contrast-adaptive sharpen pass runs. */
    SHARPEN_ONLY("sharpen", R.string.sgsr_quality_sharpen);

    private final String value;
    private final int labelRes;

    UpscalerMode(String value, @StringRes int labelRes) {
        this.value = value;
        this.labelRes = labelRes;
    }

    /** The string stored in the settings. */
    public String value() { return value; }

    /** The string resource of the name the stream menu and the Settings list show (the same text in both). */
    @StringRes public int labelRes() { return labelRes; }

    /**
     * Where this mode's Sharpness waits while the other mode is chosen (owner, 2026-12-14: each mode keeps its own). The
     * Sharpness setting ({@code seekbar_sgsr_sharpness}) always holds the current mode's value; switching swaps them.
     */
    public String parkedSharpnessKey() { return "ui_sharpness_" + value; }

    /** The position in the stream menu's Mode row; also the renderers' mode number. */
    public int index() { return ordinal(); }

    /**
     * Whether the mode changes the picture's size (upscaling, or supersampling when the stream already matches
     * the display). Sharpen only does not: the supersampling quality has no meaning for it.
     */
    public boolean scales() { return this != SHARPEN_ONLY; }

    /** The mode of a stored value; anything else (the SGSR modes of earlier builds, an unknown value) is DELOS Pearl. */
    public static UpscalerMode fromValue(String value) {
        return SHARPEN_ONLY.value.equals(value) ? SHARPEN_ONLY : PEARL;
    }

    /** The mode at a stream menu position, clamped into the list. */
    public static UpscalerMode fromIndex(int index) {
        UpscalerMode[] all = values();
        return all[Math.max(0, Math.min(all.length - 1, index))];
    }
}
