// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.shell.trailer.TrailerAudioSink
import com.limelight.shell.trailer.TrailerEngine
import com.limelight.shell.trailer.TrailerInfo
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.jetbrains.skia.Bitmap

/**
 * `--trailer-smoke URL [SECONDS]`: plays [url] (a Steam trailer, an HLS master playlist as Steam lists it) through the shell's own
 * trailer player (TrailerEngine: the HLS choice for a Steam Deck screen, the read-ahead, the clock) and the FFmpeg decoder, for
 * [seconds] in real time with a sound sink that counts samples instead of playing them, then seeks to the middle.
 */
internal object TrailerSmoke {
    private class CountingSink : TrailerAudioSink {
        val bytes = AtomicLong()
        override fun write(data: ByteArray, offset: Int, length: Int): Int = length.also { bytes.addAndGet(it.toLong()) }
        override fun queuedFrames() = 0L
        override fun play() = Unit
        override fun pause() = Unit
        override fun flush() = Unit
        override fun close() = Unit
    }

    fun run(url: String, seconds: Double): String {
        check(TrailerNative.load()) { "libdelos-trailer.so did not load" }
        val sink = CountingSink()
        val opened = AtomicReference<TrailerInfo?>()
        val failed = AtomicReference<Throwable?>()
        // The trailer's best variant, as the viewer starts it (TrailerQuality)
        val variants = com.limelight.shell.trailer.TrailerVariants(url)
        val engine = TrailerEngine({ variants.inputs(0) }, NativeTrailerDecoder::open, object : TrailerEngine.Listener {
            override fun onInfo(info: TrailerInfo) = opened.set(info)
            override fun onError(cause: Throwable) = failed.set(cause)
        }, { _, _ -> sink })
        var pictures = 0
        var lit = 0
        val started = System.nanoTime()
        var firstPictureMs = -1L
        fun frame(): Boolean {
            val image = engine.render() ?: return false
            image.use {
                pictures++
                if (firstPictureMs < 0) firstPictureMs = (System.nanoTime() - started) / 1_000_000
                Bitmap.makeFromImage(it).use { bitmap ->
                    val c = bitmap.getColor(bitmap.width / 2, bitmap.height / 2)
                    if ((c shr 16 and 0xff) + (c shr 8 and 0xff) + (c and 0xff) > 30) lit++
                }
            }
            return true
        }
        val limitUs = (seconds * 1_000_000).toLong()
        val deadline = started + (seconds * 3 + 30).toLong() * 1_000_000_000L
        try {
            engine.playWhenReady = true
            engine.prepare()
            while (engine.positionUs() < limitUs && engine.state != TrailerEngine.State.ENDED) {
                failed.get()?.let { throw IllegalStateException("trailer failed: ${it.message}", it) }
                check(System.nanoTime() < deadline) { "timed out in ${engine.state} at ${engine.positionUs() / 1e6}s" }
                frame()
                Thread.sleep(4)
            }
            val played = pictures
            val playedUs = engine.positionUs()
            val samples = sink.bytes.get() / (2 * (opened.get()?.audioChannels ?: 2))
            val middle = engine.durationUs / 2
            engine.seekTo(middle)
            val seekStarted = System.nanoTime()
            while (!frame()) {
                failed.get()?.let { throw IllegalStateException("trailer failed after the seek: ${it.message}", it) }
                check(System.nanoTime() - seekStarted < 30_000_000_000L) { "no picture after the seek" }
                Thread.sleep(4)
            }
            val seekMs = (System.nanoTime() - seekStarted) / 1_000_000
            val info = checkNotNull(opened.get())
            check(played > 0 && lit > 0 && (info.audioRate == 0 || samples > 0)) { "no pictures or no sound decoded" }
            return "${info.width}x${info.height} ${info.durationUs / 1_000_000.0}s, ${info.audioRate} Hz/${info.audioChannels} ch: " +
                "first picture after ${firstPictureMs} ms, $played pictures ($lit lit) and $samples sample frames in " +
                "${playedUs / 1e6}s of play; seek to ${middle / 1e6}s showed a picture after $seekMs ms"
        } finally {
            engine.release()
        }
    }
}
