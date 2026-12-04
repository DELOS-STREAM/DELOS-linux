package com.limelight.shell.screens

/**
 * The line heights of the stat block (an eyebrow line over a value line) and its divider. Korean, Japanese and Chinese glyphs are taller
 * than the Latin ones the lines were made for: in those languages the lines are taller, so nothing is cut off (issue #164), and the
 * divider grows with them. [tall] follows the app language ([Shell] sets it).
 */
internal object StatLines {
    @Volatile var tall = false
    val eyebrow: Float get() = if (tall) 19f else 14f
    val value: Float get() = if (tall) 39f else 30f
    /** The block's height at interface scale 1 (HomeCompact.INFO_ROW_HEIGHT in the Latin languages). */
    val row: Float get() = eyebrow + value
    val bar: Float get() = if (tall) 50f else 38f

    /** Whether [language] (ISO 639) writes in a script with the taller glyphs. */
    fun isTall(language: String): Boolean = language in TALL
    private val TALL = setOf("ko", "ja", "zh")
}
