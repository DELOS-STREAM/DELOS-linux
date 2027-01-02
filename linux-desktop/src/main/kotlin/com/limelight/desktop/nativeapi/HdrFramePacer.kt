// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/**
 * The HDR stream window's frame pacing (DELOS-STREAM/DELOS-linux#7): the stream's shared pacing ([StreamPacing], [PacedDraws]) for
 * the HDR presenter's frames, so an HDR stream paces with the same Frame pacing modes and Phase lock as an SDR stream in the DELOS
 * window. The stream bridge hands each decoded frame to the presenter in a slot this pacer chose ([chooseSlot]) and then queues it
 * here ([published]), on the decoder's thread; the presenter's own thread asks at each draw which slot to show, tells when the draw
 * is over and learns when to draw again ([pace], hdr_presenter_api.h's DelosHdrPacing). DELOS Tide adds its draws as in the DELOS
 * window (WindowFramePacer): one for each generated step at the time the DELOS output ([stage]) plans it, without waiting for a
 * decoded frame first. [close] after the presenter stopped.
 */
class HdrFramePacer internal constructor(mode: WindowPacingMode, val refreshHz: Int, fps: Int) {
    internal class Picture(val slot: Int, val id: Long)

    private val pacing = StreamPacing<Picture> { it.id }
    private val draws = PacedDraws(pacing)
    // The decoder's thread alone
    private var sequence = 0L
    private val completedFrames = com.limelight.binding.video.FrameCompletionTimes()
    fun completeNanos(id: Long): Long = completedFrames.get(id)
    private var nextSlot = 0
    // The presenter's thread alone: the picture of the draw in progress
    private var drawing: Picture? = null
    @Volatile private var vblanks = false

    /** The stream's DELOS output in this window (HdrDelosOutput), whose generated steps this pacing draws; null while none runs. */
    @Volatile internal var stage: com.limelight.binding.video.LinuxDelosOutput? = null

    init {
        pacing.configure(mode, refreshHz, fps, SLOTS)
        draws.clock(refreshHz)
    }

    /** A console's real frame rate, once its video runs ([StreamPacing.arrivalFps]). */
    internal fun followArrival(fps: () -> Int?) { pacing.arrivalFps = fps }

    /** The mode it runs with, for the log. */
    val description = "$mode at $refreshHz Hz"

    /** The decoder's thread: the slot the next frame goes into, -1 when a paced mode still holds every slot (the frame is dropped). */
    @Suppress("unused") // hdr_presenter_bridge: the stream bridge's HDR path (moonlight_core_bridge.cpp)
    fun chooseSlot(): Int {
        val slot = pacing.writableSlot(0, SLOTS, nextSlot)
        if (slot >= 0) nextSlot = (slot + 1) % SLOTS
        return slot
    }

    /** The decoder's thread: the frame with [ptsUs] is in [slot]; false when a paced mode's queue is full (it is dropped). */
    fun published(slot: Int, ptsUs: Long, completeNs: Long = 0L): Boolean {
        val id = ++sequence
        completedFrames.remember(id, completeNs)
        return pacing.publish(Picture(slot, id), slot, System.nanoTime(), ptsUs)
    }

    /** The presenter's thread (DelosHdrPace): see hdr_presenter_api.h. */
    @Suppress("unused") // hdr_presenter_bridge.cpp
    fun pace(op: Int): Long = when (op) {
        PACE_BEGIN -> {
            if (!vblanks) {
                vblanks = true
                draws.readVBlanks(DisplayVBlank.start(refreshHz))
            }
            val stepDue = stage?.stepDue(System.nanoTime()) == true
            draws.beforeDraw(stepDue)
            draws.picture().also { drawing = it }?.let { (it.id shl 8) or it.slot.toLong() } ?: if (stepDue) STEP_DUE else -1L
        }
        PACE_DRAWN, PACE_UNDRAWN -> {
            if (op == PACE_DRAWN) drawing?.let { pacing.drawn(it) }
            drawing = null
            // DELOS Tide: the window draws once more for each generated step, just after the refresh before the step's own
            val queued = draws.drawn()
            val step = stage?.nextDrawNanos()?.takeIf { it > 0L }
            if (queued != null && step != null) minOf(queued, step) else queued ?: step ?: 0L
        }
        PACE_REVEALED -> {
            pacing.clear(forgetNewest = true)
            0L
        }
        else -> -1L
    }

    /** After the presenter stopped: the display's vblanks are no longer read. */
    fun close() = draws.stop()

    /** The refresh a frame the presenter submitted at [submitted] (System.nanoTime) shows in: MAILBOX takes it at the next one. */
    fun presentAfter(submitted: Long): Long = draws.presentAfter(submitted)

    companion object {
        /** hdr_presenter_api.h's DELOS_HDR_FRAME_SLOTS. */
        const val SLOTS = 4
        private const val PACE_BEGIN = 0
        private const val PACE_DRAWN = 1
        private const val PACE_UNDRAWN = 2
        private const val PACE_REVEALED = 3
        /** DELOS_HDR_PACE_BEGIN's answer for no new picture but a generated step that is due. */
        private const val STEP_DUE = -2L
    }
}
