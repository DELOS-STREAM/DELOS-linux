// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.R
import com.limelight.desktop.FakeGameStreamPc
import com.limelight.desktop.protocol.StreamRefusedException
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.shell.platform.ShellText
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.net.ConnectException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StreamStartTest {
    private val res = ShellText("en")
    private var wanted = true
    private var blocked = false
    private var waits = 0
    private val pauses = ArrayList<Long>()
    private var attempts = 0
    private val start = StreamStart({ wanted }, { blocked }, { waits++ }, { pauses += it })

    private fun <T> attempt(answer: (Int) -> T): T = start.run { answer(++attempts) }

    @Test fun aPcThatWakesUpIsAskedAgainEveryTwoSeconds() {
        val session = attempt { if (it < 3) throw ConnectException("asleep") else "session" }
        assertEquals("session", session)
        assertEquals(listOf(2_000L, 2_000L), pauses)
        assertEquals(2, waits, "the loader says each time that the PC is starting or unlocking")
    }

    @Test fun aPcThatIsStillStartingItsServiceIsAskedAgain() = FakeGameStreamPc().use { pc ->
        val ready = pc.answers.getValue("serverinfo")
        pc.answers["serverinfo"] = { pc.answers["serverinfo"] = ready; FakeGameStreamPc.Answer("starting") }
        assertTrue("PairStatus" in attempt { pc.transport.pairedServerInfo() })
        assertEquals(2, attempts)
    }

    @Test fun theThirdFailureIsATimeout() {
        val last = XmlPullParserException("garbage")
        val failure = assertFailsWith<HostUnreachableException> { attempt { throw if (it == 3) last else IOException("no answer") } }
        assertEquals(3, attempts)
        assertEquals(-408, failure.errorCode)
        assertSame(last, failure.cause)
        val text = StreamStart.describe(res, "Test game", failure, "TCP 47984")
        assertEquals(res.getString(R.string.stream_result_timeout), text.sentence)
        assertTrue("TCP 47984" in text.details)
    }

    @Test fun aNetworkThatBlocksThePortsEndsTheStartAtOnce() {
        blocked = true
        val failure = assertFailsWith<HostUnreachableException> { attempt { throw IOException("no answer") } }
        assertEquals(1, attempts)
        assertEquals(res.getString(R.string.stream_result_blocked), StreamStart.describe(res, "Test game", failure, null).sentence)
    }

    @Test fun aRefusalIsNotAskedAgain() {
        assertFailsWith<StreamRefusedException> { attempt { throw StreamRefusedException(R.string.conn_app_minimized, reason = "525") } }
        assertFailsWith<HostHttpResponseException> { attempt { throw HostHttpResponseException(401, "Unauthorized") } }
        assertEquals(2, attempts)
        assertEquals(emptyList<Long>(), pauses)
    }

    @Test fun aStreamThatWasLeftIsNotAskedForAgain() {
        assertFailsWith<ConnectException> { attempt { wanted = false; throw ConnectException("the transport was closed") } }
        assertEquals(1, attempts)
        assertEquals(0, waits)
    }

    @Test fun thePlayerReadsAndroidsMessages() {
        val unauthorized = StreamStart.describe(res, "Test game", HostHttpResponseException(401, "Unauthorized"), null)
        assertEquals(res.getString(R.string.stream_result_unauthorized), unauthorized.sentence)
        assertTrue(res.getString(R.string.stream_result_unauthorized_details) in unauthorized.details)

        val czech = ShellText("cs")
        val foreign = StreamStart.describe(czech, "Test game", StreamRefusedException(R.string.conn_quit_foreign, 599, reason = "foreign"), null)
        assertEquals(czech.getString(R.string.conn_quit_foreign, 599), foreign.sentence)
        assertTrue("599" in foreign.sentence)

        // An unknown status: the general sentence, the PC's own words in the details
        val other = StreamStart.describe(res, "Test game", HostHttpResponseException(503, "Encoder failed"), null)
        assertEquals(res.getString(R.string.stream_result_connecting), other.sentence)
        assertTrue("Encoder failed" in other.details)
    }
}
