package com.limelight.shell.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext
import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertTrue

/** How many of a 60 Hz display's frames the library's background asks for, each of which draws the whole window (after DELOS for Linux's EffectSceneTest). */
@OptIn(InternalComposeUiApi::class)
class EffectSceneCountTest {
    /** The window's thread; a delay comes back to it from the coroutines' own timer. */
    private object EventQueueDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = EventQueue.invokeLater(block)
    }

    private fun drawn(reducedMotion: Boolean): Int {
        val home = java.nio.file.Files.createTempDirectory("effects").toFile()
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        lateinit var scene: ImageComposeScene
        EventQueue.invokeAndWait {
            owner.registry.currentState = Lifecycle.State.RESUMED
            val look = Appearance(reducedMotion = reducedMotion)
            val colors = delosColors(look, null)
            registerSkikoComposeImplementation()
            val art = ImageBitmap(32, 18)
            scene = ImageComposeScene(16, 16, Density(1f), EventQueueDispatcher) {
                CompositionLocalProvider(LocalContext provides Context(home, home, ShellText("en")), LocalDelosColors provides colors, LocalLifecycleOwner provides owner) {
                    Backdrop(look, colors, GameArt("game", 200f, 260f, "", art))
                }
            }
        }
        fun run(refreshes: Int): Int {
            var count = 0
            val start = System.nanoTime()
            for (i in 0 until refreshes) {
                while (System.nanoTime() < start + i * PERIOD) Thread.sleep(0, 200_000)
                EventQueue.invokeAndWait {
                    Snapshot.sendApplyNotifications()
                    if (scene.hasInvalidations()) { scene.render(System.nanoTime()).close(); count++ }
                }
            }
            return count
        }
        try {
            run(200) // the fades in, and the display's frame is measured
            return run(120)
        } finally {
            EventQueue.invokeAndWait { scene.close() }
            home.deleteRecursively()
        }
    }

    @Test fun `without the tilt only the frames in which the background changes are drawn`() {
        val drawn = drawn(reducedMotion = true)
        println("[effects] the game's background without its tilt: $drawn of 120 frames drawn")
        assertTrue(drawn in 20..75, "$drawn of 120 frames are drawn")
    }

    /** The tilt moves in each of the 60 frames; the slow background must not hold it back. */
    @Test fun `the tilt keeps its sixty frames a second`() {
        val drawn = drawn(reducedMotion = false)
        println("[effects] the game's background with its tilt: $drawn of 120 frames drawn")
        assertTrue(drawn >= 100, "$drawn of 120 frames are drawn")
    }

    private companion object { const val PERIOD = 16_666_667L }
}
