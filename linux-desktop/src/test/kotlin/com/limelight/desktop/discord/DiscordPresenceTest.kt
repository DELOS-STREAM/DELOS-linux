// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discord

import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.limelight.shell.settings.DiscordPlace

/** What DELOS for Linux shows on Discord (DELOS-private#8): "Playing <game> · via DELOS", its cover and time, or the library. */
class DiscordPresenceTest {
    private val texts = PresenceTexts(DiscordPlace.entries.associateWith { it.name }, via = "via DELOS")

    @Test fun aStreamShowsTheGameItsSteamCoverAndTheTimeSinceItStarted() {
        val activity = presenceActivity(PresenceState.Streaming("Elden Ring", 1_700_000_000_123, 1245620), texts)!!
        assertEquals("Elden Ring", activity.getString("details"))
        assertEquals("via DELOS", activity.getString("state"))
        assertEquals("the member list reads the game", 2, activity.getInt("status_display_type"))
        assertEquals(1_700_000_000, activity.getJSONObject("timestamps").getLong("start"))
        val assets = activity.getJSONObject("assets")
        assertEquals("https://cdn.cloudflare.steamstatic.com/steam/apps/1245620/library_600x900.jpg", assets.getString("large_image"))
        assertTrue(assets.getString("small_image").startsWith("https://delos-stream.com/"))
    }

    @Test fun aGameWithoutASteamIdShowsTheDelosIcon() {
        val assets = presenceActivity(PresenceState.Streaming("Desktop", 0, null), texts)!!.getJSONObject("assets")
        assertTrue(assets.getString("large_image").startsWith("https://delos-stream.com/"))
        assertFalse(assets.has("small_image"))
    }

    @Test fun outsideAStreamThePlaceShowsWithoutAGameAndOffClearsThePresence() {
        val settings = presenceActivity(PresenceState.Menu(DiscordPlace.SETTINGS), texts)!!
        assertEquals("SETTINGS", settings.getString("details"))
        assertFalse(settings.has("timestamps"))
        assertFalse("the member list reads DELOS, not the line", settings.has("status_display_type"))
        assertNull(presenceActivity(PresenceState.Off, texts))
    }

    @Test fun aLongNameFitsDiscordsLimit() {
        val activity = presenceActivity(PresenceState.Streaming("x".repeat(300), 0, null), texts)!!
        assertEquals(128, activity.getString("details").length)
    }

    @Test fun framesAreOpcodeAndLengthLittleEndianThenTheJson() {
        val frame = DiscordIpc.frame(1, "{\"é\":1}").order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1, frame.int)
        val length = frame.int
        val body = ByteArray(length).also { frame.get(it) }
        assertEquals("{\"é\":1}", String(body, StandardCharsets.UTF_8))
        assertEquals(8, length)
    }

    @Test fun theSocketIsLookedForInTheRuntimeDirectoryAndDiscordsFlatpak() {
        val paths = DiscordIpc.socketPaths(mapOf("XDG_RUNTIME_DIR" to "/run/user/1000"))
        assertEquals(Path.of("/run/user/1000/discord-ipc-0"), paths.first())
        assertTrue(Path.of("/run/user/1000/app/com.discordapp.Discord/discord-ipc-0") in paths)
        assertTrue(Path.of("/tmp/discord-ipc-9") in paths)
    }

    /** A fake Discord on a real Unix socket: the handshake, then the activity DELOS sets, then the clear on close. */
    @Test fun theActivityReachesDiscordAndIsClearedOnClose() {
        val dir = java.nio.file.Files.createTempDirectory("discord")
        val socket = dir.resolve("discord-ipc-0")
        val server = java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX)
            .bind(java.net.UnixDomainSocketAddress.of(socket))
        val received = java.util.concurrent.LinkedBlockingQueue<org.json.JSONObject>()
        val fake = Thread {
            server.accept().use { client ->
                fun read(): Pair<Int, String> {
                    val header = java.nio.ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                    while (header.hasRemaining()) if (client.read(header) < 0) return -1 to ""
                    header.flip()
                    val op = header.int
                    val body = java.nio.ByteBuffer.allocate(header.int)
                    while (body.hasRemaining()) client.read(body)
                    return op to String(body.array(), StandardCharsets.UTF_8)
                }
                fun reply(body: String) { val frame = DiscordIpc.frame(1, body); while (frame.hasRemaining()) client.write(frame) }
                val (op, hello) = read()
                received.add(org.json.JSONObject(hello).put("op", op))
                reply("{\"cmd\":\"DISPATCH\",\"evt\":\"READY\"}")
                while (true) {
                    val (frameOp, body) = read()
                    if (frameOp < 0) break
                    received.add(org.json.JSONObject(body))
                    reply("{\"cmd\":\"SET_ACTIVITY\",\"evt\":null}")
                }
            }
        }.apply { isDaemon = true; start() }
        val presence = DiscordPresence("1584240062541996126", { texts }, DiscordIpc("1584240062541996126") { listOf(socket) }, pid = 42)
        presence.update(PresenceState.Streaming("Elden Ring", 0, null))
        val hello = received.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals(0, hello.getInt("op"))
        assertEquals("1584240062541996126", hello.getString("client_id"))
        val set = received.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertEquals("SET_ACTIVITY", set.getString("cmd"))
        assertEquals(42, set.getJSONObject("args").getInt("pid"))
        assertEquals("Elden Ring", set.getJSONObject("args").getJSONObject("activity").getString("details"))
        presence.close()
        val clear = received.poll(5, java.util.concurrent.TimeUnit.SECONDS)!!
        assertTrue("closing clears the presence", clear.getJSONObject("args").isNull("activity"))
        fake.join(2_000)
        server.close()
    }

    @Test fun withoutDiscordNothingIsSentAndNothingBlocks() {
        val presence = DiscordPresence("1", { texts }, DiscordIpc("1") { emptyList() })
        presence.update(PresenceState.Streaming("Elden Ring", 0, null))
        presence.close()
    }
}
