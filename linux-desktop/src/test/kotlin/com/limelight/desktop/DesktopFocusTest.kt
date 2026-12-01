// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.*
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.input.ControllerAction
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.protocol.LinuxGameStreamTransport.GameStreamApp
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.*
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.*
import org.junit.Test

class DesktopFocusTest {
    private fun DesktopFocusRegistry.item(id: String, row: Int, col: Int, preferred: Boolean = false, action: () -> Unit = {}) {
        register(id, id, row, col, preferred, { true }, action)
    }

    @Test fun firstRightAcquiresTheFirstPairedPcInsteadOfSkippingIt() {
        val focus = DesktopFocusRegistry()
        var selected = ""
        focus.item("add", 1, 0)
        focus.item("discovered", 0, 0)
        focus.item("paired", 0, 1, true) { selected = "paired" }
        assertTrue(focus.move(DesktopDirection.RIGHT))
        assertEquals("paired", focus.focusedId)
        focus.activate()
        assertEquals("paired", selected)
    }

    @Test fun lateDiscoveryAndReorderingUseVisibleOrderAndPreserveFocus() {
        val focus = DesktopFocusRegistry()
        focus.item("add", 1, 0)
        focus.item("refresh", 2, 0)
        focus.item("paired", 0, 1, true)
        focus.restore()
        focus.item("new", 0, 0)
        focus.ensureFocus()
        assertEquals("paired", focus.focusedId)
        focus.move(DesktopDirection.LEFT)
        assertEquals("new", focus.focusedId)
        focus.move(DesktopDirection.RIGHT)
        assertEquals("paired", focus.focusedId)
        focus.move(DesktopDirection.RIGHT)
        assertEquals("add", focus.focusedId)
    }

    @Test fun returningFromLibraryRestoresHostByIdentityEvenIfOrderChanged() {
        val focus = DesktopFocusRegistry()
        focus.item("one", 0, 0, true)
        focus.item("two", 0, 1)
        focus.restore(); focus.move(DesktopDirection.RIGHT)
        focus.unregister("one"); focus.unregister("two")
        focus.item("two", 0, 0)
        focus.item("one", 0, 1, true)
        focus.restore()
        assertEquals("two", focus.focusedId)
    }

    @Test fun verticalMovesStartAtFirstItemAndReturnToPreviousGame() {
        val focus = DesktopFocusRegistry()
        focus.item("settings", 0, 0)
        focus.item("devices", 0, 1)
        focus.item("game1", 1, 0, true)
        focus.item("game2", 1, 1)
        focus.restore(); focus.move(DesktopDirection.RIGHT); focus.move(DesktopDirection.UP)
        assertEquals("settings", focus.focusedId)
        focus.move(DesktopDirection.DOWN)
        assertEquals("game2", focus.focusedId)
    }

    @Test fun removedSelectionFallsBackSafelyAndUpdatedCallbackActivatesOnce() {
        val focus = DesktopFocusRegistry()
        var count = 0
        focus.item("old", 0, 0, true); focus.restore(); focus.unregister("old")
        focus.item("new", 0, 0, true) { count += 100 }
        focus.item("new", 0, 0, true) { count++ }
        focus.activate()
        assertEquals(1, count)
        assertEquals("new", focus.focusedId)
    }

    @Test fun modalDispatchCannotActivateTheUnderlyingLibrary() {
        val base = DesktopFocusRegistry()
        val modal = DesktopFocusRegistry()
        var launched = 0; var stayed = 0; var dismissed = 0
        base.item("game", 0, 0, true) { launched++ }
        modal.item("stay", 0, 0, true) { stayed++ }
        LocalPillFocusOrder.enter(base, null)
        LocalPillFocusOrder.enter(modal) { dismissed++ }
        try {
            LocalPillFocusOrder.activate(); LocalPillFocusOrder.move(1); LocalPillFocusOrder.activate()
            assertEquals(0, launched); assertEquals(2, stayed)
            assertTrue(LocalPillFocusOrder.dismiss()); assertEquals(1, dismissed)
        } finally { LocalPillFocusOrder.leave(modal); LocalPillFocusOrder.leave(base) }
    }

