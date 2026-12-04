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
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import kotlinx.coroutines.Dispatchers

class DesktopPreviewTest {
    @Test fun androidCompactLibraryGeometryScalesForSteamDeck1080pAnd4kStages() {
        for ((width, height) in listOf(1280f to 800f, 1920f to 1080f, 3840f to 2160f)) {
            val layout = com.limelight.shell.screens.HomeCompact.layout(width, height)
            assertTrue("cover dimensions must remain positive at ${width.toInt()}x${height.toInt()}", layout.coverHeight > 0f)
            assertTrue("Android HomeCompact caps cover height at 40% of stage", layout.coverHeight <= height * .4001f)
            assertTrue("the hero, info row and cover shelf must fit before the hint bar", layout.coverBottom <= layout.hintTop)
            assertEquals(
                com.limelight.shell.screens.HomeCompact.WIDE / com.limelight.shell.screens.HomeCompact.COVER_HEIGHT,
                (com.limelight.shell.screens.HomeCompact.WIDE * layout.coverScale) / layout.coverHeight,
                .001f,
            )
            assertEquals(
                com.limelight.shell.screens.HomeCompact.TILE / com.limelight.shell.screens.HomeCompact.COVER_HEIGHT,
                (com.limelight.shell.screens.HomeCompact.TILE * layout.coverScale) / layout.coverHeight,
                .001f,
            )
        }
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun liveGameLibraryRendersAtSteamDeckAndDesktopSizes() {
        val host = LinuxDiscoveredHost("Lees-Pc", 47989, listOf("192.0.2.10"), paired = true)
        val app = LinuxGameStreamTransport.GameStreamApp(1801956417, 3, "GoldenEye 007", "", false)
        for ((width, height) in listOf(1280 to 800, 1920 to 1080)) {
            val scene = ImageComposeScene(width, height, coroutineContext = Dispatchers.Unconfined)
            try {
                scene.setContent {
                    CompositionLocalProvider(
                        LocalDelosColors provides delosColors(Appearance(), null),
                        LocalReducedMotion provides true,
                    ) {
                        Stage {
                            AppsDesktopContent(
                                host = host, apps = listOf(app), status = null, selectedAppId = app.id,
                                artworkByAppId = emptyMap(), loading = false, onSelectApp = {},
                                onLaunch = { _, _ -> }, onRetry = {}, onBack = {},
                            )
                        }
                    }
                }
                val image = scene.render(0L).use { it.encodeToData()!!.bytes }
                assertTrue("the live DELOS library must render at ${width}x$height", image.isNotEmpty())
            } finally { scene.close() }
        }
    }

    @Test fun savedPairedHostSkipsFirstRunOnboarding() {
        assertEquals(DesktopScreen.DEVICES, initialDesktopScreen(initiallyDevices = false, pairedHostAvailable = true))
        assertEquals(DesktopScreen.BOOT, initialDesktopScreen(initiallyDevices = false, pairedHostAvailable = false))
        assertEquals(DesktopScreen.DEVICES, initialDesktopScreen(initiallyDevices = true, pairedHostAvailable = false))
    }

    // Synthetic key construction is internal in Compose 1.12; confined to this
    // integration test, with the Compose version pinned by the desktop build.
    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun originalBootReceivesInitialFocusAndKeyboardActivation() {
        var begins = 0
        var skips = 0
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(LocalDelosColors provides delosColors(Appearance(), null),
                    com.limelight.shell.ui.LocalFeedback provides com.limelight.shell.ui.Feedback().apply { soundsEnabled = false }) {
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
        assertEquals("Skip to home", DelosStrings["firstrun_boot_skip"])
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
    @Test fun normalBootGetStartedOpensDevicesInsteadOfFixtureLibrary() {
        fun devicesRaster(fromBoot: Boolean): ByteArray {
            val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
            try {
                scene.setContent {
                    CompositionLocalProvider(
                        LocalDelosColors provides delosColors(Appearance(), null),
                        LocalReducedMotion provides true,
                    ) {
                        DesktopPreview(
                            DesktopOptions(), animate = false, initiallyDevices = !fromBoot,
                            discoveredHosts = emptyList(),
                        )
                    }
                }
                repeat(5) { scene.render(it * 100_000_000L).close() }
                if (fromBoot) {
                    scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyDown))
                    scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyUp))
                    repeat(5) { scene.render((600L + it * 100L) * 1_000_000L).close() }
                }
                return scene.render(1_500_000_000L).use { it.encodeToData()!!.bytes }
            } finally { scene.close() }
        }
        assertArrayEquals("Get started must open live devices instead of the fixture-backed home preview",
            devicesRaster(fromBoot = false), devicesRaster(fromBoot = true))
        assertFalse("The fixture library remains opt-in", DesktopOptions().homePreview)
    }

    @Test fun pairedInstallationOpensTheSameHostScreenAsExplicitDeviceSelection() {
        fun raster(paired: Boolean, devices: Boolean): ByteArray {
            val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
            try {
                scene.setContent {
                    CompositionLocalProvider(
                        LocalDelosColors provides delosColors(Appearance(), null),
                        LocalReducedMotion provides true,
                    ) {
                        DesktopPreview(
                            DesktopOptions(), animate = false, pairedHostAvailable = paired,
                            initiallyDevices = devices, discoveredHosts = emptyList(),
                        )
                    }
                }
                repeat(5) { scene.render(it * 100_000_000L).close() }
                return scene.render(1_000_000_000L).use { it.encodeToData()!!.bytes }
            } finally { scene.close() }
        }
        assertArrayEquals("A saved paired host should bypass first-run onboarding", raster(paired = true, devices = false), raster(paired = false, devices = true))
    }

    @Test fun deviceDiscoveryScreenRendersOfflineWithoutStartingNetworkDiscovery() {
        val options = DesktopOptions(width = 1280, height = 720, devicesPreview = true)
        val image = ImageIO.read(ByteArrayInputStream(renderPreview(options)))
        assertEquals(1280, image.width)
        assertEquals(720, image.height)
        assertTrue("DELOS device screen should render its title, discovery state, and controls", (0 until image.height step 4).flatMap { y -> (0 until image.width step 4).map { x -> image.getRGB(x, y) } }.toSet().size > 200)
    }

    @Test fun pairingScreenShowsClientPinInsteadOfAnEditableHostPinField() {
        fun renderPairing(pin: String, pairing: Boolean): ByteArray {
            val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
            try {
                scene.setContent {
                    CompositionLocalProvider(
                        LocalDelosColors provides delosColors(Appearance(), null),
                        LocalReducedMotion provides true,
                    ) {
                        Stage {
                            PairDesktopContent(
                                LinuxDiscoveredHost("Lees-Pc", 47989, listOf("192.168.0.42")),
                                pin, if (pairing) "Waiting for Lees-Pc." else "GameStream returned HTTP 401.", pairing,
                                onRetry = {}, onCancel = {},
                            )
                        }
                    }
                }
                repeat(4) { scene.render(it * 100_000_000L).close() }
                return scene.render(500_000_000L).use { it.encodeToData()!!.bytes }
            } finally { scene.close() }
        }
        val pinOne = renderPairing("1234", true)
        val pinTwo = renderPairing("5678", true)
        val ended = renderPairing("1234", false)
        assertFalse("The pairing view must visibly render the client-generated PIN", pinOne.contentEquals(pinTwo))
        assertFalse("The failed flow must render an ended state while retaining its PIN", pinOne.contentEquals(ended))
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun failedGameLibraryKeepsRetryAndBackActionsControllerAccessible() {
        var retries = 0
        var backs = 0
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(
                    LocalDelosColors provides delosColors(Appearance(), null),
                    LocalReducedMotion provides true,
                ) {
                    Stage {
                        AppsDesktopContent(
                            host = LinuxDiscoveredHost("Lees-Pc", 47989, listOf("192.168.0.42")),
                            apps = emptyList(),
                            status = "Loading the host's apps timed out. Retry or go back to the PC.",
                            selectedAppId = null,
                            artworkByAppId = emptyMap(),
                            loading = false,
                            onSelectApp = {},
                            onLaunch = { _, _ -> },
                            onRetry = { retries++ },
                            onBack = { backs++ },
                        )
                    }
                }
            }
            repeat(4) { scene.render(it * 100_000_000L).close() }
            fun press(key: Key) {
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
                repeat(2) { scene.render((500L + it * 100L) * 1_000_000L).close() }
            }
            press(Key.Enter)
            assertEquals("The timeout state must offer an actual retry action", 1, retries)
            press(Key.DirectionRight)
            press(Key.Enter)
            assertEquals("The controller can back out after a timeout", 1, backs)
        } finally { scene.close() }
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun activatingARealHostLibraryTileLaunchesItsExactAppId() {
        val launched = mutableListOf<Int>()
        val apps = (41..56).map { id ->
            com.limelight.desktop.protocol.LinuxGameStreamTransport.GameStreamApp(id, id - 41, "Host app $id", "uuid-$id", id % 2 == 0)
        }
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(
                    LocalDelosColors provides delosColors(Appearance(), null),
                    LocalReducedMotion provides true,
                ) {
                    Stage {
                        AppsDesktopContent(
                            host = LinuxDiscoveredHost("Lees-Pc", 47989, listOf("192.168.0.42")),
                            apps = apps, status = null, selectedAppId = 41, artworkByAppId = emptyMap(), loading = false,
                            onSelectApp = {}, onLaunch = { app, _ -> launched += app.id }, onRetry = {}, onBack = {},
                        )
                    }
                }
            }
            repeat(4) { scene.render(it * 100_000_000L).close() }
            scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyDown))
            scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyUp))
            assertEquals("A/Enter on a focused real app starts the exact host app instead of only selecting it", listOf(41), launched)
            LocalPillFocusOrder.focusFirst()
            LocalPillFocusOrder.move(1)
            repeat(2) { scene.render((600L + it * 100L) * 1_000_000L).close() }
            LocalPillFocusOrder.activate()
            assertEquals("The Xbox A action uses the same focused app activation route", listOf(41, 42), launched)
        } finally { scene.close() }
    }

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun discoveredHostCanBeSelectedAndOpensPairingScaffoldByKeyboard() {
        val host = LinuxDiscoveredHost("Living Room PC", 47989, listOf("192.0.2.10"))
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(
                    LocalDelosColors provides delosColors(Appearance(), null),
                    LocalReducedMotion provides true,
                ) {
                    DesktopPreview(DesktopOptions(), animate = false, initiallyDevices = true, discoveredHosts = listOf(host))
                }
            }
            repeat(4) { scene.render(it * 100_000_000L).close() }
            fun screenshot() = scene.render(1_000_000_000L).use { it.encodeToData()!!.bytes }
            fun press(key: Key) {
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
                repeat(3) { scene.render((1_100L + it * 100L) * 1_000_000L).close() }
            }
            val devices = screenshot()
            press(Key.Enter)
            val selectedHost = screenshot()
            assertFalse("Selecting a discovered host opens its DELOS host actions", devices.contentEquals(selectedHost))
            press(Key.Enter)
            val pairing = screenshot()
            assertFalse("Pair with PIN opens the host-specific pairing scaffold", selectedHost.contentEquals(pairing))
            press(Key.Escape)
            assertTrue("Back returns from PIN entry to the selected host", selectedHost.contentEquals(screenshot()))
            press(Key.DirectionRight)
            press(Key.Enter)
            val apps = screenshot()
            assertFalse("Directional focus reaches the host app-list scaffold", selectedHost.contentEquals(apps))
            press(Key.Escape)
            assertTrue("Back returns from app selection to the selected host", selectedHost.contentEquals(screenshot()))
        } finally { scene.close() }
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

    @OptIn(ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun settingsScreenIsControllerNavigableFromHostDiscovery() {
        val scene = ImageComposeScene(1280, 720, coroutineContext = Dispatchers.Unconfined)
        try {
            scene.setContent {
                CompositionLocalProvider(
                    LocalDelosColors provides delosColors(Appearance(), null),
                    LocalReducedMotion provides true,
                ) {
                    DesktopPreview(DesktopOptions(), animate = false, initiallyDevices = true)
                }
            }
            repeat(4) { scene.render(it * 100_000_000L).close() }
            fun press(key: Key) {
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown))
                scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp))
                repeat(3) { scene.render((600L + it * 100L) * 1_000_000L).close() }
            }
            val devices = scene.render(1_000_000_000L).use { it.encodeToData()!!.bytes }
            press(Key.DirectionRight)
            press(Key.Enter)
            val settings = scene.render(1_500_000_000L).use { it.encodeToData()!!.bytes }
            assertFalse("Controller focus reaches persisted stream settings", devices.contentEquals(settings))
        } finally { scene.close() }
    }

    @Test fun rejectsUnsupportedArgumentsInsteadOfPretendingToImplementThem() {
        for (args in listOf(arrayOf("--stream"), arrayOf("--size", "99999x720"), arrayOf("--palette", "missing"))) {
            assertThrows(Exception::class.java) { DesktopOptions.parse(args) }
        }
    }
}
