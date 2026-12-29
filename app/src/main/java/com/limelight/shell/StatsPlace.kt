package com.limelight.shell

import com.limelight.shell.ui.StageMetrics
import kotlin.math.hypot

/**
 * Where the full statistics stand while DELOS Geranos has their place (design system, L19: the controls make room for the compact ones only).
 * All lengths are pixels of the overlay's own stage, zoomed by the player's size ([StatsSize]). The text keeps its size.
 */
internal data class StatsPlace(
    val box: StageBox,
    /** The height of the stage [box] lies on: the overlay is laid out as high, whichever edge its container keeps to. */
    val stageHeight: Float,
    /** Full's panel; else the compact form. */
    val full: Boolean = false,
    /** The running row has a line of its own under the pinned readings. */
    val twoLines: Boolean = false,
    /** The sign leads the pinned readings; in one line the running row then follows them. */
    val sign: Boolean = false,
    val shortPins: Boolean = false,
    /** How many of [StatsMetric.pins] show. */
    val pins: Int = 0,
    /** Between the edge and the readings, and between two pinned readings. */
    val padding: Float = 0f,
    val gap: Float = 0f,
    /** It hangs from the top edge as the notch does; elsewhere it is a plate of its own, round on every side. */
    val hangs: Boolean = false,
) {
    /** No reading has room: the statistics leave. */
    val none: Boolean get() = !full && pins == 0
    val fit: CompactStatsFit get() = CompactStatsFit(twoLines, shortPins)

    companion object {
        val None = StatsPlace(StageBox(0f, 0f, 0f, 0f), 0f)
    }
}

/** What stays free around every control, stage pixels at size 100 %. */
internal const val STATS_CONTROL_AIR = 24f

/** The least air between the compact statistics and a control that makes room for them. */
private const val STATS_CONTROL_AIR_LEAST = 12f

/** The compact form's padding and the gap between two pinned readings: today's, and what they shrink to before a reading leaves. */
private const val LOOSE_PADDING = 28f
private const val LOOSE_GAP = 20f
private const val TIGHT_PADDING = 14f
private const val TIGHT_GAP = 9f

/** How much wider than its readings one line with the running row gets at most: what it does not cover stays the picture's. */
private const val STRETCH = 1.25f

/** The compact form's words: the sign, the pinned readings' [long] and [short] labels, and whether the first one shows two rates (DELOS Tide). */
internal data class StatsWords(val sign: String, val long: List<String>, val short: List<String>, val tide: Boolean = false)

/** Full's height with the readings [shown], pixels of its stage; never less than what is drawn. */
internal fun fullStatsHeight(shown: Set<StatsMetric>): Float {
    val all = StatsMetric.entries
    fun group(metrics: List<StatsMetric>, line: Float = FULL_LINE): Float = metrics.count { it in shown }.let { if (it == 0) 0f else FULL_TITLE + it * line }
    val columns = maxOf(group(all.subList(0, 6)) + 6f + group(all.subList(18, 25)), group(all.subList(7, 18)))
    val format = (StatsMetric.pages[6] + StatsMetric.pages[7]).count { it in shown }
    return FULL_FIXED + columns + FULL_TITLE + (format + 1) / 2 * FULL_LINE
}

/** Of Full: a reading's line, a group's title, and everything else (padding, header, rule, trace, the gaps between them, 4 for rounded lines). */
private const val FULL_LINE = 23.5f
private const val FULL_TITLE = 18.5f
private const val FULL_FIXED = 24f + 32f + 14f + 57.5f + 6f + 4f

/** How far down from the top edge the compact statistics [want] no control, and what is the [least] they take. */
internal data class StatsRoom(val want: Float, val least: Float) {
    operator fun times(k: Float) = StatsRoom(want * k, least * k)

    companion object {
        val None = StatsRoom(0f, 0f)
    }
}

/**
 * The room of the compact statistics on [stage], whose size draws them [scale] times as large: `GeranosLayout` makes it, always, so they stand as
 * without touch controls. It never asks where the controls are, so neither waits for the other.
 */
internal fun compactStatsRoom(stage: StageMetrics, scale: Float, words: StatsWords): StatsRoom {
    val width = stage.stageWidth - 2 * StreamMenuLayout.STATS_EDGE_INSET - stage.safe.left - stage.safe.right
    val bottom = stage.safe.top + compactStatsFit(width, words.sign, words.long, words.short).height
    return StatsRoom(bottom + STATS_CONTROL_AIR / scale, bottom + STATS_CONTROL_AIR_LEAST / scale)
}

/**
 * Where the full statistics stand on [stage] beside the controls [taken], with at least [air] to each; null: at their own place, which is
 * free. They move within their [position]'s half of the stage, as little as possible; without room there they become the compact form with
 * its running second line, on that side, in the topmost free row of the upper half: its gaps shrink, then readings leave.
 */
