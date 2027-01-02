package com.limelight.binding.input.driver

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.view.InputDevice
import com.limelight.nvstream.input.ControllerPacket as Host
import com.limelight.shadows.Pads
import com.limelight.shadows.ShadowInputDevices
import com.limelight.shadows.ShadowMoonBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** From the plug to the game: which wired controllers DELOS drives itself, and what each says. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, shadows = [ShadowMoonBridge::class, ShadowInputDevices::class])
class UsbControllersTest {
    private val manager = mock(UsbManager::class.java)
    private val service = Robolectric.buildService(UsbDriverService::class.java).create().get().also { set(it, "usbManager", manager) }
    private val binder = service.onBind(null) as UsbDriverService.UsbDriverBinder
    private val told = LinkedBlockingQueue<String>()
    private val listener = object : UsbDriverListener {
        override fun reportControllerState(id: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float) { told += "$buttons ${listOf(lx, ly, rx, ry, lt, rt).map { "%.1f".format(java.util.Locale.ROOT, it) }}" }
        override fun reportControllerMotion(id: Int, type: Byte, x: Float, y: Float, z: Float) {}
        override fun deviceAdded(controller: AbstractController) { told += "added ${controller.javaClass.simpleName}" }
        override fun deviceRemoved(controller: AbstractController) { told += "removed" }
    }
    private val prompts = mutableListOf<String>()

    private val dualSense = FakeUsb(0x054c, 0x0ce6, UsbConstants.USB_CLASS_HID)
    private val xbox360 = FakeUsb(0x045e, 0x028e, subclass = 93, protocol = 1)
    private val xboxOne = FakeUsb(0x045e, 0x0b12, subclass = 71, protocol = 208)
    private val dongle = FakeUsb(0x045e, 0x0719, subclass = 93, protocol = 129, interfaces = 4)
    private val mouse = FakeUsb(0x046d, 0xc08b, UsbConstants.USB_CLASS_HID)

    private fun set(on: Any, name: String, value: Any) = UsbDriverService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(on, value)
    private fun heard() = told.poll(5, TimeUnit.SECONDS)

    private fun plugged(vararg devices: FakeUsb, permission: Boolean = true) {
        val list = HashMap(devices.associate { it.device.deviceName to it.device })
        `when`(manager.deviceList).thenReturn(list)
        for (d in devices) {
            `when`(manager.hasPermission(d.device)).thenReturn(permission)
            `when`(manager.openDevice(d.device)).thenReturn(d.connection)
        }
    }

    @After fun end() { listOf(dualSense, xbox360, xboxOne, dongle, mouse).forEach { it.unplugged = true }; binder.stop(); ShadowInputDevices.CONNECTED.clear() }

    private fun claims(usb: FakeUsb, all: Boolean = false, dualSense: Boolean = false) = UsbDriverService.shouldClaimDevice(usb.device, all, dualSense)

    @Test fun whatAndroidPlaysItselfStaysWithAndroid() {
        for (pad in listOf(dualSense, xbox360, xboxOne)) assertTrue("nobody else plays it", claims(pad))
        assertFalse(claims(mouse, all = true, dualSense = true))
        Pads.connect(1, "DualSense", 0x054c, 0x0ce6)
        Pads.connect(2, "Xbox 360", 0x045e, 0x028e)
        Pads.connect(3, "Xbox One", 0x045e, 0x0b12)
        for (pad in listOf(dualSense, xbox360, xboxOne)) assertFalse(claims(pad))
        for (pad in listOf(dualSense, xbox360, xboxOne)) assertTrue("the player asked for all of them", claims(pad, all = true))
        assertTrue("the stream wants its triggers and light", claims(dualSense, dualSense = true))
        assertFalse(claims(xbox360, dualSense = true))
    }

    @Test fun aDualSensePlaysEveryButtonAndLeavesWithTheStream() {
        plugged(dualSense, mouse)
        binder.setListener(listener)
        binder.start()
        assertEquals("added DualSenseController", heard())
        verify(manager, never()).openDevice(mouse.device)
        fun report(hat: Int = 8, face: Int = 0, b1: Int = 0, b2: Int = 0, lx: Int = 128, l2: Int = 0): String? {
            dualSense.reports += ByteArray(64).also {
                it[0] = 1; it[1] = lx.toByte(); for (i in 2..4) it[i] = 128.toByte()
                it[5] = l2.toByte(); it[8] = (hat or face).toByte(); it[9] = b1.toByte(); it[10] = b2.toByte()
            }
            return heard()
        }
        fun said(buttons: Int, axes: String = "[0.0, 0.0, 0.0, 0.0, 0.0, 0.0]") = "$buttons $axes"
        val ways = listOf(Host.UP_FLAG, Host.UP_FLAG or Host.RIGHT_FLAG, Host.RIGHT_FLAG, Host.RIGHT_FLAG or Host.DOWN_FLAG, Host.DOWN_FLAG, Host.DOWN_FLAG or Host.LEFT_FLAG,
            Host.LEFT_FLAG, Host.LEFT_FLAG or Host.UP_FLAG, 0)
        ways.forEachIndexed { hat, flags -> assertEquals("hat $hat", said(flags), report(hat)) }
        listOf(Host.X_FLAG, Host.A_FLAG, Host.B_FLAG, Host.Y_FLAG).forEachIndexed { i, b -> assertEquals(said(b), report(face = 0x10 shl i)) }
        mapOf(0x01 to Host.LB_FLAG, 0x02 to Host.RB_FLAG, 0x10 to Host.BACK_FLAG, 0x20 to Host.PLAY_FLAG, 0x40 to Host.LS_CLK_FLAG, 0x80 to Host.RS_CLK_FLAG)
            .forEach { (bit, b) -> assertEquals(said(b), report(b1 = bit)) }
        listOf(Host.SPECIAL_BUTTON_FLAG, Host.TOUCHPAD_FLAG, Host.MISC_FLAG).forEachIndexed { i, b -> assertEquals(said(b), report(b2 = 1 shl i)) }
        assertEquals(said(0, "[-1.0, 0.0, 0.0, 0.0, 1.0, 0.0]"), report(lx = 0, l2 = 255))
        binder.stop()
        assertEquals("removed", heard())
        verify(dualSense.connection).close()
    }

