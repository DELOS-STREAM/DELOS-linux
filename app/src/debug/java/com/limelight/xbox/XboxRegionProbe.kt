package com.limelight.xbox

import com.limelight.ps.remote.PsStun
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Finds out how the way to the cloud's regions can be measured, for the test screen: what the service's own test servers answer (a name, an echo,
 * a connection, a STUN question), and a connection to Azure in the same region, whose names the service uses in capitals. Nothing is sent there.
 */
internal object XboxRegionProbe {
    /** What one [way] gave: the best [ms], or [how] it failed. A refused connection is an answer too, and as fast as any. */
    class Answer(val way: String, val ms: Double?, val how: String = "") {
        override fun toString() = "$way ${ms?.let { "${XboxReport.rounded(it)} ms" }.orEmpty()}${if (ms != null && how.isNotEmpty()) " " else ""}$how"
    }

    class Result(val region: XboxRegion, val addresses: String, val answers: List<Answer>) {
        val best: Double? get() = answers.mapNotNull { it.ms }.minOrNull()
        override fun toString() = "${region.name}${if (region.default) " (default)" else ""}: $addresses${answers.joinToString("") { "; $it" }}"
    }

    /** Every region of [regions], the nearest first; eight at once, so that a silent one does not hold up the others. */
    fun all(regions: List<XboxRegion>): List<Result> {
        val pool = Executors.newFixedThreadPool(8)
        try {
            return pool.invokeAll(regions.map { Callable { of(it) } }).map { it.get() }.sortedBy { it.best ?: Double.MAX_VALUE }
        } catch (e: InterruptedException) {
            throw XboxException(XboxFailure.CANCELLED, "regions")
        } finally {
            pool.shutdownNow()
        }
    }

    private fun of(region: XboxRegion): Result = testServer(region).let { Result(region, it.addresses, it.answers + azure(region)) }

    /** Endpoints of Microsoft's own, one address in every region: the first has the most regions, the second is there to compare. */
    private fun azure(region: XboxRegion): List<Answer> = AZURE.map { (name, host) ->
        val address = region.name.lowercase().takeIf { it.all { c -> c in 'a'..'z' || c in '0'..'9' } }?.let { runCatching { InetAddress.getByName("$it.$host") }.getOrNull() }
        address?.let { connect(it, 443) }?.let { Answer(name, it.ms, it.how) } ?: Answer(name, null, "no such name")
    }

    private fun testServer(region: XboxRegion): Result {
        val host = region.testHost ?: return Result(region, "the login names no test server", emptyList())
        val found = runCatching { InetAddress.getAllByName(host).toList() }.getOrElse { return Result(region, "the name does not resolve", emptyList()) }
        val address = found.first()
        val v4 = found.count { it is java.net.Inet4Address }
        return Result(region, "$v4 IPv4, ${found.size - v4} IPv6", listOf(ping(host), connect(address, 443), connect(address, 80), stun(address, 3478)))
    }

    private fun ping(host: String): Answer = runCatching {
        val process = ProcessBuilder("/system/bin/ping", "-c", "3", "-i", "0.3", "-W", "2", host).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        process.waitFor(5, TimeUnit.SECONDS)
        Answer("ping", pingTime(text), if (pingTime(text) == null) "silent" else "")
    }.getOrElse { Answer("ping", null, "cannot run") }

    /** The shortest time of ping's lines. */
    fun pingTime(text: String): Double? = Regex("""time[=<]([0-9.]+) ?ms""").findAll(text).mapNotNull { it.groupValues[1].toDoubleOrNull() }.minOrNull()

    fun connect(address: InetAddress, port: Int): Answer {
        var refused = false
        val best = (1..3).mapNotNull {
            val from = System.nanoTime()
            try {
                Socket().use { it.connect(InetSocketAddress(address, port), WAIT_MS) }
                since(from)
            } catch (e: ConnectException) {
                // "Connection refused" comes from the server itself; other failures of this kind (unreachable, timed out) do not
                if ("REFUSED" in e.toString().uppercase()) { refused = true; since(from) } else null
            } catch (_: java.io.IOException) {
                null
            }
        }.minOrNull()
        return Answer("TCP $port", best, if (best == null) "silent" else if (refused) "refused" else "")
    }

    fun stun(address: InetAddress, port: Int): Answer {
        val best = runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 1_000
                (1..3).mapNotNull {
                    val transaction = java.util.UUID.randomUUID().toString().take(12).toByteArray()
                    val request = PsStun.request(transaction)
                    val from = System.nanoTime()
                    runCatching {
                        socket.send(DatagramPacket(request, request.size, address, port))
                        val answer = DatagramPacket(ByteArray(600), 600)
                        socket.receive(answer)
                        since(from)
                    }.getOrNull()
                }.minOrNull()
            }
        }.getOrNull()
        return Answer("UDP $port", best, if (best == null) "silent" else "")
    }

    private fun since(from: Long) = (System.nanoTime() - from) / 1e6
    private const val WAIT_MS = 2_000
    private val AZURE = listOf("Azure Monitor" to "handler.control.monitor.azure.com", "Azure AI" to "api.cognitive.microsoft.com")
}
