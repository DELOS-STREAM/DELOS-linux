package com.limelight.binding.input.razer

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.os.Handler
import com.limelight.binding.input.driver.FakeUsb
import com.limelight.binding.input.driver.UsbDriverService
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.`when`
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The rumble of a wired Razer Kishi from the plug to the last hold. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class RazerHapticsOutputTest {
    private val manager = mock(UsbManager::class.java)
    private var receiver: BroadcastReceiver? = null
    private val prompts = mutableListOf<String>()

    private inner class Screen : ContextWrapper(RuntimeEnvironment.getApplication()), UsbDriverService.UsbDriverStateListener {
        override fun getApplicationContext(): Context = this
        override fun getSystemService(name: String): Any? = if (name == Context.USB_SERVICE) manager else super.getSystemService(name)
        override fun registerReceiver(given: BroadcastReceiver?, filter: IntentFilter?, flags: Int): Intent? { receiver = given; return null }
        override fun unregisterReceiver(given: BroadcastReceiver?) { receiver = null }
        override fun onUsbPermissionPromptStarting() { prompts += "asked" }
        override fun onUsbPermissionPromptCompleted() { prompts += "answered" }
    }

    private val screen = Screen()
    private val pad = FakeUsb(0x1532, 0x0729, UsbConstants.USB_CLASS_HID, name = "Razer HD Haptics")
    private val holds = mutableListOf<RazerHapticsOutput.Hold>()
    private val shared = RazerHapticsOutput::class.java.getDeclaredField("shared").apply { isAccessible = true }

    private fun hold(onChange: () -> Unit = {}) = RazerHapticsOutput.acquire(screen, onChange).also { holds += it; settle() }

    /** Lets the output's own thread do what it has been given, [ms] later too. */
    private fun settle(ms: Long = 0) {
        val output = shared.get(null) ?: return
        val looper = (RazerHapticsOutput::class.java.getDeclaredField("handler").apply { isAccessible = true }.get(output) as Handler).looper
        if (ms == 0L) shadowOf(looper).idle() else shadowOf(looper).idleFor(Duration.ofMillis(ms))
    }

    private fun plugged(permission: Boolean = true) {
        val list = hashMapOf(pad.device.deviceName to pad.device)
        `when`(manager.deviceList).thenReturn(list)
        `when`(manager.hasPermission(pad.device)).thenReturn(permission)
        `when`(manager.openDevice(pad.device)).thenReturn(pad.connection)
    }

    private fun system(action: String, granted: Boolean = false) {
        val intent = mock(Intent::class.java)
        `when`(intent.action).thenReturn(action)
        `when`(intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, android.hardware.usb.UsbDevice::class.java)).thenReturn(pad.device)
        `when`(intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)).thenReturn(granted)
        receiver?.onReceive(screen, intent)
        settle()
    }

    private fun answer(granted: Boolean) = system(screen.packageName + ".RAZER_HAPTICS_PERMISSION", granted)

    @After fun letGo() {
        system(UsbManager.ACTION_USB_DEVICE_DETACHED) // the next plug-in asks again
        holds.forEach { it.close() }
        settle()
        shared.set(null, null)
    }

    @Test fun aKishiRumblesWhileTheGameDoesAndThenRests() {
        plugged()
        val stream = hold()
        assertTrue(stream.ready && stream.playsWaveform)
        assertTrue(stream.rumble(0xffff.toShort(), 0))
        settle(95)
        assertTrue(stream.rumble(0, 0))
        settle(200)
        val frames = pad.written.toList()
        assertEquals("one at once, one every 30 ms, the silent one", 5, frames.size)
        frames.dropLast(1).forEach { assertArrayEquals(RazerHaptics.report(255, 0), it) }
        assertArrayEquals(RazerHaptics.silentReport(), frames.last())
        // The interface's clicks play by their own times
        pad.written.clear()
        val click = RazerHaptics.report(90, 90)
        assertTrue(stream.click(listOf(RazerClick(0, arrayOf(click)), RazerClick(100, arrayOf(click)))))
        settle(60)
        assertEquals(1, pad.written.count { it.contentEquals(click) })
        settle(100)
        assertEquals(2, pad.written.count { it.contentEquals(click) })
    }

    @Test fun theLastOneToLetGoSilencesThePadAndGivesItBack() {
        plugged()
        val shell = hold()
        val stream = hold()
        stream.rumble(0x7fff, 0x7fff)
        settle()
        stream.close()
        settle()
        assertArrayEquals("its rumble ends with it", RazerHaptics.silentReport(), pad.written.last())
        assertFalse(stream.rumble(1, 1))
        assertTrue(shell.ready)
        verify(pad.connection, never()).close()
        shell.close()
        settle()
        verify(pad.connection).close()
        assertEquals(null, receiver)
    }

    @Test fun aPadPluggedInLaterAsksOnceAndPlaysAfterTheAnswer() {
        var changes = 0
        val stream = hold { changes++ }
        assertFalse(stream.ready || stream.rumble(100, 100))
        plugged(permission = false)
        system(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        system(UsbManager.ACTION_USB_DEVICE_ATTACHED)
        verify(manager, times(1)).requestPermission(any(android.hardware.usb.UsbDevice::class.java), any())
        answer(granted = false)
        assertFalse(stream.ready)
        `when`(manager.hasPermission(pad.device)).thenReturn(true)
        answer(granted = true)
        assertTrue(stream.ready)
        assertEquals(listOf("asked", "answered", "answered"), prompts)
        assertEquals(1, changes)
        pad.unplugged = true
        system(UsbManager.ACTION_USB_DEVICE_DETACHED)
        assertFalse(stream.ready || stream.rumble(100, 100))
        assertEquals(2, changes)
    }

    @Test fun aPhoneWhoseOwnerForbidsUsbGoesOnWithoutTheRumble() {
        plugged(permission = false)
        doThrow(SecurityException("Knox")).`when`(manager).requestPermission(any(android.hardware.usb.UsbDevice::class.java), any())
        assertFalse(hold().ready)
        assertEquals("the stream waits for the answer", listOf("asked", "answered"), prompts)
    }

    @Test fun anotherAppThatHoldsThePadKeepsIt() {
        plugged()
        `when`(pad.connection.claimInterface(any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(false)
        assertFalse(hold().ready)
        verify(pad.connection).close()
    }

    @Test fun onlyAKishiWithSensaPlaysAGamesWaveform() {
        plugged()
        assertTrue(RazerHapticsOutput.sensaConnected(screen))
        val stream = hold()
        // 20 ms of a strong 150 Hz buzz at a PC's 48 kHz
        val pcm = ByteArray(960 * 4).also { b -> for (i in 0 until 960) { val v = (kotlin.math.sin(i * 2 * Math.PI * 150 / 48000) * 20000).toInt(); for (c in 0..1) { b[i * 4 + c * 2] = v.toByte(); b[i * 4 + c * 2 + 1] = (v shr 8).toByte() } } }
        repeat(6) { assertTrue(stream.waveform(pcm, pcm.size, 48000, 100)); settle(20) }
        assertTrue("the pad moves", pad.written.any { !it.contentEquals(RazerHaptics.silentReport()) })
        `when`(manager.deviceList).thenReturn(hashMapOf())
        assertFalse(RazerHapticsOutput.sensaConnected(screen))
    }
}
