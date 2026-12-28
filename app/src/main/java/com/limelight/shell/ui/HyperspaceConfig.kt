package com.limelight.shell.ui

import kotlin.math.hypot

/** Approved balanced-tunnel tuning; independent of Android and Compose for timeline tests. */
internal object HyperspaceConfig {
    const val RENDER_SCALE = .6f
    const val OPENING_MS = 2200
    const val REDUCED_OPENING_MS = 500
    const val LINE_MS = 1200L
    const val INFO_FADE_END = .34f

    const val IRIS_START = .68f
    const val IRIS_END = .88f
    const val IRIS_SOFTNESS = .055f
    const val ZOOM_START = .10f
    const val ZOOM_END = 1f
    const val ZOOM_SCALE = 11f

    // Real-stream arrival only; the accepted main tunnel travel is unchanged.
    const val STREAM_SETTLE_START = .68f
    const val STREAM_INITIAL_ZOOM = 1.18f
    const val STREAM_DECAY = 6f
    const val STREAM_SPRING_DAMPING = 3.8f
    const val STREAM_SPRING_FREQUENCY = 15f
    const val STREAM_SQUISH = .10f
    const val STREAM_SPRING_ZOOM = .025f
    const val STREAM_WARP = 70f
    const val STREAM_BLUR = 20f
    const val STREAM_CHROMATIC = 9f

    const val CENTER_X = .5f
    const val CENTER_Y = .5f
    const val DEPTH = .28f
    const val THROAT = .045f
    const val WALL_GAIN = .62f
    const val SPOKES = 44f
    const val BAND_FREQUENCY = 5.2f
    const val SWIRL = .22f
    const val LENS_PINCH = 1.15f

    const val STREAK_COUNT = 24
    const val VELOCITY = .9f
    const val ACCELERATION = 2.6f
    const val STREAK_LENGTH = .78f
    const val ABERRATION = .0016f
    const val OPENING_ACCELERATION = 5.5f
    const val SPEED_DECAY = 3.2f

    const val CLOUD_COUNT = 24
    const val CLOUD_SIZE = .19f
    const val CLOUD_DENSITY = .48f
    const val CLOUD_FLASH_GAIN = .11f
    const val CLOUD_DRIFT = .04f

    const val CONTRAST = 1.12f
    const val EXPOSURE = 1.55f
    const val EDGE_BLOOM = .16f
    const val CLOUD_RIM = .028f

    // Weight of each palette accent in the tunnel: the main and second accent lead, the third stays a hint.
    const val ACCENT_GAIN = 1.5f
    const val ACCENT2_GAIN = 1.3f
    const val ACCENT3_GAIN = .5f
}

/** CPU counterparts of the shader's exit equations; x/y and dimensions are physical pixels. */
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
        return smoothed + (target - smoothed) * (1f - kotlin.math.exp(-step / FOLLOW_SECONDS))
    }

    /** [travel] advanced by one frame of [dt] seconds at the speed of [smoothed]. */
    fun advance(travel: Float, smoothed: Float, dt: Float): Float = travel + speed(smoothed) * dt.coerceIn(0f, MAX_STEP)

    /**
     * What the exit adds to the travel up to [opening]: the integral of its own speed, which begins at that of [smoothed], surges and dies
     * down again. The scenes work it out themselves; the dust, which flies in them, gets it from here.
     */
    fun exit(smoothed: Float, opening: Float): Float {
        val o = opening.coerceIn(0f, 1f)
        val k = HyperspaceConfig.SPEED_DECAY
        return HyperspaceConfig.OPENING_MS / 1000f *
            (speed(smoothed) * o + 3f * HyperspaceConfig.OPENING_ACCELERATION * (1f - (1f + k * o) * kotlin.math.exp(-k * o)) / (k * k))
    }
}

/** One moment of a tunnel: the scene's clock and travel, the smoothed progress of its speed and the exit's opening. */
internal class TunnelFrame(val time: Float, val travel: Float, val progress: Float, val opening: Float)

/** A window's flight: goes on from the [travel] and speed the other window left in [LaunchHandoff], and leaves its own there. */
internal class TunnelRun(private var travel: Float, private var speedProgress: Float) {
    private var lastTime = -1f

    /** The next frame, at [now] on the scene's clock. */
    fun step(now: Float, progress: Float, opening: Float): TunnelFrame {
        val dt = if (lastTime < 0f) 0f else now - lastTime
        lastTime = now
        speedProgress = HyperspaceTravel.follow(speedProgress, progress.coerceIn(0f, 1f), dt)
        // Frozen once the exit starts: the exit's own integral takes over ([HyperspaceTravel.exit])
        if (opening <= 0f) travel = HyperspaceTravel.advance(travel, speedProgress, dt)
        LaunchHandoff.travel = travel
        LaunchHandoff.speedProgress = speedProgress
        return TunnelFrame(now, travel, speedProgress, opening.coerceIn(0f, 1f))
    }
}

internal object HyperspaceTimeline {
    fun smootherstep(value: Float): Float {
        val x = unit(value)
        return x * x * x * (x * (x * 6f - 15f) + 10f)
    }

    fun tunnelScale(opening: Float): Float {
        val phase = unit((unit(opening) - HyperspaceConfig.ZOOM_START) /
            (HyperspaceConfig.ZOOM_END - HyperspaceConfig.ZOOM_START))
        return 1f + (HyperspaceConfig.ZOOM_SCALE - 1f) * phase * phase
    }

    fun infoAlpha(opening: Float): Float =
        1f - unit(unit(opening) / HyperspaceConfig.INFO_FADE_END)

    /** Invalid geometry cannot reveal an uninitialized surface; completion always removes the overlay. */
    fun apertureOpacity(opening: Float, x: Float, y: Float, width: Float, height: Float): Float {
        val o = unit(opening)
        if (o >= 1f) return 0f
        if (!width.isFinite() || !height.isFinite() || width <= 0f || height <= 0f ||
            !x.isFinite() || !y.isFinite()) return 1f

        val iris = smootherstep((o - HyperspaceConfig.IRIS_START) /
            (HyperspaceConfig.IRIS_END - HyperspaceConfig.IRIS_START))
        // Double intermediates keep even finite extreme aspect ratios from overflowing.
        val aspect = width.toDouble() / height
        val softness = HyperspaceConfig.IRIS_SOFTNESS.toDouble()
        val start = -(softness + .001)
        val end = hypot(aspect, 1.0) * .5 + softness + .01
        val radius = start + (end - start) * iris
        val screenX = (x.toDouble() / width - HyperspaceConfig.CENTER_X) * aspect
        val screenY = y.toDouble() / height - HyperspaceConfig.CENTER_Y
        val edge = ((hypot(screenX, screenY) - (radius - softness)) / (2.0 * softness))
            .coerceIn(0.0, 1.0)
        return (edge * edge * (3.0 - 2.0 * edge)).toFloat()
    }

    private fun unit(value: Float): Float = if (value.isNaN()) 0f else value.coerceIn(0f, 1f)
}
