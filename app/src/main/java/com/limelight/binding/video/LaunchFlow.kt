package com.limelight.binding.video

/** Who sends the pictures, for what may still happen to them right after the first one ([LaunchFlow]). */
enum class LaunchSource {
    /** Sends nothing while nothing moves on its desktop; the decoder starts again when an HDR stream's metadata comes. */
    PC,

    /** A console: pictures all the time. */
    CONSOLE,

    /** Starts its video again seconds after the first pictures, in the size it was asked for or in one of its own. */
    XBOX,
}

/** What the decoder side says about the pictures of a stream that starts. */
class LaunchVideo @JvmOverloads constructor(
    /** A picture was on the screen. */
    val presented: Boolean,
    /** Pictures shown since the start. */
    val shown: Int = if (presented) 1 else 0,
    val source: LaunchSource = LaunchSource.PC,
    val width: Int = 0,
    val height: Int = 0,
    /** The size asked of an XBOX, 0: none. */
    val askedWidth: Int = 0,
    val askedHeight: Int = 0,
    /** How often the decoder was started, and whether it is about to start again. */
    val starts: Int = 0,
    val restarting: Boolean = false,
    /** An HDR stream whose host has not told its HDR mode yet: the decoder starts again when the metadata comes. */
    val awaitsHdr: Boolean = false,
) {
    /** Turned streams give their size the other way round. */
    internal val asAsked: Boolean
        get() = askedWidth == 0 || minOf(width, height) == minOf(askedWidth, askedHeight) && maxOf(width, height) == maxOf(askedWidth, askedHeight)
}

/**
 * When a stream that starts really runs, so that the tunnel may open into it: its first picture alone does not say so (owner, 2026-12-29).
 * Asked every few milliseconds with what the decoder shows. Pictures are counted where they are shown, so a decoder that starts again is a
 * gap as well. Pure; the clock is the caller's.
 */
class LaunchFlow {
    enum class State {
        /** No picture, or none that will stay. */
        WAITING,

        /** Pictures come and the decoder stays as it is: the arrival's effect may take the picture over. */
        STEADY,

        /** The tunnel may open. */
        RUNNING,
    }

    /** When the first picture was shown, -1: not yet. */
    var firstMs = -1L
        private set
    private var counted = 0
    private var starts = 0
    private var width = 0
    private var height = 0
    // The pictures since the last gap: how many, the first and the last
    private var pictures = 0
    private var fromMs = 0L
    private var lastMs = 0L
    /** Since when the decoder is about to start again, -1: it is not. */
    private var restartFromMs = -1L

    fun at(nowMs: Long, video: LaunchVideo): State {
        if (firstMs < 0) {
            if (!video.presented) return State.WAITING
            firstMs = nowMs
            counted = video.shown - 1
            took(video)
        }
        if (video.restarting || video.starts != starts || video.width != width || video.height != height) {
            // What was shown before says nothing about what comes now
            took(video)
            pictures = 0
            if (video.restarting) counted = video.shown
        }
        restartFromMs = if (!video.restarting) -1L else if (restartFromMs < 0) nowMs else restartFromMs
        // The decoder's count is read without a lock and may be off for a moment
        counted = minOf(counted, video.shown)
        val fresh = video.shown - counted
        if (fresh > 0) {
            counted = video.shown
            if (pictures == 0 || nowMs - lastMs > GAP_MS) {
                pictures = 0
                fromMs = nowMs
            }
            pictures += fresh
            lastMs = nowMs
        } else if (video.source != LaunchSource.PC && nowMs - lastMs > GAP_MS) {
            pictures = 0
        }
        val since = nowMs - firstMs
        val steady = pictures > 0 && !(video.awaitsHdr && since < HDR_MS)
        val unbroken = lastMs - fromMs
        val runs = steady && when (video.source) {
            LaunchSource.PC -> pictures >= IN_A_ROW || nowMs - fromMs >= STILL_MS
            LaunchSource.CONSOLE -> pictures >= IN_A_ROW
            LaunchSource.XBOX -> unbroken >= if (video.asAsked) XBOX_MS else XBOX_OWN_SIZE_MS
        }
        // A bad network never has a long run: the game goes on behind the tunnel, so it opens on a picture that is fresh
        val longest = if (video.source == LaunchSource.XBOX) XBOX_LONGEST_MS else LONGEST_MS
        val late = since >= longest && pictures > 0 && nowMs - lastMs <= FRESH_MS || since >= LAST_MS ||
            // A restart happens with the next picture, and a desktop where nothing moves sends none: the picture that stands is what there is
            video.source == LaunchSource.PC && since >= longest && restartFromMs >= 0 && nowMs - restartFromMs >= RESTART_MS
        return when {
            runs || late -> State.RUNNING
            steady && video.source != LaunchSource.XBOX -> State.STEADY
            else -> State.WAITING
        }
    }

    private fun took(video: LaunchVideo) {
        starts = video.starts
        width = video.width
        height = video.height
    }

    companion object {
        /** Pictures in a row that show a stream runs. */
        const val IN_A_ROW = 3

        /** A desktop where nothing moves sends one picture and is quiet. */
        const val STILL_MS = 100L

        /** Longer without a picture is a gap; three pictures at 30 a second and some jitter fit in. */
        const val GAP_MS = 120L

        /** The host's HDR mode comes within half a second after the first picture, if it comes. */
        const val HDR_MS = 500L

        /** A restart that really happens is over by then. */
        const val RESTART_MS = 500L

        /** An XBOX sends up to four pictures, then none for three seconds. */
        const val XBOX_MS = 250L

        /** In another size than the one asked for it may still change; after this long it has kept its own. */
        const val XBOX_OWN_SIZE_MS = 1000L

        /** After the first picture: from here on any fresh picture opens the tunnel. */
        const val LONGEST_MS = 1500L
        const val XBOX_LONGEST_MS = 4000L
        const val FRESH_MS = 100L

        /** Whatever happens, no tunnel over a stream that had a picture. */
        const val LAST_MS = 10_000L
    }
}