    @Test fun coalescesOnlyDuplicateDirectionsWithinOneSdlPoll() {
        assertEquals(listOf(ControllerAction.RIGHT, ControllerAction.DOWN, ControllerAction.ACCEPT, ControllerAction.ACCEPT),
            SdlController.localActions(intArrayOf(2, 2, 4, 5, 5, 0)))
        assertEquals(listOf(ControllerAction.RIGHT), SdlController.localActions(intArrayOf(2)))
        assertEquals(listOf(ControllerAction.RIGHT), SdlController.localActions(intArrayOf(2)))
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun realPcTilesKeepControllerFocusWhenDiscoveryInsertsAndReordersHosts() {
        val hosts = mutableStateOf(listOf(host("one"), host("two")))
        val opened = mutableListOf<String>()
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        val registry = DesktopFocusRegistry()
        try {
            scene.setContent {
                CompositionLocalProvider(LocalDelosColors provides delosColors(Appearance(), null), LocalReducedMotion provides true) {
                    DesktopFocusScope(registry) { Stage {
                        DevicesDesktopContent(hosts.value, null, {}, { opened += it.name }, {}, {}, {}, {})
                    } }
                }
            }
            var frame = 0L
            fun render() { repeat(4) { scene.render(++frame * 100_000_000).close() } }
            fun press(key: Key) { scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown)); scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp)); render() }
            render(); press(Key.DirectionRight)
            assertEquals(host("two").key, registry.focusedId)
            hosts.value = listOf(host("new"), host("two"), host("one"))
            render()
            assertEquals(host("two").key, registry.focusedId)
            LocalPillFocusOrder.activate()
            assertEquals(listOf("two"), opened)
            press(Key.DirectionRight); LocalPillFocusOrder.activate()
            assertEquals(listOf("two", "one"), opened)
        } finally { scene.close() }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun authenticatedLibraryReorderPreservesGoldenEyeTileAndActivationIdentity() {
        val goldenEye = GameStreamApp(1801956417, 15, "GoldenEye 007", "", false)
        val cemu = GameStreamApp(7, 0, "Cemu", "", false)
        val apps = mutableStateOf(listOf(cemu, goldenEye))
        val selected = mutableStateOf<Int?>(goldenEye.id)
        val launches = mutableListOf<GameStreamApp>()
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(LocalDelosColors provides delosColors(Appearance(), null), LocalReducedMotion provides true) {
                    DesktopFocusScope { Stage {
                        AppsDesktopContent(host("one"), apps.value, null, selected.value, emptyMap(), false,
                            onSelectApp = { selected.value = it }, onLaunch = { app, _ -> launches += app }, onRetry = {}, onBack = {})
                    } }
                }
            }
            repeat(4) { scene.render(it * 100_000_000L).close() }
            apps.value = listOf(goldenEye.copy(index = 0), cemu.copy(index = 15))
            repeat(4) { scene.render((5 + it) * 100_000_000L).close() }
            LocalPillFocusOrder.activate()
            assertEquals(listOf(goldenEye.copy(index = 0)), launches)
        } finally { scene.close() }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test fun controllerCanEnterAnAddressWithoutAKeyboard() {
        var value by mutableStateOf("")
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent { CompositionLocalProvider(LocalDelosColors provides delosColors(Appearance(), null)) {
                DesktopFocusScope { Stage { AddressKeyboard(value, { value = it }, null, {}, {}) } }
            } }
            repeat(4) { scene.render(it * 100_000_000L).close() }
            LocalPillFocusOrder.activate()
            repeat(3) { scene.render((5 + it) * 100_000_000L).close() }
            LocalPillFocusOrder.move(1); LocalPillFocusOrder.activate()
            assertEquals("12", value)
        } finally { scene.close() }
    }

    private fun host(name: String) = LinuxDiscoveredHost(name, 47989, listOf("192.0.2.1"), serverId = name, paired = true)
}
