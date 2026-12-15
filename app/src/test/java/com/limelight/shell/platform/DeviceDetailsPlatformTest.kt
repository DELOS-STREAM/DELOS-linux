package com.limelight.shell.platform

import android.os.Build
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

/** What the Android reader puts in the device details from Build and the system: the rows a player sees on "Your device". */
@Config(sdk = [33])
@RunWith(RobolectricTestRunner::class)
class DeviceDetailsPlatformTest {
    @Test
    fun theDeviceItsChipAndItsAndroidVersionAreRead() {
        ShadowBuild.setManufacturer("AYN")
        ShadowBuild.setModel("Odin2 Portal")
        ShadowBuild.setVersionRelease("13")
        ShadowBuild.setSystemOnChipManufacturer("QTI")
        ShadowBuild.setSystemOnChipModel("SM8550")
        val details = platformDeviceDetails(ApplicationProvider.getApplicationContext())
        assertEquals("Android 13", details.platform)
        assertEquals("Snapdragon 8 Gen 2", details.processor)
        assertTrue(details.device!!.startsWith("AYN Odin 2 Portal"))
        assertTrue((details.cores ?: 0) > 0)
        assertEquals(Build.VERSION.RELEASE, "13")
    }

    @Test
    @Config(sdk = [30])
    fun beforeAndroid12TheChipComesFromTheHardwareId() {
        ShadowBuild.setManufacturer("Google")
        ShadowBuild.setModel("Pixel 5")
        ShadowBuild.setHardware("unknown-board")
        val details = platformDeviceDetails(ApplicationProvider.getApplicationContext())
        // An id DELOS does not know names no chip: the row shows only the cores
        assertEquals(null, details.processor)
        assertTrue(details.device!!.contains("Pixel 5"))
    }
}