internal fun statsPlace(position: StatsPosition, stage: StageMetrics, air: Float, taken: List<StageBox>, fullHeight: Float,
                        words: StatsWords): StatsPlace? {
    if (taken.isEmpty()) return null
    val inset = StreamMenuLayout.STATS_EDGE_INSET
    val left = inset + stage.safe.left
    val right = stage.stageWidth - inset - stage.safe.right
    fun free(box: StageBox) = taken.none { it.near(box, air - ROUNDING) }

    val width = StreamMenuLayout.STATS_FULL_WIDTH
    val top = inset + stage.safe.top
    val bottom = stage.stageHeight - inset - stage.safe.bottom - fullHeight
    val home = StageBox(0f, 0f, width, fullHeight).shifted(if (position.start) left else right - width, if (position.top) top else bottom)
    if (free(home)) return null
    // It never reaches over the middle, where the game is looked at
    val xs = if (position.start) left..stage.stageWidth / 2 - width else stage.stageWidth / 2..right - width
    val ys = top..bottom
    val across = (taken.flatMap { listOf(it.right + air, it.left - air - width) } + home.left).filter { it in xs }
    val down = (taken.flatMap { listOf(it.bottom + air, it.top - air - fullHeight) } + home.top).filter { it in ys }
    across.flatMap { x -> down.map { y -> home.shifted(x - home.left, y - home.top) } }.filter(::free)
        .minByOrNull { hypot(it.left - home.left, it.top - home.top) }?.let { return StatsPlace(it, stage.stageHeight, full = true) }

    val rows = (taken.map { it.bottom + air }.filter { it > stage.safe.top } + stage.safe.top).distinct().sorted()
    val chars = StatsMetric.pins.map { if (it == StatsMetric.DRAWN && words.tide) TIDE_CHARS else it.slots }

    /** The free stretch of the row from [y] to [bottom] with room for [least] that is nearest to its side. */
    fun stretch(y: Float, bottom: Float, least: Float): ClosedFloatingPointRange<Float>? {
        var from = left
        val stretches = ArrayList<ClosedFloatingPointRange<Float>>()
        for (box in taken.filter { it.top - air < bottom - ROUNDING && it.bottom + air > y + ROUNDING }.sortedBy { it.left }) {
            if (box.left - air > from) stretches += from..minOf(box.left - air, right)
            from = maxOf(from, box.right + air)
        }
        if (right > from) stretches += from..right
        val wide = stretches.filter { it.endInclusive - it.start >= least }
        return if (position.start) wide.firstOrNull() else wide.lastOrNull()
    }

    fun row(y: Float, twoLines: Boolean, pins: Int): StatsPlace? {
        val height = CompactStatsFit(twoLines, false).height
        val bottom = y + height
        if (bottom > stage.stageHeight / 2) return null
        for ((sign, short) in listOf(true to false, false to false, false to true)) {
            val labels = if (short) words.short else words.long
            val readings = (0 until pins).sumOf { pinWidth(if (it == 0 && words.tide) "FPS" else labels[it], chars[it]).toDouble() }.toFloat() + // l10n-ignore: FPS is the same in every language
                if (sign) signWidth(words.sign) + if (twoLines) 0f else COMPACT_STATS_RUN else 0f
            val loose = readings + 2 * LOOSE_PADDING + (pins - 1) * LOOSE_GAP
            val tight = if (sign) loose else readings + 2 * TIGHT_PADDING + (pins - 1) * TIGHT_GAP
            val room = stretch(y, bottom, tight) ?: continue
            val width = minOf(room.endInclusive - room.start, if (sign && !twoLines) loose * STRETCH else loose)
            val share = if (sign) 1f else ((width - tight) / (loose - tight)).coerceIn(0f, 1f)
            val x = if (position.start) room.start else room.endInclusive - width
            return StatsPlace(StageBox(x, y, x + width, bottom), stage.stageHeight, twoLines = twoLines, sign = sign, shortPins = short, pins = pins,
                padding = TIGHT_PADDING + (LOOSE_PADDING - TIGHT_PADDING) * share, gap = TIGHT_GAP + (LOOSE_GAP - TIGHT_GAP) * share,
                hangs = y == stage.safe.top)
        }
        return null
    }

    // The topmost row counts before the number of readings, as long as at most one of them leaves
    fun line(twoLines: Boolean, counts: IntProgression): StatsPlace? =
        rows.firstNotNullOfOrNull { y -> counts.firstNotNullOfOrNull { row(y, twoLines, it) } }
    val most = StatsMetric.pins.size downTo StatsMetric.pins.size - 1
    val fewer = StatsMetric.pins.size - 2 downTo 1
    return line(true, most) ?: line(true, fewer) ?: line(false, most) ?: line(false, fewer) ?: StatsPlace.None
}

/** What the arithmetic of edges may lose, pixels: a box exactly [STATS_CONTROL_AIR] away is clear. */
private const val ROUNDING = .01f

/** "120 / 240". */
private const val TIDE_CHARS = 9
