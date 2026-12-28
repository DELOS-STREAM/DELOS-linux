package com.limelight.shell

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.limelight.DelosStreamActivity
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.PreferenceConfiguration.ScaleMode
import com.limelight.ps.PsPrefs
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.StreamMenuHelp
import com.limelight.ui.StreamContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.lang.reflect.Proxy
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", shadows = [com.limelight.shadows.ShadowMoonBridge::class])
class StreamMenuScaleModeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun host(console: Boolean): StreamMenuHost = Proxy.newProxyInstance(
        StreamMenuHost::class.java.classLoader, arrayOf(StreamMenuHost::class.java),
    ) { _, method, _ ->
        when (method.name) {
            "getPlayStation", "getConsole" -> console
            "getKeyboardAndMouse" -> !console
            "getTouchscreen", "getOnscreenControlsAvailable", "getZoomAvailable", "getScreenBrightnessAvailable" -> true
            else -> if (method.returnType == Boolean::class.javaPrimitiveType) false else null
        }
    } as StreamMenuHost

    @Test fun onlyConsoleDisplayHasScaleModeImmediatelyBeforeZoom() {
        val consoleRows = pageFocusKeys(host(true), MenuPage.DISPLAY, false)!!
        assertEquals("list_video_scale_mode", MoreRow.VIDEO_SCALE_MODE)
        assertEquals(listOf(MoreRow.VIDEO_SCALE_MODE, MenuKey.ZOOM), consoleRows)
        assertEquals(MoreSection.DISPLAY, moreMenuSections(host(true)).single { MoreRow.VIDEO_SCALE_MODE in it.rows }.section)
        assertFalse(pageFocusKeys(host(false), MenuPage.DISPLAY, false)!!.contains(MoreRow.VIDEO_SCALE_MODE))
    }

    @Test fun everyScaleModeReusesTheExistingSettingsHelp() {
        val res = context.resources
        assertEquals(SettingsHelp.description(res, "list_video_scale_mode", ""),
            StreamMenuHelp.description(res, MoreRow.VIDEO_SCALE_MODE))
        for (mode in ScaleMode.values()) {
            assertNotEquals("", SettingsHelp.choice(res, MoreRow.VIDEO_SCALE_MODE, mode.name.lowercase(Locale.ROOT)))
        }
    }

    @Test fun liveChangesResizeThePictureAndPersistTheNextConsoleStreamMode() {
        val activity = Robolectric.buildActivity(DelosStreamActivity::class.java).get()
        val prefs = PsPrefs.prefs(activity)
        prefs.edit().clear().apply()
        val config = PreferenceConfiguration()
        val container = StreamContainer(activity, null)
        ReflectionHelpers.setField(activity, "prefConfig", config)
        ReflectionHelpers.setField(activity, "streamContainer", container)
        ReflectionHelpers.setField(activity, "psConsoleId", "test-console")
        ReflectionHelpers.setField(activity, "displayWidth", 1920)
        ReflectionHelpers.setField(activity, "displayHeight", 1080)
        val size = View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY)
        try {
            // Include switching away from Stretch and Fill: neither may leave stale geometry behind.
            for ((mode, expected) in listOf(
                ScaleMode.FIT to (1000 to 562),
                ScaleMode.FILL to (1777 to 1000),
                ScaleMode.STRETCH to (1000 to 1000),
                ScaleMode.FILL to (1777 to 1000),
                ScaleMode.FIT to (1000 to 562),
            )) {
                activity.setConsoleVideoScaleMode(mode)
                container.measure(size, size)
                assertEquals(mode, config.videoScaleMode)
                assertEquals(expected.first, container.measuredWidth)
                assertEquals(expected.second, container.measuredHeight)
                assertEquals(mode.name.lowercase(Locale.ROOT), prefs.getString("list_video_scale_mode", null))
                assertEquals(mode, PreferenceConfiguration.readPreferences(activity, PsPrefs.prefs(activity)).videoScaleMode)
            }
        } finally {
            prefs.edit().clear().apply()
        }
    }

    @Test fun consoleScaleModeHandlerCannotChangeAPcStreamOrConsolePreferences() {
        val activity = Robolectric.buildActivity(DelosStreamActivity::class.java).get()
        val config = PreferenceConfiguration().apply { videoScaleMode = ScaleMode.FIT }
        ReflectionHelpers.setField(activity, "prefConfig", config)
        val prefs = PsPrefs.prefs(activity)
        prefs.edit().putString("list_video_scale_mode", "fill").apply()
        try {
            activity.setConsoleVideoScaleMode(ScaleMode.STRETCH)
            assertEquals(ScaleMode.FIT, config.videoScaleMode)
            assertEquals("fill", prefs.getString("list_video_scale_mode", null))
        } finally {
            prefs.edit().clear().apply()
        }
    }
}
