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

    /** A slow computer's one try in three days counts as done, whatever kept it from being judged. */
    @Test fun aTryThatWasNotJudgedIsNotRepeatedAtEveryStart() {
        repeat(2) { start(TV, slow = true) }
        now += CalmTunnel.HOLDS_MS
        LaunchHandoff.drawTunnel(context)
        assertFalse(CalmTunnel.shown(context, TV, now), "a try, too short to be judged")
        assertTrue(start(TV, slow = true), "the next start is calm again")
        now += CalmTunnel.HOLDS_MS
        assertFalse(start(TV, slow = false), "and it has its next one")
        assertFalse(start(TV, slow = true))
        assertFalse(start(TV, slow = true), "the count began anew")
    }

    private companion object {
        const val DECK = 1280 * 800
        const val TV = 3840 * 2160
    }
}
