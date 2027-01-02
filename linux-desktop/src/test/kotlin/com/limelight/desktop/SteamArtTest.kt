// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest

/** DELOS's artwork in the player's Steam library ([SteamArt]): an earlier release's is renewed, everything else stays. */
class SteamArtTest {
    private val root = Files.createTempDirectory("steam-art").toFile()
    private val home = File(root, "home")
    private val art = File(root, "steam-art").apply { mkdirs() }

    /** Old pictures of four lengths; the packaged list names them as it does the real ones. */
    private val old = mapOf("p.png" to "old cover", ".png" to "old wide one", "_hero.png" to "the old hero there", "_logo.png" to "old")
    private val new = mapOf("p.png" to "cover.png", ".png" to "wide.png", "_hero.png" to "hero.png", "_logo.png" to "logo.png")

    init {
        File(art, "replaced.txt").writeText("# earlier\n" + old.entries.joinToString("\n") { (suffix, text) ->
            "${new[suffix]} $suffix ${text.length} ${MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }}"
        } + "\n")
        new.values.forEach { File(art, it).writeText("new $it") }
    }

    @After fun close() { root.deleteRecursively() }

    private fun grid(user: String, steam: String = ".local/share/Steam") = File(home, "$steam/userdata/$user/config/grid").apply { mkdirs() }
    private fun File.put(id: String, pictures: Map<String, String>) = pictures.forEach { (suffix, text) -> File(this, id + suffix).writeText(text) }
    private fun File.pictures(id: String) = old.keys.associateWith { File(this, id + it).readText() }
    private val renewed = new.mapValues { "new ${it.value}" }

    @Test fun everyAccountGetsTheNewArtworkOnce() {
        val grids = listOf(grid("101"), grid("202"))
        // Steam's own id of a shortcut and the installer's: whatever the id, the bytes decide
        grids[0].put("2643893307", old)
        grids[1].put("3123456789", old)
        // The second way to the same Steam
        File(home, ".steam").mkdirs()
        Files.createSymbolicLink(File(home, ".steam/steam").toPath(), File(home, ".local/share/Steam").toPath())
        assertEquals(8, SteamArt.refresh(home, art))
        assertEquals(renewed, grids[0].pictures("2643893307"))
        assertEquals(renewed, grids[1].pictures("3123456789"))
        assertEquals("nothing else is left beside them", 4, grids[0].list()!!.size)
        val times = grids[0].listFiles()!!.associate { it.name to Files.getLastModifiedTime(it.toPath()) }
        assertEquals("the second start", 0, SteamArt.refresh(home, art))
        assertEquals(times, grids[0].listFiles()!!.associate { it.name to Files.getLastModifiedTime(it.toPath()) })
    }

    @Test fun thePlayersOwnPicturesStay() {
        val grid = grid("101")
        // One of the old one's length, one of his own, an old one in another place, one that only links to an old one, a file that is no artwork
        val own = mapOf("1p.png" to "my  cover", "1.png" to "mine", "1_hero.png" to "old cover", "notes.png" to "old wide one")
        own.forEach { (name, text) -> File(grid, name).writeText(text) }
        val kept = File(root, "kept.png").apply { writeText("old") }
        Files.createSymbolicLink(File(grid, "1_logo.png").toPath(), kept.toPath())
        assertEquals(0, SteamArt.refresh(home, art))
        assertEquals(own, own.keys.associateWith { File(grid, it).readText() })
        assertEquals("old", kept.readText())
        assertEquals(true, Files.isSymbolicLink(File(grid, "1_logo.png").toPath()))
    }

    @Test fun theFileKeepsItsPermissions() {
        val cover = File(grid("101"), "1p.png").apply { writeText(old.getValue("p.png")) }
        Files.setPosixFilePermissions(cover.toPath(), PosixFilePermissions.fromString("rw-r-----"))
        assertEquals(1, SteamArt.refresh(home, art))
        assertEquals("rw-r-----", PosixFilePermissions.toString(Files.getPosixFilePermissions(cover.toPath())))
    }

    @Test fun noSteamNoGridAndFlathubsSteamAreLeftAlone() {
        assertEquals(0, SteamArt.refresh(home, art))
        File(home, ".local/share/Steam/userdata/101/config").mkdirs()
        val flathub = grid("101", ".var/app/com.valvesoftware.Steam/.local/share/Steam").apply { put("1", old) }
        File(home, ".steam").mkdirs()
        Files.createSymbolicLink(File(home, ".steam/steam").toPath(), File(home, ".var/app/com.valvesoftware.Steam/.local/share/Steam").toPath())
        assertEquals(0, SteamArt.refresh(home, art))
        assertEquals(old, flathub.pictures("1"))
        assertFalse(File(home, ".local/share/Steam/userdata/101/config/grid").exists())
        assertEquals("a package without the list", 0, SteamArt.refresh(home, File(root, "none")))
    }

    /** The packaged list: each picture it names is packaged, and none of them is an old one itself (each start would write it again). */
    @Test fun thePackagedArtworkIsNotTheReplacedOne() {
        val packaged = File("package/linux/steam-art")
        val home = File(root, "other")
        val grid = File(home, ".local/share/Steam/userdata/1/config/grid").apply { mkdirs() }
        new.forEach { (suffix, name) -> File(packaged, name).copyTo(File(grid, "7$suffix")) }
        assertEquals(0, SteamArt.refresh(home, packaged))
        val named = File(packaged, "replaced.txt").readLines().filterNot { it.startsWith("#") }.map { it.split(" ").let { (source, suffix) -> suffix to source } }.toSet()
        assertEquals(new.toList().toSet(), named)
    }
}
