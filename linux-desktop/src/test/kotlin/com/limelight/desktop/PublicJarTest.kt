// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.Layer
import com.limelight.shell.Screen
import com.limelight.shell.StreamResult
import com.limelight.shell.StreamResultKind
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.zip.ZipFile

/** The jar a public build ships (build.gradle.kts, publicJarTest): it holds nothing of what is not announced, and the shell runs without it. */
class PublicJarTest : ShellSceneTest() {
    private val jar = System.getProperty("delos.publicJar")

    @Test fun thePublicJarHasNeitherTheProtocolNorTheScreensNorTheirTexts() {
        assumeTrue(jar != null)
        ZipFile(jar).use { zip ->
            val names = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
            assertTrue("the shell is there", "com/limelight/shell/ShellKt.class" in names)
            assertEquals(listOf("CloudNote", "XboxCloudBar", "XboxCloudSheet", "XboxColorsKt", "XboxSideMenuKt", "XboxStart", "XboxSupportKt"),
                names.filter { it.endsWith(".class") && ("/xbox/" in it || it.substringAfterLast('/').startsWith("Xbox") || "CompanionXbox" in it) }
                    .map { it.substringAfterLast('/').removeSuffix(".class").substringBefore('$') }.filter { it != "XboxStreams" }.distinct().sorted())
            assertFalse(names.any { "libdelos-xbox" in it || "datachannel" in it })
            val texts = names.filter { it.startsWith("delos/strings/") }
            assertEquals(11, texts.size)
            for (name in texts) zip.getInputStream(zip.getEntry(name)).reader().use { it.readText() }.let { text ->
                assertFalse(name, "Game Pass" in text || "Cloud Gaming" in text)
                assertEquals(name, emptyList<String>(), Regex("\"[a-z0-9_]*xbox[a-z0-9_]*\"").findAll(text).map { it.value }.toList())
                assertTrue("the other texts stay in $name", "settings_native_menu_swipe_title" in text)
            }
        }
    }

    /** Not only what the shell's run below comes across: no code of the jar that can run needs a class that was left out. */
    @Test fun nothingThatCanRunNeedsWhatWasLeftOut() {
        assumeTrue(jar != null)
        val support = "com.limelight.shell.xbox.XboxSupportKt"
        val off = listOf("getXBOX_BUILT", "getXBOX_SUPPORTED", "getXBOX_CLOUD_SUPPORTED")
        for (switch in off) assertEquals(switch, false, Class.forName(support).getMethod(switch).invoke(null))
        ZipFile(jar).use { zip ->
            val missing = PublicJarReach(zip, off.map { "${support.replace('.', '/')}.$it" }.toSet() + "com/limelight/BuildConfig.DEBUG").missing { "/xbox/" in it }
            assertEquals(BEHIND_A_VALUE.sorted().joinToString("\n"), missing.sorted().joinToString("\n"))
        }
    }

    @Test fun theShellRunsFromThePublicJar() {
        assumeTrue(jar != null)
        assertTrue("from the jar", Screen::class.java.protectionDomain.codeSource.location.path.endsWith(".jar"))
        for (side in listOf(PlatformSide.PC, PlatformSide.PLAYSTATION)) {
            val window = shellAt(Screen.Start, WIDE, ThemeChoice.DARK, side)
            try {
                window.run(20)
                assertEquals(listOf(PlatformSide.PC, PlatformSide.PLAYSTATION), PlatformSide.shown)
                onUi { shell.openLayer(Layer.Side, com.limelight.shell.FocusTracker()) }
                window.run(15)
                onUi { shell.closeLayer() }
                // A stream that ended: back at the start with a toast, or with the result overlay
                for (kind in StreamResultKind.entries) {
                    onUi { results.value = StreamResult(kind, "The PC ended the stream", "", null, "", "PC", 1, "Desktop", if (side == PlatformSide.PC) "" else "console", side) }
                    for (i in 0 until 40) { window.run(3); if (results.value == null) break }
                    assertNull("$side: the shell took $kind", results.value)
                }
                for (screen in listOf(Screen.Settings, Screen.SettingsSearch, Screen.PsSettings(ps5 = true), Screen.DeviceDetails())) {
                    onUi { shell.navigate(screen) }
                    window.run(10)
                }
            } finally {
                window.close()
            }
        }
    }

    private companion object {
        /** Read one by one: these run only on the side, or with the value, that a public build never has. A new one needs the same look, or a guard. */
        val BEHIND_A_VALUE = listOf(
            // The side of the screen is that side
            "CompanionPublisherKt.PublishCompanionContext -> XboxEntry", "CompanionPublisherKt.PublishCompanionContext -> XboxStep",
            "CompanionPublisherKt.PublishCompanionContext -> XboxWant", "ComposableSingletons\$PlatformSideKt.lambda -> XboxBackgroundKt",
            // The hint bar has the cloud library's note
            "ShellKt.HintBarLayer -> XboxCloudScreenKt",
            // The stream has the cloud's hours
            "StreamMenuBarKt.StreamMenuDock -> XboxHours", "StreamMenuLayoutKt.dockHeadTop -> StreamHoursLayout", "StreamMenuRootKt.StreamMenuRoot -> XboxHours",
            // The sides a copy offers are PlatformSide.shown's
            "ScopeCopy\$Companion.of -> XboxPrefs", "ScopeCopy\$Companion.of -> XboxSettingsRowsKt",
            // xboxSideMenu asks XBOX_SUPPORTED
            "ShellKt.Shell -> XboxSideRow",
            "SideMenuHeaderKt.AsideReading -> XboxAccountCircleKt",
            "XboxSideMenuKt\$WhenMappings.<clinit> -> XboxSideRow",
            "XboxSideMenuKt.XboxSideHeader -> XboxAccountCircleKt",
            "XboxSideMenuKt.XboxSideHeader -> XboxAccountFacts",
            "XboxSideMenuKt.XboxSideHeader -> XboxAccountState",
            "XboxSideMenuKt.XboxSideHeader -> XboxPlayer",
            "XboxSideMenuKt.XboxSideHeader -> XboxWorldKt",
            "XboxSideMenuKt.XboxSideRows -> XboxSideRow",
            "XboxSideMenuKt.XboxSideRows -> XboxStartKt",
            "XboxSideMenuKt.XboxSideRows -> XboxStep",
            "XboxSideMenuKt.XboxSideRows -> XboxWant",
            "XboxSideMenuKt.XboxSideRows -> XboxWorldKt",
            "XboxSideMenuKt.xboxSideRows -> XboxAccountState",
            "XboxSideMenuKt.xboxSideRows -> XboxSideRow",
            "XboxSideMenuKt.xboxSideRows -> XboxWorldKt",
            "XboxSideMenuKt.xboxSideStats -> XboxAccountCircleKt",
            "XboxSideMenuKt.xboxSideStats -> XboxAccountFacts",
            "XboxSideMenuKt.xboxSideStats -> XboxAccountState",
            "XboxSideMenuKt.xboxSideStats -> XboxPlayer",
            "XboxSideMenuKt.xboxSideStats -> XboxWorldKt",
        )
    }
}
