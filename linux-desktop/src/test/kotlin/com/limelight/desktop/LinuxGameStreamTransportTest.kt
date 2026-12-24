// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.LinuxHostCertificateStore
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.nvstream.http.HostHttpResponseException
import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsParameters
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.atomic.AtomicInteger
import java.security.cert.X509Certificate
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LinuxGameStreamTransportTest {
    @Test fun initialCertificateRequestTimesOutWhileWaitingForHostPin() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/pair") { exchange ->
            try {
                Thread.sleep(800)
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.close()
            } catch (_: Exception) { }
        }
        server.start()
        val identityDir = Files.createTempDirectory("delos-linux-pair-timeout-test")
        try {
            val client = LinuxGameStreamTransport("127.0.0.1", server.address.port, LinuxClientIdentity(identityDir), pairingPinWaitTimeoutMs = 100)
            assertThrows(SocketTimeoutException::class.java) {
                client.executePairingCommand("phrase=getservercert", false)
            }
            client.close()
        } finally {
            server.stop(0)
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun closingTransportCancelsPendingCertificateRequest() {
        val requestReceived = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/pair") { exchange ->
            requestReceived.countDown()
            try {
                Thread.sleep(5000)
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.close()
            } catch (_: Exception) { }
        }
        server.start()
        val identityDir = Files.createTempDirectory("delos-linux-pair-cancel-test")
        val client = LinuxGameStreamTransport("127.0.0.1", server.address.port, LinuxClientIdentity(identityDir))
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val requestThread = Thread {
            try { client.executePairingCommand("phrase=getservercert", false) }
            catch (caught: Throwable) { failure.set(caught) }
        }
        try {
            requestThread.start()
            assertTrue("The client reached the pending GameStream certificate request", requestReceived.await(2, TimeUnit.SECONDS))
            client.close()
            requestThread.join(2000)
            assertFalse("Closing the transport must unblock the pending pairing request", requestThread.isAlive)
            assertNotNull(failure.get())
        } finally {
            client.close()
            server.stop(0)
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun clientCertificateAndUniqueIdPersistWithPrivatePermissions() {
        val directory = Files.createTempDirectory("delos-linux-identity-test")
        try {
            val first = LinuxClientIdentity(directory)
            val certificate = first.clientCertificate
            val uniqueId = first.uniqueId
            assertEquals(16, uniqueId.length)
            val pem = first.getPemEncodedClientCertificate().toString(Charsets.US_ASCII)
            assertTrue(pem.startsWith("-----BEGIN CERTIFICATE-----\n"))
            assertFalse("The original Android pairing protocol requires Unix PEM line endings", pem.contains('\r'))
            assertEquals(certificate, java.security.cert.CertificateFactory.getInstance("X.509")
                .generateCertificate(pem.byteInputStream()))
            assertEquals(uniqueId, LinuxClientIdentity(directory).uniqueId)
            assertEquals(certificate.serialNumber, LinuxClientIdentity(directory).clientCertificate.serialNumber)
            assertEquals(certificate.subjectX500Principal, LinuxClientIdentity(directory).clientCertificate.subjectX500Principal)
            assertEquals(
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                Files.getPosixFilePermissions(directory.resolve("client.key")),
            )
            assertEquals("NVIDIA GameStream Client", certificate.subjectX500Principal.name.substringAfter("CN=").substringBefore(','))
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun discoversServerInfoOverLoopbackAndBuildsDELOSRequestIdentity() {
        val captured = java.util.concurrent.atomic.AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/serverinfo") { exchange ->
            captured.set(exchange.requestURI.toString())
            val body = "<root status_code=\"200\" status_message=\"OK\"><appversion>7.1.431</appversion><HttpsPort>47984</HttpsPort><PairStatus>0</PairStatus></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val identityDir = Files.createTempDirectory("delos-linux-transport-test")
        try {
            val client = LinuxGameStreamTransport("127.0.0.1", server.address.port, LinuxClientIdentity(identityDir))
            val info = client.serverInfo()
            assertEquals(7, client.getServerMajorVersion(info))
            assertEquals("47984", client.extractXmlString(info, "HttpsPort", true))
            assertNull(client.extractXmlString(info, "missing", false))
            assertTrue(captured.get().startsWith("/serverinfo?"))
            assertTrue(captured.get().contains("devicename=DELOS%20Linux"))
            assertTrue(captured.get().contains("uniqueid="))
            assertTrue(captured.get().contains("uuid="))
        } finally {
            server.stop(0)
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun unpairedHttpServerInfoIsFollowedByPinnedHttpsVerificationAndAuthenticatedAppList() {
        val identityDir = Files.createTempDirectory("delos-linux-post-pair-verification")
        val identity = LinuxClientIdentity(identityDir)
        val password = "test-only".toCharArray()
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("host", identity.clientPrivateKey, password, arrayOf(identity.clientCertificate))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, password) }
        val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("client", identity.clientCertificate)
        }
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trustStore) }
        val tls = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, trustManagers.trustManagers, null) }
        val https = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val httpsExecutor = java.util.concurrent.Executors.newCachedThreadPool()
        https.executor = httpsExecutor
        https.httpsConfigurator = object : HttpsConfigurator(tls) {
            override fun configure(parameters: HttpsParameters) {
                parameters.setSSLParameters(tls.defaultSSLParameters.apply { needClientAuth = true })
            }
        }
        val httpsInfoRequests = AtomicInteger()
        val appRequests = AtomicInteger()
        val authenticatedClient = java.util.concurrent.atomic.AtomicBoolean(false)
        val concurrentHttpsRequests = AtomicInteger()
        val maximumConcurrentHttpsRequests = AtomicInteger()
        fun verifyClient(exchange: com.sun.net.httpserver.HttpExchange) {
            val peer = (exchange as com.sun.net.httpserver.HttpsExchange).sslSession.peerCertificates.first() as X509Certificate
            authenticatedClient.set(peer == identity.clientCertificate)
        }
        fun requestStarted() {
            val active = concurrentHttpsRequests.incrementAndGet()
            maximumConcurrentHttpsRequests.updateAndGet { previous -> maxOf(previous, active) }
            Thread.sleep(60)
        }
        https.createContext("/serverinfo") { exchange ->
            httpsInfoRequests.incrementAndGet()
            requestStarted()
            verifyClient(exchange)
            val body = "<root status_code=\"200\"><appversion>7.1.431.-1</appversion><HttpsPort>${https.address.port}</HttpsPort><PairStatus>1</PairStatus></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
            concurrentHttpsRequests.decrementAndGet()
        }
        https.createContext("/applist") { exchange ->
            appRequests.incrementAndGet()
            requestStarted()
            verifyClient(exchange)
            val body = "<root status_code=\"200\"><App><AppTitle>Vibepollo Game</AppTitle><UUID>game-vibe</UUID><IDX>0</IDX><ID>7</ID><IsHdrSupported>0</IsHdrSupported></App></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
            concurrentHttpsRequests.decrementAndGet()
        }
        val httpInfoRequests = AtomicInteger()
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/serverinfo") { exchange ->
            httpInfoRequests.incrementAndGet()
            val body = "<root status_code=\"200\"><appversion>7.1.431.-1</appversion><HttpsPort>${https.address.port}</HttpsPort><PairStatus>0</PairStatus></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        http.start()
        https.start()
        try {
            val transport = LinuxGameStreamTransport("127.0.0.1", http.address.port, identity)
            val unpairedHttpInfo = transport.serverInfo()
            assertEquals("0", transport.extractXmlString(unpairedHttpInfo, "PairStatus", true))
            transport.setServerCert(identity.clientCertificate)
            val verifiedInfo = transport.serverInfo()
            assertEquals("1", transport.extractXmlString(verifiedInfo, "PairStatus", true))
            val app = transport.appList().single()
            assertEquals("Vibepollo Game", app.name)
            assertEquals(1, httpInfoRequests.get())
            assertEquals(1, httpsInfoRequests.get())
            assertEquals(1, appRequests.get())
            assertTrue("The persisted client certificate must authenticate both HTTPS requests", authenticatedClient.get())
            transport.close()

            // Simulate restarting DELOS: a new identity object and transport must
            // reload the same credentials and fetch apps without PIN pairing.
            val restartedIdentity = LinuxClientIdentity(identityDir)
            assertEquals(identity.uniqueId, restartedIdentity.uniqueId)
            assertEquals(identity.clientCertificate, restartedIdentity.clientCertificate)
            val reconnect = LinuxGameStreamTransport(
                "127.0.0.1", http.address.port, restartedIdentity,
                pinnedServerCertificate = restartedIdentity.clientCertificate,
                initialHttpsPort = https.address.port,
            )
            assertEquals("1", reconnect.extractXmlString(reconnect.serverInfo(), "PairStatus", true))
            assertEquals("Vibepollo Game", reconnect.appList().single().name)
            assertEquals("A persisted pair must reconnect directly over HTTPS", 1, httpInfoRequests.get())
            assertEquals(2, httpsInfoRequests.get())
            assertEquals(2, appRequests.get())

            val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
            try {
                val infoFuture = pool.submit<String> { reconnect.serverInfo() }
                val appsFuture = pool.submit<List<LinuxGameStreamTransport.GameStreamApp>> { reconnect.appList() }
                assertEquals("1", reconnect.extractXmlString(infoFuture.get(5, TimeUnit.SECONDS), "PairStatus", true))
                assertEquals("Vibepollo Game", appsFuture.get(5, TimeUnit.SECONDS).single().name)
            } finally {
                pool.shutdownNow()
            }
            assertEquals(3, httpsInfoRequests.get())
            assertEquals(3, appRequests.get())
            assertEquals("A transport must serialize its authenticated requests", 1, maximumConcurrentHttpsRequests.get())
            reconnect.close()
        } finally {
            http.stop(0)
            https.stop(0)
            httpsExecutor.shutdownNow()
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun aRefusedPairingIsNotReplacedByUnverifiedHttp() {
        val identityDir = Files.createTempDirectory("delos-linux-serverinfo-401")
        val identity = LinuxClientIdentity(identityDir)
        val password = "test-only".toCharArray()
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("host", identity.clientPrivateKey, password, arrayOf(identity.clientCertificate))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, password) }
        val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("client", identity.clientCertificate)
        }
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trustStore) }
        val tls = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, trustManagers.trustManagers, null) }
        val https = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        https.httpsConfigurator = object : HttpsConfigurator(tls) {
            override fun configure(parameters: HttpsParameters) {
                parameters.setSSLParameters(tls.defaultSSLParameters.apply { needClientAuth = true })
            }
        }
        https.createContext("/serverinfo") { exchange ->
            (exchange as com.sun.net.httpserver.HttpsExchange).sslSession.peerCertificates
            exchange.sendResponseHeaders(401, -1)
            exchange.close()
        }
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val plainRequests = AtomicInteger()
        http.createContext("/serverinfo") { exchange ->
            plainRequests.incrementAndGet()
            val body = "<root status_code=\"200\"><appversion>7.1.431.-1</appversion><HttpsPort>${https.address.port}</HttpsPort><PairStatus>0</PairStatus></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        http.start()
        https.start()
        try {
            val transport = LinuxGameStreamTransport(
                "127.0.0.1", http.address.port, identity,
                pinnedServerCertificate = identity.clientCertificate,
                initialHttpsPort = https.address.port,
            )
            assertEquals(401, assertThrows(HostHttpResponseException::class.java) { transport.serverInfo() }.errorCode)
            assertEquals("No unverified request follows the refusal", 0, plainRequests.get())
            val failure = assertThrows(IllegalStateException::class.java) { transport.appList() }
            assertTrue(failure.message.orEmpty().contains("not confirmed this DELOS identity over pinned HTTPS"))
            transport.close()
        } finally {
            http.stop(0)
            https.stop(0)
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun followUpCertificatePairingCommandsRemainOnHttpAfterServerCertificateIsReceived() {
        val capturedPath = java.util.concurrent.atomic.AtomicReference<String>()
        val capturedQuery = java.util.concurrent.atomic.AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/pair") { exchange ->
            capturedPath.set(exchange.requestURI.path)
            capturedQuery.set(exchange.requestURI.rawQuery)
            val body = "unauthorized".toByteArray()
            exchange.sendResponseHeaders(401, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val identityDir = Files.createTempDirectory("delos-linux-pair-endpoint-test")
        try {
            val identity = LinuxClientIdentity(identityDir)
            val client = LinuxGameStreamTransport("127.0.0.1", server.address.port, identity)
            client.setServerCert(identity.clientCertificate)
            // The payload is deliberately synthetic: this verifies route selection only,
            // and does not simulate or claim certificate pairing success.
            val failure = assertThrows(java.io.IOException::class.java) {
                client.executePairingCommand("clientchallenge=00112233", true)
            }
            assertTrue(failure.message.orEmpty().contains("pairing stage clientchallenge over HTTP"))
            assertTrue(failure.message.orEmpty().contains(":${server.address.port}"))
            assertEquals("/pair", capturedPath.get())
            assertTrue(capturedQuery.get().orEmpty().contains("clientchallenge=00112233"))
            assertTrue(capturedQuery.get().orEmpty().contains("uniqueid=${identity.uniqueId}"))
            assertTrue(capturedQuery.get().orEmpty().contains("devicename=DELOS%20Linux"))
            assertTrue(capturedQuery.get().orEmpty().contains("uuid="))
            client.close()
        } finally {
            server.stop(0)
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun hostCertificateStoreSurvivesDiscoveredAddressChange() {
        val root = Files.createTempDirectory("delos-linux-host-cert-test")
        val identityRoot = Files.createTempDirectory("delos-linux-host-id-test")
        try {
            val certificate: X509Certificate = LinuxClientIdentity(identityRoot).clientCertificate
            val store = LinuxHostCertificateStore(root)
            val before = LinuxDiscoveredHost("sunshine._nvstream._tcp.local.", 47989, listOf("192.0.2.10"))
            val after = before.copy(addresses = listOf("192.0.2.11"))
            store.save(before, certificate)
            assertEquals(certificate.serialNumber, store.load(after)?.serialNumber)
        } finally {
            root.toFile().deleteRecursively()
            identityRoot.toFile().deleteRecursively()
        }
    }

    @Test fun hostCertificateCanFollowValidatedServerIdentityAcrossServiceAliases() {
        val root = Files.createTempDirectory("delos-linux-host-cert-id-test")
        val identityRoot = Files.createTempDirectory("delos-linux-host-cert-identity-test")
        try {
            val certificate = LinuxClientIdentity(identityRoot).clientCertificate
            val store = LinuxHostCertificateStore(root)
            val first = LinuxDiscoveredHost("old-service-name", 48010, listOf("192.0.2.50"), serverId = "sunshine-uuid")
            val rediscovered = LinuxDiscoveredHost("new-service-name", 48010, listOf("192.0.2.51"), serverId = "SUNSHINE-UUID")
            store.save(first, certificate)
            assertEquals(certificate.serialNumber, store.load(rediscovered)?.serialNumber)
        } finally {
            root.toFile().deleteRecursively()
            identityRoot.toFile().deleteRecursively()
        }
    }

    @Test fun selectsLaunchResumeAndConfirmedSwitchUsingAuthenticatedHostState() {
        val identityDir = Files.createTempDirectory("delos-linux-mtls-test")
        val identity = LinuxClientIdentity(identityDir)
        val password = "test-only".toCharArray()
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("server", identity.clientPrivateKey, password, arrayOf(identity.clientCertificate))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, password) }
        val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("client", identity.clientCertificate)
        }
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trustStore) }
        val serverTls = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, trustManagers.trustManagers, null) }

        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val https = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val hostExecutor = java.util.concurrent.Executors.newCachedThreadPool { task -> Thread(task, "GameStream test host").apply { isDaemon = true } }
        https.executor = hostExecutor
        val launchRequest = java.util.concurrent.atomic.AtomicReference<String>()
        val resumeRequest = java.util.concurrent.atomic.AtomicReference<String>()
        val launchCount = AtomicInteger()
        val resumeCount = AtomicInteger()
        val timeOutNextLaunch = java.util.concurrent.atomic.AtomicBoolean(false)
        val activateAppOnTimeout = java.util.concurrent.atomic.AtomicBoolean(true)
        val cancelCount = AtomicInteger(0)
        val stopAllowed = java.util.concurrent.atomic.AtomicBoolean(true)
        val quitAccepted = java.util.concurrent.atomic.AtomicBoolean(true)
        val runningAppId = AtomicInteger(0)
        val forcedServerState = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val serverInfoRequests = AtomicInteger(0)
        val runningIdAtLaunch = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val goldenEyeList = java.util.concurrent.atomic.AtomicBoolean(false)
        val boxArtRequests = AtomicInteger()
        val boxArtAuthenticated = java.util.concurrent.atomic.AtomicBoolean(false)
        val hostBoxArt = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())
        https.httpsConfigurator = object : HttpsConfigurator(serverTls) {
            override fun configure(parameters: HttpsParameters) {
                parameters.setSSLParameters(serverTls.defaultSSLParameters.apply { needClientAuth = true })
            }
        }
        val serverInfo = { port: Int ->
            val current = runningAppId.get()
            val currentGameFields = if (forcedServerState.get() == "SUNSHINE_SERVER_BUSY" && current == 0) "" else
                "<currentgame>$current</currentgame><currentgameuuid>${if (current == 42) "game-uuid" else ""}</currentgameuuid>"
            "<root status_code=\"200\" status_message=\"OK\"><appversion>7.1.431</appversion><GfeVersion>3.28.0</GfeVersion><ServerCodecModeSupport>16843009</ServerCodecModeSupport><HttpsPort>$port</HttpsPort><PairStatus>1</PairStatus><state>${forcedServerState.get() ?: if (current == 0) "ONLINE" else "APP_SERVER_BUSY"}</state>$currentGameFields</root>"
        }
        http.createContext("/serverinfo") { exchange ->
            serverInfoRequests.incrementAndGet()
            val body = serverInfo(https.address.port).toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        https.createContext("/serverinfo") { exchange ->
            serverInfoRequests.incrementAndGet()
            val body = serverInfo(https.address.port).toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        https.createContext("/applist") { exchange ->
            val body = (if (goldenEyeList.get()) {
                "<root status_code=\"200\">" + (0 until 16).joinToString("") { index ->
                    val id = if (index == 0) 1801956417 else index
                    val title = if (index == 0) "GoldenEye 007" else if (index == 1) "Cemu" else "Host game $index"
                    "<App><AppTitle>$title</AppTitle><IDX>${15 - index}</IDX><ID>$id</ID></App>"
                } + "</root>"
            } else "<root status_code=\"200\" status_message=\"OK\"><App><AppTitle>DELOS Test Game</AppTitle><UUID>game-uuid</UUID><IDX>0</IDX><ID>42</ID><IsHdrSupported>1</IsHdrSupported></App></root>").toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        https.createContext("/appasset") { exchange ->
            boxArtRequests.incrementAndGet()
            boxArtAuthenticated.set((exchange as com.sun.net.httpserver.HttpsExchange).sslSession.peerCertificates.first() == identity.clientCertificate)
            assertTrue(exchange.requestURI.query.contains("appid=42"))
            assertTrue(exchange.requestURI.query.contains("AssetType=2"))
            exchange.sendResponseHeaders(200, hostBoxArt.size.toLong())
            exchange.responseBody.use { it.write(hostBoxArt) }
        }
        https.createContext("/launch") { exchange ->
            launchCount.incrementAndGet()
            runningIdAtLaunch += runningAppId.get()
            launchRequest.set(exchange.requestURI.toString())
            if (timeOutNextLaunch.compareAndSet(true, false)) {
                if (activateAppOnTimeout.get()) runningAppId.set(42)
                Thread.sleep(1600)
            }
            val body = "<root status_code=\"200\" status_message=\"OK\"><gamesession>1</gamesession><sessionUrl0>rtsp://127.0.0.1/session/1</sessionUrl0></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        https.createContext("/resume") { exchange ->
            resumeCount.incrementAndGet()
            resumeRequest.set(exchange.requestURI.toString())
            val body = "<root status_code=\"200\" status_message=\"OK\"><resume>1</resume><sessionUrl0>rtsp://127.0.0.1/session/1</sessionUrl0></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        https.createContext("/cancel") { exchange ->
            cancelCount.incrementAndGet()
            if (quitAccepted.get() && stopAllowed.get()) runningAppId.set(0)
            val body = "<root status_code=\"200\" status_message=\"OK\"><cancel>${if (quitAccepted.get()) 1 else 0}</cancel></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        http.start()
        https.start()
        try {
            val client = LinuxGameStreamTransport("127.0.0.1", http.address.port, identity,
                pinnedServerCertificate = identity.clientCertificate, initialHttpsPort = https.address.port,
                sessionControlReadTimeoutMs = 700)
            repeat(20) { index ->
                val info = client.serverInfo()
                assertEquals("Every sequential pinned serverinfo response remains authenticated (request ${index + 1})",
                    "1", client.extractXmlString(info, "PairStatus", true))
                assertEquals("Idle host reports no active game", 0, client.currentGameId(info))
                assertEquals("Idle host ignores stale game UUID", "", client.currentGameUuid(info))
            }
            val staleIdle = "<root status_code=\"200\"><state>SUNSHINE_SERVER_FREE</state><currentgame>42</currentgame><currentgameuuid>old-game</currentgameuuid></root>"
            assertEquals("A free host launches instead of resuming stale currentgame", 0, client.currentGameId(staleIdle))
            assertEquals("A free host does not treat stale currentgameuuid as active", "", client.currentGameUuid(staleIdle))
            val app = client.appList().single()
            assertEquals(42, app.id)
            assertEquals("DELOS Test Game", app.name)
            assertEquals("game-uuid", app.uuid)
            assertTrue(app.hdr)
            assertArrayEquals("Artwork must come from the authenticated host appasset endpoint", hostBoxArt, client.appBoxArt(app))
            assertEquals(1, boxArtRequests.get())
            assertTrue("The persistent DELOS client certificate authenticates artwork requests", boxArtAuthenticated.get())
            val session = client.prepareSession(
                app,
                LinuxStreamRequest(width = 1920, height = 1080, framesPerSecond = 60, resolutionScalePercent = 20),
                "&corever=1",
            )
            assertEquals("launch", session.verb)
            assertEquals("rtsp://127.0.0.1/session/1", session.sessionUrl)
            assertEquals("3.28.0", session.serverGfeVersion)
            assertEquals(16843009, session.serverCodecModeSupport)
            assertEquals(16, session.remoteInputKey.size)
            assertEquals(16, session.remoteInputIv.size)
            assertEquals(session.remoteInputKeyId, java.nio.ByteBuffer.wrap(session.remoteInputIv).int)
            assertTrue(session.remoteInputIv.drop(4).all { it == 0.toByte() })
            assertTrue(launchRequest.get().contains("appid=42"))
            assertTrue(launchRequest.get().contains("appuuid=game-uuid"))
            assertTrue(launchRequest.get().contains("mode=1920x1080x60"))
            assertTrue(launchRequest.get().contains("scaleFactor=20"))
            assertTrue(launchRequest.get().contains("gcpersist=0"))
            assertTrue("DELOS must request the primary virtual gamepad at launch", launchRequest.get().contains("remoteControllersBitmap=1"))
            assertTrue("The legacy host parameter must advertise the same active mask", launchRequest.get().contains("gcmap=1"))
            assertTrue(launchRequest.get().contains("corever=1"))
            runningAppId.set(42)
            assertEquals("resume", client.prepareSession(app, LinuxStreamRequest(width = 5120, height = 1440, framesPerSecond = 360, persistController = true), "").verb)
            assertTrue("Multi-controller off keeps the virtual controller", resumeRequest.get().contains("gcpersist=1"))
            assertTrue(resumeRequest.get().contains("mode=5120x1440x360"))
            assertTrue(resumeRequest.get().contains("appid=42"))
            runningAppId.set(99)
            val activeAppWithoutUuid = app.copy(id = 99, uuid = "")
            assertEquals("A busy host resumes the exact current app ID even if currentgameuuid is absent",
                "resume", client.prepareSession(activeAppWithoutUuid, LinuxStreamRequest(), "").verb)
            assertTrue(resumeRequest.get().contains("appid=99"))
            // A BUSY host must never be treated as idle just because the server
            // did not identify its active app. Require an explicit user choice;
            // the UI can offer Quit Game and Launch but cannot safely resume it.
            runningAppId.set(0)
            forcedServerState.set("SUNSHINE_SERVER_BUSY")
            val unidentifiedBusySession = assertThrows(LinuxGameStreamTransport.ExistingGameConflictException::class.java) {
                client.prepareSession(app, LinuxStreamRequest(), "")
            }
            assertEquals(0, unidentifiedBusySession.currentGameId)
            assertEquals("A BUSY host with missing currentgame must not launch or resume automatically", 1, launchCount.get())
            assertEquals("An unidentified BUSY app must not receive a speculative /resume", 2, resumeCount.get())
            forcedServerState.set(null)
            runningAppId.set(99)
            val appWithoutUuid = app.copy(id = 43, uuid = "")
            val missingUuidSwitch = assertThrows(LinuxGameStreamTransport.ExistingGameConflictException::class.java) {
                client.prepareSession(appWithoutUuid, LinuxStreamRequest(), "")
            }
            assertEquals("A missing currentgameuuid cannot make an unrelated selected app look active", 99, missingUuidSwitch.currentGameId)
            assertEquals("A missing UUID must not silently send resume", 2, resumeCount.get())
            val cancelledSwitch = assertThrows(LinuxGameStreamTransport.ExistingGameConflictException::class.java) {
                client.prepareSession(app, LinuxStreamRequest(), "")
            }
            assertEquals(99, cancelledSwitch.currentGameId)
            assertEquals("A declined switch must not quit the current host app", 0, cancelCount.get())
            assertEquals("A declined switch must not launch the newly selected app", 1, launchCount.get())
            val serverInfoBeforeConfirmedSwitch = serverInfoRequests.get()
            assertEquals("launch", client.prepareSession(app, LinuxStreamRequest(), "",
                LinuxGameStreamTransport.ExistingGameAction.QUIT_AND_LAUNCH).verb)
            assertEquals(1, cancelCount.get())
            assertEquals("Quit-and-launch refreshes serverinfo before and after cancel", serverInfoBeforeConfirmedSwitch + 2, serverInfoRequests.get())
            assertEquals("The selected app is launched only after fresh host state is idle", 0, runningIdAtLaunch.last())
            runningAppId.set(99)
            quitAccepted.set(false)
            assertThrows(java.io.IOException::class.java) {
                client.prepareSession(app, LinuxStreamRequest(), "", LinuxGameStreamTransport.ExistingGameAction.QUIT_AND_LAUNCH)
            }
            assertEquals("A rejected /cancel must not launch the selected app", 2, launchCount.get())
            quitAccepted.set(true)
            runningAppId.set(99)
            stopAllowed.set(false)
            assertThrows(java.io.IOException::class.java) {
                client.prepareSession(app, LinuxStreamRequest(), "", LinuxGameStreamTransport.ExistingGameAction.QUIT_AND_LAUNCH)
            }
            assertEquals(3, cancelCount.get())
            assertEquals("A failed quit verification must prevent launching the selected app", 2, launchCount.get())
            runningAppId.set(0)
            timeOutNextLaunch.set(true)
            val recovered = client.prepareSession(app, LinuxStreamRequest(), "")
            assertEquals("resume", recovered.verb)
            assertEquals("The timed-out launch is not repeated", 3, launchCount.get())
            assertEquals("The host-state check safely recovers with resume", 3, resumeCount.get())
            runningAppId.set(0)
            activateAppOnTimeout.set(false)
            timeOutNextLaunch.set(true)
            assertThrows(SocketTimeoutException::class.java) { client.prepareSession(app, LinuxStreamRequest(), "") }
            assertEquals("An idle host after timeout does not receive another launch", 4, launchCount.get())
            assertEquals("No resume is sent unless the host confirms the app is active", 3, resumeCount.get())
            stopAllowed.set(true)
            runningAppId.set(42)
            assertTrue(client.quitApp())
            assertEquals("Explicit Quit Game verifies the host is idle before returning", 0, runningAppId.get())
            assertEquals(4, cancelCount.get())
            goldenEyeList.set(true)
            val actualApps = client.appList()
            assertEquals(16, actualApps.size)
            val actualGoldenEye = actualApps.single { it.name == "GoldenEye 007" }
            assertEquals(1801956417, actualGoldenEye.id)
            assertEquals(15, actualGoldenEye.index)
            assertEquals("", actualGoldenEye.uuid)
            val verified = com.limelight.desktop.protocol.SelectedApplication.verify(actualGoldenEye, actualApps, true)
            val goldenSession = client.prepareSession(verified, LinuxStreamRequest(), "")
            assertEquals("launch", goldenSession.verb)
            assertTrue("The actual authenticated HTTP request uses ID, never list position or IDX", launchRequest.get().contains("appid=1801956417&"))
        } finally {
            http.stop(0)
            https.stop(0)
            hostExecutor.shutdownNow()
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun theClipboardGoesBothWaysOverPinnedHttpsAndTheServerCommandsAreRead() {
        val identityDir = Files.createTempDirectory("delos-linux-clipboard-test")
        val identity = LinuxClientIdentity(identityDir)
        val password = "test-only".toCharArray()
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("host", identity.clientPrivateKey, password, arrayOf(identity.clientCertificate))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, password) }
        val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("client", identity.clientCertificate)
        }
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trustStore) }
        val tls = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, trustManagers.trustManagers, null) }
        val https = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        https.httpsConfigurator = object : HttpsConfigurator(tls) {
            override fun configure(parameters: HttpsParameters) {
                parameters.setSSLParameters(tls.defaultSSLParameters.apply { needClientAuth = true })
            }
        }
        val received = mutableListOf<String>()
        var sunshine = false
        https.createContext("/actions/clipboard") { exchange ->
            assertTrue(exchange.requestURI.rawQuery.contains("type=text"))
            val body = if (exchange.requestMethod == "POST") {
                received += String(exchange.requestBody.readAllBytes())
                // Sunshine answers a command it does not have with a 200 and a body
                if (sunshine) "<root status_code=\"404\"/>".toByteArray() else ByteArray(0)
            } else "Ahoj z PC ✓".toByteArray()
            exchange.sendResponseHeaders(200, if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        https.start()
        try {
            val transport = LinuxGameStreamTransport("127.0.0.1", 1, identity,
                pinnedServerCertificate = identity.clientCertificate, initialHttpsPort = https.address.port)
            assertEquals("Ahoj z PC ✓", transport.getClipboard())
            assertTrue(transport.sendClipboard("z Linuxu ✓"))
            assertEquals(listOf("z Linuxu ✓"), received)
            sunshine = true
            assertFalse(transport.sendClipboard("again"))

            val info = "<root status_code=\"200\"><PairStatus>1</PairStatus><ServerCommand>Turn off the screen</ServerCommand>" +
                "<ServerCommand></ServerCommand><ServerCommand>Restart Steam</ServerCommand></root>"
            assertEquals(listOf("Turn off the screen", "Restart Steam"), transport.serverCommands(info))
            assertEquals(emptyList<String>(), transport.serverCommands("<root status_code=\"200\"><PairStatus>1</PairStatus></root>"))
            transport.close()
        } finally {
            https.stop(0)
            identityDir.toFile().deleteRecursively()
        }
    }

    @Test fun anotherHostCertificateIsARefusedPairingAndNeverAskedOverHttp() {
        val clientDir = Files.createTempDirectory("delos-linux-client-pin-test")
        val hostDir = Files.createTempDirectory("delos-linux-rotated-host-test")
        val client = LinuxClientIdentity(clientDir)
        val newHostIdentity = LinuxClientIdentity(hostDir)
        val password = "test-only".toCharArray()
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("server", newHostIdentity.clientPrivateKey, password, arrayOf(newHostIdentity.clientCertificate))
        }
        val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keyStore, password) }
        val trustStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("client", client.clientCertificate)
        }
        val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trustStore) }
        val tls = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, trustManagers.trustManagers, null) }
        val https = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        https.httpsConfigurator = object : HttpsConfigurator(tls) {
            override fun configure(parameters: HttpsParameters) {
                parameters.setSSLParameters(tls.defaultSSLParameters.apply { needClientAuth = true })
            }
        }
        https.createContext("/serverinfo") { exchange ->
            val body = "<root status_code=\"200\" status_message=\"OK\"><appversion>7.1.431</appversion><HttpsPort>${https.address.port}</HttpsPort><PairStatus>1</PairStatus></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val plainRequests = AtomicInteger()
        http.createContext("/serverinfo") { exchange ->
            plainRequests.incrementAndGet()
            val body = "<root status_code=\"200\" status_message=\"OK\"><appversion>7.1.431</appversion><HttpsPort>${https.address.port}</HttpsPort><PairStatus>0</PairStatus></root>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        http.start()
        https.start()
        try {
            val transport = LinuxGameStreamTransport("127.0.0.1", http.address.port, client,
                pinnedServerCertificate = client.clientCertificate, initialHttpsPort = https.address.port)
            assertEquals(401, assertThrows(HostHttpResponseException::class.java) { transport.serverInfo() }.errorCode)
            assertEquals(0, plainRequests.get())
            assertThrows(IllegalStateException::class.java) { transport.appList() }
        } finally {
            http.stop(0)
            https.stop(0)
            clientDir.toFile().deleteRecursively()
            hostDir.toFile().deleteRecursively()
        }
    }
}
