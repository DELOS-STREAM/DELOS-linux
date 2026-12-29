package com.limelight.xbox

import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.jni.MoonBridge

/**
 * The pictures of a stream into the decoder [renderer], which is set up from the first keyframe's own size: the answer of the console names
 * another profile, level and size than it sends. A keyframe of another size changes the decoder before it. Called from one thread.
 */
internal class XboxVideo(private val renderer: VideoDecoderRenderer, private val framesPerSecond: () -> Int, private val log: XboxLog,
                         /** The decoder refused to start with a picture of this size: the most pixels one may have from now on, or null when the stream cannot go on. */
                         private val refused: (width: Int, height: Int) -> Long? = { _, _ -> null },
                         /** The size and rate asked of the console now, null for its own choice. */
                         private val wanted: () -> XboxWantedPicture? = { null },
                         private val started: (width: Int, height: Int) -> Unit) {
    private var width = 0
    private var height = 0

    /**
     * The most pixels of a picture that this device's decoder is to get. The console starts with the size it likes and changes to the one
     * asked for within seconds, so a keyframe of a larger picture is let go until one that fits comes.
     */
    @Volatile var most = Long.MAX_VALUE
    /** When the first picture that was too large came; 0: none did since the last that fitted. */
    private var tooLargeSinceUs = 0L

    /** Whether the renderer was set up, so that it has to be stopped and cleaned up. */
    @Volatile var running = false
        private set

    /** How many pictures came to the decoder, and whether one is still being taken by it; the pictures' thread writes, any reads. */
    @Volatile var given = 0
        private set
    @Volatile var busy = false
        private set

    /** False when the decoder needs a keyframe. Throws [XboxException] when it cannot be set up. */
    fun picture(frame: XboxVideoFrame): Boolean {
        given++
        busy = true
        try { return decode(frame) } finally { busy = false }
    }

    private fun decode(frame: XboxVideoFrame): Boolean {
        val sps = frame.sps
        val pps = frame.pps
        val type = if (sps != null && pps != null) MoonBridge.FRAME_TYPE_IDR else MoonBridge.FRAME_TYPE_PFRAME
        if (sps != null && !fits(frame)) return false
        if (!running) {
            if (sps == null) return false
            log.line("video: ${frame.width} × ${frame.height}, setting up the decoder")
            renderer.setFrameTimesAreNanoTime()
            renderer.followArrivalRate()
            wanted().let { renderer.askedSize(it?.width ?: 0, it?.height ?: 0) }
            if (renderer.setup(MoonBridge.VIDEO_FORMAT_H264, frame.width, frame.height, framesPerSecond()) != 0) {
                most = refused(frame.width, frame.height) ?: throw XboxException(XboxFailure.DECODER, STAGE)
                return false
            }
            renderer.start()
            running = true
            width = frame.width
            height = frame.height
            started(width, height)
        } else if (sps != null && (frame.width != width || frame.height != height)) {
            val from = System.nanoTime()
            width = frame.width
            height = frame.height
            renderer.changeSize(width, height)
            log.line("video: now $width × $height, the decoder changed in ${(System.nanoTime() - from) / 1_000_000} ms")
        }
        fun submit(data: ByteArray, size: Int, kind: Int) = renderer.submitDecodeUnit(data, size, kind, frame.number, type, 0.toChar(), frame.firstUs,
            frame.completeUs) != MoonBridge.DR_NEED_IDR
        if (sps != null && pps != null && !(submit(sps, sps.size, MoonBridge.BUFFER_TYPE_SPS) && submit(pps, pps.size, MoonBridge.BUFFER_TYPE_PPS))) return false
        return submit(frame.data, frame.size, MoonBridge.BUFFER_TYPE_PICDATA)
    }

    private fun fits(frame: XboxVideoFrame): Boolean {
        if (frame.width.toLong() * frame.height <= most) {
            tooLargeSinceUs = 0
            return true
        }
        if (tooLargeSinceUs == 0L) {
            tooLargeSinceUs = frame.completeUs
            log.line("video: ${frame.width} × ${frame.height} is too large for this decoder, waiting for a smaller picture")
        } else if (frame.completeUs - tooLargeSinceUs > SMALLER_LIMIT_US) throw XboxException(XboxFailure.DECODER, STAGE, code = "no_smaller_picture")
        return false
    }

    /** Lets go of a [picture] that waits for the decoder: whoever ends the stream waits for it. */
    fun giveUp() { if (running) renderer.prepareForStop() }

    /** Once no [picture] comes any more. */
    fun close() {
        synchronized(this) {
            if (!running) return
            running = false
        }
        renderer.stop()
        renderer.cleanup()
    }

    companion object {
        /** How long the console may keep sending a picture that is too large. */
        const val SMALLER_LIMIT_US = 10_000_000L
        /** The stage of the stream loader and of the failure text; "video" in it blames the decoder. */
        const val STAGE = "video stream"
    }
}
