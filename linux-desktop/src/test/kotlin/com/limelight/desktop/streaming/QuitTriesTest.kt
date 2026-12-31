// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuitTriesTest {
    private var now = 0L

    private fun run(quit: () -> Boolean) = QuitTries.run({ now }, { now += it }, quit)

    /** Every later stream waits for the tries. */
    @Test fun aSleepingPcIsNotAskedForMinutes() {
        val result = run { now += 30_000; throw SocketTimeoutException("timeout") }
        assertFalse(result.quit)
        assertNull(result.refusal, "the app's own words say it")
        assertTrue(now <= 65_000, "$now ms")
    }

    @Test fun aPcThatIsStillEndingTheStreamIsAskedAgain() {
        var asked = 0
        assertTrue(run { ++asked == 4 }.quit)
        assertEquals(4, asked)
    }

    @Test fun whatThePcSaidLastIsShown() {
        var asked = 0
        assertEquals("busy", run { throw IOException(if (++asked < 12) "early" else "busy") }.refusal)
        assertEquals(12, asked)
    }
}
