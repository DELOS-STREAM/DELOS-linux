package com.limelight.shell.ui

/**
 * A placeholder cover's title as Home's row sets it ([PlaceholderArt]): its [size], its [inset] from the cover's sides and [bottom]
 * edge (stage pixels) and whether it is [fit] to its longest word. Every placeholder cover in Home's look (Home's row, the tutorial's
 * demo covers) takes it from [of], so a title breaks only between words.
 */
data class CoverTitle(val size: Float, val inset: Float, val bottom: Float, val fit: Boolean) {
    companion object {
        /** The fit's floor: a word never shrinks below 0.4 of the title's size. */
        const val MIN_FIT = .4f

        /** The narrowest cover that carries its title, stage pixels: on a smaller one no word fits at a size that can be read (L18). */
        const val MIN_COVER = 140f

        /** Whether a cover [width] stage pixels wide shows its title; what is around a smaller one names the game. */
        fun shown(width: Float): Boolean = width >= MIN_COVER

        /**
         * The title of a cover at [scale] of Home's full-size cover ([wide]: the wide first cover): a smaller cover sets it smaller
         * (the wide one at most 40 %, so its name stays on one line clear of the badge, the others at most 20 %) and fits it to its
         * longest word, with the cover's own inset.
         */
        fun of(scale: Float, wide: Boolean = false): CoverTitle = CoverTitle(
            size = (if (wide) 72f else 34f) * scale.coerceAtLeast(if (wide) .6f else .8f).coerceAtMost(1f),
            inset = (if (wide) 44f else 26f) * scale,
            bottom = (if (wide) 40f else 26f) * scale,
            fit = scale < 1f,
        )

        /**
         * The size of a fit title: [size] shrunk, down to [MIN_FIT] of it, until its longest word, [widest] wide at [size], fits
         * [room] (the cover's width minus both insets, same units as [widest]). 3 % of the room stay free: the word laid out at the
         * smaller size is a pixel or two wider than the measurement scaled down.
         */
        fun fitSize(size: Float, room: Float, widest: Float): Float =
            size * (if (widest <= 0f) 1f else (room * .97f - 1f) / widest).coerceIn(MIN_FIT, 1f)
    }
}
