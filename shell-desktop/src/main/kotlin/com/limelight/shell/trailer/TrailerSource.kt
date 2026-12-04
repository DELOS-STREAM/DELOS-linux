package com.limelight.shell.trailer

/**
 * What a host's decoder found in an opened trailer: the picture's size in pixels and the width over the height of one pixel
 * ([pixelAspect]), the length (0: unknown) and the sound's rate and channels (0 and 0: the trailer has no sound).
 */
class TrailerInfo(
    val width: Int,
    val height: Int,
    val pixelAspect: Float,
    val durationUs: Long,
    val audioRate: Int,
    val audioChannels: Int,
)

/** One packet [TrailerSource.read] took from an input: the host's [handle] to it, whether it is [video] (else sound), its time. */
class TrailerPacket {
    var handle = 0L
    var video = false
    var ptsUs = 0L
}

/**
 * One Steam trailer opened by the host's demuxer and decoders (DELOS for Linux: the system FFmpeg, see linux-desktop's
 * NativeTrailerDecoder). The shell drives it from three threads of its own ([TrailerEngine]): the demuxer thread calls [read],
 * [seek] and [free] for packets it drops; the video thread [sendVideo], [receiveVideo], [copyVideo] and [flushVideo]; the sound
 * thread the audio twins. [abort] may come from any thread; [close] comes last, once no thread uses the source any more.
 */
interface TrailerSource {
    val info: TrailerInfo

    /** Reads the next packet of whichever input is behind into [packet]; false at the end of every input. Blocks on the network. */
    fun read(packet: TrailerPacket): Boolean

    /** Positions every input at the last key frame at or before [us]. */
    fun seek(us: Long)

    /** Makes a blocked [read] return (and every later one fail): the player is being released. */
    fun abort()

    /** Hands a video packet to the decoder, which owns it from then on; 0: the input ended, the decoder gives out what it holds. */
    fun sendVideo(handle: Long)

    /** The time of the next decoded picture, or [NEED_INPUT] / [END]. */
    fun receiveVideo(): Long

    /** Writes the picture [receiveVideo] gave as BGRA pixels, [TrailerInfo.width] by [TrailerInfo.height], to [address]. */
    fun copyVideo(address: Long, rowBytes: Int)

    /** Drops what the video decoder holds (a seek). */
    fun flushVideo()

    fun sendAudio(handle: Long)

    /** The time of the next decoded block of sound, or [NEED_INPUT] / [END]. */
    fun receiveAudio(): Long

    /** Copies the block [receiveAudio] gave into [target] as interleaved 16-bit little-endian samples; returns its length in bytes. */
    fun copyAudio(target: ByteArray): Int

    fun flushAudio()

    /** Frees a packet [read] gave that is never sent (a seek, the release). */
    fun free(handle: Long)

    fun close()

    companion object {
        /** [receiveVideo], [receiveAudio]: the decoder needs another packet. */
        const val NEED_INPUT = Long.MIN_VALUE

        /** [receiveVideo], [receiveAudio]: the decoder gave out everything after the end of its input. */
        const val END = Long.MIN_VALUE + 1

        /** The largest block [copyAudio] writes. */
        const val MAX_AUDIO_BYTES = 64 * 1024
    }
}

/**
 * The trailer decoder of the desktop host. DELOS for Linux registers its FFmpeg decoder at start; without one (the shell on
 * macOS, a Linux system without FFmpeg) a trailer keeps its thumbnail and the controls change nothing.
 */
object TrailerDecoders {
    /** Opens the inputs (one progressive file or HLS media playlist, or a video and a sound playlist) or throws why it cannot. */
    @Volatile
    var open: ((List<String>) -> TrailerSource)? = null
}
