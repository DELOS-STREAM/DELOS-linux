package com.limelight.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateScheduleTest {
    private val hour = 3_600_000L
    private val day = 24 * hour

    @Test fun laterHidesTheSameVersionForThreeDays() {
        val now = 5_000_000_000L
        val until = UpdateSchedule.laterUntil(now)
        assertTrue(UpdateSchedule.hidden(now + 2 * day, "v1.1.0", "v1.1.0", until))
        assertFalse(UpdateSchedule.hidden(now + 3 * day, "v1.1.0", "v1.1.0", until))
    }

    @Test fun aNewerVersionShowsAtOnce() {
        val now = 5_000_000_000L
        assertFalse(UpdateSchedule.hidden(now + hour, "v1.2.0", "v1.1.0", UpdateSchedule.laterUntil(now)))
        assertFalse(UpdateSchedule.hidden(now, "v1.2.0", null, 0))
    }

    @Test fun aLaterFarInTheFutureBecauseOfAClockChangeDoesNotHide() {
        assertFalse(UpdateSchedule.hidden(1_000L, "v1.1.0", "v1.1.0", 1_000L + 400 * day))
    }

    @Test fun aReturnSoonAfterACheckWaitsForTheRestOfTheQuarterHour() {
        val last = 10 * hour
        assertTrue(UpdateSchedule.nextCheckIn(last + 5, last) == UpdateSchedule.RECHECK_WHILE_OPEN_MS - 5)
        assertTrue(UpdateSchedule.nextCheckIn(last + UpdateSchedule.RECHECK_WHILE_OPEN_MS, last) == 0L)
    }

    @Test fun theFirstCheckAndAClockSetBackCheckAtOnce() {
        assertTrue(UpdateSchedule.nextCheckIn(10 * hour, 0L) == 0L)
        assertTrue(UpdateSchedule.nextCheckIn(9 * hour, 10 * hour) == 0L)
    }
}
