package com.limelight.xbox

import com.limelight.R
import com.limelight.shell.xbox.XboxSettingsTab
import com.limelight.shell.xbox.planHelp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Every plan the library can name has its picture, and one it cannot name has none. */
class XboxPlanPictureTest {
    private fun of(code: String) = XboxPlanPicture.of(XboxLiveLibrary.plan(setOf(code)))

    @Test fun onlyUltimateGetsMoreThanFullHd() {
        assertEquals(XboxPlanPicture(1440, 30), of("XGPULTIMATE"))
        for (code in listOf("XGPPREMIUM", "XGPSTANDARD", "XGPESSENTIAL", "XGPCORE", "XGPSTARTER")) assertEquals(code, XboxPlanPicture(1080, 12), of(code))
    }

    @Test fun theSettingsSayWhatThePlanGivesAndANeutralSentenceWithoutOne() {
        assertEquals(R.string.xbox_settings_resolution_plan, planHelp(of("XGPSTARTER")))
        assertEquals("nothing better to point at", R.string.xbox_settings_resolution_best_plan, planHelp(of("XGPULTIMATE")))
        assertEquals(R.string.xbox_settings_resolution_any_plan, planHelp(null))
        fun note(best: XboxPlanPicture?) = XboxSettingsTab.kind(best).bitrate.run { note to noteValue }
        assertEquals(R.string.xbox_settings_bitrate_plan to 12, note(of("XGPSTARTER")))
        assertEquals(R.string.xbox_settings_bitrate_note to 0, note(null))
    }

    @Test fun withoutTheCloudTheSettingsDoNotSpeakOfIt() {
        for (best in listOf(null, of("XGPSTARTER"), of("XGPULTIMATE"))) {
            assertNull(planHelp(best, cloud = false))
            assertNull(XboxSettingsTab.kind(best, cloud = false).bitrate.note)
        }
    }

    @Test fun aPlanThatIsNotKnownPromisesNothing() {
        assertNull(XboxPlanPicture.of(null))
        assertNull(of("SOMETHINGNEW"))
    }
}
