package com.limelight.binding.audio

import android.media.AudioTrack
import org.junit.Assert.*
import org.junit.Test
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.*

class DualSenseHapticsTest {
    private fun output(track: AudioTrack): DualSenseHaptics =
        DualSenseHaptics::class.java.getDeclaredConstructor(AudioTrack::class.java).apply { isAccessible = true }.newInstance(track)

    @Test fun `native writes only requested frames even after a larger console buffer`() {
        val track = mock(AudioTrack::class.java)
        val writes = mutableListOf<ShortArray>()
        `when`(track.write(any(ShortArray::class.java), eq(0), anyInt(), eq(AudioTrack.WRITE_NON_BLOCKING))).thenAnswer { call ->
            val samples = call.getArgument<ShortArray>(0)
            val count = call.getArgument<Int>(2)
            writes.add(samples.copyOf(count))
            count
        }
        val haptics = output(track)
        haptics.play(byteArrayOf(0x40, 0x1f, 0x20, 0xe0.toByte()))
        haptics.playNative(byteArrayOf(1, 0, 0xff.toByte(), 0xff.toByte()), 1)
        assertEquals(2, writes.size)
        assertEquals(32, writes[0].size)
        assertEquals(8000, writes[0][30].toInt())
        assertEquals(-8160, writes[0][31].toInt())
        assertArrayEquals(shortArrayOf(0, 0, 1, -1), writes[1])
    }

    @Test fun `synthesis writes four channel PCM without blocking and clears before native takeover`() {
        val track = mock(AudioTrack::class.java)
        val haptics = output(track)
        val samples = shortArrayOf(0, 0, 123, -456)
        haptics.playSynthesized(samples)
        haptics.clearSynthesized()
        haptics.playNative(byteArrayOf(1, 0, 2, 0), 1)
        val order = inOrder(track)
        order.verify(track).write(samples, 0, 4, AudioTrack.WRITE_NON_BLOCKING)
        order.verify(track).pause()
        order.verify(track).flush()
        order.verify(track).play()
        order.verify(track).write(any(ShortArray::class.java), eq(0), eq(4), eq(AudioTrack.WRITE_NON_BLOCKING))
    }

    @Test fun `empty units never write and close stops and releases the audio track`() {
        val track = mock(AudioTrack::class.java)
        val haptics = output(track)
        haptics.play(byteArrayOf())
        haptics.play(byteArrayOf(1, 2, 3))
        haptics.playNative(byteArrayOf(), 0)
        haptics.playNative(byteArrayOf(), -1)
        verifyNoInteractions(track)
        haptics.close()
        verify(track).stop()
        verify(track).release()
    }

    @Test fun `only a USB audio device named DualSense is the controller`() {
        fun device(type: Int, name: String?): android.media.AudioDeviceInfo = mock(android.media.AudioDeviceInfo::class.java).also {
            `when`(it.type).thenReturn(type)
            `when`(it.productName).thenReturn(name)
        }
        assertTrue(DualSenseHaptics.isDualSense(device(android.media.AudioDeviceInfo.TYPE_USB_DEVICE, "DualSense Wireless Controller")))
        assertTrue(DualSenseHaptics.isDualSense(device(android.media.AudioDeviceInfo.TYPE_USB_HEADSET, "dualsense edge")))
        assertFalse(DualSenseHaptics.isDualSense(device(android.media.AudioDeviceInfo.TYPE_USB_DEVICE, "USB DAC")))
        assertFalse(DualSenseHaptics.isDualSense(device(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "DualSense")))
        assertFalse(DualSenseHaptics.isDualSense(device(android.media.AudioDeviceInfo.TYPE_USB_DEVICE, null)))
    }
}
