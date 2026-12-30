// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.input.geranos.GeranosControls
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.binding.input.geranos.GeranosSettings
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.ShellText
import com.limelight.shell.side.PlatformSide
import java.awt.EventQueue
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** DELOS Geranos only while no controller is there: it comes with the last one's leaving and goes with the first; the menu's switch goes before that. */
class TouchControlsOnStreamTest {
    // PreferenceConfiguration reads MoonBridge, whose class is lost for every later test when it is used before its library is there
    init { NativeMoonlightCore.load() }

    private val root = Files.createTempDirectory("touch-controls").toFile()
    private val app = Context(root, root, ShellText("en"))
    private val prefs = PreferenceConfiguration().apply { setGeranos(GeranosPrefs.DEFAULTS + (GeranosPrefs.ENABLED to true)) }
    private var pads = 0
    private val player1 = ArrayList<Boolean>()
    private val here = TouchControlsOnStream(prefs, { GeranosControls(null, app, GeranosSettings(), PlatformSide.PC, 75, null) }, { player1 += it }, still = true, moved = {},
        count = { pads })
    private val pad = InputDevice(4712, "Pad", InputDevice.SOURCE_GAMEPAD)

    private fun <T> ui(action: () -> T): T { var out: T? = null; EventQueue.invokeAndWait { out = action() }; @Suppress("UNCHECKED_CAST") return out as T }

    /** A controller came or went. */
    private fun pads(count: Int) {
        pads = count
        if (count > 0) InputDevice.add(pad) else InputDevice.remove(pad.id)
        repeat(3) { ui {} }
    }

    @AfterTest fun cleanUp() {
        ui { here.end() }
        InputDevice.remove(pad.id)
        root.deleteRecursively()
    }

    @Test fun theyLeaveWithAControllerAndComeBackAMomentAfterIt() {
        ui { here.start() }
        assertTrue(ui { here.isShown })
        pads(1)
        assertFalse(ui { here.isShown }, "at once")
        pads(0)
        assertFalse(ui { here.isShown }, "it may only have dropped for a moment")
        Thread.sleep(2_300)
        assertTrue(ui { here.isShown })
        assertEquals(listOf(true, false, true), player1)
        ui { here.end() }
        pads(1); pads(0)
        Thread.sleep(2_300)
        assertFalse(ui { here.isShown }, "nothing after the stream")
    }

    @Test fun theMenusSwitchShowsThemBesideAControllerWithoutChangingTheSettings() {
        pads(1)
        ui { here.start() }
        assertFalse(ui { here.isShown })
        assertFalse(ui { here.set(GeranosPrefs.ENABLED, true) }, "on already: no setting changes")
        assertTrue(ui { here.isShown })
        assertFalse(ui { here.set(GeranosPrefs.ENABLED, false) }, "hidden again: still on for later")
        assertFalse(ui { here.isShown })
        assertTrue(prefs.geranos)
        assertTrue(ui { here.set(GeranosPrefs.ONLY_WITHOUT, false) })
        assertTrue(ui { here.isShown }, "now always")
        assertTrue(ui { here.set(GeranosPrefs.ENABLED, false) })
        assertFalse(prefs.geranos)
    }
}
