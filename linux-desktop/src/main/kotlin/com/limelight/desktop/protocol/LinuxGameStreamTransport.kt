// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.protocol

import com.limelight.nvstream.http.LimelightCryptoProvider
import com.limelight.nvstream.http.PairingManager
import com.limelight.nvstream.http.PairingTransport
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.xmlpull.v1.XmlPullParserException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermission
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.Date
import java.util.UUID
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.XMLConstants

/** Persistent DELOS client identity, compatible with the certificate material used by Android. */
class LinuxClientIdentity(directory: Path = defaultIdentityDirectory()) : LimelightCryptoProvider {
    private val root = directory.toAbsolutePath().normalize()
    private val certPath = root.resolve("client.crt")
    private val keyPath = root.resolve("client.key")
    private val uniqueIdPath = root.resolve("uniqueid")
    private val identity by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { loadOrCreate() }
    val uniqueId: String by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { loadOrCreateUniqueId() }

    override fun getClientCertificate(): X509Certificate = identity.certificate
    override fun getClientPrivateKey(): PrivateKey = identity.privateKey
    override fun getPemEncodedClientCertificate(): ByteArray = identity.pemCertificate
    override fun encodeBase64String(data: ByteArray): String = Base64.getEncoder().encodeToString(data)

    private data class Material(val certificate: X509Certificate, val privateKey: PrivateKey, val pemCertificate: ByteArray)

    private fun loadOrCreate(): Material {
        Files.createDirectories(root)
        restrict(root, DIRECTORY_PERMISSIONS)
        if (Files.exists(certPath) && Files.exists(keyPath)) {
            val pem = Files.readAllBytes(certPath)
            val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(pem)) as X509Certificate
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Files.readAllBytes(keyPath)))
            return Material(certificate, key, pem)
        }
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = Date()
        val expiry = Date(now.time + 20L * 365 * 24 * 60 * 60 * 1000)
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(pair.private)
        val name = X500Name("CN=NVIDIA GameStream Client")
        val serial = java.math.BigInteger(1, ByteArray(8).also(SecureRandom()::nextBytes))
        val holder = X509v3CertificateBuilder(name, serial, now, expiry, name, SubjectPublicKeyInfo.getInstance(pair.public.encoded)).build(signer)
        val certificate = JcaX509CertificateConverter().getCertificate(holder)
        val pem = java.io.StringWriter().also { JcaPEMWriter(it).use { writer -> writer.writeObject(certificate) } }.toString().replace("\r", "").toByteArray(StandardCharsets.US_ASCII)
        storeAtomic(certPath, pem)
        storeAtomic(keyPath, pair.private.encoded)
        return Material(certificate, pair.private, pem)
    }

    private fun loadOrCreateUniqueId(): String {
        Files.createDirectories(root)
        restrict(root, DIRECTORY_PERMISSIONS)
        if (Files.exists(uniqueIdPath)) {
            val loaded = Files.readString(uniqueIdPath).trim()
            require(loaded.matches(Regex("[0-9A-Fa-f]{16}"))) { "Stored DELOS client id is invalid" }
            return loaded
        }
        val bytes = ByteArray(8).also(SecureRandom()::nextBytes)
        val generated = bytes.joinToString("") { "%02x".format(it) }
        storeAtomic(uniqueIdPath, generated.toByteArray(StandardCharsets.US_ASCII))
        return generated
    }

    private fun storeAtomic(destination: Path, bytes: ByteArray) {
        val temporary = Files.createTempFile(root, ".delos-identity-", ".tmp")
        try {
            restrict(temporary, FILE_PERMISSIONS)
            FileChannel.open(temporary, java.nio.file.StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try { Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, destination, REPLACE_EXISTING) }
            restrict(destination, FILE_PERMISSIONS)
        } finally { Files.deleteIfExists(temporary) }
    }

    private fun restrict(path: Path, permissions: Set<PosixFilePermission>) {
        runCatching { Files.setPosixFilePermissions(path, permissions) }
    }

    companion object {
        private val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
        private val FILE_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
        fun defaultIdentityDirectory(): Path = Path.of(System.getenv("XDG_CONFIG_HOME")?.takeIf(String::isNotBlank) ?: Path.of(System.getProperty("user.home"), ".config").toString(), "delos", "identity")
    }
}

