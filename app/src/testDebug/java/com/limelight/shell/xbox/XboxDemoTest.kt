package com.limelight.shell.xbox

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.limelight.shell.Screen
import com.limelight.shell.ScreenPreviews
import com.limelight.shell.ShellState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What the XBOX side of a debug build shows: the account itself, unless a tester switched the demo on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class XboxDemoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun start(intent: Intent = Intent()) = ScreenPreviews.from(intent, ShellState(Screen.Start))

    @After fun off() {
        XboxDebug.showDemo(false)
        XboxDebug.on = false
    }

    /** A device without an account must be able to sign in (the owner's Thor, 2026-12-29). */
    @Test fun aNormalStartWithoutAnAccountOffersTheSignIn() {
        assertNull("the shell itself, no preview", start())
        assertNull(XboxWorld.preview)
        val source = XboxWorld.source(context)
        assertTrue("signed in although nobody is", source.account.value.signedIn != true)
        assertNull(source.account.value.profile)
        assertEquals(emptyList<Any>(), source.kept.value)
    }

    @Test fun theDemoIsThereWhileItIsSwitchedOnAndTheAccountRightAfter() {
        start()
        val account = XboxWorld.source(context)
        XboxDebug.showDemo(true)
        assertTrue(XboxDebug.on)
        assertTrue(XboxWorld.source(context) !== account && XboxWorld.source(context).kept.value.isNotEmpty())
        assertNotNull(XboxWorld.library(context))
        start()
        assertNotNull("the shell made anew in the same run keeps it", XboxWorld.preview)
        XboxDebug.showDemo(false)
        assertTrue(XboxWorld.source(context) === account)
        assertNull(XboxWorld.previewLibrary)
        start()
        assertNull(XboxWorld.preview)
    }

    @Test fun aScreenPreviewBringsItsOwnSourceAndSwitchesNoDemoOn() {
        assertNotNull(start(Intent().putExtra("preview_screen", "start").putExtra("preview_xbox_tab", true)))
        assertNotNull(XboxWorld.preview)
        assertFalse(XboxDebug.demoOn)
        start()
        assertNull("the next normal start has nothing of it", XboxWorld.preview)
    }
}
