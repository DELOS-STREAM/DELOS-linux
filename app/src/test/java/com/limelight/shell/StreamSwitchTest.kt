package com.limelight.shell

import android.content.Intent
import com.limelight.DelosStreamActivity
import com.limelight.ps.PsConnection
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.shell.xbox.XBOX_CONSOLE_EXTRA
import com.limelight.shell.xbox.XBOX_PRODUCT_EXTRA
import com.limelight.utils.ExternalDisplayControlActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Another game started while a stream runs in Picture-in-Picture or on an external display. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class])
class StreamSwitchTest {
    private fun game(pc: String, app: Int) = Intent().putExtra(DelosStreamActivity.EXTRA_PC_UUID, pc).putExtra(DelosStreamActivity.EXTRA_APP_ID, app)
    private fun playStation(id: String) = Intent().putExtra(PsConnection.EXTRA_CONSOLE, id)
    private fun cloud(product: String) = Intent().putExtra(XBOX_CONSOLE_EXTRA, "cloud").putExtra(XBOX_PRODUCT_EXTRA, product)

    @After fun tearDown() { DelosStreamActivity.instance = null }

    @Test fun anotherGamePcOrConsoleIsAnotherStream() {
        assertTrue(StreamSwitch.isOther(game("pc", 1), game("pc", 2)))
        assertTrue(StreamSwitch.isOther(game("pc", 1), game("other", 1)))
        assertTrue(StreamSwitch.isOther(game("pc", 1), playStation("ps5")))
        assertTrue(StreamSwitch.isOther(playStation("ps5"), game("pc", 1)))
        assertTrue(StreamSwitch.isOther(playStation("ps5"), playStation("ps4")))
        assertTrue(StreamSwitch.isOther(cloud("a"), cloud("b")))
    }

    @Test fun theSameStreamAndAnIntentThatStartsNoneAreNot() {
        assertFalse(StreamSwitch.isOther(game("pc", 1), game("pc", 1)))
        assertFalse(StreamSwitch.isOther(playStation("ps5"), playStation("ps5")))
        assertFalse(StreamSwitch.isOther(cloud("a"), cloud("a")))
        // The companion screen gives the stream the focus back with an empty one
        assertFalse(StreamSwitch.isOther(game("pc", 1), Intent()))
    }

    private fun running(external: Boolean = false) = Robolectric.buildActivity(DelosStreamActivity::class.java, game("pc", 1)).get()
        .also { ReflectionHelpers.setField(it, "onExternalDisplay", external) }

    private fun deliver(activity: android.app.Activity, intent: Intent) {
        ReflectionHelpers.callInstanceMethod<Any?>(activity, "onNewIntent", ClassParameter.from(Intent::class.java, intent))
    }

    @Test fun theChosenGameStartsAndTheOldStreamEnds() {
        val stream = running()
        deliver(stream, game("pc", 1))
        assertFalse("its window came back", stream.isFinishing)
        assertNull(shadowOf(stream).nextStartedActivity)
        deliver(stream, game("pc", 2))
        assertTrue(stream.isFinishing)
        assertEquals(2, shadowOf(stream).nextStartedActivity.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, 0))
    }

    @Test fun onAnExternalDisplayTheNextStartWaitsForTheStreamToBeGone() {
        val stream = running(external = true)
        DelosStreamActivity.instance = stream
        val control = Robolectric.buildActivity(ExternalDisplayControlActivity::class.java).get()
        deliver(control, Intent())
        assertFalse("brought to the front again", stream.isFinishing)
        val start = Intent().putExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT, game("pc", 2))
        deliver(control, start)
        assertTrue(stream.isFinishing)
        assertNull(shadowOf(stream).nextStartedActivity)
        assertEquals(start, ReflectionHelpers.getField<Intent>(stream, "nextStream"))
    }
}
