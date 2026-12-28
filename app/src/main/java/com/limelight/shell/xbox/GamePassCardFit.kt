package com.limelight.shell.xbox

import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.FocusSpacing

/**
 * The Game Pass tile's arithmetic (docs/DESIGN_SYSTEM.md, "Game Pass tile"), stage pixels. Upright ([tall]) beside circles with their labels
 * under them: the picture with the name and the plan, the covers, the readings, the call to action. Low ([low]), a circle high, beside circles
 * with their labels beside them. Text keeps its size; what gives way, in this order: the hours' bar, the number of games, the third cover, the
 * plan, then the other covers.
 */
internal object GamePassCardFit {
    const val RADIUS = 34f

    /** Between the tile's edge and its parts on all four sides. */
    const val PAD = FocusSpacing.AIR
    const val PAD_LOW = 16f

    /** The upright tile's widths to try and the widest low one. */
    val WIDTHS = listOf(480f, 440f, 400f, 370f, 340f)
    const val WIDTH_LOW = 640f

    /** The narrowest low tile leaves a name this much. */
    const val NAME_LEAST = 220f

    /** Between the blocks of the upright tile; between the picture and the texts; between two lines. */
    const val GAP = 16f
    const val LINE = 4f
    const val PICTURE = 68f

    const val COVER_GAP = 12f
    const val COVER_RADIUS = 16f
    /** A cover is at least this wide and high, else there is one less. */
    const val COVER_LEAST = 84f

    const val READING_GAP = 8f
    const val READINGS_GAP = 20f
    const val BAR = 8f
    const val BAR_GAP = 12f

    /** The focused tile grows by 3 %; its ring is 4 wide, 2 outside. */
    const val FOCUS_SCALE = 1.03f
    const val PRESS_SCALE = .975f
    const val RING = 4f
    const val RING_GAP = 2f
    val LOOK = FocusLook(FOCUS_SCALE, outset = 7f, band = 4f)

    data class Room(val width: Float, val height: Float, val low: Boolean) {
        val pad get() = if (low) PAD_LOW else PAD
        val innerWidth get() = width - 2f * pad
        val inner get() = height - 2f * pad
    }

    /** A text as measured; [NONE] where the service gave nothing. */
    data class Text(val width: Float, val height: Float)
    val NONE = Text(0f, 0f)

    /** The texts, the readings with their glyphs. */
    data class Texts(val name: Text, val plan: Text, val score: Text, val games: Text, val hours: Text, val go: Text)

    data class Fit(val plan: Boolean, val covers: Int, val cover: Text, val score: Boolean, val games: Boolean, val hours: Boolean, val bar: Boolean)

    /** What stands in an upright tile of [room] with [count] covers to show. */
    fun tall(texts: Texts, room: Room, count: Int): Fit {
        val (score, games, hours) = readings(texts, room.innerWidth)
        val line = if (score || games || hours) GAP + maxOf(texts.score.height, texts.games.height, texts.hours.height) else 0f
        fun left(plan: Boolean, bar: Boolean): Float {
            val head = maxOf(PICTURE, texts.name.height + if (plan) LINE + texts.plan.height else 0f)
            return room.inner - head - line - (if (bar) BAR_GAP + BAR else 0f) - GAP - texts.go.height
        }
        val plan = texts.plan != NONE
        val some = count > 0
        for (withPlan in if (plan) listOf(true, false) else listOf(false)) for (bar in if (hours) listOf(true, false) else listOf(false)) {
            val height = left(withPlan, bar) - if (some) GAP else 0f
            if (height < if (some) COVER_LEAST else 0f) continue
            if (!some) return Fit(withPlan, 0, NONE, score, games, hours, bar)
            // They share the width, so the tile's padding is the same on all sides
            val covers = (minOf(count, 3) downTo 1).first { it == 1 || coverWidth(room, it) >= COVER_LEAST }
            return Fit(withPlan, covers, Text(coverWidth(room, covers), height), score, games, hours, bar)
        }
        return Fit(plan && left(true, false) >= 0f, 0, NONE, score, games, hours, bar = false)
    }

    private fun coverWidth(room: Room, count: Int) = (room.innerWidth - (count - 1) * COVER_GAP) / count

    /** The readings that fit in one line [width] wide: the number of games goes first, then the hours. */
    private fun readings(texts: Texts, width: Float): Triple<Boolean, Boolean, Boolean> {
        fun fits(vararg parts: Text) = parts.filter { it != NONE }.let { it.sumOf { p -> p.width.toDouble() } + READINGS_GAP * (it.size - 1).coerceAtLeast(0) } <= width + .5
        val games = texts.games != NONE && fits(texts.score, texts.games, texts.hours)
        val hours = texts.hours != NONE && fits(texts.score, texts.hours)
        return Triple(texts.score != NONE, games, hours)
    }

    /** What a low tile [height] high shows with up to [covers] covers, and how wide it is then; its texts at most [text] wide. */
    fun low(texts: Texts, height: Float, covers: Int, text: Float = Float.MAX_VALUE): Pair<Fit, Float> {
        val inner = height - 2f * PAD_LOW
        val reading = maxOf(texts.score.height, texts.hours.height)
        val two = texts.name.height + LINE + texts.go.height
        val room = inner - two
        val readings = reading > 0f && room >= LINE + reading
        val plan = texts.plan != NONE && texts.plan.width <= text && room >= LINE + texts.plan.height + if (readings) LINE + reading else 0f
        val wide = readings(texts, minOf(text, WIDTH_LOW))
        val fit = Fit(plan, covers, Text(inner * 2f / 3f, inner), readings && wide.first, readings && wide.second, readings && wide.third, bar = false)
        val line = listOf(texts.score to fit.score, texts.games to fit.games, texts.hours to fit.hours).filter { it.second && it.first != NONE }.map { it.first.width }
        val widest = maxOf(texts.name.width, texts.go.width, if (plan) texts.plan.width else 0f, line.sum() + READINGS_GAP * (line.size - 1).coerceAtLeast(0))
        val shown = if (covers == 0) 0f else GAP + covers * fit.cover.width + (covers - 1) * COVER_GAP
        return fit to 2f * PAD_LOW + inner + GAP + minOf(widest, text) + shown
    }
}
