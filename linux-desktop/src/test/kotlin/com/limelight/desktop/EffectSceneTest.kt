// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.desktop.streaming.InterfaceScene
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.Backdrop
import com.limelight.shell.ui.EffectPace
import com.limelight.shell.ui.FrameLength
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.inEffectFrames
import com.limelight.shell.ui.rememberEffectLoop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.EventQueue

/**
 * How many of a 120 Hz display's frames a window draws while effects loop (EffectScene): Compose for Desktop draws the whole window in every
 * frame anything asked for. The scene runs on the UI thread at the real time, drawn at each refresh only when it asks, as the window is.
 */
@OptIn(InternalComposeUiApi::class)
class EffectSceneTest {
    private var moving by mutableStateOf(false)
    private var tilts = 0
    private var pulses = 0
    private var steps = 0

    /** Two loops of the interface (a frame loop as the background's tilt, an endless animation as a pulse) and a movement of the interface. */
    @Composable private fun Content() {
        val tilt = remember { mutableLongStateOf(0L) }
        LaunchedEffect(Unit) { inEffectFrames { while (true) withFrameNanos { tilt.longValue = it; tilts++ } } }
        val pulse = rememberEffectLoop(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)))
        Canvas(Modifier.fillMaxSize()) { pulse.value; pulses++ }
        if (moving) LaunchedEffect(Unit) { while (true) withFrameNanos { steps++ } }
        Canvas(Modifier.fillMaxSize()) { tilt.longValue }
    }

    private class Window(val scene: InterfaceScene) {
        val surface: Surface = Surface.makeRasterN32Premul(16, 16)
        val drawnAt = ArrayList<Long>()

        /** [refreshes] refreshes of a 120 Hz display: how many the window drew. */
        fun run(refreshes: Int): Int {
            drawnAt.clear()
            val start = System.nanoTime()
            for (i in 0 until refreshes) {
                val at = start + i * PERIOD
                while (System.nanoTime() < at) Thread.sleep(0, 200_000)
                EventQueue.invokeAndWait {
                    Snapshot.sendApplyNotifications()
                    if (scene.hasInvalidations()) {
                        val now = System.nanoTime()
                        scene.render(surface.canvas, now)
                        drawnAt += now
                    }
                }
            }
            return drawnAt.size
        }
    }

    @Test fun onlyTheEffectsFramesAreDrawnAtRestAndEveryFrameWhileTheInterfaceMoves() {
        lateinit var window: Window
        EventQueue.invokeAndWait { window = Window(InterfaceScene(IntSize(16, 16), Density(1f), Dispatchers.Swing) { Content() }) }
        try {
            window.run(300) // the display's frame is measured
            tilts = 0
            val rest = window.run(60)
            val drawnTilts = tilts
            println("[effects] at rest $rest of 60 frames drawn, $drawnTilts steps of an effect")
            assertTrue("at rest $rest of 60 frames are drawn", rest in 5..36)
            assertTrue("each draws both effects ($drawnTilts steps)", drawnTilts >= rest - 4)

            EventQueue.invokeAndWait { moving = true }
            window.run(10)
            steps = 0
            val move = window.run(60)
            println("[effects] while the interface moves $move of 60 frames drawn, $steps steps of the interface")
            assertEquals("every frame while the interface moves", 60, move)
            assertEquals(60, steps)

            EventQueue.invokeAndWait { moving = false }
            window.run(10)
            // A key or a finger: awake for a second, for whatever follows it
            EventQueue.invokeAndWait { EffectPace.shared.input(System.nanoTime() / 1_000_000) }
            window.run(10)
            val input = window.run(60)
            println("[effects] after an input $input of 60 frames drawn")
            assertEquals(60, input)
            window.run(60)
            val again = window.run(60)
            assertTrue("asleep again a second later: $again of 60", again <= 36)
        } finally {
            EventQueue.invokeAndWait { window.scene.close() }
        }
    }

    /** The real thing: the game background with its tilt under an animated background, as the library shows them. */
    @Test fun theLibrarysBackgroundLeavesFramesFreeAtRest() {
        val home = java.nio.file.Files.createTempDirectory("effects").toFile()
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        lateinit var window: Window
        EventQueue.invokeAndWait {
            owner.registry.currentState = Lifecycle.State.RESUMED
            registerSkikoComposeImplementation()
            val art = ImageBitmap(32, 18)
            val look = Appearance()
            val colors = delosColors(look, null)
            window = Window(InterfaceScene(IntSize(16, 16), Density(1f), Dispatchers.Swing) {
                CompositionLocalProvider(LocalContext provides Context(home, home, ShellText("en")), LocalDelosColors provides colors,
                    LocalLifecycleOwner provides owner) {
                    Backdrop(look, colors, GameArt("game", 200f, 260f, "", art))
                }
            })
        }
        try {
            window.run(400) // the fades in, and the display's frame is measured
            val rest = window.run(60)
            println("[effects] the library's background at rest: $rest of 60 frames drawn")
            assertTrue("$rest of 60 frames are drawn", rest in 5..36)
        } finally {
            EventQueue.invokeAndWait { window.scene.close() }
            home.deleteRecursively()
        }
    }

    @Test fun theDisplaysFrameIsMeasuredThroughJitterAndDrops() {
        for (hz in listOf(60.0, 90.0, 120.0, 143.9)) {
            val length = FrameLength()
            var i = 0
            repeat(70) { n ->
                i += if (n % 9 == 0) 2 else 1 // every ninth frame is dropped
                length.frame(1_000_000_000L + (i * 1e9 / hz).toLong() + (n * 7919 % 11 - 5) * 100_000L)
            }
            assertEquals("$hz Hz", 1e9 / hz, length.nanos.toDouble(), 1e9 / hz * .01)
        }
    }

    @Test fun theSlowFirstFramesOfAScreenAreNotTheDisplays() {
        val length = FrameLength()
        var now = 1_000_000_000L
        for (n in 0 until 61) { now += 6_000_000L + n * 5_000_011L % 21_000_000L; length.frame(now) }
        assertEquals("no even run yet", 0L, length.nanos)
        for (n in 0 until 60) { now += 8_333_333L; length.frame(now) }
        assertEquals(8_333_333L, length.nanos)
    }

    private companion object {
        const val PERIOD = 8_333_333L
    }
}
