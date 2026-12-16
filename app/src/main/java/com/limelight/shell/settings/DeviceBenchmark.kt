package com.limelight.shell.settings

import com.limelight.binding.video.GpuFit
import kotlin.math.roundToInt

/**
 * The device benchmark (owner, 2026-12-14): once after the tutorial, again at a start when [GpuFit.REVISION] changed, and from
 * Settings, DELOS measures DELOS Pearl and DELOS Tide under full load ([GpuFit]) at every stream size a player is likely to choose, so
 * Settings shows green, yellow or red at once and the screen can show the result per size.
 */
object DeviceBenchmark {
    /** The resolutions measured besides the streams' own: the classes of the stream's shape from HD up to the display (at most 4K). */
    private const val LOWEST_LINES = 720
    private const val HIGHEST_LINES = 2160

    /** The warm chip at most this much slower is noise: it "holds". */
    const val HEAT_HOLDS = 1.05f

    /**
     * What a device benchmark measures: [sizes] in the order they run, [table] (the SDR sizes the result shows, smallest first), [own]
     * (the current profile's stream size, marked in the table when it is one of them) and [hdrTable] (the same sizes in HDR when the
     * display shows HDR, else empty).
     */
    data class Plan(val sizes: List<GpuFit.Size>, val table: List<GpuFit.Size>, val own: GpuFit.Size?, val hdrTable: List<GpuFit.Size>)

