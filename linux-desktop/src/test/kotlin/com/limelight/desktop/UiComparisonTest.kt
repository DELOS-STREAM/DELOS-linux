// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.storage.LinuxDesktopSettings
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.*
import kotlinx.coroutines.Dispatchers
import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
import java.nio.file.Path

class UiComparisonTest {
    @Test fun androidGreetingAndContextualHelpResourcesAreBundled() {
        assertEquals("Hi, %1\$s", DelosStrings["devices_start_greeting"])
        assertTrue(settingHelp("Resolution").contains("pixels"))
        assertTrue(settingMatches("Frame rate", "60 FPS", "fps"))
        assertTrue(settingMatches("Frame rate", "60 FPS", "  FRAME "))
        assertFalse(settingMatches("Resolution", "1920 × 1080", "audio"))
        assertEquals(1, bitrateImpactBars(49)); assertEquals(2, bitrateImpactBars(50))
        assertEquals(2, bitrateImpactBars(149)); assertEquals(3, bitrateImpactBars(150))
    }

    @Test fun standardAndCompactShelvesUseTheirAndroidGeometry() {
        val desktop = libraryLayout(StageMetrics(1f))
        assertEquals(450f, desktop.coverHeight, .01f)
        assertEquals(520f, desktop.coverTop, .01f)
        val plan = StagePlanner.plan(1280f, 800f)
        val deck = libraryLayout(StageMetrics(plan.dpPerPx, stageWidth = plan.stageWidth, stageHeight = plan.stageHeight, shape = plan.shape))
        assertTrue(deck.coverHeight <= plan.stageHeight * .4f)
        assertTrue(deck.coverBottom + deck.ringReach <= deck.hintTop)
    }

    /** Offline fixtures only: these screenshots never discover, pair or stream. */
    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun captureLiveAdaptersAtDesktopHandheldAndTvSizes() {
        val destination = Path.of(System.getenv("DELOS_COMPARISON_DIR") ?: "build/ui-comparison")
        Files.createDirectories(destination)
        val host = LinuxDiscoveredHost("Preview PC", 47989, listOf("192.0.2.10"), paired = true)
        val apps = listOf("Aster Valley", "Aster Valley II", "Desktop", "Steam", "A long game title to check fit").mapIndexed { i, name ->
            LinuxGameStreamTransport.GameStreamApp(i + 1, i, name, "", false)
        }
        val fixture = LibraryArtData(listOf("cover", "wide", "hero", "logo").associateWith { artworkFixture(it) }, "2000 · Adventure · Offline metadata fixture").decode()
        val fixtureCovers = apps.associate { it.id to decodeLibraryImage(artworkFixture("cover", it.name.uppercase()), "cover") }
        for ((w, h) in listOf(1920 to 1080, 1280 to 800, 3840 to 2160)) {
            for (screen in listOf("hosts", "library", "settings", "dialog")) {
                val scene = ImageComposeScene(w, h, coroutineContext = Dispatchers.Unconfined)
                try {
                    scene.setContent {
                        CompositionLocalProvider(LocalDelosColors provides delosColors(Appearance(), null), LocalReducedMotion provides true) {
                            Box(Modifier.fillMaxSize()) {
                            DesktopBackdrop(Appearance(), delosColors(Appearance(), null), animate = false)
                            Stage {
                                when (screen) {
                                    "hosts" -> DevicesDesktopContent(listOf(host), "UI comparison preview — offline fixtures", {}, {}, {}, {}, {}, {}, profile = com.limelight.desktop.storage.LinuxProfile("fixture", "Player", 3))
                                    "library" -> AppsDesktopContent(host, apps, "UI comparison preview — offline fixtures", apps[0].id, fixtureCovers, false, presentation = fixture,
                                        onSelectApp = {}, onLaunch = { _, _ -> }, onRetry = {}, onBack = {})
                                    "settings" -> SettingsDesktopContent(LinuxDesktopSettings(), {}, Appearance(), {}, emptyList(), null, {}, {}, {})
                                    else -> DesktopOverlay({}) { ExitConfirmationContent({}, {}) }
                                }
                            }
                            }
                        }
                    }
                    scene.render(0).close()
                    scene.render(500_000_000).close()
                    if (screen == "settings") {
                        assertTrue("Controller Down must reach the settings rows", LocalPillFocusOrder.move(DesktopDirection.DOWN))
                        assertEquals("setting:Resolution", LocalPillFocusOrder.fallback.focusedId)
                    }
                    scene.render(1_000_000_000).close()
                    scene.render(2_000_000_000).use { image ->
                        assertEquals(w, image.width); assertEquals(h, image.height)
                        Files.write(destination.resolve("linux-$screen-${w}x$h.png"), image.encodeToData()!!.bytes)
                    }
                } finally { scene.close() }
            }
        }
    }
}
