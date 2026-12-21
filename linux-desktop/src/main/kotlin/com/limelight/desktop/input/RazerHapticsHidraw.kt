// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.binding.input.razer.RazerHaptics
import com.limelight.binding.input.razer.RazerHapticsStream
import com.limelight.diag.DiagLog
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * The rumble of a wired Razer Kishi V3 Pro / V3 Pro XL in a DELOS for Linux stream, ported from Android's RazerHapticsOutput
 * (docs/RUMBLE.md, "Razer Kishi haptics"). SDL drives the gamepad, which has no rumble; the motors sit on the pad's own haptics
 * interface, which the kernel's usbhid exposes as a hidraw node. The frames and the device rules are the shared
 * [RazerHaptics] and [RazerHapticsStream]; this class finds the node, writes the 64-byte reports to it, runs the 30 ms clock
 * and reads the pad's echo.
 *
 * The node belongs to root unless the package's udev rule (70-delos-razer-kishi.rules: uaccess for 1532:0724/0728/0729) gives
 * the logged-in user access; without it the pad keeps SDL's (silent) rumble and the log says why, once.
 *
 * Opened on the first rumble for a Kishi; an unplugged pad (also its own sleep) fails the next write and is looked for again,
 * at most every [RETRY_MS]. [close] ends the stream: the silent frame if the pad is rumbling, then the node is closed. The
 * interface haptics keep an instance of their own for the app's lifetime (LinuxCuePads, [playOnce]).
 */
