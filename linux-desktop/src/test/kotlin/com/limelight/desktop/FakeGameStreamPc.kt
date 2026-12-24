// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsParameters
import com.sun.net.httpserver.HttpsServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyStore
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

/** A paired PC on this machine: mutual TLS, a running game and an answer to each command that a test can replace. */
internal class FakeGameStreamPc : AutoCloseable {
    /** An HTTP [status] and, for 200, the [xml] body. */
    class Answer(val xml: String, val status: Int = 200)

    private val directory = Files.createTempDirectory("delos-fake-pc")
    private val identity = LinuxClientIdentity(directory)
    private val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val https = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    /** Every request's command with its query, and those that came over plain HTTP. */
    val requests = CopyOnWriteArrayList<String>()
    val plainRequests = CopyOnWriteArrayList<String>()

    @Volatile var runningGame = 0
    @Volatile var codecModes = 0x20200 or 0x101
    val answers = java.util.concurrent.ConcurrentHashMap<String, () -> Answer>()

    val game = LinuxGameStreamTransport.GameStreamApp(42, 0, "Test game", "game-uuid", true)
    val transport: LinuxGameStreamTransport

    init {
        answers["serverinfo"] = { ok("<appversion>7.1.431</appversion><ServerCodecModeSupport>$codecModes</ServerCodecModeSupport>" +
            "<HttpsPort>${https.address.port}</HttpsPort><PairStatus>1</PairStatus>" +
            "<state>SUNSHINE_SERVER_${if (runningGame == 0) "FREE" else "BUSY"}</state><currentgame>$runningGame</currentgame>") }
        answers["applist"] = { ok("<App><AppTitle>Test game</AppTitle><UUID>game-uuid</UUID><IDX>0</IDX><ID>42</ID></App>") }
        answers["launch"] = { ok("<gamesession>1</gamesession>") }
        answers["resume"] = { ok("<resume>1</resume>") }
        answers["cancel"] = { runningGame = 0; ok("<cancel>1</cancel>") }

        val password = "test-only".toCharArray()
        val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("pc", identity.clientPrivateKey, password, arrayOf(identity.clientCertificate))
        }
        val clients = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("client", identity.clientCertificate)
        }
        val tls = SSLContext.getInstance("TLS").apply {
            init(KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }.keyManagers,
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(clients) }.trustManagers, null)
        }
        https.httpsConfigurator = object : HttpsConfigurator(tls) {
            override fun configure(parameters: HttpsParameters) =
                parameters.setSSLParameters(tls.defaultSSLParameters.apply { needClientAuth = true })
        }
        for ((server, seen) in listOf(https to requests, http to plainRequests)) server.createContext("/") { exchange ->
            val command = exchange.requestURI.path.trim('/')
            seen += "$command?${exchange.requestURI.query}"
            val answer = answers[command]?.invoke() ?: Answer("", 404)
            val body = answer.xml.toByteArray()
            exchange.sendResponseHeaders(answer.status, if (answer.status == 200) body.size.toLong() else -1)
            exchange.responseBody.use { if (answer.status == 200) it.write(body) }
        }
        http.start()
        https.start()
        transport = LinuxGameStreamTransport("127.0.0.1", http.address.port, identity,
            pinnedServerCertificate = identity.clientCertificate, initialHttpsPort = https.address.port)
    }

    fun commands(): List<String> = requests.map { it.substringBefore('?') }

    override fun close() {
        transport.close()
        http.stop(0)
        https.stop(0)
        directory.toFile().deleteRecursively()
    }

    companion object {
        fun ok(fields: String) = Answer("<root status_code=\"200\" status_message=\"OK\">$fields</root>")
        fun refused(code: Int, message: String) = Answer("<root status_code=\"$code\" status_message=\"$message\"/>")
    }
}
