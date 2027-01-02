package com.limelight.update

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinuxInstallTest {
    private val home = Files.createTempDirectory("home").toFile()
    private val standardRoot = File(home, ".local/opt/delos-linux").apply { mkdirs() }

    @Test
    fun `the install is found from the Flatpak id or where the app bundle is`() {
        assertEquals(LinuxInstall.Flatpak, LinuxInstall.detect(mapOf("FLATPAK_ID" to LinuxInstall.Flatpak.ID), null, home, "amd64"))
        assertEquals(LinuxInstall.Standard(standardRoot.canonicalFile),
            LinuxInstall.detect(emptyMap(), LinuxInstall.appRoot(File(standardRoot, "lib/app").path), home, "amd64"))
        assertEquals(LinuxInstall.Arch, LinuxInstall.detect(emptyMap(), File("/opt/delos-linux"), home, "x86_64"))
    }

    @Test
    fun `a development run, another Flatpak, an unpacked archive elsewhere or another CPU is unknown`() {
        assertNull(LinuxInstall.detect(emptyMap(), null, home, "amd64"))
        assertNull(LinuxInstall.detect(mapOf("FLATPAK_ID" to "org.other.App"), File("/tmp/x"), home, "amd64"))
        assertNull(LinuxInstall.detect(emptyMap(), File(home, "Downloads/delos-linux-1.8.0"), home, "amd64"))
        assertNull(LinuxInstall.detect(mapOf("FLATPAK_ID" to LinuxInstall.Flatpak.ID), standardRoot, home, "aarch64"))
    }

    @Test
    fun `each install takes only its own package of that version`() {
        val standard = LinuxInstall.Standard(standardRoot)
        assertTrue(standard.matches("delos-linux-1.8.0-x86_64.tar.gz", "1.8.0"))
        assertTrue(!standard.matches("delos-linux-1.8.1-x86_64.tar.gz", "1.8.0"))
        assertTrue(!standard.matches("delos-linux-1.8.0-x86_64.flatpak", "1.8.0"))
        assertTrue(LinuxInstall.Arch.matches("delos-linux-1.8.0-2-x86_64.pkg.tar.zst", "1.8.0"))
        assertTrue(!LinuxInstall.Arch.matches("delos-linux-1.8.0x-1-x86_64.pkg.tar.zst", "1.8.0"))
        assertTrue(LinuxInstall.FILE_NAME.matches("delos-linux-1.8.0-1-x86_64.pkg.tar.zst"))
        assertTrue(!LinuxInstall.FILE_NAME.matches("../delos-linux.tar.gz"))
        assertTrue(!LinuxInstall.FILE_NAME.matches("delos.sh"))
    }

    private class Runner(private val exits: List<Int>) : ProcessRunner {
        val ran = mutableListOf<List<String>>()
        override fun run(command: List<String>, log: (String) -> Unit): Int { ran += command; return exits.getOrElse(ran.size - 1) { 0 } }
    }

    private fun installer(install: LinuxInstall, runner: ProcessRunner): Triple<LinuxPackageInstaller, MutableList<InstallOutcome>, MutableList<List<String>>> {
        val outcomes = mutableListOf<InstallOutcome>()
        val restarts = mutableListOf<List<String>>()
        val work = File(home, "work")
        return Triple(LinuxPackageInstaller(install, { work }, runner, {}).also { it.onResult = outcomes::add; it.restart = restarts::add }, outcomes, restarts)
    }

    @Test
    fun `the standard package is unpacked, swapped in by its own script, and the new DELOS starts`() {
        val runner = Runner(listOf(0, 0))
        val (installer, outcomes, restarts) = installer(LinuxInstall.Standard(standardRoot), runner)
        installer.install(File("/cache/updates/delos-linux-1.8.0-x86_64.tar.gz"))
        assertEquals("tar", runner.ran[0][0])
        assertTrue(runner.ran[1].joinToString(" ").contains("install-user.sh"))
        assertEquals(listOf(InstallOutcome.SUCCESS), outcomes)
        assertEquals(listOf(listOf("setsid", "-f", File(standardRoot, "bin/delos-linux").path)), restarts)
        assertTrue(!File(home, "work").exists())
    }

    @Test
    fun `a failed step stops there, reports a failure and starts nothing`() {
        val runner = Runner(listOf(2))
        val (installer, outcomes, restarts) = installer(LinuxInstall.Standard(standardRoot), runner)
        installer.install(File("/cache/updates/delos-linux-1.8.0-x86_64.tar.gz"))
        assertEquals(1, runner.ran.size)
        assertEquals(listOf(InstallOutcome.FAILED), outcomes)
        assertTrue(restarts.isEmpty())
    }

    @Test
    fun `closing the password window of the Arch package is a cancel, not a failure`() {
        for (exit in LinuxInstall.ABORTED_EXITS) {
            val runner = Runner(listOf(exit))
            val (installer, outcomes, restarts) = installer(LinuxInstall.Arch, runner)
            installer.install(File("/cache/updates/delos-linux-1.8.0-1-x86_64.pkg.tar.zst"))
            assertEquals(listOf("pkexec", "pacman", "-U", "--noconfirm", "/cache/updates/delos-linux-1.8.0-1-x86_64.pkg.tar.zst"), runner.ran.single())
            assertEquals(listOf(InstallOutcome.ABORTED), outcomes)
            assertTrue(restarts.isEmpty())
        }
    }

    @Test
    fun `the Flatpak is installed again by the host's flatpak and started through it`() {
        val runner = Runner(listOf(0))
        val (installer, outcomes, restarts) = installer(LinuxInstall.Flatpak, runner)
        installer.install(File("/cache/updates/delos-linux-1.8.0-x86_64.flatpak"))
        assertEquals(listOf("flatpak-spawn", "--host", "flatpak", "install", "--user", "-y", "--reinstall", "--bundle",
            "/cache/updates/delos-linux-1.8.0-x86_64.flatpak"), runner.ran.first())
        assertEquals(listOf(InstallOutcome.SUCCESS), outcomes)
        assertEquals(listOf(listOf("flatpak-spawn", "--host", "flatpak", "run", LinuxInstall.Flatpak.ID)), restarts)
    }

    /** Run for real against a host without that Flatpak: the artwork in Steam is no reason to call an installed update failed. */
    @Test
    fun `the Flatpak's artwork in Steam never fails the update`() {
        val refresh = LinuxInstall.Flatpak.installCommands(File("/cache/x.flatpak"), File(home, "work")).last()
        assertEquals(0, ProcessRunner.SYSTEM.run(refresh) {})
        // The host's side of it, with stand-ins for flatpak-spawn and flatpak
        val bin = File(home, "bin").apply { mkdirs() }
        val bundle = File(home, "flat pak/files/lib/delos").apply { mkdirs() }
        File(bundle, "delos-installer.sh").writeText("printf '%s' \"\$1\" > '${File(home, "ran").path}'")
        File(bin, "flatpak-spawn").apply { writeText("#!/bin/sh\nshift\nexec \"\$@\"\n"); setExecutable(true) }
        File(bin, "flatpak").apply { writeText("#!/bin/sh\necho '${File(home, "flat pak").path}'\n"); setExecutable(true) }
        assertEquals(0, ProcessRunner.SYSTEM.run(listOf("env", "PATH=${bin.path}:${System.getenv("PATH")}") + refresh) {})
        assertEquals("--refresh-art", File(home, "ran").readText())
    }

    @Test
    fun `a tool that is missing fails the install through the controller's error path`() {
        val (installer, outcomes, _) = installer(LinuxInstall.Arch) { _, _ -> throw IOException("pkexec not found") }
        assertFailsWith<IOException> { installer.install(File("/cache/updates/delos-linux-1.8.0-1-x86_64.pkg.tar.zst")) }
        assertTrue(outcomes.isEmpty())
    }
}
