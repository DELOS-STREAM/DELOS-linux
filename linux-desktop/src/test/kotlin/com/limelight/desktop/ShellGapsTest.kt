// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.shell.data.App
import com.limelight.shell.data.Pc
import com.limelight.shell.platform.BackDispatcher
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ShellGapsTest {
    @Test fun anArtLinkArgumentIsTheLinkToOpen() {
        assertEquals("art://192.168.0.20?pin=1234&passphrase=x", WindowOptions.parse(arrayOf("art://192.168.0.20?pin=1234&passphrase=x")).link)
        assertEquals("art://launch?host_uuid=a", WindowOptions.parse(arrayOf("--fullscreen", "art://launch?host_uuid=a")).link)
        assertNull(WindowOptions.parse(emptyArray()).link)
        assertFailsWith<IllegalStateException> { WindowOptions.parse(arrayOf("--nonsense")) }
    }

    @Test fun aSecondStartHandsItsLinkToTheRunningDelos() {
        val dir = Files.createTempDirectory("delos-sock")
        val socket = dir.resolve("delos.sock")
        try {
            // Nobody runs yet: the start runs DELOS itself
            assertFalse(SingleInstance.forward(socket, "art://pc"))
            val received = LinkedBlockingQueue<String>()
            val running = assertNotNull(SingleInstance.listen(socket) { received.put(it) })
            running.use {
                assertTrue(SingleInstance.forward(socket, "art://192.168.0.20?pin=1234"))
                assertEquals("art://192.168.0.20?pin=1234", received.poll(5, TimeUnit.SECONDS))
                // A plain second start only brings the window to the front
                assertTrue(SingleInstance.forward(socket, null))
                assertEquals("", received.poll(5, TimeUnit.SECONDS))
            }
            assertFalse(SingleInstance.forward(socket, "art://pc"))
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun aStartInGameModeNeverHandsItselfToADelosLeftOnTheDesktop() {
        // Owner, 2026-12-20: a DELOS left running on the Steam Deck's desktop swallowed every start in Game Mode
        val desktop = SingleInstance.socketPath(mapOf("XDG_RUNTIME_DIR" to "/run/user/1000", "WAYLAND_DISPLAY" to "wayland-0", "DISPLAY" to ":0"))
        val gameMode = SingleInstance.socketPath(mapOf("XDG_RUNTIME_DIR" to "/run/user/1000", "WAYLAND_DISPLAY" to "gamescope-0", "DISPLAY" to ":1"))
        assertNotEquals(desktop, gameMode)
        // The same session finds the running DELOS; an X-only session keys by its display, safely
        assertEquals(desktop, SingleInstance.socketPath(mapOf("XDG_RUNTIME_DIR" to "/run/user/1000", "WAYLAND_DISPLAY" to "wayland-0")))
        assertEquals("delos-_0.sock", SingleInstance.socketPath(mapOf("XDG_RUNTIME_DIR" to "/run/user/1000", "DISPLAY" to ":0")).fileName.toString())
    }

    @Test fun aSecondStartOfTheFlatpakFindsTheFirst() {
        // /run/user/1000 is each start's own inside the sandbox, app/<id> in it is every start's
        val env = mapOf("XDG_RUNTIME_DIR" to "/run/user/1000", "FLATPAK_ID" to "io.github.delos_stream.Delos", "WAYLAND_DISPLAY" to "wayland-0")
        assertEquals("/run/user/1000/app/io.github.delos_stream.Delos/delos-wayland-0.sock", SingleInstance.socketPath(env).toString())
    }

    /** Two starts at the same moment both found nobody; and the window's close can come twice while a new DELOS already listens. */
    @Test fun aRunningDelosKeepsItsSocket() {
        val dir = Files.createTempDirectory("delos-sock")
        val socket = dir.resolve("delos.sock")
        try {
            val first = assertNotNull(SingleInstance.listen(socket) {})
            assertEquals(null, SingleInstance.listen(socket) {})
            assertTrue(SingleInstance.forward(socket, null))
            first.close()
            val next = assertNotNull(SingleInstance.listen(socket) {})
            first.close()
            assertTrue(SingleInstance.forward(socket, null))
            next.close()
            assertFalse(SingleInstance.forward(socket, null))
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun aStaleSocketOfACrashedDelosIsReplaced() {
        val dir = Files.createTempDirectory("delos-sock")
        val socket = dir.resolve("delos.sock")
        try {
            Files.writeString(socket, "left behind")
            assertNotNull(SingleInstance.listen(socket) {}).close()
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun backThatNothingTakesClosesTheApp() {
        val back = BackDispatcher()
        var exits = 0
        backOrExit(back) { exits++ }
        assertEquals(1, exits)
        var handled = 0
        back.add(BackDispatcher.Entry(true) { handled++ })
        backOrExit(back) { exits++ }
        assertEquals(1, handled)
        assertEquals(1, exits)
    }

    private fun pc(uuid: String, name: String, paired: Boolean = true) = Pc(uuid, name, name, true, paired, 0, false, ComputerDetails())

    @Test fun aLaunchLinkFindsItsPairedPcByIdElseByName() {
        val pcs = listOf(pc("11", "Lees-Pc"), pc("22", "Office", paired = false), pc("33", "Living room"))
        assertEquals("33", launchLinkPc(pcs, "33", "Lees-Pc")?.uuid)
        assertEquals("11", launchLinkPc(pcs, null, "lees-pc")?.uuid)
        assertNull(launchLinkPc(pcs, "22", null))
        assertNull(launchLinkPc(pcs, "99", "Lees-Pc"))
    }

    @Test fun aLaunchLinkFindsItsGameByUuidThenIdThenName() {
        val apps = listOf(App(1, "Desktop", false, false, NvApp("Desktop", "uuid-1", 1, false)),
            App(2, "Returnal", true, false, NvApp("Returnal", "uuid-2", 2, true)))
        assertEquals(2, launchLinkApp(apps, "UUID-2", 1, "Desktop")?.id)
        assertEquals(1, launchLinkApp(apps, null, 1, "Returnal")?.id)
        assertEquals(2, launchLinkApp(apps, null, null, "returnal")?.id)
        assertNull(launchLinkApp(apps, null, 7, null))
    }
}
