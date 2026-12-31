// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import java.io.File
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One DELOS per user, as Android keeps one shell activity: the running DELOS listens on a Unix socket only this user can open
 * ([socketPath]), and a second start (an art:// link the browser hands to the desktop entry, or the menu entry again) passes its link
 * there and exits, so the running window gets the link (Android's onNewIntent) and comes to the front. One line per start: the link,
 * or nothing for "come to the front". The link is not trusted: the shell asks before it pairs or starts anything.
 */
internal class SingleInstance private constructor(private val server: ServerSocketChannel, private val path: Path) : AutoCloseable {
    private val open = AtomicBoolean(true)

    private fun serve(onMessage: (String) -> Unit) {
        Thread({
            while (open.get()) {
                val client = try { server.accept() } catch (_: IOException) { break }
                client.use { readLine(it)?.let(onMessage) }
            }
        }, "DELOS single instance").apply { isDaemon = true; start() }
    }

    override fun close() {
        // Once, and the file first: after that the path is the next DELOS's
        if (!open.compareAndSet(true, false)) return
        runCatching { Files.deleteIfExists(path) }
        runCatching { server.close() }
    }

    companion object {
        /** The longest line read from a second start: a link is far shorter, anything longer is not one. */
        const val MAX_LINE = 4096

        /**
         * `$XDG_RUNTIME_DIR/delos-<display>.sock` (the user's private runtime folder), else in DELOS's cache folder: one per display
         * session ([sessionKey]). A DELOS left running in another session (the Steam Deck's desktop, after a switch to Game Mode) has
         * no window there to bring to the front, so a start in this one never hands itself over to it (owner, 2026-12-20: DELOS did
         * not start on the Steam Deck). In the Flatpak the runtime folder is each start's own, but for the app's folder in it.
         */
        fun socketPath(env: Map<String, String> = System.getenv()): Path {
            val runtime = env["XDG_RUNTIME_DIR"]?.takeIf { it.isNotBlank() && Path.of(it).isAbsolute }?.let(::File)
            val shared = env["FLATPAK_ID"]?.let { runtime?.resolve("app/$it") } ?: runtime ?: LinuxDataDirs.cache(env)
            return shared.toPath().resolve("delos-${sessionKey(env)}.sock")
        }

        /** The display session a DELOS shows in: its Wayland display, else its X display, as a file-name-safe key. */
        fun sessionKey(env: Map<String, String>): String =
            (env["WAYLAND_DISPLAY"]?.takeIf { it.isNotBlank() } ?: env["DISPLAY"]?.takeIf { it.isNotBlank() } ?: "none")
                .replace(Regex("[^A-Za-z0-9._-]"), "_")

        /** Hands [link] (null: come to the front) to the DELOS running at [path]; false when none runs there. */
        fun forward(path: Path, link: String?): Boolean = try {
            SocketChannel.open(UnixDomainSocketAddress.of(path)).use { channel ->
                val bytes = ByteBuffer.wrap(((link ?: "") + "\n").toByteArray(Charsets.UTF_8))
                while (bytes.hasRemaining()) channel.write(bytes)
            }
            true
        } catch (_: IOException) {
            false
        }

        /**
         * Becomes the running DELOS at [path]: every later start's line goes to [onMessage] (on the listener's thread; empty for
         * "come to the front"). Null when another DELOS listens there already, or the socket cannot be made; DELOS then runs without it.
         */
        fun listen(path: Path, onMessage: (String) -> Unit): SingleInstance? = runCatching {
            // A socket file left by a DELOS that did not exit cleanly goes; one that answers is another start's, made since forward failed
            if (runCatching { SocketChannel.open(UnixDomainSocketAddress.of(path)).close() }.isSuccess) return null
            Files.deleteIfExists(path)
            val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).bind(UnixDomainSocketAddress.of(path))
            runCatching { Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------")) }
            SingleInstance(server, path).also { it.serve(onMessage) }
        }.getOrNull()

        private fun readLine(channel: SocketChannel): String? {
            val buffer = ByteBuffer.allocate(MAX_LINE)
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) < 0) break
                val text = String(buffer.array(), 0, buffer.position(), Charsets.UTF_8)
                if ('\n' in text) return text.substringBefore('\n').trim()
            }
            return null
        }
    }
}
