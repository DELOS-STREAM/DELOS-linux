package com.limelight.shell.ui

/**
 * [isTvDevice] for drawing code that has no composition (set by ShellActivity): a TV draws no blurred glows or box shadows
 * (`setShadowLayer`, shadow painters, the round glow's gradient), each a blur its Mali GPU paid for on every frame (docs/gui/PERFORMANCE.md).
 */
object TvLook {
    @Volatile @JvmField var on = false
}

/** The game background's blur on a TV, fixed (owner, 2026-11-30): blurred it is one small cached picture; sharp it is a full-size draw. */
const val TV_HERO_BLUR = 10
