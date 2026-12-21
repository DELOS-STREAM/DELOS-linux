// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discord

import org.json.JSONObject
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * The local Discord client's IPC socket (`discord-ipc-N`), the channel Rich Presence uses: no login, no network; when Discord does not
 * run there is no socket and [connect] says so. A frame is its opcode and length (little-endian 32-bit each) and a JSON body. One thread.
 */
internal class DiscordIpc(private val clientId: String, private val sockets: () -> List<Path> = ::socketPaths) : Closeable {
    private var channel: SocketChannel? = null

    val connected: Boolean get() = channel?.isOpen == true

    /** Opens the first socket that answers the handshake; false when Discord does not run (or refused). */
    fun connect(): Boolean {
        close()
        for (path in sockets()) {
            if (!Files.exists(path)) continue
            val open = try {
                SocketChannel.open(StandardProtocolFamily.UNIX).also { it.connect(UnixDomainSocketAddress.of(path)) }
            } catch (_: IOException) {
                continue
            }
            try {
                write(open, OP_HANDSHAKE, JSONObject().put("v", 1).put("client_id", clientId).toString())
                val (op, body) = read(open)
                if (op == OP_FRAME && JSONObject(body).optString("evt") == "READY") {
                    channel = open
                    return true
                }
            } catch (_: Exception) {
            }
            runCatching { open.close() }
        }
        return false
    }

    /** Shows [activity] for the process [pid], or clears the presence for null; false (and closed) when the socket broke. */
    fun setActivity(activity: JSONObject?, pid: Long): Boolean {
        val open = channel ?: return false
        val args = JSONObject().put("pid", pid).put("activity", activity ?: JSONObject.NULL)
        return try {
            write(open, OP_FRAME, JSONObject().put("cmd", "SET_ACTIVITY").put("args", args).put("nonce", UUID.randomUUID().toString()).toString())
            val (op, _) = read(open)
            if (op == OP_CLOSE) throw EOFException("Discord closed the connection") // l10n-ignore
            true
        } catch (_: Exception) {
            close()
            false
        }
    }

    override fun close() {
        channel?.let { runCatching { it.close() } }
        channel = null
    }

    internal companion object {
        const val OP_HANDSHAKE = 0
        const val OP_FRAME = 1
        const val OP_CLOSE = 2

        /** Where Discord's socket may be: the runtime and temp directories, also of its Flatpak and Snap builds, sockets 0 to 9. */
        fun socketPaths(env: Map<String, String> = System.getenv()): List<Path> {
            val roots = listOfNotNull(env["XDG_RUNTIME_DIR"], env["TMPDIR"], env["TMP"], env["TEMP"], "/tmp").distinct()
            val dirs = roots.flatMap { root -> listOf(root, "$root/app/com.discordapp.Discord", "$root/snap.discord", "$root/.flatpak/dev.vencord.Vesktop/xdg-run") }
            return dirs.flatMap { dir -> (0..9).map { Path.of(dir, "discord-ipc-$it") } }
        }

        fun frame(op: Int, body: String): ByteBuffer {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            return ByteBuffer.allocate(8 + bytes.size).order(ByteOrder.LITTLE_ENDIAN).putInt(op).putInt(bytes.size).put(bytes).flip()
        }

        private fun write(channel: SocketChannel, op: Int, body: String) {
            val buffer = frame(op, body)
            while (buffer.hasRemaining()) channel.write(buffer)
        }

        private fun read(channel: SocketChannel): Pair<Int, String> {
            val header = fill(channel, 8).order(ByteOrder.LITTLE_ENDIAN)
            val op = header.int
            val length = header.int
            if (length !in 0..MAX_FRAME) throw IOException("Discord frame of $length bytes") // l10n-ignore
            return op to StandardCharsets.UTF_8.decode(fill(channel, length)).toString()
        }

        private fun fill(channel: SocketChannel, size: Int): ByteBuffer {
            val buffer = ByteBuffer.allocate(size)
            while (buffer.hasRemaining()) if (channel.read(buffer) < 0) throw EOFException()
            return buffer.flip()
        }

        private const val MAX_FRAME = 1 shl 20
    }
}
