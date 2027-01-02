// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.installer

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The installer window's logic: the script's status and events, the pages and the command the choices become (DELOS-linux#45). */
class InstallerModelTest {
    private fun status(vararg lines: String) = InstallerStatus.parse(lines.joinToString("\n"))

    @Test
    fun `the status names the system, the installs with their versions, the offers, Steam and the newest release`() {
        val s = status("system=steamos", "pretty=SteamOS 3.7", "installed=portable", "version.portable=1.7.0", "installed=flatpak", "version.flatpak=",
            "offer=flatpak", "steam=1", "kishi_rule=0", "newest=v1.8.0", "garbage line")
        assertEquals("SteamOS 3.7", s.pretty)
        assertEquals(mapOf(InstallKind.STANDARD to "1.7.0", InstallKind.FLATPAK to null), s.installed)
        assertEquals(setOf(InstallKind.STANDARD, InstallKind.FLATPAK), s.offers)
        assertTrue(s.steam)
        assertFalse(s.kishiRule)
        assertEquals("1.8.0", s.newestVersion)
        assertEquals(InstallKind.STANDARD, s.primary)
        assertFalse(s.upToDate)
    }

    @Test
    fun `an empty or broken status offers a fresh standard install of an unknown newest release`() {
        val s = InstallerStatus.parse("")
        assertEquals("Linux", s.pretty)
        assertTrue(s.installed.isEmpty())
        assertEquals(setOf(InstallKind.STANDARD), s.offers)
        assertNull(status("newest=nonsense").newest)
    }

    @Test
    fun `the script's lines become events and anything else is ignored`() {
        assertEquals(InstallerEvent.Progress(15, "Downloading DELOS"), InstallerEvent.parse("progress 15 Downloading DELOS"))
        assertEquals(InstallerEvent.Progress(100, "Done"), InstallerEvent.parse("progress 250 Done"))
        assertEquals(InstallerEvent.Note("x y"), InstallerEvent.parse("note x y"))
        assertEquals(InstallerEvent.Error("It failed."), InstallerEvent.parse("error It failed."))
        assertEquals(InstallerEvent.Done(removed = true), InstallerEvent.parse("done removed"))
        assertEquals(InstallerEvent.Done(removed = false), InstallerEvent.parse("done installed"))
        assertNull(InstallerEvent.parse("say Welcome"))
        assertNull(InstallerEvent.parse("progress x y"))
        assertNull(InstallerEvent.parse("Downloading…"))
    }

    @Test
    fun `every step and note the script reports has a text in the app's languages`() {
        val script = File("package/linux/delos-installer.sh").readText()
        // The work the window runs: the install and removal steps (the window's own opening steps never reach it)
        val work = script.substringBefore("installer_window()")
        val steps = Regex("""progress [0-9]+ "([^"]*)"""").findAll(work).map { it.groupValues[1] }.toSet()
        assertEquals(steps, InstallerEvent.STEPS.keys.toSet())
        val notes = Regex("""(?:steam|kishi)_note="([^"]+)"""").findAll(script).map { it.groupValues[1] }.toSet()
        assertEquals(notes, InstallerEvent.NOTES.keys.toSet())
    }

    @Test
    fun `a fresh install asks the package only when there is a choice and the extras only when there are some`() {
        val plain = InstallerFlow(status("steam=0", "kishi_rule=1"), from = null)
        assertEquals(listOf(InstallerPage.WELCOME), plain.choicePages)
        val full = InstallerFlow(status("offer=flatpak", "offer=pacman", "steam=1"), from = null)
        assertEquals(listOf(InstallerPage.WELCOME, InstallerPage.PACKAGE, InstallerPage.EXTRAS), full.choicePages)
        assertEquals(InstallerPage.PACKAGE, full.next(InstallerPage.WELCOME))
        assertNull(full.next(InstallerPage.EXTRAS))
        assertEquals(InstallerPage.PACKAGE, full.back(InstallerPage.EXTRAS))
        assertNull(full.back(InstallerPage.WELCOME))
        // The Arch package brings the Kishi rule itself
        full.kind = InstallKind.ARCH
        assertFalse(full.offersKishi)
    }

    @Test
    fun `a fresh standard install uses the package the window was opened from, with the chosen extras`() {
        val flow = InstallerFlow(status("steam=1"), from = "/tmp/delos-installer.X")
        flow.kishi = true
        assertEquals(listOf("--ui", "machine", "--yes", "--mode", "portable", "--steam", "--kishi", "--no-launch", "--from", "/tmp/delos-installer.X"), flow.scriptArgs())
        flow.kind = InstallKind.FLATPAK
        flow.steam = false
        assertEquals(listOf("--ui", "machine", "--yes", "--mode", "flatpak", "--no-steam", "--kishi", "--no-launch"), flow.scriptArgs())
    }

    @Test
    fun `an installed DELOS is updated or repaired the way it was installed, and removed with its extras`() {
        val flow = InstallerFlow(status("installed=pacman", "version.pacman=1.7.0", "newest=v1.8.0", "steam=1"), from = "/tmp/x")
        assertEquals(listOf(InstallerPage.EXISTING), flow.choicePages)
        assertEquals(InstallerAction.entries, flow.actions)
        assertEquals(InstallerAction.UPDATE, flow.action)
        assertEquals(listOf("--ui", "machine", "--yes", "--mode", "pacman", "--no-steam", "--no-kishi", "--no-launch"), flow.scriptArgs())
        flow.action = InstallerAction.REMOVE
        assertTrue(flow.removing)
        assertEquals(listOf("--ui", "machine", "--uninstall"), flow.scriptArgs())
    }

    /** Cancelled later, an install left Steam closed and a removal left the sign-ins. */
    @Test
    fun `only an install's download can be cancelled`() {
        val script = File("package/linux/delos-installer.sh").readText()
        fun percent(step: String) = Regex("""progress ([0-9]+) "$step""").find(script)!!.groupValues[1].toInt()
        val install = InstallerFlow(status("steam=1"), from = null)
        assertTrue(install.cancellable(0))
        assertTrue(install.cancellable(percent("Downloading DELOS")))
        for (step in listOf("Installing DELOS", "Installing the Arch package", "Installing the Flatpak", "Adding DELOS to Steam")) {
            assertFalse(install.cancellable(percent(step)), step)
        }
        val installed = InstallerFlow(status("installed=portable"), from = null)
        assertTrue(installed.cancellable(percent("Downloading DELOS")))
        installed.action = InstallerAction.REMOVE
        assertFalse(installed.cancellable(0))
    }

    @Test
    fun `the newest installed DELOS offers repair and removal, not an update`() {
        val flow = InstallerFlow(status("installed=portable", "version.portable=1.8.0", "newest=v1.8.0"), from = null)
        assertEquals(listOf(InstallerAction.REPAIR, InstallerAction.REMOVE), flow.actions)
        assertEquals(InstallerAction.REPAIR, flow.action)
        // An install whose version cannot be read keeps the update
        assertFalse(InstallerFlow(status("installed=flatpak", "newest=v1.8.0"), from = null).status.upToDate)
    }

    @Test
    fun `Open DELOS starts the install that was made`() {
        val standard = InstallerFlow(status(), from = null)
        assertEquals("setsid", InstallerRunner.launchCommand(standard).first())
        assertTrue(InstallerRunner.launchCommand(standard).last().endsWith(".local/opt/delos-linux/bin/delos-linux"))
        standard.kind = InstallKind.FLATPAK
        assertEquals(listOf("setsid", "-f", "flatpak", "run", "io.github.delos_stream.Delos"), InstallerRunner.launchCommand(standard))
        assertEquals(listOf("setsid", "-f", "/usr/bin/delos-linux"),
            InstallerRunner.launchCommand(InstallerFlow(status("installed=pacman"), from = null)))
    }
}
