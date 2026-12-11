package com.limelight.binding.audio

import android.app.Application
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowLooper

/** The Auto setting's preview follows the device's outputs while it is watched, and stops when closed. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AutoAudioWatchTest {
    // Android 12L: Robolectric has no spatializer service to register a listener with
    @Config(sdk = [32])
    @Test fun theWatchReportsTheCurrentOutputAndFollowsChanges() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val seen = mutableListOf<AudioReading>()
        AutoAudioWatch(context) { seen += it }.use {
            // A device with only its stereo speaker and no spatial audio: Auto gives stereo
            ShadowLooper.idleMainLooper()
            assertEquals(AudioReading(2, false), seen.last())
            val before = seen.size
            // Headphones connected while the settings are open: the output is looked at again
            val headphones = AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build()
            shadowOf(context.getSystemService(AudioManager::class.java)).addOutputDevice(headphones, true)
            ShadowLooper.idleMainLooper()
            assertEquals(before + 1, seen.size)
        }
        // Closed: no more reports
        val closed = seen.size
        shadowOf(context.getSystemService(AudioManager::class.java))
            .addOutputDevice(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_WIRED_HEADPHONES).build(), true)
        ShadowLooper.idleMainLooper()
        assertEquals(closed, seen.size)
    }

}
