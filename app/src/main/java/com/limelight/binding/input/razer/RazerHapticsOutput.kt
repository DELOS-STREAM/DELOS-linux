package com.limelight.binding.input.razer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.binding.input.driver.UsbDriverService
import com.limelight.utils.DelosToast
import com.limelight.utils.RumblePlayback
import com.limelight.utils.ToastKind

/**
 * The rumble of a wired Razer Kishi V3 Pro / V3 Pro XL on Android (docs/RUMBLE.md, "Razer Kishi haptics"). The gamepad stays
 * with Android (xpad, which has no rumble for this pad); this output claims only the haptics interface through [UsbManager]
 * and plays DELOS's rumble on it as Razer's 30 ms frames ([RazerHaptics], [RazerHapticsStream]).
 *
 * One output for the app, used through [Hold]s ([acquire]): a stream, the rumble laboratory and the interface cues
 * (`Feedback`) each hold it while they need it, so they never fight over the one interface. It watches for a Kishi while
 * anything holds it and releases the interface when the last hold closes.
 *
 * - A Kishi plugged in while it is held asks Android's USB permission once per plug-in, after a toast that says why;
 *   a refusal is not asked again until the pad is replugged.
 * - Writes, the 30 ms clock and opening/closing run on one thread for the app's lifetime (so a release and the next
 *   open never race); a reader thread watches the pad's echo.
 * - Unplugging (also the pad's own sleep) releases the interface; plugging it back opens it again. The last hold's close
 *   sends the silent frame if the pad is rumbling and releases the interface, so Android's own HID driver gets it back.
 *
 * Toasts and the USB permission prompt report to the newest hold's context, when that is a
 * [UsbDriverService.UsbDriverStateListener]. A hold's `onChange` runs (on the output's thread) when a Kishi becomes ready
 * or goes away.
 */
class RazerHapticsOutput private constructor(context: Context) {
    private val app: Context = context.applicationContext
    private val usb: UsbManager? = app.getSystemService(Context.USB_SERVICE) as UsbManager?
    private val thread = HandlerThread("RazerHaptics").apply { start() }
    private val handler = Handler(thread.looper)
    private val permissionAction = "${app.packageName}.RAZER_HAPTICS_PERMISSION"
    // Under [lock]
    private val holds = ArrayList<Hold>()
    @Volatile private var watching = false
    // Output thread only
    private var opened: Opened? = null

    /** Whether a Kishi's haptics are open and answering. */
    @Volatile private var ready = false
    /** Whether the open Kishi is a V3 Pro XL, whose Sensa HD actuators play DualSense haptics as their waveform. */
    @Volatile private var sensa = false

    /**
     * One user's hold on the Kishi output. [rumble] and [pulse] play on the pad; [close] gives the hold back (its rumble
     * stops; the output closes with the last hold). Closed, it plays nothing.
     */
    class Hold internal constructor(private val output: RazerHapticsOutput, internal val context: Context, internal val onChange: () -> Unit) : AutoCloseable {
        @Volatile private var closed = false
        /** Whether this hold's last rumble or pulse was not silence, so its close stops it. */
        @Volatile internal var moving = false

        /** Whether a Kishi's haptics are open and answering. */
        val ready: Boolean get() = !closed && output.ready

        /** This hold as a rumble transport for [RumblePlayback] (the rumble feel and strength apply before it). */
        val motors = RumblePlayback.Motors { low, high, _, _ -> rumble(low, high) }

        /**
         * Plays [low] and [high] (unsigned 16-bit, after the rumble feel and strength) on the Kishi: low on the heavy channel,
         * high on the light one. False when no Kishi is open, so the caller can try another output.
         */
        fun rumble(low: Short, high: Short): Boolean {
            if (!ready) return false
            moving = low.toInt() != 0 || high.toInt() != 0
            output.levels(RazerHaptics.amplitude(low), RazerHaptics.amplitude(high))
            return true
        }

        /**
         * Plays a one-time waveform on both channels: [timings] (ms) of [amplitudes] (0-255), then silence. A new pulse
         * replaces one still playing. False when no Kishi is open.
         */
        fun pulse(timings: LongArray, amplitudes: IntArray): Boolean {
            if (!ready) return false
            moving = true
            output.pulse(timings, amplitudes)
            return true
        }