internal class RazerHapticsHidraw(
    private val onDead: () -> Unit,
    private val sysfs: File = File("/sys/class/hidraw"),
    private val dev: File = File("/dev"),
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    /** A hidraw node of a Kishi's haptics interface. */
    internal data class Node(val path: File, val productId: Int)

    private val lock = Any()
    private var opened: Opened? = null
    private var lookedAt = Long.MIN_VALUE
    private var refusedLogged = false
    private var closed = false

    /**
     * The rumble for a pad with the USB ids [padIds] (vendor shl 16 or product, [SdlController.padIds]), unsigned 16-bit after the
     * rumble feel and strength: low on the heavy channel, high on the light one. False when none of them is a Kishi or its haptics
     * cannot be opened, so the caller uses SDL's rumble.
     */
    fun rumble(padIds: IntArray, low: Int, high: Int): Boolean {
        if (padIds.none { RazerHaptics.isKishi(it ushr 16, it and 0xFFFF) }) return false
        return levels(RazerHaptics.amplitude(low.toShort()), RazerHaptics.amplitude(high.toShort()))
    }

    /** Plays [left] and [right] (0-255) on a connected Kishi from now on; false when none can be opened. */
    fun levels(left: Int, right: Int): Boolean {
        synchronized(lock) {
            if (closed) return false
            val output = opened ?: open() ?: return false
            output.stream.setLevels(left, right)
            return !output.failed || run { release("write failed (unplugged?)"); false }
        }
    }

    /** Plays one interface click's frames ([RazerHapticsStream.playOnce]) on a connected Kishi; false when none can be opened. */
    fun playOnce(frames: Array<ByteArray>): Boolean {
        synchronized(lock) {
            if (closed) return false
            val output = opened ?: open() ?: return false
            output.stream.playOnce(frames)
            return !output.failed || run { release("write failed (unplugged?)"); false }
        }
    }

    /**
     * One unit of DualSense haptics PCM (the first [bytes] of [pcm], signed 16-bit little-endian stereo at [sampleRate]: a console's
     * 6 kHz, a PC's 48 kHz) for a pad with the USB ids [padIds], played as Sensa HD frames ([RazerHapticsStream.playWaveform]) at
     * the controller rumble [strength] (0-100 %) when it is a Kishi V3 Pro or V3 Pro XL whose haptics node is open. False otherwise, so the
     * caller plays the levels instead. [pcm] may be reused once this returns.
     */
    fun waveform(padIds: IntArray, pcm: ByteArray, bytes: Int, sampleRate: Int, strength: Int): Boolean {
        if (padIds.none { RazerHaptics.hasSensa(it ushr 16, it and 0xFFFF) }) return false
        synchronized(lock) {
            if (closed) return false
            val output = opened ?: open() ?: return false
            if (!RazerHaptics.hasSensa(RazerHaptics.VENDOR_ID, output.node.productId)) return false
            output.stream.playWaveform(pcm.copyOf(bytes), sampleRate, strength)
            return !output.failed || run { release("write failed (unplugged?)"); false }
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            release("stream ended")
        }
    }

    // Caller holds lock
    private fun open(): Opened? {
        val now = clock()
        if (lookedAt != Long.MIN_VALUE && now - lookedAt < RETRY_MS) return null
        lookedAt = now
        val node = nodes(sysfs, dev).firstOrNull() ?: return null
        return try {
            Opened(node).also {
                opened = it
                DiagLog.i(TAG, "Razer haptics: ${node.path} (1532:${"%04x".format(node.productId)}) open") // l10n-ignore
            }
        } catch (e: IOException) {
            if (!refusedLogged) {
                refusedLogged = true
                DiagLog.w(TAG, "Razer haptics: cannot open ${node.path} (${e.message}); install DELOS's udev rule " + // l10n-ignore
                    "70-delos-razer-kishi.rules for the controller to vibrate") // l10n-ignore
            }
            null
        }
    }

    // Caller holds lock
    private fun release(reason: String) {
        val current = opened ?: return
        opened = null
        current.close()
        DiagLog.i(TAG, "Razer haptics: ${current.node.path} released ($reason)") // l10n-ignore
    }

    private inner class Opened(val node: Node) : RazerHapticsStream.Transport {
        private val writer = FileChannel.open(node.path.toPath(), StandardOpenOption.WRITE)
        private val reader = try {
            FileChannel.open(node.path.toPath(), StandardOpenOption.READ)
        } catch (e: IOException) {
            writer.close()
            throw e
        }
        val stream = RazerHapticsStream(this)
        @Volatile var failed = false
        private var ticks: ScheduledFuture<*>? = null
        private val echoThread = Thread({
            val buffer = ByteBuffer.allocate(RazerHaptics.REPORT_SIZE)
            try {
                while (true) {
                    buffer.clear()
                    val length = reader.read(buffer)
                    if (length < 0) break
                    if (RazerHaptics.isEcho(buffer.array(), length)) stream.echo()
                }
            } catch (_: IOException) {
                // Closed (the channel's close wakes the blocked read) or unplugged
            }
        }, "DELOS Razer haptics echo").apply { isDaemon = true; start() }

        override fun send(report: ByteArray): Boolean = try {
            writer.write(ByteBuffer.wrap(report)) == report.size
        } catch (e: IOException) {
            failed = true
            false
        }

        override fun startTicks() {
            ticks = TICKS.scheduleAtFixedRate({
                synchronized(lock) {
                    if (opened !== this) return@synchronized
                    stream.tick()
                    if (failed) release("write failed (unplugged?)")
                }
            }, RazerHaptics.FRAME_MS.toLong(), RazerHaptics.FRAME_MS.toLong(), TimeUnit.MILLISECONDS)
        }

        override fun stopTicks() {
            ticks?.cancel(false)
            ticks = null
        }

        override fun silent() {
            DiagLog.w(TAG, "Razer haptics: ${node.path} stopped answering frames; the frames go on") // l10n-ignore
        }

        override fun answering(unanswered: Int) {
            DiagLog.i(TAG, "Razer haptics: ${node.path} answers again after $unanswered frames") // l10n-ignore
        }

        override fun dead() {
            DiagLog.w(TAG, "Razer haptics: ${node.path} silent through ${RazerHaptics.DEAD_AFTER_UNANSWERED} frames; it may need to be replugged") // l10n-ignore
            onDead()
        }

        fun close() {
            if (!failed) stream.close() else stopTicks()
            runCatching { writer.close() }
            runCatching { reader.close() }
            echoThread.join(200)
        }
    }

    internal companion object {
        private const val TAG = "Input"
        /** How often a missing or refused Kishi is looked for again while the PC sends rumble for it. */
        const val RETRY_MS = 2_000L

        private val TICKS = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "DELOS Razer haptics").apply { isDaemon = true }
        }

        /**
         * The hidraw nodes of Kishi haptics interfaces under [sysfs] (/sys/class/hidraw): a Razer Kishi id in the device's uevent and
         * the haptics usage page 0x0E as the report descriptor's first usage page (else the interface number Razer uses).
         */
        fun nodes(sysfs: File, dev: File): List<Node> = sysfs.listFiles().orEmpty().sortedBy { it.name }.mapNotNull { entry ->
            val device = File(entry, "device")
            val id = runCatching { File(device, "uevent").readLines() }.getOrNull().orEmpty()
                .firstOrNull { it.startsWith("HID_ID=") }?.removePrefix("HID_ID=")?.split(':') ?: return@mapNotNull null
            if (id.size != 3) return@mapNotNull null
            val vendor = id[1].toIntOrNull(16) ?: return@mapNotNull null
            val product = id[2].toIntOrNull(16) ?: return@mapNotNull null
            if (!RazerHaptics.isKishi(vendor, product)) return@mapNotNull null
            val descriptor = runCatching { File(device, "report_descriptor").readBytes() }.getOrNull()
            val usbInterface = runCatching { device.canonicalFile.parentFile.name.substringAfterLast('.').toInt() }.getOrNull()
            val haptics = descriptor?.let { firstUsagePage(it) == RazerHaptics.USAGE_PAGE }
                ?: (usbInterface == RazerHaptics.hapticsInterface(product))
            if (haptics) Node(File(dev, entry.name), product) else null
        }

        /** Whether a Kishi V3 Pro or V3 Pro XL's haptics node is under [sysfs]: its Sensa HD frames play a console's DualSense haptics. */
        fun sensaConnected(sysfs: File = File("/sys/class/hidraw"), dev: File = File("/dev")): Boolean =
            nodes(sysfs, dev).any { RazerHaptics.hasSensa(RazerHaptics.VENDOR_ID, it.productId) }

        /** Whether a Kishi's haptics node under [sysfs] can be written by this user (the udev rule is installed). */
        fun writable(sysfs: File = File("/sys/class/hidraw"), dev: File = File("/dev")): Boolean = nodes(sysfs, dev).any { it.path.canWrite() }

        /** The first Usage Page item of a HID report descriptor, or null. */
        fun firstUsagePage(descriptor: ByteArray): Int? {
            var i = 0
            while (i < descriptor.size) {
                val prefix = descriptor[i].toInt() and 0xFF
                if (prefix == 0xFE) return null // long items do not occur before the first usage page
                val size = when (prefix and 0x03) { 3 -> 4; else -> prefix and 0x03 }
                if (prefix and 0xFC == 0x04) {
                    var value = 0
                    for (b in 0 until size) value = value or ((descriptor.getOrElse(i + 1 + b) { 0 }.toInt() and 0xFF) shl (8 * b))
                    return value
                }
                i += 1 + size
            }
            return null
        }
    }
}
