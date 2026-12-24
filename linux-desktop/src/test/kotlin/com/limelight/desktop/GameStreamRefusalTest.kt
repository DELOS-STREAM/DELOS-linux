// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.R
import com.limelight.desktop.FakeGameStreamPc.Companion.ok
import com.limelight.desktop.FakeGameStreamPc.Companion.refused
import com.limelight.desktop.protocol.LinuxGameStreamTransport.ExistingGameAction
import com.limelight.desktop.protocol.LinuxPendingSession
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.desktop.protocol.StreamRefusedException
import com.limelight.nvstream.http.HostHttpResponseException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** What the PC refuses at a stream's start, as NvConnection and NvHTTP tell it apart on Android. */
class GameStreamRefusalTest {
    private fun FakeGameStreamPc.start(hdr: Boolean = false): LinuxPendingSession =
        transport.prepareSession(game, LinuxStreamRequest(hdr = hdr), "", ExistingGameAction.QUIT_AND_LAUNCH)

    private fun FakeGameStreamPc.refusal(): StreamRefusedException = assertFailsWith<StreamRefusedException> { start() }

    @Test fun aRefusedPairingIsNeverAskedAgainOverPlainHttp() = FakeGameStreamPc().use { pc ->
        // Sunshine's own refusal is an HTTP status; Vibepollo sends it in the reply
        for (answer in listOf(FakeGameStreamPc.Answer("", 401), refused(401, "The client is not authorized"))) {
            pc.answers["serverinfo"] = { answer }
            assertEquals(401, assertFailsWith<HostHttpResponseException> { pc.start() }.errorCode)
        }
        assertEquals(emptyList<String>(), pc.plainRequests)
        assertFalse("launch" in pc.commands())
    }

    @Test fun aRefusedLaunchKeepsItsStatus() = FakeGameStreamPc().use { pc ->
        pc.answers["launch"] = { refused(401, "The client is not authorized") }
        assertEquals(401, assertFailsWith<HostHttpResponseException> { pc.start() }.errorCode)
    }

    @Test fun aPcThatForgotThisDeviceSaysItIsNotPaired() = FakeGameStreamPc().use { pc ->
        pc.answers["serverinfo"] = { ok("<appversion>7.1.431</appversion><PairStatus>0</PairStatus><state>SUNSHINE_SERVER_FREE</state>") }
        assertEquals(R.string.conn_not_paired, pc.refusal().text)
    }

    @Test fun aSessionOfAnotherDeviceAndAMinimisedGameHaveTheirOwnMessages() = FakeGameStreamPc().use { pc ->
        pc.runningGame = 42
        pc.answers["resume"] = { refused(470, "Session belongs to another client") }
        pc.refusal().let { assertEquals(R.string.conn_resume_foreign to listOf<Any>(470), it.text to it.args.toList()) }
        pc.answers["resume"] = { refused(525, "The app is minimized") }
        assertEquals(R.string.conn_app_minimized, pc.refusal().text)
        // The same codes without a running game are no session of anyone's
        pc.runningGame = 0
        pc.answers["launch"] = { refused(470, "?") }
        assertEquals(470, assertFailsWith<HostHttpResponseException> { pc.start() }.errorCode)
    }

    @Test fun aRunningGameThatCannotBeQuitStopsTheLaunch() = FakeGameStreamPc().use { pc ->
        pc.runningGame = 7
        pc.answers["cancel"] = { ok("<cancel>1</cancel>") }
        pc.refusal().let { assertEquals(R.string.conn_quit_foreign to listOf<Any>(599), it.text to it.args.toList()) }
        pc.answers["cancel"] = { ok("<cancel>0</cancel>") }
        assertEquals(R.string.conn_quit_failed, pc.refusal().text)
        assertFalse("launch" in pc.commands())
    }

    @Test fun aPcThatStartsNothingSaysSo() = FakeGameStreamPc().use { pc ->
        pc.answers["launch"] = { ok("<gamesession>0</gamesession>") }
        assertEquals(R.string.conn_launch_failed, pc.refusal().text)
        pc.runningGame = 42
        pc.answers["resume"] = { ok("<resume>0</resume>") }
        assertEquals(R.string.conn_resume_failed, pc.refusal().text)
    }
}
