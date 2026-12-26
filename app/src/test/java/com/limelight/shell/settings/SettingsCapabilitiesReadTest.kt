package com.limelight.shell.settings

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Vibrator
import com.limelight.binding.video.MediaCodecHelper
import org.junit.After
import org.junit.Assert.assertEquals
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

    @Test @org.robolectric.annotation.Config(sdk = [33]) fun aChipThatAlwaysDecodesAtLowLatencyHasNoRowForIt() {
        val maker = android.os.Build.SOC_MANUFACTURER
        try {
            for ((chip, always) in listOf("QTI" to true, "Mediatek" to false)) {
                org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "SOC_MANUFACTURER", chip)
                assertEquals(chip, always, "checkbox_ultra_low_latency" in read().hidden)
            }
        } finally {
            org.robolectric.util.ReflectionHelpers.setStaticField(android.os.Build::class.java, "SOC_MANUFACTURER", maker)
        }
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

    /** The real screen of [read]'s activity: [width] x [height] as it is turned now, a cutout with these safe insets. */
    private fun readWithCutout(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int): SettingsCapabilities {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        @Suppress("DEPRECATION") val display = shadowOf(activity.windowManager.defaultDisplay)
        display.setRealWidth(width)
        display.setRealHeight(height)
        display.setDisplayCutout(android.view.DisplayCutout(android.graphics.Insets.of(left, top, right, bottom), null, null, null, null))
        return SettingsCapabilities.read(activity)
    }

    @Test fun aScreenWithoutACutoutHidesTheCameraCutoutRow() {
        val caps = read()
        assertTrue(CameraCutout.KEY in caps.hidden)
        assertEquals(0, caps.cutoutWidth)
    }

    @Test fun aCutoutShowsTheRowWithThePanelWithoutItsBandInEitherOrientation() {
        // A 2340 x 1080 phone whose punch hole is 96 px deep: at the left or the right in the two landscapes, at the top upright
        listOf(
            readWithCutout(2340, 1080, 96, 0, 0, 0),
            readWithCutout(2340, 1080, 0, 0, 96, 0),
            readWithCutout(1080, 2340, 0, 96, 0, 0),
        ).forEach { caps ->
            assertFalse(CameraCutout.KEY in caps.hidden)
            assertEquals(2240 to 1080, caps.cutoutWidth to caps.cutoutHeight)
        }
    }
}