/** HTTP and pinned-certificate TLS transport for the shared DELOS GameStream pairing state machine. */
class LinuxGameStreamTransport(
    private val address: String,
    private val httpPort: Int,
    private val identity: LinuxClientIdentity,
    private val deviceName: String = "DELOS Linux",
    pinnedServerCertificate: X509Certificate? = null,
    private val pairingPinWaitTimeoutMs: Int = DEFAULT_PAIRING_PIN_WAIT_TIMEOUT_MS,
    initialHttpsPort: Int = DEFAULT_HTTPS_PORT,
    private val sessionControlReadTimeoutMs: Int = ANDROID_NO_READ_TIMEOUT,
) : PairingTransport, AutoCloseable {
    @Volatile private var serverCertificate: X509Certificate? = pinnedServerCertificate
    @Volatile private var httpsPort: Int = initialHttpsPort
    @Volatile private var hostReportsPaired: Boolean = false
    @Volatile private var serverInfoAuthenticated: Boolean = false
    @Volatile private var activeCall: Call? = null
    @Volatile private var closed = false
    private val connectionLock = Any()
    private val requestLock = ReentrantLock()
    private val observedConnections: MutableSet<Connection> = Collections.newSetFromMap(IdentityHashMap())
    private val httpClient = OkHttpClient.Builder()
        // Match NvHTTP's pool policy: keep no idle sockets, avoiding stale host-side sessions.
        .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
        .proxy(java.net.Proxy.NO_PROXY)
        .fastFallback(false)
        .eventListenerFactory {
            object : EventListener() {
                override fun connectionAcquired(call: Call, connection: Connection) {
                    if (java.lang.Boolean.getBoolean("delos.transport.traceConnections")) {
                        val reused = synchronized(observedConnections) { !observedConnections.add(connection) }
                        diagnostic("HTTP connection acquired ${if (reused) "reused" else "new"}; protocol=${connection.protocol()}, peer=${connection.socket().remoteSocketAddress}")
                    }
                }
            }
        }
        .build()

    init {
        require(httpPort in 1..65535)
        require(initialHttpsPort in 1..65535)
        require(pairingPinWaitTimeoutMs in MIN_PAIRING_PIN_WAIT_TIMEOUT_MS..MAX_PAIRING_PIN_WAIT_TIMEOUT_MS)
        require(sessionControlReadTimeoutMs in ANDROID_NO_READ_TIMEOUT..MAX_SESSION_CONTROL_READ_TIMEOUT_MS)
    }

    fun serverInfo(): String = requestLock.withLock { serverInfoLocked() }

    private fun serverInfoLocked(): String {
        val pin = serverCertificate
        serverInfoAuthenticated = false
        hostReportsPaired = false
        if (pin == null) {
            diagnostic("stage serverinfo via HTTP $address:$httpPort started (no host certificate is pinned)")
            val response = request("http", httpPort, "serverinfo", null, 7000)
            updateHttpsPort(response)
            hostReportsPaired = extractXmlString(response, "PairStatus", false) == "1"
            diagnostic("stage serverinfo via HTTP completed without authentication (PairStatus=${if (hostReportsPaired) 1 else 0}, HTTPS port $httpsPort)")
            return response
        }

        require(httpsPort in 1..65535) { "A validated GameStream HTTPS port is required" }
        diagnostic("stage authenticated serverinfo via pinned HTTPS $address:$httpsPort started")
        try {
            val response = request("https", httpsPort, "serverinfo", null, 7000)
            // Android NvHTTP validates the essential host version after TLS. The pinned
            // HTTPS response, not an HTTP PairStatus value, is authoritative here.
            checkNotNull(extractXmlString(response, "appversion", true))
            serverInfoAuthenticated = true
            hostReportsPaired = extractXmlString(response, "PairStatus", false) == "1"
            diagnostic("stage authenticated serverinfo via pinned HTTPS completed (PairStatus=${if (hostReportsPaired) 1 else 0})")
            return response
        } catch (failure: IOException) {
            val certificateMismatch = failure is SSLHandshakeException &&
                generateSequence<Throwable>(failure) { it.cause }.any { it is CertificateException }
            val unauthorized = failure is GameStreamHttpException && failure.statusCode == 401
            if (!certificateMismatch && !unauthorized) {
                diagnostic("stage authenticated serverinfo via pinned HTTPS failed: ${failure.message ?: failure.javaClass.simpleName}")
                throw failure
            }
            diagnostic("pinned HTTPS serverinfo could not authenticate (${if (certificateMismatch) "certificate mismatch" else "HTTP 401"}); falling back to unverified HTTP; saved certificate pin is retained")
            val response = request("http", httpPort, "serverinfo", null, 7000)
            updateHttpsPort(response)
            hostReportsPaired = extractXmlString(response, "PairStatus", false) == "1"
            diagnostic("stage unverified serverinfo via HTTP completed (PairStatus=${if (hostReportsPaired) 1 else 0}); authenticated operations remain disabled")
            return response
        }
    }

    private fun updateHttpsPort(response: String) {
        httpsPort = runCatching { checkNotNull(extractXmlString(response, "HttpsPort", true)).toInt() }.getOrDefault(47984)
        require(httpsPort in 1..65535) { "Host advertised an invalid HTTPS port" }
    }

    data class PairingOutcome(val state: PairingManager.PairState, val serverCertificate: X509Certificate?)

    fun pair(serverInfo: String, pin: String): PairingOutcome = requestLock.withLock { pairLocked(serverInfo, pin) }

    private fun pairLocked(serverInfo: String, pin: String): PairingOutcome {
        require(pin.matches(Regex("[0-9]{4}"))) { "Pairing PIN must contain four digits" }
        if (serverCertificate != null && extractXmlString(serverInfo, "PairStatus", false) == "1") {
            return PairingOutcome(PairingManager.PairState.PAIRED, serverCertificate)
        }
        val manager = PairingManager(this, identity)
        return PairingOutcome(manager.pair(serverInfo, pin, null), manager.pairedCert)
    }

    data class GameStreamApp(val id: Int, val index: Int, val name: String, val uuid: String, val hdr: Boolean)

    fun appList(): List<GameStreamApp> = requestLock.withLock { appListLocked() }

    private fun appListLocked(): List<GameStreamApp> {
        check(serverCertificate != null) { "This host has no saved DELOS pairing certificate" }
        check(serverInfoAuthenticated && hostReportsPaired) {
            "The host has not confirmed this DELOS identity over pinned HTTPS; refusing authenticated app-list request"
        }
        diagnostic("stage authenticated applist via pinned HTTPS $address:${requireHttpsPort()} started")
        return try {
            val xml = request("https", requireHttpsPort(), "applist", null, 7000)
            val root = parseResponseXml(xml)
            val entries = root.getElementsByTagName("App")
            (0 until entries.length).mapNotNull { index ->
                val app = entries.item(index) as? org.w3c.dom.Element ?: return@mapNotNull null
                fun text(tag: String): String? = app.getElementsByTagName(tag).item(0)?.textContent
                val id = text("ID")?.toIntOrNull() ?: return@mapNotNull null
                GameStreamApp(id, text("IDX")?.toIntOrNull() ?: index, text("AppTitle").orEmpty(), text("UUID").orEmpty(), text("IsHdrSupported") == "1")
            }.also { diagnostic("stage authenticated applist completed; host returned ${it.size} application(s)") }
        } catch (failure: IOException) {
            diagnostic("stage authenticated applist failed: ${failure.message ?: failure.javaClass.simpleName}")
            throw failure
        }
    }

    /** Downloads the host-provided box art for a real app, using the same pinned mutual-TLS identity as `/applist`. */
    fun appBoxArt(app: GameStreamApp): ByteArray = requestLock.withLock {
        check(serverCertificate != null && serverInfoAuthenticated && hostReportsPaired) {
            "The host has not confirmed this DELOS identity over pinned HTTPS; refusing authenticated artwork request"
        }
        streamDiagnostic("host box-art request started for appId=${app.id} at $address:${requireHttpsPort()}")
        try {
            val bytes = requestBytes("https", requireHttpsPort(), "appasset", "appid=${app.id}&AssetType=2&AssetIdx=0", 7000, MAX_APP_ASSET_BYTES)
            require(bytes.size in 1..MAX_APP_ASSET_BYTES) { "The host returned invalid or oversized box art" }
            streamDiagnostic("host box-art request completed for appId=${app.id}; ${bytes.size} bytes")
            bytes
        } catch (failure: IOException) {
            streamDiagnostic("host box-art request failed for appId=${app.id}: ${failure.message ?: failure.javaClass.simpleName}")
            throw failure
        }
    }

    enum class ExistingGameAction { ASK, QUIT_AND_LAUNCH }

    class ExistingGameConflictException(
        val currentGameId: Int,
        val currentGameUuid: String,
        val serverState: String,
    ) : IOException("The host is already running app ${currentGameId.takeIf { it != 0 } ?: currentGameUuid}; choose Resume Existing or Quit Game and Launch")

    /** Cancels only the session started by this client when native RTSP startup failed. */
    fun cancelSession() = requestLock.withLock {
        check(serverCertificate != null) { "Pair with this host before stopping its session" }
        val info = serverInfo()
        check(serverInfoAuthenticated && extractXmlString(info, "PairStatus", true) == "1") {
            "The host did not confirm this DELOS identity over pinned HTTPS; refusing to cancel its session"
        }
        streamDiagnostic("authenticated /cancel request started at $address:${requireHttpsPort()}")
        val response = request("https", requireHttpsPort(), "cancel", null, ANDROID_NO_READ_TIMEOUT, ANDROID_LONG_CONNECT_TIMEOUT_MS)
        check(extractXmlString(response, "cancel", true) != "0") { "The host refused to cancel its active session" }
        streamDiagnostic("authenticated /cancel request accepted")
    }

    /** Explicit Quit Game action; verifies the pinned host reports no active app after /cancel. */
    fun quitGame() = requestLock.withLock {
        check(serverCertificate != null) { "Pair with this host before quitting a game" }
        val info = serverInfo()
        check(serverInfoAuthenticated && extractXmlString(info, "PairStatus", true) == "1") {
            "The host did not confirm this DELOS identity over pinned HTTPS; refusing to quit its game"
        }
        val state = extractXmlString(info, "state", true).orEmpty()
        val currentId = currentGameId(info)
        val currentUuid = currentGameUuid(info)
        streamDiagnostic("explicit Quit Game requested; host state=$state currentgame=${extractXmlString(info, "currentgame", false).orEmpty()} activeId=$currentId")
        check(currentId != 0 || currentUuid.isNotBlank()) { "The host does not report a running game to quit" }
        val response = request("https", requireHttpsPort(), "cancel", null, ANDROID_NO_READ_TIMEOUT, ANDROID_LONG_CONNECT_TIMEOUT_MS)
        check(extractXmlString(response, "cancel", true) != "0") { "The host refused to quit the running game" }
        val after = serverInfo()
        check(serverInfoAuthenticated && extractXmlString(after, "PairStatus", true) == "1") {
            "Could not verify the host's game state after the quit request"
        }
        val afterState = extractXmlString(after, "state", true).orEmpty()
        val afterId = currentGameId(after)
        streamDiagnostic("post-quit verification; host state=$afterState currentgame=${extractXmlString(after, "currentgame", false).orEmpty()} activeId=$afterId")
        if (afterState.endsWith("_SERVER_BUSY") || afterId != 0) throw IOException("The host accepted /cancel but still reports a running game")
    }

    /**
     * Vibepollo's paired HTTPS command that changes only this client's running stream's bitrate (NvHTTP.setRuntimeBitrate); returns
     * the bitrate the host applied. A host without the command answers 404 (FileNotFoundException, as OkHttp reports it on Android),
     * a refusal carries the host's status (HostHttpResponseException), as the stream menu expects.
     */
    fun setRuntimeBitrate(bitrateKbps: Int): Int {
        require(bitrateKbps in 1000..1_000_000) { "Bitrate must be between 1 and 1000 Mbps" }
        check(serverCertificate != null) { "Pair with this host before changing its stream" }
        val response = try {
            request("https", requireHttpsPort(), "bitrate", "bitrate=$bitrateKbps", FOLLOW_UP_PAIRING_TIMEOUT_MS)
        } catch (failure: GameStreamHttpException) {
            if (failure.statusCode == 404) throw java.io.FileNotFoundException(failure.message)
            throw com.limelight.nvstream.http.HostHttpResponseException(failure.statusCode, failure.message)
        }
        val applied = try {
            extractXmlString(response, "bitrate", true)
        } catch (failure: GameStreamHttpException) {
            throw com.limelight.nvstream.http.HostHttpResponseException(failure.statusCode, failure.message)
        }?.toIntOrNull()
        if (applied == null || applied !in 1000..1_000_000) throw IOException("The host did not confirm a valid bitrate")
        return applied
    }

    /** The PC's clipboard as plain text (NvHTTP.getClipboard: Apollo's paired HTTPS `actions/clipboard`, the type set for the future). */
    fun getClipboard(): String {
        check(serverCertificate != null) { "Pair with this host before reading its clipboard" }
        return request("https", requireHttpsPort(), "actions/clipboard", "type=text", FOLLOW_UP_PAIRING_TIMEOUT_MS, ANDROID_LONG_CONNECT_TIMEOUT_MS)
    }

    /**
     * Puts [content] on the PC's clipboard as plain text (NvHTTP.sendClipboard). Returns false for a host that answers with a body:
     * Sunshine's "200ed 404", it has no clipboard command.
     */
    fun sendClipboard(content: String): Boolean {
        check(serverCertificate != null) { "Pair with this host before writing its clipboard" }
        val body = content.toRequestBody("text/plain".toMediaType())
        return request("https", requireHttpsPort(), "actions/clipboard", "type=text", FOLLOW_UP_PAIRING_TIMEOUT_MS,
            ANDROID_LONG_CONNECT_TIMEOUT_MS, body).isEmpty()
    }

    /** The PC's commands (Apollo's ServerCommand entries, NvHTTP.getServerCmds) in [serverInfo], in its order. */
    fun serverCommands(serverInfo: String): List<String> {
        val nodes = parseResponseXml(serverInfo).getElementsByTagName("ServerCommand")
        // As NvHTTP's pull parser, which collects the text of each entry: an empty entry has none
        return (0 until nodes.length).mapNotNull { nodes.item(it).textContent.takeIf(String::isNotEmpty) }
    }

    /**
     * Starts or resumes this host app through the same paired `/launch` protocol used by DELOS.
     * This only prepares a real RTSP session; it does not start native media callbacks or claim a stream.
     */
    fun prepareSession(
        app: GameStreamApp,
        settings: LinuxStreamRequest,
        coreQueryParameters: String,
        existingGameAction: ExistingGameAction = ExistingGameAction.ASK,
    ): LinuxPendingSession = requestLock.withLock { prepareSessionLocked(app, settings, coreQueryParameters, existingGameAction) }

    private fun prepareSessionLocked(app: GameStreamApp, settings: LinuxStreamRequest, coreQueryParameters: String,
                                     existingGameAction: ExistingGameAction): LinuxPendingSession {
        check(serverCertificate != null) { "Pair with this host before starting a session" }
        val info = serverInfo()
        check(serverInfoAuthenticated && extractXmlString(info, "PairStatus", true) == "1") {
            "The host did not confirm this DELOS identity as paired over pinned HTTPS"
        }
        val serverVersion = checkNotNull(extractXmlString(info, "appversion", true))
        val gfeVersion = extractXmlString(info, "GfeVersion", false)
        val codecModeSupport = extractXmlString(info, "ServerCodecModeSupport", false)?.toLongOrNull()
            ?.also { require(it in 0..Int.MAX_VALUE.toLong()) { "Host advertised invalid codec support flags" } }?.toInt() ?: 0
        val serverState = extractXmlString(info, "state", false).orEmpty()
        val serverBusy = serverState.endsWith("_SERVER_BUSY")
        val reportedCurrentGameId = extractXmlString(info, "currentgame", false)?.toIntOrNull() ?: 0
        val runningId = if (serverBusy) reportedCurrentGameId else 0
        val reportedCurrentGameUuid = extractXmlString(info, "currentgameuuid", false).orEmpty()
        val runningUuid = if (serverBusy) reportedCurrentGameUuid else ""
        streamDiagnostic("session selection: host state=$serverState host currentgame=$reportedCurrentGameId activeId=$runningId host currentgameuuid=${reportedCurrentGameUuid.ifBlank { "<missing>" }} selected appId=${app.id} selected appuuid=${app.uuid.ifBlank { "<missing>" }}")
        // BUSY is authoritative even if this host omits currentgame/currentgameuuid.
        // Treating an unidentified busy session as idle would send /launch while a
        // different host application (for example Desktop) is still running.
        val alreadyRunning = serverBusy
        val selectedAppAlreadyRunning = alreadyRunning && (
            runningId != 0 && runningId == app.id ||
                runningUuid.isNotBlank() && app.uuid.isNotBlank() && runningUuid.equals(app.uuid, ignoreCase = true)
            )
        if (alreadyRunning && !selectedAppAlreadyRunning) {
            if (existingGameAction == ExistingGameAction.ASK) {
                streamDiagnostic("another host app is active; waiting for the user's Resume Existing or Quit Game and Launch choice")
                throw ExistingGameConflictException(runningId, runningUuid, serverState)
            }
            streamDiagnostic("user confirmed Quit Game and Launch; requesting authenticated /cancel before launch appId=${app.id}")
            val cancel = request("https", requireHttpsPort(), "cancel", null, ANDROID_NO_READ_TIMEOUT, ANDROID_LONG_CONNECT_TIMEOUT_MS)
            if (extractXmlString(cancel, "cancel", true) == "0") {
                throw IOException("The host refused to stop its running app")
            }
            val afterCancel = serverInfo()
            val afterState = extractXmlString(afterCancel, "state", false).orEmpty()
            val remainsBusy = afterState.endsWith("_SERVER_BUSY")
            val remainingId = currentGameId(afterCancel)
            streamDiagnostic("post-switch quit verification: host state=$afterState host currentgame=${extractXmlString(afterCancel, "currentgame", false).orEmpty()} activeId=$remainingId")
            if (remainsBusy || remainingId != 0) {
                throw IOException("The host still reports an active app after the quit request; selected app was not launched")
            }
        }
        val verb = if (selectedAppAlreadyRunning) "resume" else "launch"
        streamDiagnostic("session decision: /$verb selected appId=${app.id}; active app match=$selectedAppAlreadyRunning")
        streamDiagnostic("authenticated /$verb request started for appId=${app.id} (${app.name}) at $address:${requireHttpsPort()} using ${settings.width}x${settings.height}@${settings.framesPerSecond} H.264/HEVC settings")
        val remoteInputKey = ByteArray(16).also(SecureRandom()::nextBytes)
        val remoteInputKeyId = SecureRandom().nextInt()
        val remoteInputIv = ByteArray(16).also { ByteBuffer.wrap(it).putInt(remoteInputKeyId) }
        val audioInfo = (settings.audioChannelMask shl 16) or settings.audioChannels
        val query = buildString {
            append("appid=").append(app.id)
            if (app.uuid.isNotBlank()) append("&appuuid=").append(encode(app.uuid))
            append("&mode=").append(settings.width).append('x').append(settings.height).append('x').append(settings.framesPerSecond)
            append("&scaleFactor=").append(settings.resolutionScalePercent)
            append("&additionalStates=1&sops=").append(if (settings.enableSops) 1 else 0)
            append("&rikey=").append(remoteInputKey.joinToString("") { "%02X".format(it) })
            append("&rikeyid=").append(remoteInputKeyId)
            append("&localAudioPlayMode=").append(if (settings.localAudio) 1 else 0)
            append("&surroundAudioInfo=").append(audioInfo)
            append("&remoteControllersBitmap=").append(settings.controllerMask)
            append("&gcmap=").append(settings.controllerMask)
            append("&gcpersist=").append(if (settings.persistController) 1 else 0)
            if (settings.virtualDisplay) append("&virtualDisplay=1")
            if (settings.hdr) append("&hdrMode=1&clientHdrCapVersion=0&clientHdrCapSupportedFlagsInUint32=0&clientHdrCapMetaDataId=NV_STATIC_METADATA_TYPE_1&clientHdrCapDisplayData=0x0x0x0x0x0x0x0x0x0x0")
            append(coreQueryParameters)
        }
        var effectiveVerb = verb
        val response = try {
            request("https", requireHttpsPort(), verb, query, sessionControlReadTimeoutMs, ANDROID_LONG_CONNECT_TIMEOUT_MS)
        } catch (timeout: SocketTimeoutException) {
            if (verb != "launch") throw timeout
            streamDiagnostic("authenticated /launch timed out for appId=${app.id}; checking pinned host state before any retry")
            val stateInfo = try { serverInfo() } catch (stateFailure: Exception) {
                throw IOException("The /launch result is unknown because the request timed out and authenticated host state could not be checked; no second launch was sent", stateFailure)
            }
            check(serverInfoAuthenticated && extractXmlString(stateInfo, "PairStatus", true) == "1") {
                "The /launch result is unknown; pinned HTTPS did not confirm this client, so no second launch was sent"
            }
            val reportedId = extractXmlString(stateInfo, "currentgame", false)?.toIntOrNull() ?: 0
            val reportedUuid = extractXmlString(stateInfo, "currentgameuuid", false).orEmpty()
            val hostReportsSelectedApp = extractXmlString(stateInfo, "state", false).orEmpty().endsWith("_SERVER_BUSY") &&
                (reportedId == app.id || reportedUuid.isNotBlank() && reportedUuid == app.uuid)
            if (!hostReportsSelectedApp) {
                throw SocketTimeoutException("The /launch request timed out and the host does not report ${app.name} as running; no second launch was sent. Check the host and retry manually").also { it.initCause(timeout) }
            }
            streamDiagnostic("host reports appId=${app.id} active after the timed-out /launch; issuing authenticated /resume, not a second /launch")
            effectiveVerb = "resume"
            request("https", requireHttpsPort(), "resume", query, sessionControlReadTimeoutMs, ANDROID_LONG_CONNECT_TIMEOUT_MS)
        }
        val resultTag = if (effectiveVerb == "launch") "gamesession" else "resume"
        if (extractXmlString(response, resultTag, true) == "0") throw IOException("The host rejected the $verb request for ${app.name}")
        streamDiagnostic("authenticated /$effectiveVerb request accepted for appId=${app.id}; RTSP session data received")
        return LinuxPendingSession(
            app, effectiveVerb, extractXmlString(response, "sessionUrl0", false), serverVersion, gfeVersion, codecModeSupport,
            settings, remoteInputKey, remoteInputKeyId, remoteInputIv,
        )
    }

    override fun getServerMajorVersion(serverInfo: String): Int = checkNotNull(extractXmlString(serverInfo, "appversion", true)).substringBefore('.').toInt()
    fun currentGameId(serverInfo: String): Int = if (extractXmlString(serverInfo, "state", true).orEmpty().endsWith("_SERVER_BUSY")) {
        extractXmlString(serverInfo, "currentgame", false)?.toIntOrNull() ?: 0
    } else 0
    fun currentGameUuid(serverInfo: String): String = if (extractXmlString(serverInfo, "state", true).orEmpty().endsWith("_SERVER_BUSY")) {
        extractXmlString(serverInfo, "currentgameuuid", false).orEmpty()
    } else ""
    override fun extractXmlString(response: String, tag: String, required: Boolean): String? {
        try {
            val root = parseResponseXml(response)
            val nodes = root.getElementsByTagName(tag)
            if (nodes.length > 0) return nodes.item(0).textContent
            if (!required) return null
            throw XmlPullParserException("Missing mandatory field in host response: $tag")
        } catch (failure: XmlPullParserException) { throw failure }
        catch (failure: IOException) { throw failure }
        catch (failure: Exception) { throw XmlPullParserException("Invalid GameStream XML: ${failure.message}") }
    }

    private fun parseXml(response: String): org.w3c.dom.Element {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(response.toByteArray(StandardCharsets.UTF_8))).documentElement
    }

    private fun parseResponseXml(response: String): org.w3c.dom.Element = parseXml(response).also { root ->
        if (root.tagName == "root") {
            val status = root.getAttribute("status_code").toLongOrNull()?.toInt()
                ?: throw IOException("GameStream host response has no valid status code")
            if (status != 200) throw GameStreamHttpException(status, "GameStream host returned status $status")
        }
    }

    override fun setServerCert(certificate: X509Certificate) { serverCertificate = certificate }

    override fun executePairingCommand(arguments: String, enableReadTimeout: Boolean): String {
        // Android NvHTTP sends every PairingManager pair command over HTTP. Only
        // the final pairchallenge is sent over pinned HTTPS. Switching to HTTPS
        // immediately after getservercert causes Sunshine to return 401 at clientchallenge.
        val stage = when {
            arguments.startsWith("phrase=getservercert") -> "getservercert"
            arguments.startsWith("clientchallenge=") -> "clientchallenge"
            arguments.startsWith("serverchallengeresp=") -> "serverchallengeresp"
            arguments.startsWith("clientpairingsecret=") -> "clientpairingsecret"
            else -> "pair-command"
        }
        val timeoutMs = if (enableReadTimeout) FOLLOW_UP_PAIRING_TIMEOUT_MS else pairingPinWaitTimeoutMs
        diagnostic("stage $stage via HTTP $address:$httpPort started")
        return try {
            request("http", httpPort, "pair", "updateState=1&$arguments", timeoutMs).also {
                diagnostic("stage $stage via HTTP completed")
            }
        } catch (failure: IOException) {
            diagnostic("stage $stage via HTTP failed: ${failure.message ?: failure.javaClass.simpleName}")
            if (failure is SocketTimeoutException) {
                throw SocketTimeoutException("GameStream pairing stage $stage over HTTP $address:$httpPort timed out").also { it.initCause(failure) }
            }
            throw IOException("GameStream pairing stage $stage over HTTP $address:$httpPort failed: ${failure.message ?: failure.javaClass.simpleName}", failure)
        }
    }

    override fun executePairingChallenge(): String {
        diagnostic("stage pairchallenge via pinned HTTPS $address:${requireHttpsPort()} started")
        return try {
            request("https", requireHttpsPort(), "pair", "updateState=1&phrase=pairchallenge", 7000).also {
                diagnostic("stage pairchallenge via pinned HTTPS completed")
            }
        } catch (failure: IOException) {
            diagnostic("stage pairchallenge via pinned HTTPS failed: ${failure.message ?: failure.javaClass.simpleName}")
            throw IOException("GameStream pairing stage pairchallenge over pinned HTTPS $address:${requireHttpsPort()} failed: ${failure.message ?: failure.javaClass.simpleName}", failure)
        }
    }
    override fun unpair() {
        diagnostic("stage unpair via HTTP $address:$httpPort started")
        request("http", httpPort, "unpair", null, 7000)
    }

    /** Disconnects an in-flight blocking request when the user leaves the pairing/app screen. */
    override fun close() {
        synchronized(connectionLock) {
            closed = true
            activeCall?.cancel()
        }
    }

    private fun requireHttpsPort(): Int = httpsPort.also { check(it in 1..65535) { "Read serverinfo before beginning pairing" } }

    private fun request(scheme: String, port: Int, path: String, arguments: String?, readTimeoutMs: Int,
                        connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS, body: okhttp3.RequestBody? = null): String =
        requestLock.withLock { String(performRequestBytes(scheme, port, path, arguments, readTimeoutMs, MAX_XML_RESPONSE_BYTES, connectTimeoutMs, body), StandardCharsets.UTF_8) }

    private fun requestBytes(scheme: String, port: Int, path: String, arguments: String?, readTimeoutMs: Int): ByteArray =
        requestBytes(scheme, port, path, arguments, readTimeoutMs, MAX_XML_RESPONSE_BYTES)

    private fun requestBytes(scheme: String, port: Int, path: String, arguments: String?, readTimeoutMs: Int, maxResponseBytes: Int): ByteArray =
        requestLock.withLock { performRequestBytes(scheme, port, path, arguments, readTimeoutMs, maxResponseBytes, DEFAULT_CONNECT_TIMEOUT_MS) }

    private fun performRequestBytes(scheme: String, port: Int, path: String, arguments: String?, readTimeoutMs: Int,
                                    maxResponseBytes: Int, connectTimeoutMs: Int, body: okhttp3.RequestBody? = null): ByteArray {
        val url = okhttp3.HttpUrl.Builder()
            .scheme(scheme)
            .host(address)
            .port(port)
            .addPathSegments(path)
            .apply {
                if (!arguments.isNullOrEmpty()) encodedQuery(arguments)
                addQueryParameter("devicename", deviceName)
                addQueryParameter("uniqueid", identity.uniqueId)
                addQueryParameter("uuid", UUID.randomUUID().toString())
            }
            .build()
        val request = Request.Builder().url(url).apply { if (body != null) post(body) else get() }.build()
        val clientBuilder = httpClient.newBuilder()
            .connectTimeout(connectTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs.toLong(), TimeUnit.MILLISECONDS)
        if (scheme == "https") {
            val pinned = checkNotNull(serverCertificate) { "The host certificate is not pinned" }
            val tls = createTlsContext(pinned)
            clientBuilder.sslSocketFactory(tls.first, tls.second)
            clientBuilder.hostnameVerifier(HostnameVerifier { _, session ->
                runCatching { session.peerCertificates.firstOrNull() == pinned }.getOrDefault(false)
            })
        }
        val call = clientBuilder.build().newCall(request)
        synchronized(connectionLock) {
            if (closed) throw IOException("GameStream request was cancelled")
            activeCall = call
        }
        try {
            call.execute().use { response ->
                val status = response.code
                if (!response.isSuccessful) {
                    throw GameStreamHttpException(status, "GameStream $path request to $scheme://$address:$port failed with HTTP $status")
                }
                val body = response.body?.byteStream()?.use { it.readNBytes(maxResponseBytes + 1) } ?: ByteArray(0)
                if (body.size > maxResponseBytes) throw IOException("GameStream $path response exceeds the $maxResponseBytes-byte limit")
                return body
            }
        } finally {
            synchronized(connectionLock) { if (activeCall === call) activeCall = null }
        }
    }

    private fun createTlsContext(pinned: X509Certificate): Pair<javax.net.ssl.SSLSocketFactory, X509TrustManager> {
        val keyManager = object : X509KeyManager {
            override fun getClientAliases(keyType: String?, issuers: Array<out java.security.Principal>?): Array<String> = arrayOf(CLIENT_ALIAS)
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out java.security.Principal>?, socket: java.net.Socket?): String = CLIENT_ALIAS
            override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(identity.getClientCertificate())
            override fun getPrivateKey(alias: String?): PrivateKey = identity.getClientPrivateKey()
            override fun getServerAliases(keyType: String?, issuers: Array<out java.security.Principal>?): Array<String>? = null
            override fun chooseServerAlias(keyType: String?, issuers: Array<out java.security.Principal>?, socket: java.net.Socket?): String? = null
        }
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf(pinned)
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("Client trust is not used")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                if (chain.isNullOrEmpty() || chain[0] != pinned) throw CertificateException("GameStream host certificate does not match the paired certificate")
            }
        }
        val context = SSLContext.getInstance("TLS").apply { init(arrayOf<KeyManager>(keyManager), arrayOf(trustManager), SecureRandom()) }
        return context.socketFactory to trustManager
    }

    private fun encode(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8)

    private fun diagnostic(message: String) {
        System.err.println("[DELOS pairing] $message")
    }

    private fun streamDiagnostic(message: String) {
        System.err.println("[DELOS stream] $message")
    }

    private class GameStreamHttpException(val statusCode: Int, message: String) : IOException(message)

    companion object {
        private const val CLIENT_ALIAS = "DELOS-RSA"
        private const val DEFAULT_HTTPS_PORT = 47984
        const val DEFAULT_PAIRING_PIN_WAIT_TIMEOUT_MS = 120_000
        private const val MIN_PAIRING_PIN_WAIT_TIMEOUT_MS = 100
        private const val MAX_PAIRING_PIN_WAIT_TIMEOUT_MS = 300_000
        private const val FOLLOW_UP_PAIRING_TIMEOUT_MS = 7_000
        private const val DEFAULT_CONNECT_TIMEOUT_MS = 3_000
        private const val ANDROID_LONG_CONNECT_TIMEOUT_MS = 5_000
        private const val ANDROID_NO_READ_TIMEOUT = 0
        private const val MAX_SESSION_CONTROL_READ_TIMEOUT_MS = 120_000
        private const val MAX_APP_ASSET_BYTES = 16 * 1024 * 1024
        private const val MAX_XML_RESPONSE_BYTES = 4 * 1024 * 1024
    }
}

