package com.limelight.shell.settings

import com.limelight.binding.video.GpuFit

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
     * (the current profile's stream size, marked in the table when it is one of them) and [hdr] (Full HD in HDR, when the display shows
     * HDR).
     */
    data class Plan(val sizes: List<GpuFit.Size>, val table: List<GpuFit.Size>, val own: GpuFit.Size?, val hdr: GpuFit.Size?)

    /**
     * The plan on [display] for the current profile's stream [own] and the consoles' [others]: those streams' sizes first (the first is
     * the warm-up and the heat check), then the resolution classes of [aspect] from HD up to the display's lines (at least Full HD, at
     * most 4K) in SDR at [own]'s supersampling, then Full HD in HDR when the display shows HDR. No size twice.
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
        val hdr = if (display.hdr) classes.firstOrNull { (_, h) -> h in 1080..1200 }
            ?.let { (w, h) -> GpuFit.Size.of(w, h, display.width, display.height, supersampling, true) } else null
        return Plan((streamSizes + table + listOfNotNull(hdr)).distinctBy { it.key() }, table, own?.size(display), hdr)
    }

    /** The share of the benchmark done (0 to 1) when [step] starts at size [index] of [count]: each size's passes in thirds, the heat check last. */
    fun progress(step: GpuFit.Step, index: Int, count: Int): Float {
        if (count <= 0) return 0f
        val within = when (step) {
            GpuFit.Step.WARMUP, GpuFit.Step.PEARL -> 0f
            GpuFit.Step.TIDE -> 1f / 3f
            GpuFit.Step.PRESENT -> 2f / 3f
            GpuFit.Step.HEAT -> 0.9f
        }
        return ((index + within) / count).coerceIn(0f, 1f)
    }

    /** How some work fits a game frame and what it takes of it, in ms; null [ms]: no room (DELOS Tide on a display not fast enough). */
    data class Cell(val fit: GpuFit.Fit, val ms: Float?)

    /** One size of the result: DELOS Pearl, DELOS Tide alone and both together. */
    data class Row(val size: GpuFit.Size, val own: Boolean, val pearl: Cell, val tide: Cell, val both: Cell)

    /**
     * The result's rows for the [table] sizes measured in [costs] (by key), as a stream at [fps] with DELOS Tide at [multiplier] on a
     * [refreshHz] display would run them, with the measured [baseMs] of a shown frame; sizes without a cost are left out. The player's
     * own resolution is marked whether it streams in SDR or HDR.
     */
    fun rows(plan: Plan, costs: Map<String, GpuFit.Cost>, fps: Float, refreshHz: Float, multiplier: Int, baseMs: (Boolean) -> Float): List<Row> =
        plan.table.mapNotNull { size ->
            val cost = costs[size.key()] ?: return@mapNotNull null
            val own = plan.own?.let { it.streamWidth == size.streamWidth && it.streamHeight == size.streamHeight } ?: false
            row(size, cost, fps, refreshHz, multiplier, baseMs(size.tenBit), own)
        }

    /** One size's [Row]. */
    fun row(size: GpuFit.Size, cost: GpuFit.Cost, fps: Float, refreshHz: Float, multiplier: Int, baseMs: Float, own: Boolean): Row {
        val frameMs = 1000f / fps
        fun cell(load: Float) = if (load.isInfinite()) Cell(GpuFit.Fit.TOO_SLOW, null) else Cell(GpuFit.fit(load), load * frameMs)
        val room = GpuFit.tideRoom(fps, refreshHz)
        val pearl = cell(GpuFit.pearlLoad(cost, baseMs, fps))
        val tide = if (room) cell(GpuFit.tideLoad(cost, baseMs, fps, refreshHz, multiplier, false)) else Cell(GpuFit.Fit.TOO_SLOW, null)
        val both = if (room) cell(GpuFit.tideLoad(cost, baseMs, fps, refreshHz, multiplier, true)) else Cell(GpuFit.Fit.TOO_SLOW, null)
        return Row(size, own, pearl, tide, both)
    }
}