    /**
     * The plan on [display] for the current profile's stream [own] and the consoles' [others]: those streams' sizes first (the first is
     * the warm-up and the heat check), then the resolution classes of [aspect] from HD up to the display's lines (at least Full HD, at
     * most 4K) in SDR at [own]'s supersampling, then the same classes in HDR when the display shows HDR (owner, 2026-12-14: a first
     * start measures SDR and HDR at once, so the result never waits for a later measurement). No size twice.
     */
    fun plan(display: GpuDisplay, own: GpuStream?, others: List<GpuStream>, aspect: String): Plan {
        val streams = listOfNotNull(own) + others
        val supersampling = own?.supersamplingLevel ?: 1
        val top = maxOf(1080, minOf(display.height, HIGHEST_LINES))
        val classes = AspectRatios.resolutions(aspect, display.width, display.height)
            .filter { (AspectRatios.height(it) ?: 0) in LOWEST_LINES..top }
            .mapNotNull { value -> value.split('x').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 2 } }
        val streamSizes = streams.map { it.size(display) }
        val table = classes.map { (w, h) -> GpuFit.Size.of(w, h, display.width, display.height, supersampling, false) }.distinctBy { it.key() }
        val hdrTable = if (!display.hdr) emptyList()
            else classes.map { (w, h) -> GpuFit.Size.of(w, h, display.width, display.height, supersampling, true) }.distinctBy { it.key() }
        return Plan((streamSizes + table + hdrTable).distinctBy { it.key() }, table, own?.size(display), hdrTable)
    }

    /**
     * How long each step runs, in seconds (GpuBenchmark: the warm-up 1 s, Pearl 1 s, Tide's two passes 1 s each, the presentation
     * 0.5 s, the sustained check's passes 3.5 s; rests and the hold of a chip that slows down come on top): the progress moves in
     * proportion to time, so the page can let it glide through a step.
     */
    private fun seconds(step: GpuFit.Step): Float = when (step) {
        GpuFit.Step.WARMUP -> 1f
        GpuFit.Step.PEARL -> 1f
        GpuFit.Step.TIDE -> 2f
        GpuFit.Step.PRESENT -> .5f
        GpuFit.Step.HEAT -> 3.5f
    }

    private const val SIZE_SECONDS = 3.5f
    /** GpuBenchmark's `SUSTAIN_NS`: full load the run holds before its sustained check (rests come on top). */
    private const val SUSTAIN_SECONDS = 25f

    /**
     * The share of the benchmark done (0 to 1) when [step] starts at size [index] of [count], and when it ends: in proportion to the
     * steps' run times ([seconds]), the warm-up first and the heat check (more than one size) last.
     */
    fun span(step: GpuFit.Step, index: Int, count: Int): ClosedFloatingPointRange<Float> {
        if (count <= 0) return 0f..0f
        val warmup = seconds(GpuFit.Step.WARMUP)
        // The sustained check holds full load until SUSTAIN_SECONDS of it, then measures its passes
        val sustained = maxOf(0f, SUSTAIN_SECONDS - warmup - SIZE_SECONDS * count) + seconds(GpuFit.Step.HEAT)
        val total = warmup + SIZE_SECONDS * count + if (count > 1) sustained else 0f
        val before = when (step) {
            GpuFit.Step.WARMUP -> 0f
            GpuFit.Step.PEARL -> warmup + SIZE_SECONDS * index
            GpuFit.Step.TIDE -> warmup + SIZE_SECONDS * index + seconds(GpuFit.Step.PEARL)
            GpuFit.Step.PRESENT -> warmup + SIZE_SECONDS * index + seconds(GpuFit.Step.PEARL) + seconds(GpuFit.Step.TIDE)
            GpuFit.Step.HEAT -> warmup + SIZE_SECONDS * count
        }
        val start = (before / total).coerceIn(0f, 1f)
        return start..((before + if (step == GpuFit.Step.HEAT) sustained else seconds(step)) / total).coerceIn(start, 1f)
    }

    /**
     * How some work fits a game frame and what it takes of it, in ms; null [ms]: no room (DELOS Tide on a display not fast enough).
     * [maxFps]: for a cell that does not fit, the highest frame rate offered where it would (null: none, or not asked).
     */
    data class Cell(val fit: GpuFit.Fit, val ms: Float?, val maxFps: Int? = null)

    /** One size of the result: DELOS Pearl, DELOS Tide alone and both together, in SDR, and the same in [hdr] when it was measured. */
    data class Row(val size: GpuFit.Size, val own: Boolean, val pearl: Cell, val tide: Cell, val both: Cell, val hdr: Row? = null)

    /**
     * The result's rows for the [table] sizes measured in [costs] (by key, at full speed, the chip slowing down by [slowdown] under
     * sustained load), as a stream at [fps] with DELOS Tide at [multiplier] on a [refreshHz] display would run them, with the measured
     * [baseMs] of a shown frame; sizes without a cost are left out. Each row
     * carries its size's HDR result ([Row.hdr]) when [Plan.hdrTable] measured it. The player's own resolution is marked whether it
     * streams in SDR or HDR.
     */
    fun rows(plan: Plan, costs: Map<String, GpuFit.Cost>, slowdown: GpuFit.Slowdown, fps: Float, refreshHz: Float, multiplier: Int,
             choices: List<Int> = emptyList(), baseMs: (Boolean) -> Float): List<Row> =
        plan.table.mapNotNull { size ->
            val cost = costs[size.key()] ?: return@mapNotNull null
            val own = plan.own?.let { it.streamWidth == size.streamWidth && it.streamHeight == size.streamHeight } ?: false
            val hdr = plan.hdrTable.firstOrNull { it.streamWidth == size.streamWidth && it.streamHeight == size.streamHeight }
                ?.let { h -> costs[h.key()]?.let { row(h, it, slowdown, fps, refreshHz, multiplier, baseMs(true), own, choices) } }
            row(size, cost, slowdown, fps, refreshHz, multiplier, baseMs(size.tenBit), own, choices).copy(hdr = hdr)
        }

    /** The stream frame rates the result can be shown for (owner, 2026-12-14): the common ones. */
    private val FRAME_RATES = listOf(30, 60, 72, 90, 120, 144, 165, 240)

    /**
     * The frame rates the result offers on a [refreshHz] display for a profile streaming at [own]: the common ones the display can
     * show, and [own] itself, lowest first. The costs are measured once, so every one of them is shown without measuring again.
     */
    fun frameRates(own: Int, refreshHz: Float): List<Int> =
        (FRAME_RATES.filter { it <= refreshHz.roundToInt() } + own).distinct().sorted()

    /**
     * One size's [Row]. A cell that does not fit at [fps] carries the highest of [choices] where it would ([Cell.maxFps]), so the
     * player sees what helps (owner, 2026-12-14: "No room" alone was confusing at 144 fps on a 144 Hz screen).
     */
    fun row(size: GpuFit.Size, cost: GpuFit.Cost, slowdown: GpuFit.Slowdown, fps: Float, refreshHz: Float, multiplier: Int, baseMs: Float,
            own: Boolean, choices: List<Int> = emptyList()): Row {
        val row = measuredRow(size, cost, slowdown, fps, refreshHz, multiplier, baseMs, own)
        if (choices.isEmpty()) return row
        val others by lazy {
            choices.sortedDescending().map { measuredRow(size, cost, slowdown, it.toFloat(), refreshHz, multiplier, baseMs, own) to it }
        }
        fun best(cell: Cell, of: (Row) -> Cell): Cell =
            if (cell.fit != GpuFit.Fit.TOO_SLOW) cell else cell.copy(maxFps = others.firstOrNull { of(it.first).fit != GpuFit.Fit.TOO_SLOW }?.second)
        return row.copy(pearl = best(row.pearl) { it.pearl }, tide = best(row.tide) { it.tide }, both = best(row.both) { it.both })
    }

    /** The cells at [fps]: their level from both speeds ([GpuFit.fit]), their ms at full speed (what the level's limits compare). */
    private fun measuredRow(size: GpuFit.Size, cost: GpuFit.Cost, slowdown: GpuFit.Slowdown, fps: Float, refreshHz: Float, multiplier: Int,
                            baseMs: Float, own: Boolean): Row {
        val frameMs = 1000f / fps
        val slowed = slowdown.apply(cost)
        fun cell(load: (GpuFit.Cost) -> Float): Cell {
            val full = load(cost)
            return if (full.isInfinite()) Cell(GpuFit.Fit.TOO_SLOW, null) else Cell(GpuFit.fit(full, load(slowed)), full * frameMs)
        }
        val room = GpuFit.tideRoom(fps, refreshHz)
        val pearl = cell { GpuFit.pearlLoad(it, baseMs, fps) }
        val tide = if (room) cell { GpuFit.tideLoad(it, baseMs, fps, refreshHz, multiplier, false) } else Cell(GpuFit.Fit.TOO_SLOW, null)
        val both = if (room) cell { GpuFit.tideLoad(it, baseMs, fps, refreshHz, multiplier, true) } else Cell(GpuFit.Fit.TOO_SLOW, null)
        return Row(size, own, pearl, tide, both)
    }
}