        /** Whether DualSense haptics play here as their waveform ([waveform]): an open Kishi V3 Pro XL. */
        val playsWaveform: Boolean get() = ready && output.sensa

        /**
         * Plays the first [bytes] of [pcm], one unit of DualSense haptics (signed 16-bit little-endian stereo at [sampleRate]: a
         * console's 6 kHz, a PC's 48 kHz), as Sensa HD frames at the controller rumble [strength] (0-100 %). [pcm] may be
         * reused once this returns. False when no Kishi V3 Pro XL is open, so the caller plays the levels instead.
         */
        fun waveform(pcm: ByteArray, bytes: Int, sampleRate: Int, strength: Int): Boolean {
            if (!playsWaveform) return false
            moving = true
            output.waveform(pcm.copyOf(bytes), sampleRate, strength)
            return true
        }

        override fun close() {
            if (closed) return
            closed = true
            output.drop(this)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = deviceOf(intent) ?: return
            if (!RazerHaptics.isKishi(device.vendorId, device.productId)) return
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> handler.post { attach(device) }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    synchronized(asked) { asked.remove(device.deviceName) }
                    handler.post { if (opened?.device?.deviceName == device.deviceName) release("unplugged", false) }
                }
                permissionAction -> {
                    listener()?.onUsbPermissionPromptCompleted()
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    LimeLog.info("Razer haptics: USB permission for ${device.deviceName} ${if (granted) "granted" else "refused"}")
                    if (granted) handler.post { attach(device) }
                }
            }
        }
    }

    /** The newest hold's context (toasts, the permission prompt's listener), else the application. */
    private fun front(): Context = synchronized(lock) { holds.lastOrNull()?.context } ?: app

    private fun listener(): UsbDriverService.UsbDriverStateListener? = front() as? UsbDriverService.UsbDriverStateListener

    private fun hold(context: Context, onChange: () -> Unit): Hold = synchronized(lock) {
        val hold = Hold(this, context, onChange)
        holds += hold
        if (holds.size == 1) watch()
        hold
    }

    private fun drop(hold: Hold) = synchronized(lock) {
        if (!holds.remove(hold)) return
        if (holds.isEmpty()) unwatch() else if (hold.moving) levels(0, 0)
    }

    // Under [lock]: starts watching for a Kishi and opens one that is plugged in
    private fun watch() {
        val manager = usb ?: return
        watching = true
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(permissionAction)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(receiver, filter)
        }
        handler.post {
            manager.deviceList.values.filter { RazerHaptics.isKishi(it.vendorId, it.productId) }.forEach { attach(it) }
        }
    }

    // Under [lock]: stops the rumble (silent frame), releases the interface and stops watching
    private fun unwatch() {
        if (!watching) return
        watching = false
        runCatching { app.unregisterReceiver(receiver) }
        handler.removeCallbacksAndMessages(PULSE)
        handler.post { release("closed", true) }
    }

    private fun levels(left: Int, right: Int) {
        handler.removeCallbacksAndMessages(PULSE)
        handler.post { opened?.stream?.setLevels(left, right) }
    }

    private fun waveform(pcm: ByteArray, sampleRate: Int, strength: Int) {
        handler.post { opened?.stream?.playWaveform(pcm, sampleRate, strength) }
    }

    private fun pulse(timings: LongArray, amplitudes: IntArray) {
        handler.removeCallbacksAndMessages(PULSE)
        val start = SystemClock.uptimeMillis()
        var at = 0L
        for (i in timings.indices) {
            val level = amplitudes.getOrElse(i) { 0 }
            handler.postAtTime({ opened?.stream?.setLevels(level, level) }, PULSE, start + at)
            at += timings[i]
        }
        handler.postAtTime({ opened?.stream?.setLevels(0, 0) }, PULSE, start + at)
    }

    // Output thread: tells every hold that a Kishi became ready or went away
    private fun changed() = synchronized(lock) { holds.toList() }.forEach { it.onChange() }

    // Output thread: open the haptics of [device], asking for the USB permission first when needed.
    private fun attach(device: UsbDevice) {
        val manager = usb ?: return
        if (!watching || opened != null) return
        if (!manager.hasPermission(device)) {
            requestPermission(manager, device)
            return
        }
        val intf = hapticsInterface(device) ?: run {
            LimeLog.warning("Razer haptics: no haptics interface on ${device.deviceName} (${pid(device)})")
            return
        }
        var out: UsbEndpoint? = null
        var input: UsbEndpoint? = null
        for (i in 0 until intf.endpointCount) {
            val endpoint = intf.getEndpoint(i)
            if (endpoint.type != UsbConstants.USB_ENDPOINT_XFER_INT) continue
            if (endpoint.direction == UsbConstants.USB_DIR_OUT) out = endpoint else input = endpoint
        }
        if (out == null) return
        val connection = manager.openDevice(device) ?: run {
            LimeLog.warning("Razer haptics: cannot open ${device.deviceName}")
            return
        }
        // Only the haptics interface: the gamepad interface stays with Android's driver
        if (!connection.claimInterface(intf, true)) {
            LimeLog.warning("Razer haptics: cannot claim interface ${intf.id} of ${device.deviceName}")
            connection.close()
            return
        }
        val opened = Opened(device, connection, intf, out, input)
        this.opened = opened
        opened.startReader()
        sensa = RazerHaptics.hasSensa(device.vendorId, device.productId)
        ready = true
        LimeLog.info("Razer haptics: ${device.productName} (${pid(device)}) interface ${intf.id} open, echo "
                + if (input != null) "watched" else "not available")
        changed()
    }

    private fun requestPermission(manager: UsbManager, device: UsbDevice) {
        synchronized(asked) { if (!asked.add(device.deviceName)) return }
        val front = front()
        DelosToast.show(front, R.string.razer_haptics_permission_toast, DelosToast.LONG, ToastKind.INFO)
        val listener = front as? UsbDriverService.UsbDriverStateListener
        listener?.onUsbPermissionPromptStarting()
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        try {
            // Explicit intent for the unexported receiver (Android 14+); the framework fills in the device and the answer
            val intent = Intent(permissionAction).setPackage(app.packageName)
            manager.requestPermission(device, PendingIntent.getBroadcast(app, REQUEST_CODE, intent, flags))
            LimeLog.info("Razer haptics: asking USB permission for ${device.deviceName}")
        } catch (e: SecurityException) {
            // Knox/MDM policies throw instead of refusing
            listener?.onUsbPermissionPromptCompleted()
            DelosToast.show(front, R.string.error_usb_prohibited, DelosToast.LONG, ToastKind.ERROR)
        }
    }

    // Output thread
    private fun release(reason: String, deviceStillThere: Boolean) {
        val current = opened ?: return
        opened = null
        ready = false
        sensa = false
        current.close(deviceStillThere)
        LimeLog.info("Razer haptics: ${current.device.deviceName} released ($reason)")
        changed()
    }

    private inner class Opened(
        val device: UsbDevice,
        private val connection: UsbDeviceConnection,
        private val intf: UsbInterface,
        private val out: UsbEndpoint,
        private val input: UsbEndpoint?,
    ) : RazerHapticsStream.Transport {
        val stream = RazerHapticsStream(this)
        @Volatile private var reading = true
        private var reader: Thread? = null
        private var ticking = false
        private var nextTick = 0L
        private val tick = object : Runnable {
            override fun run() {
                if (!ticking) return
                stream.tick()
                if (!ticking) return
                val now = SystemClock.uptimeMillis()
                nextTick = if (nextTick + RazerHaptics.FRAME_MS > now) nextTick + RazerHaptics.FRAME_MS else now + RazerHaptics.FRAME_MS
                handler.postAtTime(this, nextTick)
            }
        }

        fun startReader() {
            val endpoint = input ?: return
            reader = Thread({
                val buffer = ByteArray(RazerHaptics.REPORT_SIZE)
                while (reading) {
                    val length = connection.bulkTransfer(endpoint, buffer, buffer.size, READ_TIMEOUT_MS)
                    if (length > 0 && RazerHaptics.isEcho(buffer, length)) stream.echo()
                }
            }, "RazerHapticsEcho").apply { isDaemon = true; start() }
        }

        override fun send(report: ByteArray): Boolean {
            val sent = connection.bulkTransfer(out, report, report.size, WRITE_TIMEOUT_MS) == report.size
            // Without an input endpoint there is no echo to watch: a write that went through counts as the answer
            if (sent && input == null) stream.echo()
            return sent
        }

        override fun startTicks() {
            ticking = true
            nextTick = SystemClock.uptimeMillis() + RazerHaptics.FRAME_MS
            handler.postAtTime(tick, nextTick)
        }

        override fun stopTicks() {
            ticking = false
            handler.removeCallbacks(tick)
        }

        override fun silent() {
            LimeLog.warning("Razer haptics: ${device.deviceName} stopped answering frames; the frames go on")
        }

        override fun answering(unanswered: Int) {
            LimeLog.info("Razer haptics: ${device.deviceName} answers again after $unanswered frames")
        }

        override fun dead() {
            LimeLog.warning("Razer haptics: ${device.deviceName} silent through ${RazerHaptics.DEAD_AFTER_UNANSWERED} frames; it may need to be replugged")
            DelosToast.show(front(), R.string.razer_haptics_dead_toast, DelosToast.LONG, ToastKind.WARNING)
        }

        fun close(deviceStillThere: Boolean) {
            if (deviceStillThere) stream.close() else stopTicks()
            reading = false
            reader?.join(READ_TIMEOUT_MS + 200L)
            connection.releaseInterface(intf)
            connection.close()
        }
    }

    companion object {
        private const val REQUEST_CODE = 0x1532
        private const val WRITE_TIMEOUT_MS = 100
        private const val READ_TIMEOUT_MS = 100
        /** The token of a pulse's queued level changes. */
        private val PULSE = Any()

        private val lock = Any()
        @Volatile private var shared: RazerHapticsOutput? = null

        /**
         * A hold on the app's Kishi output, made on the first call; it watches for a Kishi until the hold is closed. [context]
         * should be the activity that shows the stream or the shell (toasts, the USB permission prompt); [onChange] runs (on
         * the output's thread) when a Kishi becomes ready or goes away.
         */
        @JvmStatic
        @JvmOverloads
        fun acquire(context: Context, onChange: () -> Unit = {}): Hold {
            val output = shared ?: synchronized(lock) { shared ?: RazerHapticsOutput(context).also { shared = it } }
            return output.hold(context, onChange)
        }

        /** Whether a Kishi V3 Pro XL is plugged in (no permission needed): its Sensa HD frames play a console's DualSense haptics. */
        @JvmStatic
        fun sensaConnected(context: Context): Boolean {
            val manager = context.applicationContext.getSystemService(Context.USB_SERVICE) as UsbManager? ?: return false
            return manager.deviceList.values.any { RazerHaptics.hasSensa(it.vendorId, it.productId) }
        }

        /** Device paths whose permission was asked during this plug-in: one prompt per plug-in. */
        private val asked = HashSet<String>()

        private fun pid(device: UsbDevice) = String.format(java.util.Locale.ROOT, "%04x:%04x", device.vendorId, device.productId)

        @Suppress("DEPRECATION")
        private fun deviceOf(intent: Intent): UsbDevice? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            else intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)

        /**
         * The haptics interface of [device]: the HID interface named "... Haptics ..." with an interrupt OUT endpoint, else the
         * interface number [RazerHaptics.hapticsInterface] knows for the product.
         */
        private fun hapticsInterface(device: UsbDevice): UsbInterface? {
            val candidates = (0 until device.interfaceCount).map { device.getInterface(it) }.filter { intf ->
                intf.interfaceClass == UsbConstants.USB_CLASS_HID && (0 until intf.endpointCount).any {
                    val endpoint = intf.getEndpoint(it)
                    endpoint.type == UsbConstants.USB_ENDPOINT_XFER_INT && endpoint.direction == UsbConstants.USB_DIR_OUT
                        && endpoint.maxPacketSize >= RazerHaptics.REPORT_SIZE
                }
            }
            return candidates.firstOrNull { it.name?.contains("Haptics", ignoreCase = true) == true }
                ?: candidates.firstOrNull { it.id == RazerHaptics.hapticsInterface(device.productId) }
        }
    }
}
