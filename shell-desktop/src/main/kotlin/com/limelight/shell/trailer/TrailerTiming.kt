package com.limelight.shell.trailer

import kotlin.math.abs

/**
 * When the trailer loads and when it may play: Media3's DefaultLoadControl with its default values, which the Android player
 * uses (OverviewNativeVideo.android.kt builds ExoPlayer without its own load control).
 */
internal object TrailerLoad {
    /** DefaultLoadControl.DEFAULT_MIN_BUFFER_MS = DEFAULT_MAX_BUFFER_MS: the demuxer reads on while less than this lies ahead. */
    const val MAX_BUFFER_US = 50_000_000L

    /** DEFAULT_BUFFER_FOR_PLAYBACK_MS: what must lie ahead before the trailer starts or plays on after a seek. */
    const val BUFFER_FOR_PLAYBACK_US = 2_500_000L

    /** DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS: what must lie ahead after the trailer ran dry while playing. */
    const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_US = 5_000_000L

    /** The demuxer reads another packet while less than [MAX_BUFFER_US] of the trailer lies ahead of what plays. */
    fun shouldLoad(bufferedUs: Long, positionUs: Long): Boolean = bufferedUs - positionUs < MAX_BUFFER_US

    /** Enough lies ahead of [positionUs] to play ([rebuffering]: the trailer ran dry while playing), or the whole trailer is read. */
    fun canPlay(bufferedUs: Long, positionUs: Long, loaded: Boolean, rebuffering: Boolean): Boolean =
        loaded || bufferedUs - positionUs >= if (rebuffering) BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_US else BUFFER_FOR_PLAYBACK_US

    /** The sample frames at the start of a block of sound at [ptsUs] that lie before [fromUs] (a seek's target): they are cut. */
    fun framesBefore(ptsUs: Long, fromUs: Long, rate: Int): Int =
        if (ptsUs >= fromUs) 0 else ((fromUs - ptsUs) * rate / 1_000_000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

/**
 * The trailer's clock: what is on screen now, in microseconds of the trailer. It runs on the monotonic clock while the trailer
 * plays and follows the sound ([follow]) whenever the sound plays, as Media3 does (its audio renderer is the clock).
 */
internal class TrailerClock {
    private var anchorUs = 0L
    private var anchorNanos = 0L
    var running = false
        private set

    fun positionUs(nowNanos: Long): Long = if (running) anchorUs + (nowNanos - anchorNanos) / 1000 else anchorUs

    fun start(nowNanos: Long) {
        if (running) return
        anchorNanos = nowNanos
        running = true
    }

    fun stop(nowNanos: Long) {
        if (!running) return
        anchorUs = positionUs(nowNanos)
        running = false
    }

    /** Jumps to [us] (a seek), running or not. */
    fun reset(us: Long, nowNanos: Long) {
        anchorUs = us
        anchorNanos = nowNanos
    }

    /** [audioUs] is what the speakers play now: the clock takes it over when it has drifted further than [SYNC_TOLERANCE_US]. */
    fun follow(audioUs: Long, nowNanos: Long) {
        if (running && abs(audioUs - positionUs(nowNanos)) > SYNC_TOLERANCE_US) reset(audioUs, nowNanos)
    }

    companion object {
        /** A picture this far from its sound is not seen as out of step (lip sync holds to about 45 ms). */
        const val SYNC_TOLERANCE_US = 40_000L
    }
}
