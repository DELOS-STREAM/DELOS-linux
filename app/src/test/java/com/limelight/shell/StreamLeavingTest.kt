package com.limelight.shell

import com.limelight.DelosStreamActivity
import com.limelight.console.ConsoleConnection
import com.limelight.shadows.ShadowMoonBridge
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The player leaves a stream and the screen goes off (or Home is pressed) while the portal still plays: what was chosen counts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class])
class StreamLeavingTest {
    private val game = Robolectric.buildActivity(DelosStreamActivity::class.java).get()

    @After fun tearDown() = StreamExit.quitEnded(game)

    private fun quits() = ReflectionHelpers.getField<Boolean>(game, "quitOnStop")

    @Test fun quitGameCountsFromTheChoiceOn() {
        game.playerLeaves(true)
        assertTrue("the stream's stop quits the game", quits())
        assertTrue(StreamExit.quitting)
    }

    @Test fun disconnectQuitsNothing() {
        game.playerLeaves(false)
        assertFalse(quits())
        assertFalse(StreamExit.quitting)
    }

    private fun pausedConsole(): ConsoleConnection {
        val console = mock(ConsoleConnection::class.java)
        ReflectionHelpers.setField(game, "conn", console)
        // The stream's own part runs first; the framework's then fails, since creating the activity would start a whole stream
        runCatching { ReflectionHelpers.callInstanceMethod<Any?>(game, "onPause") }
        return console
    }

    @Test fun aConsoleStreamLeftInTheBackgroundIsKept() {
        verify(pausedConsole()).parkOnStop = true
    }

    @Test fun aConsoleStreamThePlayerLeftIsNot() {
        game.playerLeaves(false)
        verify(pausedConsole()).parkOnStop = false
    }
}
