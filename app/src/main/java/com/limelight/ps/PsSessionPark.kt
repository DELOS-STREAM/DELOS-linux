package com.limelight.ps

import com.limelight.shell.platform.SystemClock
import kotlin.concurrent.thread

/** What the stream activity needs to set up its decoder and audio again for a session it did not open itself. */
internal class PsStreamInfo(val width: Int, val height: Int, val videoHeader: ByteArray, val audioHeader: ByteArray?)

/**
 * A PlayStation session kept alive while the stream activity is in the background (#121): the Takion stream keeps its heartbeats,
 * acks and controller state, the ctrl connection answers its heartbeats, and pictures and sound are dropped. Coming back to DELOS
 * opens the stream again by itself, once per park ([offerResume], ShellActivity.onResume); starting the same
 * console again within [KEEP_MS] takes the session back without waking the console or a new session; after that, when a
 * session for another console starts, or when this device is on another network now (a hotspot left for home Wi-Fi: the
 * session's path is gone, a new one takes the LAN first), the parked one is closed. One session at most.
 */
internal object PsSessionPark {
    private class Parked(val consoleId: String, val stream: PsStream, val ctrl: PsCtrl?, val request: PsStreamRequest, val info: PsStreamInfo,
                         val internet: Boolean, val network: String?, val muted: Boolean, val at: Long) {
        // Whether the shell already returned into this session's stream by itself ([offerResume])
        var offered = false
    }

    /** What [take] gives back: the session, and whether it runs over the internet. */
    class Taken(val stream: PsStream, val ctrl: PsCtrl?, val request: PsStreamRequest, val info: PsStreamInfo, val internet: Boolean)

    private var parked: Parked? = null

    /**
     * Keeps [stream] and [ctrl] for [consoleId]; a session parked before is closed. [network] is this device's address when the
     * session opened (PsRoutes.localAddress), [internet] whether it came over the internet, [muted] whether the player had muted
     * the microphone.
     */
    @Synchronized
    fun park(consoleId: String, stream: PsStream, ctrl: PsCtrl?, request: PsStreamRequest, info: PsStreamInfo, internet: Boolean, network: String?,
             muted: Boolean = false) {
        closeParked()
        stream.listener = object : PsStreamListener {
            override fun onEnded(reason: String) { PsLog.i(TAG, "parked session ended: $reason"); drop(stream) }
        }
        val p = Parked(consoleId, stream, ctrl, request, info, internet, network, muted, SystemClock.uptimeMillis())
        parked = p
        PsLog.i(TAG, "session parked")
        thread(name = "ps-park", isDaemon = true) {
            Thread.sleep(KEEP_MS)
            synchronized(this) { if (parked === p) { PsLog.i(TAG, "parked session closed after ${KEEP_MS / 60_000} min"); closeParked() } }
        }
    }

    /**
     * The parked session of [consoleId], taken out of the park; null when there is none (any other parked session is closed), or
     * when this device is on another [network] than when it opened ([sameNetwork]: it is closed, and a new session starts).
     */
    @Synchronized
    fun take(consoleId: String, network: String?): Taken? {
        val p = parked ?: return null
        parked = null
        if (p.consoleId != consoleId) { close(p); return null }
        if (!sameNetwork(p.network, network)) {
            PsLog.i(TAG, "parked session not taken back: this device is on another network now")
            close(p)
            return null
        }
        PsLog.i(TAG, "parked session taken back after ${(SystemClock.uptimeMillis() - p.at) / 1000} s")
        return Taken(p.stream, p.ctrl, p.request, p.info, p.internet)
    }

    /** Whether the player had muted the microphone of [consoleId]'s parked session: asked before [take], which may give none back. */
    @Synchronized
    fun muted(consoleId: String): Boolean = parked?.let { it.consoleId == consoleId && it.muted } == true

    /** Whether a session opened at the address [parked] still has its path at [now]: the same address, and one at all. */
    fun sameNetwork(parked: String?, now: String?): Boolean = parked != null && parked == now

    /** The console whose parked session still answers (packets within [quietLimitMs]); null otherwise. */
    @Synchronized
    fun waiting(quietLimitMs: Long): String? = parked?.takeIf { it.stream.alive && it.stream.quietMs <= quietLimitMs }?.consoleId

    /**
     * The console the shell returns into by itself: the one [waiting], once per park, and only while the screen is on
     * ([interactive]) and unlocked ([locked]: the keyguard shows). With the screen off the stream activity the shell starts stops at
     * once without a surface and the shell resumes again: it opened and closed the stream every 0.4 s for as long as the screen
     * stayed off (Odin, 2026-12-14, 500 launches in 210 s). A return that ends without a surface is not tried again; starting the
     * console takes the session back as usual.
     */
    @Synchronized
    fun offerResume(quietLimitMs: Long, interactive: Boolean, locked: Boolean): String? {
        if (!interactive || locked) return null
        val p = parked ?: return null
        if (p.offered || waiting(quietLimitMs) == null) return null
        p.offered = true
        return p.consoleId
    }

    @Synchronized
    private fun drop(stream: PsStream) { if (parked?.stream === stream) closeParked() }

    /** Closes the parked session, if any (another stream starts). */
    @Synchronized
    fun closeAny() { if (parked != null) { PsLog.i(TAG, "parked session closed: another stream starts"); closeParked() } }

    private fun closeParked() { parked?.let(::close); parked = null }

    private fun close(p: Parked) {
        runCatching { p.stream.close() }
        runCatching { p.ctrl?.close() }
    }

    private const val TAG = "PsSessionPark"
    private const val KEEP_MS = 5 * 60_000L
}
