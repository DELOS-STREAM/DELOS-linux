package com.limelight.shell.data

import java.io.BufferedInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One nearby browser may submit a key. The screen owns and closes this session. */
internal class PhoneKeyReceiver private constructor(
    private val listener: ServerSocket,
    private val path: String,
    private val page: (Page) -> String,
    private val validate: (String) -> Boolean,
    private val save: (String) -> Unit,
    private val onState: (State) -> Unit,
    private val clock: () -> Long,
) : AutoCloseable {
    enum class State { CHECKING, REJECTED, SAVED, EXPIRED }
    enum class Page { FORM, REJECTED, SAVED }

    private val lock = Any()
    /** Connections being served; a phone browser opens several at once (speculative ones stay idle), so each gets its own thread. */
    private val clients = HashSet<Socket>()
    private var closed = false
    private var successful = false
    private var cancelTimeout: AutoCloseable? = null
    private val host = "${listener.inetAddress.hostAddress}:${listener.localPort}"
    val url = "http://$host$path"
    val endsAt = clock() + LIFETIME_MS
    private val origin = "http://$host"

    override fun close() = finish(expired = false)

    private fun finish(expired: Boolean) {
        synchronized(lock) {
            if (closed) return
            closed = true
            listener.closeQuietly()
            clients.forEach { it.closeQuietly() }
            cancelTimeout?.close()
            if (expired && !successful) onState(State.EXPIRED)
        }
    }

    private fun serve() {
        try {
            while (true) {
                val socket = listener.accept()
                synchronized(lock) {
                    if (closed) { socket.closeQuietly(); return }
                    if (clients.size >= MAX_CLIENTS) { socket.closeQuietly(); return@synchronized null }
                    clients += socket
                } ?: continue
                Thread({
                    socket.use {
                        try { handle(socket) } catch (_: IOException) { /* Disconnected browser. */ }
                    }
                    synchronized(lock) { clients -= socket }
                }, "PhoneKeyClient").apply { isDaemon = true }.start()
            }
        } catch (_: IOException) {
            // After a saved key the listener was closed on purpose: the connection that sent it still gets its reply
            if (synchronized(lock) { successful }) return
            finish(expired = true)
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 2_000
        val input = BufferedInputStream(socket.getInputStream())
        val readDeadline = clock() + 3_000
        var budget = 8192
        fun line(): String? {
            val out = StringBuilder()
            while (budget-- > 0 && clock() < readDeadline) {
                val b = input.read()
                if (b < 0) return null
                if (b == 10) return out.toString().removeSuffix("\r")
                out.append(b.toChar())
            }
            return null
        }
        val request = line()?.split(' ') ?: return
        if (request.size != 3 || request[1] != path || request[0] !in listOf("GET", "POST")) {
            reply(socket, "404 Not Found"); return
        }
        val headers = mutableMapOf<String, String>()
        while (true) {
            val text = line() ?: return
            if (text.isEmpty()) break
            val colon = text.indexOf(':')
            if (colon < 1) return
            val name = text.substring(0, colon).lowercase(java.util.Locale.ROOT)
            if (headers.put(name, text.substring(colon + 1).trim()) != null) return
        }
        if (headers["host"] != host || headers["origin"]?.let { it != origin } == true ||
            headers["sec-fetch-site"] == "cross-site") {
            reply(socket, "404 Not Found"); return
        }
        if (request[0] == "GET") { reply(socket, "200 OK", page(Page.FORM)); return }
        val length = headers["content-length"]?.toIntOrNull()
        if (length == null || length !in 1..MAX_FORM_BYTES || "transfer-encoding" in headers ||
            headers["content-type"]?.substringBefore(';') != "application/x-www-form-urlencoded") {
            reject(socket, headers["accept"] == "application/json"); return
        }
        val bytes = ByteArray(length)
        var read = 0
        while (read < length && clock() < readDeadline) {
            val count = input.read(bytes, read, length - read)
            if (count < 0) return
            read += count
        }
        if (read != length) return
        val statusOnly = headers["accept"] == "application/json"
        val key = decodeKey(bytes) ?: run { reject(socket, statusOnly); return }
        synchronized(lock) {
            if (closed || successful || clock() >= endsAt) return
            onState(State.CHECKING)
        }
        val valid = try { validate(key) } catch (_: IOException) { false }
        synchronized(lock) {
            // Two phones (or two taps) may send at once: only the first valid key is kept
            if (closed || successful || clock() >= endsAt) return
            if (valid) {
                save(key)
                successful = true
                listener.closeQuietly()
                onState(State.SAVED)
            }
        }
        if (valid) reply(socket, "200 OK", if (statusOnly) "" else page(Page.SAVED)) else reject(socket, statusOnly)
    }

    private fun reject(socket: Socket, statusOnly: Boolean) {
        synchronized(lock) { if (!closed) onState(State.REJECTED) }
        reply(socket, "400 Bad Request", if (statusOnly) "" else page(Page.REJECTED))
    }

    private fun reply(socket: Socket, status: String, html: String = "") {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val output = socket.getOutputStream()
        output.write(("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\n" + // l10n-ignore
            "Content-Length: ${bytes.size}\r\nConnection: close\r\nCache-Control: no-store\r\n" + // l10n-ignore
            "Referrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n" + // l10n-ignore
            "Content-Security-Policy: default-src 'none'; script-src ${PhoneKeyScript.cspSource}; connect-src 'self'; font-src data:; " + // l10n-ignore
            "style-src 'unsafe-inline'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'\r\n\r\n")
            .toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    companion object {
        const val LIFETIME_MS = 300_000L
        private const val MAX_CLIENTS = 8
        private const val MAX_KEY_BYTES = 256
        private const val MAX_FORM_BYTES = 4 + MAX_KEY_BYTES * 3
        private val accepted = Regex("[A-Za-z0-9]+")

        fun decodeKey(body: ByteArray): String? {
            val form = body.toString(Charsets.US_ASCII)
            if (!form.startsWith("key=") || '&' in form || form.length > MAX_FORM_BYTES) return null
            val decoded = try { URLDecoder.decode(form.substring(4), "UTF-8") } catch (_: IllegalArgumentException) { return null }
            if (decoded.toByteArray(Charsets.UTF_8).size > MAX_KEY_BYTES) return null
            return decoded.trim().takeIf(accepted::matches)
        }

        fun open(
            address: InetAddress,
            page: (Page) -> String,
            validate: (String) -> Boolean,
            save: (String) -> Unit,
            onState: (State) -> Unit,
            clock: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
            schedule: (Long, () -> Unit) -> AutoCloseable = ::scheduleTimeout,
        ): PhoneKeyReceiver {
            require(address is Inet4Address && address.isSiteLocalAddress)
            val listener = ServerSocket()
            try {
                listener.bind(InetSocketAddress(address, 0), 4)
                return start(listener, page, validate, save, onState, clock, schedule)
            } catch (e: IOException) {
                listener.closeQuietly()
                throw e
            }
        }

        /** Starts a bound socket; production binds through [open], while JVM tests use loopback. */
        internal fun start(
            listener: ServerSocket,
            page: (Page) -> String,
            validate: (String) -> Boolean,
            save: (String) -> Unit,
            onState: (State) -> Unit,
            clock: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
            schedule: (Long, () -> Unit) -> AutoCloseable = ::scheduleTimeout,
        ): PhoneKeyReceiver {
            val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(TOKEN_BYTES).also(SecureRandom()::nextBytes))
            val receiver = PhoneKeyReceiver(listener, "/$token", page, validate, save, onState, clock)
            receiver.cancelTimeout = schedule(LIFETIME_MS) { receiver.finish(expired = true) }
            thread(name = "PhoneKeyReceiver", isDaemon = true) { receiver.serve() }
            return receiver
        }

        private fun scheduleTimeout(delay: Long, expire: () -> Unit): AutoCloseable {
            val timer = java.util.Timer("PhoneKeyTimeout", true)
            timer.schedule(object : java.util.TimerTask() { override fun run() = expire() }, delay)
            return AutoCloseable { timer.cancel() }
        }

        private fun AutoCloseable.closeQuietly() { try { close() } catch (_: IOException) { } }
    }
}

/**
 * 48 random bits: eight URL characters, so the address fits on one line of the TV screen. A guess costs one LAN request and
 * the page lives five minutes, far too short to try a meaningful share of 2^48 tokens.
 */
private const val TOKEN_BYTES = 6
