package com.limelight.shell.settings

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Vibrator
import com.limelight.binding.video.MediaCodecHelper
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** What the settings show on a real device, read from its display, features and vibrator ([SettingsCapabilities.read]). */
@RunWith(RobolectricTestRunner::class)
class SettingsCapabilitiesReadTest {
    /** read() initialises MediaCodecHelper once per process for this device's GPU; other tests initialise it for theirs. */
    @After fun forgetTheDecoderSetup() {
        MediaCodecHelper::class.java.getDeclaredField("initialized").apply { isAccessible = true }.setBoolean(null, false)
    }

    private fun read(vararg features: String, vibrator: Boolean = true): SettingsCapabilities {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val pm = shadowOf(activity.packageManager)
        features.forEach { pm.setSystemFeature(it, true) }
        shadowOf(activity.getSystemService(Vibrator::class.java)).setHasVibrator(vibrator)
        return SettingsCapabilities.read(activity)
    }

    @Test fun aDeviceWithoutUsbHostOrPictureInPictureHidesTheirRows() {
        val caps = read()
        assertTrue("checkbox_usb_driver" in caps.hidden)
        assertTrue("checkbox_dualsense_usb" in caps.hidden)
        assertTrue(com.limelight.ps.PsPrefs.SOUND_ON_DEVICE in caps.hidden)
        assertTrue("checkbox_enable_pip" in caps.hidden)
    }

    @Test fun usbHostAndPictureInPictureShowTheirRows() {
        val caps = read(PackageManager.FEATURE_USB_HOST, PackageManager.FEATURE_PICTURE_IN_PICTURE)
        assertFalse("checkbox_usb_driver" in caps.hidden)
        assertFalse(com.limelight.ps.PsPrefs.SOUND_ON_DEVICE in caps.hidden)
        assertFalse("checkbox_enable_pip" in caps.hidden)
    }

    @Test fun aDeviceWithoutAVibratorHidesTheVibrationRowsAndKeepsItsRefreshRate() {
        val caps = read(vibrator = false)
        assertTrue("checkbox_vibrate_fallback" in caps.hidden)
        assertTrue("seekbar_vibrate_fallback_strength" in caps.hidden)
        assertTrue(caps.maxFps > 0f)
        assertFalse("checkbox_vibrate_fallback" in read(vibrator = true).hidden)
    }
}
