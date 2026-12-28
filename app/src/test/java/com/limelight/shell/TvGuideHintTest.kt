package com.limelight.shell

import android.content.Context
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.screens.PadKind
import com.limelight.shell.screens.TutorialDevice
import com.limelight.shell.screens.TutorialInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A TV's controller hints name Guide like every other device (DELOS-android#320: most TVs pass Guide and PS to the app), with the
 * line that a few TVs keep the button, where the controller's Back sends it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class])
class TvGuideHintTest {
    private lateinit var res: Resources
    private val xboxTv = TutorialDevice(tv = true, touchscreen = false, pad = PadKind.XBOX, deviceBack = false)
    private val dualSenseTv = TutorialDevice(tv = true, touchscreen = false, pad = PadKind.PLAYSTATION, deviceBack = false)

    @Before fun setUp() {
        res = ApplicationProvider.getApplicationContext<Context>().resources
    }

    @Test fun theGuideHintNamesGuideOnATv() {
        val hint = guideHint(res, TutorialInput.CONTROLLER, xboxTv)!!
        assertEquals(res.getString(R.string.hint_guide_title), hint.text)
        assertEquals(listOf(res.getString(R.string.hint_guide_pc)), hint.rows.map { it.text })
        assertEquals(res.getString(R.string.hint_guide_note_tv), hint.note)
    }

    @Test fun theTvLineIsOnlyOnATv() {
        assertNull(guideHint(res, TutorialInput.CONTROLLER, xboxTv.copy(tv = false))!!.note)
    }

    /** Back reaches the stream under the hint that names it: a tap is Guide, with the preference off a hold is. */
    @Test fun aHandheldsBackIsNamedForGuide() {
        val handheld = xboxTv.copy(tv = false, touchscreen = true, pad = PadKind.HANDHELD)
        val hint = guideHint(res, TutorialInput.CONTROLLER, handheld)!!
        assertEquals(listOf(res.getString(R.string.hint_guide_back)), hint.rows.map { it.text })
        assertEquals(true, hint.backIsAction)
        assertNull(hint.note)
        val older = guideHint(res, TutorialInput.CONTROLLER, handheld.copy(windowsBack = false))!!
        assertEquals(listOf(res.getString(R.string.hint_guide_handheld)), older.rows.map { it.text })
        assertEquals(res.getString(R.string.hint_windows_back), older.note)
        assertEquals(false, guideHint(res, TutorialInput.CONTROLLER, xboxTv)!!.backIsAction)
        assertEquals(res.getString(R.string.hint_ps_press_back), playStationHint(res, TutorialInput.CONTROLLER, handheld)!!.rows.first().text)
    }

    /** What every player has, whatever is recorded beside it. */
    @Test fun theFirstStreamNamesSelectAndStart() {
        for (device in listOf(xboxTv, dualSenseTv, xboxTv.copy(tv = false, pad = PadKind.HANDHELD))) {
            assertEquals(res.getString(R.string.hint_stream_chord, "Select + Start"), streamHint(res, TutorialInput.CONTROLLER, device).text)
        }
        assertEquals(true, streamHint(res, TutorialInput.REMOTE, xboxTv).backIsAction)
    }

    @Test fun thePlayStationHintNamesPsOnATv() {
        val ps = res.getString(R.string.hint_ps_ps)
        val dualSense = playStationHint(res, TutorialInput.CONTROLLER, dualSenseTv)!!
        assertEquals(listOf(ps), dualSense.rows.map { it.result })
        assertEquals(res.getString(R.string.hint_ps_note_tv), dualSense.note)
        val xbox = playStationHint(res, TutorialInput.CONTROLLER, xboxTv)!!
        assertEquals(listOf(ps, res.getString(R.string.hint_ps_touchpad), res.getString(R.string.hint_ps_create)), xbox.rows.map { it.result })
        assertEquals(res.getString(R.string.hint_ps_note_tv), xbox.note)
    }

    @Test fun onAnXboxOnlyADeviceWithABackOfItsOwnIsToldWhatItDoes() {
        val handheld = TutorialDevice(tv = false, touchscreen = true, pad = PadKind.HANDHELD, deviceBack = true)
        assertEquals(res.getString(R.string.hint_xbox_back), xboxHint(res, TutorialInput.CONTROLLER, handheld)!!.text)
        assertEquals(res.getString(R.string.hint_xbox_back_touch), xboxHint(res, TutorialInput.TOUCH, handheld)!!.text)
        assertNull(xboxHint(res, TutorialInput.CONTROLLER, xboxTv))
        // The menu's hint names buttons, never the Back that is the XBOX button now
        val menu = streamHint(res, TutorialInput.CONTROLLER, handheld)
        assertEquals(false, menu.backIsAction)
        assertEquals(false, "{B}" in menu.text)
    }
}