    @Test fun anXboxPadPlaysFromItsPlugAndEndsWithIt() {
        plugged(xbox360)
        binder.setListener(listener)
        binder.start()
        assertEquals("added Xbox360Controller", heard())
        xbox360.reports += ByteArray(20).also { it[1] = 0x14; it[3] = 0x10; it[4] = 255.toByte() }
        assertEquals("${Host.A_FLAG} [0.0, -0.0, 0.0, -0.0, 1.0, 0.0]", heard())
        xbox360.unplugged = true
        assertEquals("its buttons would stay held in the game", "removed", heard())
    }

    @Test fun anXboxOnePadIsWokenAndItsTriggersRumble() {
        plugged(xboxOne)
        binder.setListener(listener)
        binder.start()
        assertEquals("added XboxOneController", heard())
        xboxOne.reports += ByteArray(18).also { it[0] = 0x20; it[3] = 0x0e; it[4] = 0x10; it[6] = 0xff.toByte(); it[7] = 0x03 }
        assertEquals("${Host.A_FLAG} [0.0, -0.0, 0.0, -0.0, 1.0, 0.0]", heard())
        assertTrue("without its start message it sends nothing", xboxOne.written.any { it[0].toInt() == 0x05 })
    }

    @Test fun aControllerThatCameFirstIsToldToAStreamThatListensLater() {
        plugged(dualSense)
        binder.start()
        binder.setListener(listener)
        assertEquals("added DualSenseController", heard())
    }

    @Test fun thePlayerIsAskedOnceAndThenItPlays() {
        plugged(dualSense, permission = false)
        binder.setListener(listener)
        binder.setStateListener(object : UsbDriverService.UsbDriverStateListener {
            override fun onUsbPermissionPromptStarting() { prompts += "asked" }
            override fun onUsbPermissionPromptCompleted() { prompts += "answered" }
        })
        binder.start()
        verify(manager).requestPermission(org.mockito.ArgumentMatchers.eq(dualSense.device), any(PendingIntent::class.java))
        assertEquals(listOf("asked"), prompts)
        fun answer(granted: Boolean) {
            val intent = mock(Intent::class.java)
            `when`(intent.action).thenReturn(UsbDriverService::class.java.getDeclaredField("ACTION_USB_PERMISSION").apply { isAccessible = true }.get(null) as String)
            `when`(intent.getParcelableExtra<android.os.Parcelable>(UsbManager.EXTRA_DEVICE)).thenReturn(dualSense.device)
            `when`(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)).thenReturn(granted)
            (UsbDriverService::class.java.getDeclaredField("receiver").apply { isAccessible = true }.get(service) as BroadcastReceiver).onReceive(service, intent)
        }
        answer(granted = false)
        verify(manager, never()).openDevice(any())
        `when`(manager.hasPermission(dualSense.device)).thenReturn(true)
        answer(granted = true)
        assertEquals("added DualSenseController", heard())
        assertEquals(listOf("asked", "answered", "answered"), prompts)
    }

    @Test fun aPhoneWhoseOwnerForbidsUsbStillStreams() {
        plugged(xbox360, permission = false)
        `when`(manager.requestPermission(any(UsbDevice::class.java), any(PendingIntent::class.java))).thenThrow(SecurityException("Knox"))
        binder.setStateListener(object : UsbDriverService.UsbDriverStateListener {
            override fun onUsbPermissionPromptStarting() { prompts += "asked" }
            override fun onUsbPermissionPromptCompleted() { prompts += "answered" }
        })
        binder.start()
        // The stream waits for the answer: without one it would never start
        assertEquals(listOf("asked", "answered"), prompts)
    }

    @Test fun theWirelessReceiverLightsEachPadsOwnNumberAndStaysWithAndroid() {
        `when`(Pads.connect(3, "Xbox 360 Wireless Receiver", 0x045e, 0x02a1).controllerNumber).thenReturn(2)
        val receiver = Xbox360WirelessDongle(dongle.device, dongle.connection, 1, listener)
        assertFalse("Android's driver plays it", receiver.start())
        // 0x42..0x45: the quarter of the ring for players 1 to 4; the first pad here is player 2
        assertEquals(listOf(0x43, 0x44, 0x45, 0x42), dongle.written.map { it[3].toInt() })
    }
}
