package com.limelight.shell.screens

import android.app.Application
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.limelight.binding.video.GpuFit
import com.limelight.shell.settings.GpuFitStore
import com.limelight.shell.settings.GpuStream
import com.limelight.shell.settings.GpuVerdict
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** A TV offers neither DELOS Pearl nor DELOS Tide: opening Settings there must not benchmark them (it ran a TV out of memory). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class GpuFitTvTest {
    private val stream4k = mapOf("list_resolution" to "3840x2160", "list_fps" to "60")

    private fun verdict(tv: Boolean): GpuVerdict? {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, tv)
        // Measured already, so the check on a phone starts no benchmark either
        val store = GpuFitStore(app)
        val display = com.limelight.shell.platform.platformGpuDisplay(app)!!
        store.record(GpuStream.of(stream4k)!!.size(display), GpuFit.Cost(1f, 1f, 1f, 1f))
        var verdict: GpuVerdict? = null
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent { verdict = rememberGpuFit(stream4k) }
        ShadowLooper.idleMainLooper()
        controller.destroy()
        return verdict
    }

    @Test fun aTvGetsNoVerdictAndNoBenchmark() = assertNull(verdict(tv = true))

    @Test fun anotherDeviceKeepsItsVerdict() = assertNotNull(verdict(tv = false))
}