/** Per-discovered-service certificate pin store, keyed by a non-reversible stable service digest. */
class LinuxHostCertificateStore(directory: Path = LinuxClientIdentity.defaultIdentityDirectory().parent.resolve("hosts")) {
    private val root = directory.toAbsolutePath().normalize()
    fun save(host: LinuxDiscoveredHost, certificate: X509Certificate) {
        Files.createDirectories(root)
        runCatching { Files.setPosixFilePermissions(root, setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)) }
        val path = root.resolve("${preferredKey(host)}.crt")
        val tmp = Files.createTempFile(root, ".host-cert-", ".tmp")
        try {
            runCatching { Files.setPosixFilePermissions(tmp, setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)) }
            FileChannel.open(tmp, java.nio.file.StandardOpenOption.WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(certificate.encoded)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try { Files.move(tmp, path, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(tmp, path, REPLACE_EXISTING) }
        } finally { Files.deleteIfExists(tmp) }
    }
    fun load(host: LinuxDiscoveredHost): X509Certificate? {
        val path = root.resolve("${preferredKey(host)}.crt").takeIf(Files::exists)
            ?: root.resolve("${legacyKey(host)}.crt")
        if (!Files.exists(path)) return null
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(Files.readAllBytes(path))) as X509Certificate
    }
    private fun preferredKey(host: LinuxDiscoveredHost): String = host.serverId?.let { digest("server-id:${it.lowercase()}") } ?: legacyKey(host)
    private fun legacyKey(host: LinuxDiscoveredHost): String = digest("${host.name.lowercase()}:${host.port}")
    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
