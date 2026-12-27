package com.limelight.shell

/**
 * The Compact notch's layout for the stage's width (audit P1 #24, owner 2026-12-15: prototype variant B, build/audit-protos/stats-notch).
 * Today's one strip (sign, four pins, the running row) where the running row keeps [COMPACT_STATS_MIN_RUN]; else two lines: the sign
 * and the pins, the running row under them across the notch's full width. The pins take their short labels only where the long ones
 * do not fit their line (Czech and German on every narrow handheld; English on 1:1). Every part of the notch is at fixed stage px, so
 * the interface size never changes the result.
 */
internal data class CompactStatsFit(val twoLines: Boolean, val shortPins: Boolean) {
    /** The notch's height, stage px. */
    val height: Float get() = if (twoLines) StreamMenuLayout.STATS_COMPACT_TWO_LINE_HEIGHT else StreamMenuLayout.STATS_COMPACT_HEIGHT

    /** The radius of its two bottom corners, stage px: fully round for one line, [StreamMenuLayout.STATS_COMPACT_TWO_LINE_RADIUS] for two. */
    val radius: Float get() = if (twoLines) StreamMenuLayout.STATS_COMPACT_TWO_LINE_RADIUS else StreamMenuLayout.STATS_COMPACT_HEIGHT / 2f

    companion object {
        val Strip = CompactStatsFit(twoLines = false, shortPins = false)
    }
}

/** The running row must keep at least this much of the strip, stage px, or it moves to its own line. */
internal const val COMPACT_STATS_MIN_RUN = 200f

/** The widest pinned readings a stream shows (120 fps, 12.3 ms, 45.6 ms, 0.00 %), in characters, in [StatsMetric.pins] order. */
private val PIN_VALUE_CHARS = intArrayOf(7, 7, 7, 6)

/** JetBrains Mono's advance, em; glyphs it does not have (Japanese, Korean, Chinese) come from a fallback about one em wide. */
private fun monoWidth(text: String, size: Float, spacing: Float = 0f): Float =
    text.sumOf { (if (it.code >= 0x1100) 1.0 else 0.6) + spacing }.toFloat() * size

/** The sign (24 px Overlay icon, 10, its 15 px word) with the divider after it, 20 on both sides. */
internal fun signWidth(sign: String): Float = 24f + 10f + monoWidth(sign, 15f, .07f) + 20f + 1f + 20f

/** A pin: its 16 px label, 8, its 24 px reading of [chars] characters. */
internal fun pinWidth(label: String, chars: Int): Float = monoWidth(label, 16f) + 8f + chars * .6f * 24f

/** What the running row adds to one line at least: the divider before it, 20 on both sides, and [COMPACT_STATS_MIN_RUN]. */
internal const val COMPACT_STATS_RUN = 20f + 1f + 20f + COMPACT_STATS_MIN_RUN

/** The sign and the four pins, 20 apart. */
private fun pinLine(sign: String, labels: List<String>): Float =
    2 * 28f + signWidth(sign) + labels.indices.sumOf { pinWidth(labels[it], PIN_VALUE_CHARS[it]).toDouble() }.toFloat() + 20f * (labels.size - 1)

/**
 * The layout of a notch [notchWidth] stage px wide (the stage less [StreamMenuLayout.STATS_EDGE_INSET] and the safe inset on each side)
 * for the sign's word [sign] and the pins' long [labels] and [short] labels ([StatsMetric.pins] order).
 */
internal fun compactStatsFit(notchWidth: Float, sign: String, labels: List<String>, short: List<String>): CompactStatsFit {
    val line = pinLine(sign, labels)
    if (line + COMPACT_STATS_RUN <= notchWidth) return CompactStatsFit.Strip
    return CompactStatsFit(twoLines = true, shortPins = line > notchWidth && pinLine(sign, short) < line)
}
