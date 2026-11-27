// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.settings.Palette
import com.limelight.shell.ui.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.limelight.shell.screens.BootContent
import com.limelight.desktop.HomePreviewContent
import kotlinx.coroutines.Dispatchers

class DesktopPreviewTest {
    // Synthetic key construction is internal in Compose 1.12; confined to this
    // integration test, with the Compose version pinned by the desktop build.
    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun originalBootReceivesInitialFocusAndKeyboardActivation() {
        var begins = 0
        var skips = 0
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(LocalDelosColors provides delosColors(Appearance(), null)) {
                    Stage {
                        BootContent("Preview", "Get started", "Skip to home", { begins++ }, { skips++ })
                    }
                }
            }
            for (n in 0L..3L) scene.render(n * 100_000_000L).close()
            fun press(key: Key) {
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
            }
            press(Key.Enter)
            assertEquals("The initial boot button must have focus", 1, begins)
            press(Key.Spacebar)
            assertEquals("Space must activate once", 2, begins)
            press(Key.DirectionRight)
            press(Key.Enter)
            assertEquals("Directional navigation must reach the second original pill", 1, skips)
        } finally { scene.close() }
    }

    @Test fun originalStringsAndPalettesAreAvailable() {
        assertEquals("Get started", DelosStrings["firstrun_boot_begin"])
        assertTrue(DelosStrings["firstrun_boot_tagline"].isNotBlank())
        val colors = delosColors(Appearance(), null)
        assertEquals(hsl(222f, 38f, 7f), colors.bg)
        assertEquals(hsl(40f, 95f, 62f), colors.accent)
        assertEquals(hsl(190f, 85f, 62f), colors.accent2)
        assertEquals(hsl(335f, 85f, 68f), colors.accent3)
        assertEquals(8, Palette.entries.size)
    }

    @Test fun everyOriginalShaderCompilesForSkia() {
        for (kind in BackgroundShaderSources.SOURCES.keys) {
            DesktopBackgroundShader(kind).use { program ->
                program.shader(960f, 540f, 0f, delosColors(Appearance(), null)).close()
            }
        }
    }

    @Test fun rendersOriginalBootAtDesktopAndCompactSizesWithoutAndroidOrDisplayServer() {
        for ((width, height) in listOf(1280 to 720, 720 to 720)) {
            val bytes = renderPreview(DesktopOptions(width, height))
            val image = ImageIO.read(ByteArrayInputStream(bytes))
            assertEquals(width, image.width)
            assertEquals(height, image.height)
            val colors = HashSet<Int>()
            for (y in 0 until height step 5) for (x in 0 until width step 5) colors += image.getRGB(x, y)
            assertTrue("Preview must contain rendered content, not a blank surface", colors.size > 150)
        }
    }

    @Test fun homePreviewUsesOriginalFixedLibraryDataAndRendersWithoutAndroidOrDisplayServer() {
        val games = HomePreviewFixtures.games
        assertEquals(12, games.size)
        assertEquals("Hades", games.first().name)
        assertTrue(games.first().lastPlayed)
        assertTrue(games.single { it.id == 4 }.running)
        for ((width, height) in listOf(1280 to 720, 720 to 720)) {
            val image = ImageIO.read(ByteArrayInputStream(renderPreview(DesktopOptions(width, height, homePreview = true))))
            assertEquals(width, image.width)
            assertEquals(height, image.height)
            assertTrue("Home preview must contain the fixed game library UI at ${width}x$height", (0 until image.height step 5).flatMap { y -> (0 until image.width step 5).map { x -> image.getRGB(x, y) } }.toSet().size > 300)
        }
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun originalHomeCoverFocusRespondsToRightArrow() {
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(
                    LocalDelosColors provides delosColors(Appearance(), null),
                    LocalReducedMotion provides true,
                ) {
                    Stage { HomePreviewContent(onBack = {}, onUnavailableAction = {}) }
                }
            }
            repeat(4) { scene.render(it * 100_000_000L).close() }
            val before = scene.render(500_000_000L).use { it.encodeToData()!!.bytes }
            scene.sendKeyEvent(KeyEvent(Key.DirectionRight, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(Key.DirectionRight, KeyEventType.KeyUp))
            repeat(3) { scene.render((600L + it * 100L) * 1_000_000L).close() }
            val after = scene.render(1_000_000_000L).use { it.encodeToData()!!.bytes }
            assertFalse("Right must focus the next home game and update its details", before.contentEquals(after))
        } finally { scene.close() }
    }

    @Test fun rejectsUnsupportedArgumentsInsteadOfPretendingToImplementThem() {
        for (args in listOf(arrayOf("--stream"), arrayOf("--size", "99999x720"), arrayOf("--palette", "missing"))) {
            assertThrows(Exception::class.java) { DesktopOptions.parse(args) }
        }
    }
}
