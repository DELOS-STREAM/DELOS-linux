package com.limelight.shell.settings

import android.app.Application
import android.content.Context
import androidx.activity.compose.setContent
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.audio.AudioReading
import com.limelight.binding.audio.SurroundAuto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The surround setting's Auto choice shows what Auto gives on the current output; the other choices and settings keep their labels. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en", application = Application::class)
class AutoAudioChoiceTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources
    private val choices = listOf(SettingChoice("Stereo", "2"), SettingChoice("5.1 surround", "51"),
        SettingChoice("7.1 surround", "71"), SettingChoice("Auto", "auto"))

    private fun autoLabel(reading: AudioReading?) = choices.withAutoAudio(res, AUDIO_CONFIG_KEY, reading).last().label

    @Test fun autoSaysWhatItGivesNow() {
        assertEquals("Auto (7.1 · spatial audio)", autoLabel(SurroundAuto.decide(2, spatializes71 = true, spatializes51 = true)))
        assertEquals("Auto (5.1)", autoLabel(SurroundAuto.decide(6, false, false)))
        assertEquals("Auto (stereo)", autoLabel(SurroundAuto.decide(2, false, false)))
        // The fixed choices keep their labels
        assertEquals(choices.dropLast(1), choices.withAutoAudio(res, AUDIO_CONFIG_KEY, AudioReading(8, true)).dropLast(1))
    }

    // Android 12L: Robolectric has no spatializer service to register a listener with
    @Config(sdk = [32])
    @Test fun theSettingsScreenSeesTheReadingWhileItIsOpen() {
        val controller = org.robolectric.Robolectric.buildActivity(androidx.activity.ComponentActivity::class.java).setup()
        var shown: AudioReading? = null
        controller.get().setContent { shown = rememberAutoAudio() }
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertEquals(AudioReading(2, false), shown)
        controller.destroy()
    }

    @Test fun withoutAReadingOrForAnotherSettingNothingChanges() {
        assertSame(choices, choices.withAutoAudio(res, AUDIO_CONFIG_KEY, null))
        assertSame(choices, choices.withAutoAudio(res, "list_fps", AudioReading(8, false)))
    }
}
