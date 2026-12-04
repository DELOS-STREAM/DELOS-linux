// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.shell.trailer.TrailerDecoders
import com.limelight.shell.trailer.TrailerInfo
import com.limelight.shell.trailer.TrailerPacket
import com.limelight.shell.trailer.TrailerSource
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * JNI of libdelos-trailer.so (src/native/trailer_decoder.cpp): Steam trailers demuxed and decoded by the system FFmpeg. A library of
 * its own, so a system without libavformat loses the trailers (they keep their thumbnails) and nothing else.
 */
internal object TrailerNative {
    @Volatile private var loaded: Boolean? = null

    /** Loads the library once: the build tree's (delos.trailer.library, linux-desktop/build/native) or the one bundled in the JAR. */
    @Synchronized
    fun load(): Boolean {
        loaded?.let { return it }
        val local = listOfNotNull(
            System.getProperty("delos.trailer.library")?.let(Path::of),
            Path.of("build/native/libdelos-trailer.so"),
            Path.of("linux-desktop/build/native/libdelos-trailer.so"),
        ).firstOrNull(Files::isRegularFile)
        val result = try {
            val library = local ?: NativeLibraryBundle.extract("libdelos-trailer.so")
            if (library != null) System.load(library.toAbsolutePath().toString()) else System.loadLibrary("delos-trailer")
            true
        } catch (failure: UnsatisfiedLinkError) {
            System.err.println("[DELOS trailers] FFmpeg trailer decoder unavailable, trailers keep their thumbnails: ${failure.message}")
            false
        } catch (failure: Exception) {
            System.err.println("[DELOS trailers] FFmpeg trailer decoder unavailable, trailers keep their thumbnails: ${failure.message}")
            false
        }
        loaded = result
        return result
    }

    /** Registers the FFmpeg decoder with the shell's trailer player ([TrailerDecoders]) when the library loads. */
    fun register() {
        if (load()) TrailerDecoders.open = NativeTrailerDecoder::open
    }

    @JvmStatic external fun open(urls: Array<String>): Long
    @JvmStatic external fun info(handle: Long, out: DoubleArray)
    @JvmStatic external fun read(handle: Long, out: LongArray): Boolean
    @JvmStatic external fun seek(handle: Long, us: Long)
    @JvmStatic external fun abort(handle: Long)
    @JvmStatic external fun sendVideo(handle: Long, packet: Long)
    @JvmStatic external fun receiveVideo(handle: Long): Long
    @JvmStatic external fun copyVideo(handle: Long, address: Long, rowBytes: Int): Boolean
    @JvmStatic external fun flushVideo(handle: Long)
    @JvmStatic external fun sendAudio(handle: Long, packet: Long)
    @JvmStatic external fun receiveAudio(handle: Long): Long
    @JvmStatic external fun copyAudio(handle: Long, target: ByteArray): Int
    @JvmStatic external fun flushAudio(handle: Long)
    @JvmStatic external fun free(packet: Long)
    @JvmStatic external fun close(handle: Long)
}

/** One trailer opened by FFmpeg, the shell's [TrailerSource] on DELOS for Linux; each part is called from its own thread. */
internal class NativeTrailerDecoder private constructor(private val handle: Long) : TrailerSource {
    private val readOut = LongArray(3)
    @Volatile private var closed = false

    override val info: TrailerInfo = DoubleArray(6).let { out ->
        TrailerNative.info(handle, out)
        TrailerInfo(out[0].toInt(), out[1].toInt(), out[2].toFloat(), out[3].toLong(), out[4].toInt(), out[5].toInt())
    }

    override fun read(packet: TrailerPacket): Boolean {
        if (!TrailerNative.read(handle, readOut)) return false
        packet.handle = readOut[0]
        packet.video = readOut[1] == 1L
        packet.ptsUs = readOut[2]
        return true
    }

    override fun seek(us: Long) = TrailerNative.seek(handle, us)
    override fun abort() = TrailerNative.abort(handle)
    override fun sendVideo(handle: Long) = TrailerNative.sendVideo(this.handle, handle)
    override fun receiveVideo(): Long = TrailerNative.receiveVideo(handle)

    override fun copyVideo(address: Long, rowBytes: Int) {
        if (!TrailerNative.copyVideo(handle, address, rowBytes)) throw IOException("The trailer picture could not be converted")
    }

    override fun flushVideo() = TrailerNative.flushVideo(handle)
    override fun sendAudio(handle: Long) = TrailerNative.sendAudio(this.handle, handle)
    override fun receiveAudio(): Long = TrailerNative.receiveAudio(handle)
    override fun copyAudio(target: ByteArray): Int = TrailerNative.copyAudio(handle, target)
    override fun flushAudio() = TrailerNative.flushAudio(handle)
    override fun free(handle: Long) = TrailerNative.free(handle)

    override fun close() {
        if (closed) return
        closed = true
        TrailerNative.close(handle)
    }

    companion object {
        /** Opens [urls] (a file or media playlist, or a video and a sound playlist) or throws FFmpeg's reason as an IOException. */
        fun open(urls: List<String>): TrailerSource = NativeTrailerDecoder(TrailerNative.open(urls.toTypedArray()))
    }
}
