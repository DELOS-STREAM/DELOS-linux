// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.diag.DiagLog
import com.limelight.update.LinuxInstall
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest

/**
 * DELOS's artwork in the player's Steam library, renewed: the installer put it in Steam's grid folders once, and a later release's is new.
 * Only a file that is byte for byte what an earlier release shipped (`steam-art/replaced.txt`) is replaced; the player's own pictures stay.
 * The Flatpak's sandbox does not reach Steam's folders, so nothing is found there: the installer and the update do it on the host
 * (`steam_refresh_art` in delos-installer.sh, the same rules).
 */
internal object SteamArt {
    /** An earlier release's picture: what replaces it, its name's end after the shortcut's id, and its bytes. */
    private class Replaced(val source: File, val suffix: String, val size: Long, val sha256: String)

    /** Beside the start, once the window has had its time; never on a caller's thread. */
    fun refreshLater() {
        val art = LinuxInstall.appRoot(System.getProperty("skiko.library.path"))?.let { File(it, "steam-art") } ?: return
        val home = File(System.getProperty("user.home"))
        Thread({
            Thread.sleep(START_MS)
            runCatching { refresh(home, art) }
                .onSuccess { if (it > 0) DiagLog.i("Steam", "$it pictures of DELOS in Steam are the new ones") } // l10n-ignore
                .onFailure { DiagLog.w("Steam", "the artwork in Steam stays as it is: ${it.javaClass.simpleName}") } // l10n-ignore
        }, "DELOS Steam art").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    /** Replaces the earlier artwork in every account of the system's Steam under [home] by that in [art]; returns how many files. */
    fun refresh(home: File, art: File): Int {
        val list = File(art, "replaced.txt").takeIf { it.isFile } ?: return 0
        val replaced = list.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
            val (source, suffix, size, sha256) = line.trim().split(Regex("\\s+"))
            Replaced(File(art, source), suffix, size.toLong(), sha256)
        }.filter { it.source.isFile }
        var count = 0
        for (file in grids(home).flatMap { it.listFiles().orEmpty().asList() }) {
            val old = replaced.firstOrNull { file.name.endsWith(it.suffix) && ID.matches(file.name.removeSuffix(it.suffix)) } ?: continue
            // The size first: of a player's own pictures not one is read
            if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || file.length() != old.size || sha256(file) != old.sha256) continue
            // One file that cannot be written does not keep the others
            if (runCatching { replace(file, old.source) }.isSuccess) count++
        }
        return count
    }

    /** The artwork folder of every account of the system's own Steam, as the installer's `steam_users`: Flathub's Steam is not one. */
    private fun grids(home: File): List<File> {
        val flathub = File(home, ".var/app/com.valvesoftware.Steam").canonicalFile
        return listOf(".local/share/Steam", ".steam/steam").map { File(home, it).canonicalFile }.distinct()
            .filterNot { it.startsWith(flathub) }
            .flatMap { File(it, "userdata").listFiles().orEmpty().asList() }.filter { it.name.first() in '1'..'9' }
            .map { File(it, "config/grid") }
    }

    /** Written beside and renamed: Steam sees the old picture or the new one, whole. */
    private fun replace(file: File, source: File) {
        val written = File(file.path + ".delos-new").toPath()
        try {
            Files.copy(source.toPath(), written, REPLACE_EXISTING)
            Files.setPosixFilePermissions(written, Files.getPosixFilePermissions(file.toPath()))
            Files.move(written, file.toPath(), ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(written)
        }
    }

    private fun sha256(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private val ID = Regex("[0-9]+")
    private const val START_MS = 5_000L
}
