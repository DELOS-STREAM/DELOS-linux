package com.limelight.binding.input.razer;

/**
 * The interface clicks a Kishi plays ({@link RazerHaptics#clickFrames}), one per feel of the interface haptics (an error's
 * double is two buzzes). Pure Java, shared with DELOS for Linux; DELOS for Apple has the same {@code RazerClickKind}.
 */
public enum RazerClickKind {
    TICK, FIRM, SOFT, BUZZ, SWIPE
}
