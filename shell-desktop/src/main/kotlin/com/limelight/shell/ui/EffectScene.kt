package com.limelight.shell.ui

import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * What the effects of one window share ([EffectFrames]). A desktop window has frames of its own (the DELOS window and the HDR stream
 * window run at two clocks), and Compose for Desktop draws the whole window in every frame anything asked for, changed or not. So here
 * an effect that has drawn sleeps until its next step: while only effects move, the window is drawn in their frames alone. All of a
 * window's effects wake together and draw in the same frame. While the interface moves they take their own steps, awake, as on Android:
 * it draws every frame anyway.
 *
 * The step is whole frames of the display ([EffectPace.step]), whose length is measured while effects are awake
 * ([FrameLength]): in gamescope the display's reported rate is not to be trusted. The steps stand on a grid that starts at a frame of the
 * display, so a late wake does not move the ones after it. The DELOS window draws as soon as it is asked while it stands still, so its
 * effects wake at the step. The HDR stream window draws only at the ticks of its clock; where the frames keep coming long after the wake,
 * the effects wake half a frame before the step ([lead]), or they would just miss the tick. UI thread.
 */
internal class EffectScene(
    private val pace: EffectPace = EffectPace(input = EffectPace.shared),
    private val nanoTime: () -> Long = System::nanoTime,
    private val frames: FrameLength = FrameLength(),
) {
    private val half by lazy { EffectScene(EffectPace(input = EffectPace.shared, step = EffectPace.SLOW_NANOS), nanoTime, frames) }

    /**
     * The scene of an effect that draws about 30 times a second. On a display no faster than effects draw (60 Hz) the others stay awake, and it
     * would ask for every frame to draw in every second one: there it has steps of its own and sleeps between them. On a faster display
     * it stays with the others, whose steps it takes some of: with its own it would wake the window between theirs.
     */
    fun slower(): EffectScene = if (frames.nanos == 0L || ceil(EffectPace.STEP_NANOS / frames.nanos.toDouble()) >= 2) this else half

    private var lastFrame = 0L
    /** The next step's time and the steps' distance; 0: the effects are awake. */
    private var next = 0L
    private var step = 0L
    private var frame = 0L
    private var lead = 0L
    /** When the effects woke, and how many steps in a row had their frame only long after it. */
    private var woke = 0L
    private var late = 0
    /** The frame of the last step. */
    private var drawn = 0L
    private var asleep: CompletableDeferred<Unit>? = null

    /** Whether an effect that drew last in the frame of [own] draws in the frame of [frameNanos]. */
    fun draws(frameNanos: Long, own: Long): Boolean {
        lastFrame = frameNanos
        if (next == 0L) {
            frames.frame(frameNanos)
            return pace.draws(frameNanos, own)
        }
        if (frameNanos >= next - lead) {
            drawn = frameNanos
            // The next step on the grid that is at least a quarter of a step away
            next += step * (floor((frameNanos - next).toDouble() / step + .25).toLong() + 1)
            late = if (frameNanos - woke > frame / 4) late + 1 else 0
            if (late == LATE_STEPS) lead = frame / 2
        }
        return frameNanos == drawn
    }

    /** Before an effect asks for a frame: until the next step, unless the interface moves or the display is no faster than effects draw. */
    suspend fun sleep() {
        val now = nanoTime()
        if (pace.moving(now)) {
            next = 0L
            return
        }
        if (next == 0L) {
            frame = frames.nanos
            val count = if (frame == 0L) 1 else ceil(pace.step / frame.toDouble()).toInt()
            if (count < 2) return
            step = frame * count
            next = lastFrame + step
            lead = 0L
            late = 0
            frames.pause()
        }
        asleep?.let { return it.await() }
        val wait = next - lead - now
        if (wait <= 0L) return
        val wake = CompletableDeferred<Unit>()
        asleep = wake
        try {
            delay((wait + 999_999L) / 1_000_000L)
        } finally {
            // Also when this effect goes meanwhile: the others then wake a little early and sleep again
            asleep = null
            woke = nanoTime()
            wake.complete(Unit)
        }
    }

    companion object {
        private const val LATE_STEPS = 4
        private val scenes = WeakHashMap<MonotonicFrameClock, EffectScene>()

        /** The scene of the window whose frames [display] gives. */
        fun of(display: MonotonicFrameClock): EffectScene = scenes.getOrPut(display) { EffectScene() }
    }
}

/**
 * The length of the display's frame, from the times of frames that follow each other. Only an even run of them counts: the first frames of a
 * screen take as long as they take, and steps of such a length would fit no display. A dropped frame now and then does not matter.
 */
internal class FrameLength {
    private val gaps = LongArray(FRAMES)
    private var count = 0
    private var last = 0L

    /** 0 until an even run was seen. */
    var nanos = 0L
        private set

    fun frame(frameNanos: Long) {
        if (frameNanos == last) return
        val gap = frameNanos - last
        val follows = last != 0L && gap in 1 until LONGEST_GAP
        last = frameNanos
        if (!follows) return
        gaps[count++] = gap
        if (count < FRAMES) return
        count = 0
        val middle = gaps.sortedArray()[FRAMES / 2]
        if (gaps.count { abs(it - middle) < middle / 5 } < EVEN) return
        var time = 0L
        var frames = 0
        for (g in gaps) {
            val n = (g.toDouble() / middle).roundToInt()
            if (n == 0) continue
            time += g
            frames += n
        }
        nanos = (time.toDouble() / frames).roundToLong()
    }

    /** The next frame does not follow the last one. */
    fun pause() { last = 0L }

    private companion object {
        const val FRAMES = 60
        /** How many of them must be about the same length. */
        const val EVEN = 45
        const val LONGEST_GAP = 100_000_000L
    }
}
