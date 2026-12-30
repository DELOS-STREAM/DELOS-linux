package com.limelight.shell.settings

import com.limelight.preferences.PreferenceConfiguration
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The stream's aspect ratio (owner, 2026-12-01): the first row of the Stream settings. It only filters the Video resolution list
 * and picks a fitting resolution when it changes; the stream itself still sends `list_resolution`. [NATIVE], the default, is
 * the shape of this device's screen.
 */
internal object AspectRatios {
    const val KEY = "list_aspect_ratio"
    const val NATIVE = "native"

    /** Every resolution of every ratio: what device rules are checked against, so a saved resolution is never dropped by the filter alone. */
    const val ALL = "all"

    /**
     * The four classes every ratio offers (owner, 2026-12-01): HD, Full HD, 2K and 4K in that ratio's shape; any other size is the
     * Custom resolution row. Ratios as wide as 16:9 or wider keep the class's height (Full HD 21:9 is 2560 x 1080, as ultrawide
     * monitors are sold); taller ones keep its width (Full HD 16:10 is 1920 x 1200).
     */
    private val PRESETS: Map<String, List<String>> = linkedMapOf(
        "16:9" to listOf("1280x720", "1920x1080", "2560x1440", "3840x2160"),
        "16:10" to listOf("1280x800", "1920x1200", "2560x1600", "3840x2400"),
        "21:9" to listOf("1720x720", "2560x1080", "3440x1440", "5120x2160"),
        "32:9" to listOf("2560x720", "3840x1080", "5120x1440", "7680x2160"),
        "4:3" to listOf("1280x960", "1920x1440", "2560x1920", "3840x2880"),
        "3:2" to listOf("1280x854", "1920x1280", "2560x1706", "3840x2560"),
    )

    /** The classes' heights (wide shapes) and widths (tall shapes): HD, Full HD, 2K, 4K. */
    private val CLASS_HEIGHTS = listOf(720, 1080, 1440, 2160)
    private val CLASS_WIDTHS = listOf(1280, 1920, 2560, 3840)

    /** The sizes of the classic list (360p to 4K), so a saved one of them is never dropped by device rules. */
    private val CLASSIC = listOf("640x360", "854x480", "1280x720", "1920x1080", "2560x1440", "3840x2160")

    /**
     * The resolutions for [aspect], smallest first: a preset's four classes, the four classes in the screen's shape plus the screen
     * itself ([NATIVE], [width] x [height] in landscape), or all of them with the classic list ([ALL]). An unknown value is [NATIVE].
     */
    fun resolutions(aspect: String, width: Int, height: Int): List<String> = when (aspect) {
        ALL -> (PRESETS.values.flatten() + native(width, height) + CLASSIC).distinct().sortedBy { pixels(it) }
        in PRESETS -> PRESETS.getValue(aspect)
        else -> native(width, height)
    }

    private fun native(width: Int, height: Int): List<String> {
        if (width <= 0 || height <= 0) return PRESETS.getValue("16:9")
        val own = even("${width}x$height")
        val wide = width * 9 >= height * 16
        val classes = if (wide) CLASS_HEIGHTS.map { h -> "${even(h * width.toDouble() / height)}x$h" }
            else CLASS_WIDTHS.map { w -> "${w}x${even(w * height.toDouble() / width)}" }
        // A tall screen above 1080 lines also offers its shape at 1080 lines: the default of a large screen ([defaultResolution])
        val tall1080 = if (!wide && height > LARGE_LINES) listOf(large(width, height)) else emptyList()
        return (classes + tall1080 + own).distinct().sortedBy { pixels(it) }
    }

    /** The lines of a large screen's default and the classic default every other screen starts from. */
    private const val LARGE_LINES = 1080
    private const val SMALL_DEFAULT = "1280x720"

    /** A large screen's default: its shape at 1080 lines (1440 x 1080 on 4:3), or the screen itself when it has no more lines. */
    private fun large(width: Int, height: Int): String =
        if (height <= LARGE_LINES) even("${width}x$height") else "${even(LARGE_LINES * width.toDouble() / height)}x$LARGE_LINES"

