package com.limelight.binding.input.geranos

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.input.ControllerHandler
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shadows.ShadowMoonBridge
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** DELOS Geranos over a running stream: what a controller, the stream menu and Picture-in-Picture do to its controls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class])
class GeranosOnStreamTest {
    private val prefs = PreferenceConfiguration.readPreferences(ApplicationProvider.getApplicationContext<Context>())
    private val log = mutableListOf<String>()
    private var there = 0
    private var listener: Runnable? = null
    private val pads = mock(ControllerHandler::class.java) { call ->
        when (call.method.name) {
            "getControllers" -> there
            "setControllersListener" -> { listener = call.getArgument(0); null }
            "setTouchControlsUp" -> { log += "player ${call.getArgument<Boolean>(0)}"; null }
            else -> null
        }
    }

    private fun stream(on: Boolean = true, onlyWithout: Boolean = true, controllers: Int = 0, still: Boolean = false, awaited: Boolean = false): GeranosOnStream {
        prefs.setGeranos(prefs.geranosValues + mapOf(GeranosPrefs.ENABLED to on, GeranosPrefs.ONLY_WITHOUT to onlyWithout))
        there = controllers
        return GeranosOnStream(prefs, pads, ::controls, still, { log += "moved" }).also { it.start(awaited) }
    }

    private fun controls(): GeranosControls {
        var shown = false
        return mock(GeranosControls::class.java) { call ->
            when (call.method.name) {
                "show" -> { shown = true; log += "show ${call.arguments.firstOrNull() ?: false}"; null }
                "hide" -> { if (call.arguments[0] == false) shown = false; log += "hide ${call.arguments.toList()}"; null }
                "isShown" -> shown
                "attach" -> { log += "attach"; null }
                else -> null
            }
        }
    }

    private fun controllers(count: Int) { there = count; listener!!.run() }
    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun told() = log.toList().also { log.clear() }

    @Test fun aControllerTakesThemAwayAndItsGoingBringsThemBackAfterAWhile() {
        val touch = stream()
        assertEquals("at the start without a motion", listOf("attach", "player true", "show false", "moved"), told())
        controllers(1)
        assertEquals("let go as player 1", listOf("hide [false, true]", "player false", "moved"), told())
        controllers(0)
        pass(GeranosPresence.SETTLE_MS - 1)
        assertTrue(told().isEmpty() && !touch.isShown)
        pass(1)
        assertEquals(listOf("player true", "show true", "moved"), told())
    }

    @Test fun aTakeoverByTheUsbDriverShowsNothingInBetween() {
        val touch = stream(controllers = 1)
        assertEquals("in their place already", listOf("attach"), told())
        controllers(0); pass(1_000); controllers(1); pass(10_000)
        assertTrue(told().isEmpty() && !touch.isShown)
    }

    @Test fun aUsbControllerThatIsAwaitedHasItsTime() {
        val late = stream(awaited = true)
        assertFalse(late.isShown)
        pass(GeranosPresence.SETTLE_MS)
        assertTrue("it never came", late.isShown)
        val intime = stream(awaited = true)
        controllers(1); pass(10_000)
        assertFalse(intime.isShown)
    }

    @Test fun theMenusSwitchIsStoredOnlyWhereItIsASetting() {
        val touch = stream(controllers = 1)
        assertFalse("shown for now", touch.set(GeranosPrefs.ENABLED, true))
        assertTrue(touch.isShown && prefs.geranos)
        assertFalse(touch.set(GeranosPrefs.ENABLED, false))
        assertTrue(!touch.isShown && prefs.geranos)
        assertTrue(touch.set(GeranosPrefs.ONLY_WITHOUT, false))
        assertTrue("beside the controller", touch.isShown)
        assertTrue(touch.set(GeranosPrefs.ENABLED, false))
        assertFalse(touch.isShown || prefs.geranos)
        assertTrue(touch.set(GeranosPrefs.SIZE, 90))
        assertEquals(.9f, prefs.geranosSettings.size, 0f)
    }

    @Test fun offAtTheStartTheyAreMadeOnceTheMenuTurnsThemOn() {
        val touch = stream(on = false, still = true)
        assertTrue(told().isEmpty())
        assertTrue(touch.set(GeranosPrefs.ENABLED, true))
        assertEquals("reduced motion", listOf("player true", "show false", "moved"), told())
    }

    @Test fun inPictureInPictureTheyWaitAndThenFollowWhatHappenedMeanwhile() {
        val touch = stream()
        told()
        touch.pictureInPicture(true)
        assertEquals(listOf("hide [true, false]"), told())
        touch.pictureInPicture(false)
        assertEquals(listOf("show false"), told())
        touch.pictureInPicture(true); told()
        controllers(1)
        assertTrue(told().isEmpty())
        touch.pictureInPicture(false)
        assertEquals(listOf("hide [false, false]", "player false", "moved"), told())
    }

    @Test fun afterTheStreamNothingBringsThemBack() {
        val touch = stream(controllers = 1)
        controllers(0)
        touch.end()
        assertEquals(null, listener)
        pass(10_000)
        assertFalse(touch.isShown)
    }
}
