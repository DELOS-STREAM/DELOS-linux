// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.storage.LinuxDesktopSettings
import com.limelight.desktop.storage.LinuxDesktopSettingsStore
import com.sun.jna.NativeLong
import com.sun.jna.platform.unix.X11
import java.nio.file.Files
import kotlin.test.*

class FullscreenRegressionTest {
    @Test fun f11ThenAnUnrelatedSettingsEditKeepsWindowedAfterRestart() {
        val root = Files.createTempDirectory("delos-fullscreen-test")
        try {
            val store = LinuxDesktopSettingsStore(root)
            val model = DesktopSettingsModel(store.load(), store::save)
            model.toggleFullscreen()
            assertFalse(model.settings.fullscreen, "Settings must immediately see the F11 choice")
            model.update(model.settings.copy(bitrateKbps = 30_000))
            val restarted = DesktopSettingsModel(LinuxDesktopSettingsStore(root).load(), store::save)
            assertFalse(restarted.settings.fullscreen)
            assertEquals(30_000, restarted.settings.bitrateKbps)
            restarted.toggleFullscreen()
            assertTrue(LinuxDesktopSettingsStore(root).load().fullscreen)
        } finally { root.toFile().deleteRecursively() }
    }

    @Test fun settingsDisplayChoiceAndNextLaunchShareTheCurrentPreference() {
        val saved = mutableListOf<LinuxDesktopSettings>()
        val model = DesktopSettingsModel(LinuxDesktopSettings(), saved::add)
        model.update(model.settings.copy(fullscreen = false))
        model.toggleFullscreen()
        assertEquals(listOf(false, true), saved.map { it.fullscreen })
        assertTrue(model.settings.fullscreen)
    }

    @Test fun failedSaveDoesNotPresentAnUnpersistedPreferenceAsSaved() {
        val model = DesktopSettingsModel(LinuxDesktopSettings()) { error("write failed") }
        assertFailsWith<IllegalStateException> { model.toggleFullscreen() }
        assertTrue(model.settings.fullscreen)
    }

    @Test fun returningFromGameplayReappliesFullscreenEvenAfterTheCompositorLosesIt() {
        val peer = FakeWindow()
        val controller = WindowModeController(peer, true)
        controller.onWindowShown()
        assertTrue(peer.fullscreen)
        controller.onExternalStreamVisibility(true)
        peer.fullscreen = false // Model a compositor withdrawing fullscreen during handoff.
        controller.onWindowShown() // A delayed show event must not steal the stream window.
        assertFalse(peer.fullscreen)
        controller.onExternalStreamVisibility(false)
        assertFalse(peer.minimized)
        assertTrue(peer.fullscreen)
        assertEquals(listOf("fullscreen=true", "minimize", "restore", "fullscreen=true"), peer.events)
    }

    @Test fun windowedPreferenceSurvivesDisconnectAndFailedLaunchCleanup() {
        val peer = FakeWindow()
        val controller = WindowModeController(peer, false)
        controller.onWindowShown()
        controller.onExternalStreamVisibility(true)
        controller.onExternalStreamVisibility(false)
        controller.onExternalStreamVisibility(false) // Also safe before a worker ever maps.
        assertFalse(peer.fullscreen)
        assertFalse(peer.minimized)
        assertEquals(3, peer.events.count { it == "fullscreen=false" })
    }

    @Test fun changingPreferenceDuringHandoffIsAppliedOnlyWhenShellReturns() {
        val peer = FakeWindow()
        val controller = WindowModeController(peer, true)
        controller.onWindowShown()
        controller.onExternalStreamVisibility(true)
        controller.setFullscreen(false)
        assertEquals("minimize", peer.events.last())
        controller.onExternalStreamVisibility(false)
        assertFalse(peer.fullscreen)
    }

    @Test fun ewmhMessageRequestsAnExplicitStateWithTheNativeXlibLayout() {
        for (enabled in listOf(true, false)) {
            val event = X11Fullscreen.message(X11.Window(42), X11.Atom(43), X11.Atom(44), enabled)
            event.read()
            val client = event.xclient
            client.data.setType(Array<NativeLong>::class.java)
            client.data.read()
            assertEquals(X11.ClientMessage, client.type)
            assertEquals(42L, client.window.toLong())
            assertEquals(43L, client.message_type.toLong())
            assertEquals(32, client.format)
            assertEquals(listOf(if (enabled) 1L else 0L, 44L, 0L, 1L, 0L), client.data.l.map { it.toLong() })
        }
    }

    private class FakeWindow : WindowModePeer {
        var fullscreen = false
        var minimized = false
        val events = mutableListOf<String>()
        override fun requestFullscreen(enabled: Boolean) { fullscreen = enabled; events += "fullscreen=$enabled" }
        override fun minimize() { minimized = true; events += "minimize" }
        override fun restore() { minimized = false; events += "restore" }
    }
}