    /**
     * The resolution of a profile that never chose one (owner, 2026-12-13; the same rule on Android, Apple and Linux): on a
     * [large] screen (tablet, TV, desktop or laptop monitor) its shape at 1080 lines, else the size of [offered] closest to
     * 1280 x 720 (the HD class in the screen's shape: 1600 x 720 on 20:9, 1280 x 800 on 16:10). [width] x [height] is the screen
     * in landscape; [offered] the Video resolution list for its own shape.
     */
    fun defaultResolution(width: Int, height: Int, large: Boolean, offered: List<String>): String? {
        val target = if (large && width > 0 && height > 0) large(width, height) else SMALL_DEFAULT
        return closest(target, offered)
    }

    /**
     * Whether a screen gets the large default (owner, 2026-12-13): a TV, else by its smallest width when the system tells it
     * (600 dp and more: a tablet), else by its diagonal (9 inches and more), else large (a desktop whose monitor does not say).
     */
    fun largeScreen(television: Boolean, smallestWidthDp: Int, diagonalInches: Double?): Boolean = when {
        television -> true
        smallestWidthDp > 0 -> smallestWidthDp >= LARGE_MIN_DP
        else -> (diagonalInches ?: return true) >= LARGE_MIN_INCHES
    }

    private const val LARGE_MIN_DP = 600
    private const val LARGE_MIN_INCHES = 9.0

    /** The ratio of a screen for the native choice's label: a preset's name when it is within 3 % (a 3440 x 1440 "21:9" monitor is 2.39:1), else "N:9" ("20:9", "19.5:9"). */
    fun label(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "16:9"
        val r = width.toDouble() / height
        PRESETS.keys.firstOrNull { abs(ratio(it) - r) / ratio(it) < .03 }?.let { return it }
        val nine = r * 9
        val rounded = (nine * 2).roundToInt() / 2.0
        val text = if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
        return "$text:9"
    }

    /**
     * The resolution to switch to when the ratio changes (owner, 2026-12-01): [current] when it is in [choices]; else the one of the
     * same width (1920 x 1080 to 16:10 is 1920 x 1200, "1200p"); else the one with the nearest height, the larger on a tie.
     */
    fun closest(current: String, choices: List<String>): String? {
        if (choices.isEmpty() || current in choices) return current.takeIf { it in choices }
        val w = current.substringBefore('x').toIntOrNull()
        choices.firstOrNull { it.substringBefore('x').toIntOrNull() == w }?.let { return it }
        val h = height(current) ?: return choices.last()
        return choices.minWith(compareBy<String> { abs((height(it) ?: 0) - h) }.thenByDescending { height(it) ?: 0 })
    }

    /** A resolution's label (owner, 2026-12-01): only its exact size, "1920 × 1200", never a class name such as Full HD or 1080p. */
    fun name(value: String): String = value.replace("x", " × ") // l10n-ignore: a resolution's numbers

    /** A size in a few letters: a 16:9 one by its lines ("1080p"), any other by its numbers. */
    fun lines(value: String): String {
        val height = height(value) ?: return value
        return if (value.substringBefore('x').toIntOrNull() == height * 16 / 9) "${height}p" else name(value) // l10n-ignore
    }

    private fun ratio(name: String): Double = name.split(':').let { it[0].toDouble() / it[1].toDouble() }

    private fun even(value: Double): Int = (value / 2).roundToInt() * 2

    /**
     * [value] ("2853x2007") with even sides, each rounded down (2852 x 2006), never below 2: what a stream asks the PC for. H.264,
     * HEVC and AV1 share one colour sample between two pixels each way: a PC's encoder often does not start at an odd size, and
     * PyroWave refuses one. A value that is no resolution stays. The same rule as DELOS for Apple's `StreamResolution.even`.
     */
    fun even(value: String): String {
        val width = value.substringBefore('x').toIntOrNull() ?: return value
        val height = height(value) ?: return value
        return "${PreferenceConfiguration.evenSide(width)}x${PreferenceConfiguration.evenSide(height)}"
    }

    fun height(value: String): Int? = value.substringAfter('x', "").toIntOrNull()

    fun pixels(value: String): Long = (value.substringBefore('x').toLongOrNull() ?: 0L) * (height(value) ?: 0)
}
