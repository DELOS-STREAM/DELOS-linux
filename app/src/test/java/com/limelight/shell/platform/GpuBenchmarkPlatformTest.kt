package com.limelight.shell.platform

import android.hardware.display.DisplayManager
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.video.GpuFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplayManager
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** The display a benchmark measures for, in landscape, and a benchmark without a GL ES 3.1 context deciding nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w800dp-h480dp-port")
class GpuBenchmarkPlatformTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun mode(id: Int, width: Int, height: Int, hz: Float): Display.Mode =
        ReflectionHelpers.callStaticMethod(ShadowDisplayManager::class.java, "displayModeOf",
            ClassParameter.from(Int::class.javaPrimitiveType, id), ClassParameter.from(Int::class.javaPrimitiveType, width),
            ClassParameter.from(Int::class.javaPrimitiveType, height), ClassParameter.from(Float::class.javaPrimitiveType, hz))

    @Test fun `the display is measured in landscape with its refresh rate`() {
        val display = platformGpuDisplay(context)!!
        assertTrue(display.width >= display.height)
        assertTrue(display.refreshHz > 0f)
    }

    @Test fun `the refresh rate is the fastest the display offers at its own size`() {
        val current = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).mode
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, current,
            mode(current.modeId + 1, current.physicalWidth, current.physicalHeight, 120f),
            mode(current.modeId + 2, current.physicalWidth, current.physicalHeight + 2, 144f),
            mode(current.modeId + 3, current.physicalWidth + 2, current.physicalHeight, 165f))
        assertEquals(120f, platformGpuDisplay(context)!!.refreshHz, 0.01f)
    }

    @Test fun `without a GL context the benchmark reports nothing`() {
        assertNull(platformGpuBenchmark(context, GpuFit.Size.of(1280, 720, 1920, 1080, 1, false), null))
    }
}
