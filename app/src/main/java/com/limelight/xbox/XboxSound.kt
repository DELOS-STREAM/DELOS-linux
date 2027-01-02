package com.limelight.xbox

import com.limelight.console.ConsoleAudio
import com.limelight.console.ConsoleAudioDecoder
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.ps.PsOpus
import com.limelight.ps.PsPrefs
import com.limelight.shell.platform.SharedPreferences
import kotlin.concurrent.thread

/**
 * The stream's Opus packets into [renderer] through the consoles' jitter buffer. The first packet says how long a frame is; the output is
 * set up on a thread of its own, because the packets come on the network's.
 */
internal class XboxSound(private val renderer: AudioRenderer, private val settings: SharedPreferences, private val log: XboxLog, private val internet: Boolean = false,
                         private val now: () -> Long = { System.nanoTime() / 1_000_000 }, private val decoder: () -> ConsoleAudioDecoder = { PsOpus(RATE, CHANNELS) }) : AutoCloseable {
    private var asked = false
    // An output that cannot be set up now (another app holds it, a device just changed) is tried again
    private var tries = 0
    private var againAt = 0L
    private var closed = false
    // The log names the first packet that tells no length; the next one may
    private var unreadable = false
    private var audio: ConsoleAudio? = null

    fun offer(packet: ByteArray, sequence: Int) {
        val ready = synchronized(this) {
            if (!asked && !closed && now() >= againAt) {
                val samples = samples(packet)
                if (samples != null) {
                    asked = true
                    thread(name = "xbox-audio-setup") { open(samples) }
                } else if (!unreadable) {
                    unreadable = true
                    log.line("sound: unreadable packet")
                }
            }
            audio
        }
        ready?.offer(packet, sequence)
    }

    private fun open(samples: Int) {
        val made = runCatching {
            val opus = decoder()
            try {
                ConsoleAudio(renderer, CHANNELS, RATE, samples, XboxPrefs.audioBuffer(settings, samples * 1000 / RATE, internet), settings.getBoolean(PsPrefs.SWAP_CHANNELS, false), log::line, opus)
            } catch (e: Throwable) {
                opus.close()
                throw e
            }
        }.onFailure { log.line("sound: no output (${it.javaClass.simpleName})") }.getOrNull()
        if (made == null) {
            synchronized(this) { againAt = now() + if (++tries < TRIES) AGAIN_MS else LATER_MS; asked = false }
            return
        }
        log.line("sound: frames of ${samples * 1000 / RATE} ms")
        synchronized(this) {
            if (!closed) {
                made.start()
                audio = made
                return
            }
        }
        end(made)
    }

    override fun close() {
        val open = synchronized(this) {
            closed = true
            audio.also { audio = null }
        }
        open?.let(::end)
    }

    private fun end(audio: ConsoleAudio) {
        audio.close()
        renderer.stop()
        renderer.cleanup()
    }

    companion object {
        const val RATE = 48_000
        private const val CHANNELS = 2
        private const val TRIES = 10
        private const val AGAIN_MS = 3_000L
        /** After [TRIES] of them: another app may hold the output for long. */
        private const val LATER_MS = 30_000L

        /** The samples per channel in an Opus [packet] at 48 kHz (RFC 6716, 3.1); null for an empty or impossible one. */
        fun samples(packet: ByteArray): Int? {
            val head = packet.firstOrNull()?.toInt()?.and(0xFF) ?: return null
            val config = head shr 3
            val frame = when {
                config < 12 -> intArrayOf(480, 960, 1920, 2880)[config and 3]
                config < 16 -> intArrayOf(480, 960)[config and 1]
                else -> intArrayOf(120, 240, 480, 960)[config and 3]
            }
            val frames = when (head and 3) {
                0 -> 1
                1, 2 -> 2
                else -> packet.getOrNull(1)?.toInt()?.and(0x3F) ?: return null
            }
            return (frame * frames).takeIf { it in 1..5760 }
        }
    }
}
