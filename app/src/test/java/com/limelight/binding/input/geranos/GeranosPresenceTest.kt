package com.limelight.binding.input.geranos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When DELOS Geranos is over a stream: its switch, a controller that comes and goes, and the stream menu. */
class GeranosPresenceTest {
    private fun GeranosPresence.goes(left: Int = 0) { assertTrue("waits", seen(left)); settled() }

    @Test fun theStartIsWhatTheSwitchesAndTheControllersSay() {
        for (on in listOf(false, true)) for (onlyWithout in listOf(false, true)) for (controllers in 0..2)
            assertEquals("$on $onlyWithout $controllers", on && !(onlyWithout && controllers > 0), GeranosPresence(on, onlyWithout, controllers).shown)
    }

    @Test fun aControllerTakesThemAwayAtOnceAndTheLastOneBringsThemBackOnceItStaysAway() {
        val presence = GeranosPresence(on = true, onlyWithout = true, controllers = 0)
        assertFalse(presence.seen(1))
        assertFalse(presence.shown)
        assertFalse(presence.seen(2))
        presence.goes(left = 1)
        assertFalse("one is still there", presence.shown)
        assertTrue(presence.seen(0))
        assertFalse("not yet", presence.shown)
        presence.settled()
        assertTrue(presence.shown)
    }

    @Test fun aControllerThatIsBackInTimeChangesNothing() {
        val presence = GeranosPresence(on = true, onlyWithout = true, controllers = 1)
        presence.choose(true)
        // Our USB driver takes it from Android, or Bluetooth drops for a moment
        assertTrue(presence.seen(0))
        assertFalse(presence.seen(1))
        presence.settled()
        assertTrue("the menu's choice too", presence.shown)
        assertFalse(GeranosPresence(on = true, onlyWithout = true, controllers = 1).apply { seen(0); seen(1); settled() }.shown)
    }

    @Test fun offTheyNeverComeAndBesideAControllerTheyStayWhereThePlayerWantsThat() {
        val off = GeranosPresence(on = false, onlyWithout = true, controllers = 1)
        off.goes()
        assertFalse(off.shown)
        val always = GeranosPresence(on = true, onlyWithout = false, controllers = 0)
        always.seen(1)
        assertTrue(always.shown)
        always.onlyWithout = true
        assertFalse("at once", always.shown)
        always.onlyWithout = false
        assertTrue(always.shown)
    }

    @Test fun theMenuShowsThemBesideAControllerUntilOneComesOrGoes() {
        for (next in listOf(0, 2)) {
            val presence = GeranosPresence(on = true, onlyWithout = true, controllers = 1)
            presence.choose(true)
            assertTrue(presence.shown)
            if (presence.seen(next)) presence.settled()
            assertEquals("$next controllers", next == 0, presence.shown)
        }
    }

    @Test fun hidingThemAgainBesideAControllerLeavesTheSwitchAsItWas() {
        val on = GeranosPresence(on = true, onlyWithout = true, controllers = 1)
        on.choose(true); on.choose(false)
        assertTrue(on.on && !on.shown)
        on.goes()
        assertTrue("they still come without the controller", on.shown)
        val off = GeranosPresence(on = false, onlyWithout = true, controllers = 1)
        off.choose(true)
        assertTrue(off.on && off.shown)
        off.choose(false)
        assertFalse(off.on || off.shown)
    }

    @Test fun theMenusSwitchIsTheSettingWhereNoControllerDecides() {
        val presence = GeranosPresence(on = false, onlyWithout = true, controllers = 0)
        presence.choose(true)
        assertTrue(presence.on && presence.shown)
        presence.choose(false)
        assertFalse(presence.on || presence.shown)
        // Turned on beside a controller they stay on for good: the controller's going is where the choice ends
        val beside = GeranosPresence(on = false, onlyWithout = true, controllers = 1)
        beside.choose(true)
        beside.seen(2)
        assertTrue(beside.on && !beside.shown)
    }
}
