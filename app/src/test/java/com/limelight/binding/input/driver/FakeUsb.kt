package com.limelight.binding.input.driver

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** A device on the USB port whose one interface has an endpoint each way: [written] is what it was told, [reports] what it says; [answer] replies to a write. */
internal class FakeUsb(
    vendor: Int, product: Int, type: Int = UsbConstants.USB_CLASS_VENDOR_SPEC, subclass: Int = 0, protocol: Int = 0, name: String? = null,
    interfaces: Int = 1, private val answer: (ByteArray) -> ByteArray? = { null },
) {
    val written = LinkedBlockingQueue<ByteArray>()
    val reports = LinkedBlockingQueue<ByteArray>()
    /** Pulled out: every transfer fails at once. */
    @Volatile var unplugged = false
    private val input = endpoint(UsbConstants.USB_DIR_IN)
    private val output = endpoint(UsbConstants.USB_DIR_OUT)
    val device: UsbDevice = mock(UsbDevice::class.java)
    val connection: UsbDeviceConnection = mock(UsbDeviceConnection::class.java)

    private fun endpoint(way: Int) = mock(UsbEndpoint::class.java).apply {
        `when`(direction).thenReturn(way); `when`(this.type).thenReturn(UsbConstants.USB_ENDPOINT_XFER_INT); `when`(maxPacketSize).thenReturn(64)
    }

    init {
        val port = mock(UsbInterface::class.java).apply {
            `when`(interfaceClass).thenReturn(type); `when`(interfaceSubclass).thenReturn(subclass); `when`(interfaceProtocol).thenReturn(protocol)
            `when`(this.name).thenReturn(name); `when`(endpointCount).thenReturn(2)
            `when`(getEndpoint(0)).thenReturn(input); `when`(getEndpoint(1)).thenReturn(output)
        }
        `when`(device.vendorId).thenReturn(vendor); `when`(device.productId).thenReturn(product)
        `when`(device.deviceName).thenReturn("/dev/bus/usb/$vendor/$product")
        `when`(device.interfaceCount).thenReturn(interfaces)
        `when`(device.getInterface(anyInt())).thenReturn(port)
        `when`(connection.claimInterface(any(), anyBoolean())).thenReturn(true)
        `when`(connection.bulkTransfer(any(), any(ByteArray::class.java), anyInt(), anyInt())).thenAnswer { call ->
            val buffer = call.getArgument<ByteArray>(1)
            val size = call.getArgument<Int>(2)
            when {
                unplugged -> -1
                call.getArgument<Any>(0) === output -> { buffer.copyOf(size).let { written += it; answer(it)?.let(reports::add) }; size }
                else -> reports.poll(20, TimeUnit.MILLISECONDS)?.let { it.copyInto(buffer); it.size } ?: if (unplugged) -1 else idle(buffer)
            }
        }
    }

    /** What a quiet device's read gives: nothing that means anything (a read that fails counts as unplugged). */
    private fun idle(buffer: ByteArray): Int { buffer[0] = 0x7f; return 1 }
}
