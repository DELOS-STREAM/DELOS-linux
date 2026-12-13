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
 * - A Kishi plugged in before or during [start] asks Android's USB permission once per plug-in, after a toast that says why;
 *   a refusal is not asked again until the pad is replugged.
 * - Writes, the 30 ms clock and opening/closing run on one thread; a reader thread watches the pad's echo.
 * - Unplugging (also the pad's own sleep) releases the interface; plugging it back opens it again. [close] sends the silent
 *   frame if the pad is rumbling and releases the interface, so Android's own HID driver gets it back.
 *
 * [context] should be the activity that shows the stream or the shell: the USB permission prompt reports to it when it is a
 * [UsbDriverService.UsbDriverStateListener]. [onChange] runs (on the output's thread) when a Kishi becomes ready or goes away.
 */
class RazerHapticsOutput @JvmOverloads constructor(context: Context, private val onChange: () -> Unit = {}) : AutoCloseable {
    private val context: Context = context
    private val usb: UsbManager? = context.getSystemService(Context.USB_SERVICE) as UsbManager?
    private val thread = HandlerThread("RazerHaptics").apply { start() }
    private val handler = Handler(thread.looper)
    private val permissionAction = "${context.packageName}.RAZER_HAPTICS_PERMISSION"
    private var registered = false
    @Volatile private var closed = false
    // Output thread only
    private var opened: Opened? = null

    /** Whether a Kishi's haptics are open and answering. */
    @Volatile var ready = false
        private set

    /** This output as a rumble transport for [RumblePlayback] (the rumble feel and strength apply before it). */
    val motors = RumblePlayback.Motors { low, high, _, _ -> rumble(low, high) }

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
                    (this@RazerHapticsOutput.context as? UsbDriverService.UsbDriverStateListener)?.onUsbPermissionPromptCompleted()
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    LimeLog.info("Razer haptics: USB permission for ${device.deviceName} ${if (granted) "granted" else "refused"}")
                    if (granted) handler.post { attach(device) }
                }
            }
        }
    }

    /** Starts watching for a Kishi and opens one that is plugged in. */
    fun start() {
        val manager = usb ?: return
        if (registered || closed) return
        registered = true
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(permissionAction)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        handler.post {
            manager.deviceList.values.filter { RazerHaptics.isKishi(it.vendorId, it.productId) }.forEach { attach(it) }
        }
    }

    /**
     * Plays [low] and [high] (unsigned 16-bit, after the rumble feel and strength) on the Kishi: low on the heavy channel,
     * high on the light one. False when no Kishi is open, so the caller can try another output.
     */
    fun rumble(low: Short, high: Short): Boolean {
        if (!ready) return false
        val left = RazerHaptics.amplitude(low)
        val right = RazerHaptics.amplitude(high)
        handler.post { opened?.stream?.setLevels(left, right) }
        return true
    }

    /** Stops the rumble (silent frame), releases the interface and stops watching. The output cannot be started again. */
    override fun close() {
        if (closed) return
        closed = true
        if (registered) {
            registered = false
            runCatching { context.unregisterReceiver(receiver) }
        }
        handler.post {
            release("closed", true)
            thread.quitSafely()
        }
    }

    // Output thread: open the haptics of [device], asking for the USB permission first when needed.
    private fun attach(device: UsbDevice) {
        val manager = usb ?: return
        if (closed || opened != null) return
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
        ready = true
        LimeLog.info("Razer haptics: ${device.productName} (${pid(device)}) interface ${intf.id} open, echo "
                + if (input != null) "watched" else "not available")
        onChange()
    }

    private fun requestPermission(manager: UsbManager, device: UsbDevice) {
        synchronized(asked) { if (!asked.add(device.deviceName)) return }
        DelosToast.show(context, R.string.razer_haptics_permission_toast, DelosToast.LONG, ToastKind.INFO)
        (context as? UsbDriverService.UsbDriverStateListener)?.onUsbPermissionPromptStarting()
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        try {
            // Explicit intent for the unexported receiver (Android 14+); the framework fills in the device and the answer
            val intent = Intent(permissionAction).setPackage(context.packageName)
            manager.requestPermission(device, PendingIntent.getBroadcast(context, REQUEST_CODE, intent, flags))
            LimeLog.info("Razer haptics: asking USB permission for ${device.deviceName}")
        } catch (e: SecurityException) {
            // Knox/MDM policies throw instead of refusing
            (context as? UsbDriverService.UsbDriverStateListener)?.onUsbPermissionPromptCompleted()
            DelosToast.show(context, R.string.error_usb_prohibited, DelosToast.LONG, ToastKind.ERROR)
        }
    }

    // Output thread
    private fun release(reason: String, deviceStillThere: Boolean) {
        val current = opened ?: return
        opened = null
        ready = false
        current.close(deviceStillThere)
        LimeLog.info("Razer haptics: ${current.device.deviceName} released ($reason)")
        onChange()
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
            DelosToast.show(context, R.string.razer_haptics_dead_toast, DelosToast.LONG, ToastKind.WARNING)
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

        /** Device paths whose permission was asked during this plug-in (all outputs share it): one prompt per plug-in. */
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
