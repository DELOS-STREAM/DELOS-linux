package com.limelight.shell.ps

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Microphone row of a console's settings and Android's permission. */
class PsMicrophoneRowTest {
    @Test fun theRowIsOnOnlyWhileAndroidPermitsIt() {
        assertTrue(PsSettingsLogic.microphoneOn(true, permitted = true))
        assertFalse("the console hears nothing", PsSettingsLogic.microphoneOn(true, permitted = false))
        assertFalse(PsSettingsLogic.microphoneOn(false, permitted = true))
        assertFalse(PsSettingsLogic.microphoneOn(null, permitted = true))
    }

    @Test fun onlyARefusalForGoodSaysWhereToAllowIt() {
        assertTrue(saysWhereToAllow(granted = false, asksAgain = false))
        assertFalse("the next press asks again", saysWhereToAllow(granted = false, asksAgain = true))
        assertFalse(saysWhereToAllow(granted = true, asksAgain = false))
    }
}
