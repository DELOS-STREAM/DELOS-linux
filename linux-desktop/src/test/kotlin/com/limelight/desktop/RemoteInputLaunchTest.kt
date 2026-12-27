// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.FakeGameStreamPc.Companion.refused
import com.limelight.desktop.protocol.LinuxGameStreamTransport.ExistingGameAction
import com.limelight.desktop.protocol.LinuxGameStreamTransport.GameStreamApp
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.NvApp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The hosts' two Remote Input entries: known by their UUID, and started without quitting what runs on the PC (NvConnection.launchStep). */
class RemoteInputLaunchTest {
    private val entries = listOf("8CB5C136-DA67-4F99-B4A1-F9CD35005CF4", "9a1c5a25-58fe-40e0-b9aa-7d3f00000006")
        .flatMap { listOf(it.uppercase(), it.lowercase()) }

    private fun FakeGameStreamPc.start(uuid: String, action: ExistingGameAction = ExistingGameAction.QUIT_AND_LAUNCH) =
        transport.prepareSession(GameStreamApp(5, 0, "Remote Input", uuid, false), LinuxStreamRequest(), "", action)

    @Test fun bothEntriesAreKnownByTheirUuidAloneInEitherCase() {
        for (uuid in entries) assertTrue(NvApp.isInputOnly(uuid), uuid)
        // Remote Monitor has a picture
        assertFalse(NvApp.isInputOnly("9a1c5a25-58fe-40e0-b9aa-7d3f00000005"))
        assertFalse(NvApp("Remote Input", "11111111-2222-3333-4444-555555555555", 5, false).isInputOnly)
        assertFalse(NvApp.isInputOnly(null))
    }

    @Test fun remoteInputIsLaunchedBesideARunningGameWithoutQuittingIt() = FakeGameStreamPc().use { pc ->
        for (uuid in entries) for (action in ExistingGameAction.entries) {
            pc.runningGame = 7
            pc.requests.clear()
            assertEquals("launch", pc.start(uuid, action).verb, uuid)
            assertFalse("cancel" in pc.commands(), "$uuid quit the running game")
            assertTrue("appuuid=$uuid" in pc.requests.single { it.startsWith("launch") })
            assertEquals(7, pc.runningGame)
        }
    }

    @Test fun aRunningRemoteInputIsResumed() = FakeGameStreamPc().use { pc ->
        pc.runningGame = 5
        assertEquals("resume", pc.start(entries.first()).verb)
        assertFalse("cancel" in pc.commands())
    }

    @Test fun aRefusedLaunchBesideAGameIsNoMessageAboutThatGame() = FakeGameStreamPc().use { pc ->
        pc.runningGame = 7
        pc.answers["launch"] = { refused(470, "?") }
        assertEquals(470, assertFailsWith<HostHttpResponseException> { pc.start(entries.first()) }.errorCode)
    }

    @Test fun aGameUnderTheSameNameStillReplacesTheRunningOne() = FakeGameStreamPc().use { pc ->
        pc.runningGame = 7
        assertEquals("launch", pc.start("game-uuid").verb)
        assertTrue("cancel" in pc.commands())
    }
}
