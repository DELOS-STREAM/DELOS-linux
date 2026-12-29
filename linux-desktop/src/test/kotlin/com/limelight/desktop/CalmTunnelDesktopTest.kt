// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.CalmTunnel
import com.limelight.shell.ui.LaunchHandoff
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Two starts in a row that gave up their tunnel make the computer calm in such a window for three days, one alone does not. */
class CalmTunnelDesktopTest {
    private val home = Files.createTempDirectory("calm-tunnel").toFile()
    private val context = Context(home, home, ShellText("en"))
    private var now = 1_800_000_000_000L

    @AfterTest fun cleanUp() {
        LaunchHandoff.reset()
        home.deleteRecursively()
    }

    /** One start; whether it was calm from its first frame on. */
    private fun start(pixels: Int, slow: Boolean): Boolean {
        LaunchHandoff.drawTunnel(context)
        return CalmTunnel.shown(context, pixels, now).also { calm ->
            if (!calm) if (slow) CalmTunnel.gaveUp(context, pixels, now) else CalmTunnel.held(context, pixels)
        }
    }

    @Test fun oneSlowStartIsForgottenByAFastOne() {
        assertFalse(start(DECK, slow = true))
        assertFalse(start(DECK, slow = false))
        assertFalse(start(DECK, slow = true))
        assertFalse(start(DECK, slow = true), "the count began anew")
    }

    @Test fun twoAreCalmInThatWindowAloneAndForThreeDays() {
        repeat(2) { assertFalse(start(TV, slow = true)) }
        assertTrue(start(TV, slow = true))
        assertFalse(start(DECK, slow = false), "the handheld's own screen has its tunnels")
        now += CalmTunnel.HOLDS_MS
        assertFalse(start(TV, slow = true), "tried again")
        assertTrue(start(TV, slow = true), "one slow start is enough then")
    }

    private companion object {
        const val DECK = 1280 * 800
        const val TV = 3840 * 2160
    }
}
