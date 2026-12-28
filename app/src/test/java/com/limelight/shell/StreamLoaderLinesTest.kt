package com.limelight.shell

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.ps.remote.PsRemoteStep
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The funny loader lines of internet play: each step has its own set, and a step told again gets the next line of its set. */
@RunWith(RobolectricTestRunner::class)
class StreamLoaderLinesTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources

    @After fun reset() = StreamLoader.resetLines()

    @Test fun everyInternetStepTellsALineOfItsOwnSetNotItsStageName() {
        val sets = mapOf(
            PsRemoteStep.SIGN_IN to R.array.stream_loader_lines_ps_internet_sign_in,
            PsRemoteStep.FIND to R.array.stream_loader_lines_ps_internet_find,
            PsRemoteStep.SESSION to R.array.stream_loader_lines_ps_internet_session,
            PsRemoteStep.NAT to R.array.stream_loader_lines_ps_internet_nat,
            PsRemoteStep.WAKE to R.array.stream_loader_lines_ps_internet_wake,
            PsRemoteStep.CTRL_HOLE to R.array.stream_loader_lines_ps_internet_hole,
            PsRemoteStep.REGISTER to R.array.stream_loader_lines_ps_internet_register,
            PsRemoteStep.CTRL to R.array.stream_loader_lines_ps_internet_ctrl,
            PsRemoteStep.DATA_HOLE to R.array.stream_loader_lines_ps_internet_hole,
            PsRemoteStep.SWITCH to R.array.stream_loader_lines_ps_internet_switch,
        )
        assertEquals(PsRemoteStep.entries.toSet(), sets.keys)
        for ((step, set) in sets) {
            val options = res.getStringArray(set).map { String.format(it, "PS5") }
            // As the stream activity passes it on: "Starting <stage>"
            val line = StreamLoader.lineFor(res, "Starting ${step.stage}", "PS5")
            assertTrue("$step: $line", line in options)
            assertFalse(line.contains("ps internet"))
        }
    }

    @Test fun aStepToldAgainRotatesThroughItsSet() {
        val options = res.getStringArray(R.array.stream_loader_lines_ps_internet_hole).map { String.format(it, "PS5") }
        // Both holes share one set: the second hole does not repeat the first one's line
        val told = listOf(PsRemoteStep.CTRL_HOLE, PsRemoteStep.DATA_HOLE, PsRemoteStep.CTRL_HOLE).map { StreamLoader.lineFor(res, it.stage, "PS5") }
        assertEquals(options.toSet(), told.toSet())
        val first = options.indexOf(told[0])
        assertEquals(listOf(0, 1, 2).map { options[(first + it) % options.size] }, told)
    }

    @Test fun anXboxStreamTellsTheLinesOfItsOwnStages() {
        for ((stage, set) in mapOf(com.limelight.xbox.XboxConnection.STAGE_SESSION to R.array.stream_loader_lines_xbox_session,
            com.limelight.xbox.XboxConnection.STAGE_WAKE to R.array.stream_loader_lines_xbox_wake,
            com.limelight.xbox.XboxConnection.STAGE_CONNECTION to R.array.stream_loader_lines_xbox_connection)) {
            assertTrue(stage, StreamLoader.lineFor(res, "Starting $stage", "XB") in res.getStringArray(set).map { String.format(it, "XB") })
        }
    }
}
