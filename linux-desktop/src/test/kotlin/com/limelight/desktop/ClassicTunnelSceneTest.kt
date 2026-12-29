// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.LaunchHandoff
import com.limelight.shell.ui.LaunchTunnel
import com.limelight.shell.ui.LaunchTunnelScene
import com.limelight.shell.ui.LocalClassicTunnel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The classic tunnel as one shader, which an HDR stream's window shows for every start: it compiles, shines in every side's colours and opens. */
class ClassicTunnelSceneTest : ShellSceneTest() {
    @Test fun theOneShaderTunnelFliesAndOpensOntoTheStream() {
        for (side in PlatformSide.entries) {
            LaunchHandoff.reset()
            val colours = side.tunnelColours(side.passageColors(Appearance(), null))
            var opening = 0f
            val clock = androidx.compose.runtime.mutableStateOf(6f)
            val window = Window(SIZE) {
                Locals {
                    CompositionLocalProvider(LocalClassicTunnel provides true) {
                        Box(Modifier.fillMaxSize().background(Color.Magenta)) {
                            LaunchTunnelScene(LaunchTunnel.GATES, { .5f }, { opening }, { clock.value }, colours, Brush.linearGradient(listOf(Color.Black, Color.Black)))
                        }
                    }
                }
            }
            try {
                window.run(3)
                val name = "tunnel-hdr-${side.name.lowercase()}"
                keep(name, window)
                fun at(x: Int, y: Int) = window.picture().peekPixels()!!.getColor(x, y)
                assertTrue("$name shines: ${window.light()}", window.light() in 3..160)
                assertTrue("and covers the stream", at(SIZE.width / 2, SIZE.height / 2) != MAGENTA)
                onUi { opening = .85f; clock.value = 8f }
                window.run(2)
                keep("$name-exit", window)
                assertEquals("it opens in the middle first", MAGENTA, at(SIZE.width / 2, SIZE.height / 2))
                assertTrue("and last at the edge", at(2, 2) != MAGENTA)
            } finally {
                window.close()
                LaunchHandoff.reset()
            }
        }
    }

    private companion object {
        val SIZE = IntSize(1280, 800)
        const val MAGENTA = 0xFFFF00FF.toInt()
    }
}
