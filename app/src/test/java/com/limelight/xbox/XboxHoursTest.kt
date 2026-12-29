package com.limelight.xbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The plan's hours while a game of the cloud is played: DELOS's count and Microsoft's word on it. */
class XboxHoursTest {
    private var played = 0L
    private var clock = 0L
    private var wall = 1_800_000_000_000L
    private var asked = 0
    private val ended = ArrayList<CloudTime?>()
    private val before = wall / 1000 - 3_600

    private fun hours(known: CloudTime?) = XboxHours(known, { played }, { clock }, { wall }, { asked++ }, { ended += it })
    private fun time(minutes: Int, countedAt: Long? = before) = CloudTime(minutes, 600, resets = CloudReset.MONTHLY, countedAt = countedAt)
    private fun play(minutes: Int) { played += minutes * 60_000L; clock += minutes * 60_000L; wall += minutes * 60_000L }

    @Test fun itCountsDownWithTheStreamAndSaysWhenTheMinuteChanges() {
        val hours = hours(time(580))
        assertEquals(580, hours.time!!.leftMinutes)
        assertEquals("a whole minute ends at once", 1L, hours.untilNextMinute)
        played = 1
        assertEquals(579, hours.time!!.leftMinutes)
        assertEquals(60_000L, hours.untilNextMinute)
        played = 60_000
        assertEquals(579, hours.time!!.leftMinutes)
        assertEquals(1L, hours.untilNextMinute)
        played = 60_001
        assertEquals(578, hours.time!!.leftMinutes)
        assertEquals("what else is known of the plan stays", 600 to CloudReset.MONTHLY, hours.time!!.run { totalMinutes to resets })
    }

    @Test fun neverBelowZero() {
        val hours = hours(time(5))
        play(9)
        assertEquals(0, hours.time!!.leftMinutes)
        assertNull("it no longer changes", hours.untilNextMinute)
        hours.take(time(30, wall / 1000))
        assertEquals("until Microsoft gives more", 30, hours.time!!.leftMinutes)
    }

    @Test fun unknownAndUnlimitedSayNothing() {
        for (known in listOf(null, CloudTime(0, null, unlimited = true))) hours(known).run {
            assertNull(time)
            assertNull(untilNextMinute)
        }
        val hours = hours(time(60))
        hours.take(CloudTime(0, null, unlimited = true))
        assertNull(hours.time)
        val other = hours(time(60))
        other.take(null)
        assertNull("an account without hours", other.time)
    }

    @Test fun anAnswerFromBeforeTheStreamLosesWhatWasPlayed() {
        val hours = hours(null)
        play(20)
        hours.take(time(100))
        assertEquals(80, hours.time!!.leftMinutes)
        play(5)
        hours.take(time(100))
        assertEquals("the same answer again says nothing new", 75, hours.time!!.leftMinutes)
    }

    @Test fun anAnswerCountedDuringTheStreamLosesOnlyWhatCameAfter() {
        val hours = hours(time(100))
        play(30)
        hours.take(time(77, wall / 1000 - 3 * 60))
        assertEquals(74, hours.time!!.leftMinutes)
    }

    @Test fun aWrongClockOnTheDeviceTakesOffNoMoreThanWasPlayed() {
        for (wrong in listOf(-86_400L, 86_400L)) {
            played = 0
            val hours = hours(null)
            play(10)
            hours.take(time(100, wall / 1000 + wrong))
            assertEquals(if (wrong > 0) 100 else 90, hours.time!!.leftMinutes)
        }
    }

    @Test fun anAnswerThatDoesNotSayWhenIsOnlyTakenWhenItIsLess() {
        val hours = hours(time(100, null))
        play(10)
        hours.take(time(100, null))
        assertEquals(90, hours.time!!.leftMinutes)
        hours.take(time(80, null))
        assertEquals(80, hours.time!!.leftMinutes)
    }

    @Test fun itAsksAtMostEveryFewMinutes() {
        val hours = hours(time(100))
        hours.look()
        clock = XboxHours.ASK_MS - 1
        hours.look()
        assertEquals(1, asked)
        clock = XboxHours.ASK_MS
        hours.look()
        assertEquals(2, asked)
    }

    @Test fun theEndTellsWhatIsLeftOnceAndNothingChangesItAfterwards() {
        val hours = hours(time(100))
        play(10)
        hours.end()
        hours.end()
        hours.take(time(5, wall / 1000))
        hours.look()
        assertEquals(listOf(90), ended.map { it?.leftMinutes })
        assertEquals(0, asked)
    }
}
