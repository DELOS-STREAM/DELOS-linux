package com.limelight.shell.ui

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow

/** Approved balanced-tunnel tuning; independent of Android and Compose for timeline tests. */
internal object HyperspaceConfig {
    const val RENDER_SCALE = .6f
    const val OPENING_MS = 1700
    const val REDUCED_OPENING_MS = 500
    const val LINE_MS = 1200L
    const val INFO_FADE_END = .34f
    /** The progress line is full here, before it has faded. */
    const val LINE_FULL_AT = .24f

    /** The way into the stream, the same for every tunnel and its particles (TunnelScenes.ARRIVAL): the flight's speed and the zoom only ever grow. */
    const val EXIT_ZOOM = 2.65f
    const val EXIT_SURGE = 8f

    /** Of the exit, where the picture begins to open out of the black far end; how it grows, and half its soft edge in heights of the screen. The game's sound begins there too. */
    const val OPENS_AT = .36f
    const val OPENS_POWER = 1.2f
    const val OPENING_EDGE = .16f

    // Real-stream arrival only; the accepted main tunnel travel is unchanged.
    /** The picture springs from the moment the hole opens until it is whole (owner, 2026-12-30); decay and damping keep it swinging while the hole grows. */
    const val STREAM_SETTLE_START = OPENS_AT
    const val STREAM_INITIAL_ZOOM = 1.18f
    const val STREAM_DECAY = 4f
    const val STREAM_SPRING_DAMPING = 2.2f
    const val STREAM_SPRING_FREQUENCY = 17f
    const val STREAM_SQUISH = .10f
    const val STREAM_SPRING_ZOOM = .025f
    const val STREAM_WARP = 70f
    const val STREAM_BLUR = 20f
    const val STREAM_CHROMATIC = 9f

    /** The tunnel's speed at rest, and what a finished connection adds to it. */
    const val VELOCITY = .9f
    const val ACCELERATION = 2.6f
}

/**
 * The tunnel's travel is the INTEGRAL of its speed over time, never time times the current speed: connection stages move the
 * progress in steps, and a speed that multiplies the elapsed time would make the whole tunnel leap at every step. The speed
 * follows a smoothed progress, so even a big step only bends the speed gently.
 */
internal object HyperspaceTravel {
    /** Time constant (seconds) with which the speed's progress follows the real progress. */
    const val FOLLOW_SECONDS = .55f

    /** Longest frame step that counts (a stalled frame must not throw the tunnel forward). */
    const val MAX_STEP = .1f

    fun speed(progress: Float): Float = HyperspaceConfig.VELOCITY + progress * progress * HyperspaceConfig.ACCELERATION

    /** [smoothed] moved towards [target] over [dt] seconds (exponential approach, never overshoots). */
    fun follow(smoothed: Float, target: Float, dt: Float): Float {
        val step = dt.coerceIn(0f, MAX_STEP)
        return smoothed + (target - smoothed) * (1f - exp(-step / FOLLOW_SECONDS))
    }

    /** [travel] advanced by one frame of [dt] seconds at the speed of [smoothed]. */
    fun advance(travel: Float, smoothed: Float, dt: Float): Float = travel + speed(smoothed) * dt.coerceIn(0f, MAX_STEP)

    /**
     * What the exit adds to the travel up to [opening]: the integral of its own speed, which begins at that of [smoothed] and only grows. The
     * scenes work it out themselves; the particles, which fly in them, get it from here.
     */
    fun exit(smoothed: Float, opening: Float): Float {
        val o = opening.coerceIn(0f, 1f)
        return HyperspaceConfig.OPENING_MS / 1000f * (speed(smoothed) * o + HyperspaceConfig.EXIT_SURGE * o * o * o / 3f)
    }
}

/** One moment of a tunnel: the scene's clock and travel, the smoothed progress of its speed and the exit's opening. */
internal class TunnelFrame(val time: Float, val travel: Float, val progress: Float, val opening: Float, val text: TunnelText = TunnelText.Usual)

/** A window's flight: goes on from the [travel] and speed the other window left in [LaunchHandoff], and leaves its own there. */
internal class TunnelRun(private var travel: Float, private var speedProgress: Float) {
    private var lastTime = -1f
    private var place = LaunchHandoff.text

    /** The next frame, at [now] on the scene's clock; [text]: where the information stands, null while it is not measured. */
    fun step(now: Float, progress: Float, opening: Float, text: TunnelText? = null): TunnelFrame {
        val dt = if (lastTime < 0f) 0f else now - lastTime
        lastTime = now
        speedProgress = HyperspaceTravel.follow(speedProgress, progress.coerceIn(0f, 1f), dt)
        // Frozen once the exit starts: the exit's own integral takes over ([HyperspaceTravel.exit])
        if (opening <= 0f) travel = HyperspaceTravel.advance(travel, speedProgress, dt)
        // It follows a line or a logo that changes the block softly
        if (text != null) place = place?.towards(text, TunnelText.follow(dt)) ?: text
        LaunchHandoff.text = place
        LaunchHandoff.travel = travel
        LaunchHandoff.speedProgress = speedProgress
        return TunnelFrame(now, travel, speedProgress, opening.coerceIn(0f, 1f), place ?: TunnelText.Usual)
    }
}

internal object HyperspaceTimeline {
    fun smootherstep(value: Float): Float {
        val x = unit(value)
        return x * x * x * (x * (x * 6f - 15f) + 10f)
    }

    /** How much larger than at rest the tunnel is at [opening] (the shaders' `zoomOf`). */
    fun zoom(opening: Float): Float = unit(opening).let { exp(HyperspaceConfig.EXIT_ZOOM * it * it) }

    fun infoAlpha(opening: Float): Float =
        1f - unit(unit(opening) / HyperspaceConfig.INFO_FADE_END)

    /** The progress line goes from where the connection left it to its end as the opening begins, never before. */
    fun line(progress: Float, opening: Float): Float =
        progress + (1f - progress) * smootherstep(unit(opening) / HyperspaceConfig.LINE_FULL_AT)

    /** How much of the tunnel still covers the stream [radius] heights from the middle of a screen of [aspect] (the shaders' `picture`). */
    fun cover(opening: Float, radius: Float, aspect: Float): Float {
        val o = unit(opening)
        if (o >= 1f) return 0f
        val edge = HyperspaceConfig.OPENING_EDGE
        val opened = unit((o - HyperspaceConfig.OPENS_AT) / (1f - HyperspaceConfig.OPENS_AT)).pow(HyperspaceConfig.OPENS_POWER)
        val from = -edge - .001f
        val aperture = from + (hypot(aspect, 1f) / 2f + edge + .005f - from) * opened
        val x = unit((radius - aperture + edge) / (2f * edge))
        return x * x * (3f - 2f * x)
    }

    private fun unit(value: Float): Float = if (value.isNaN()) 0f else value.coerceIn(0f, 1f)
}

/** Which of the display's frames a tunnel draws: all, until the start waits for long (a console that wakes, the cloud's queue); then half of them or less, for the battery. */
internal class TunnelPace {
    private var from = -1L
    private var last = 0L

    /** Whether to draw the frame at [now], in ns; the [opening] into the stream always has all. */
    fun due(now: Long, opening: Float): Boolean {
        if (from < 0) from = now
        if (now - from > WAITING_NS && opening <= 0f && now - last < WAITING_FRAME_NS) return false
        last = now
        return true
    }

    private companion object {
        const val WAITING_NS = 60_000_000_000L
        const val WAITING_FRAME_NS = 30_000_000L
    }
}
