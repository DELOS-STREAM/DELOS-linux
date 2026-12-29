package com.limelight.xbox

import com.google.gson.JsonObject
import com.limelight.online.HttpsAnswer
import com.limelight.online.accountHttp
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URLEncoder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

/** One HTTPS call. [step] is its name in the log and in failures; everything else may hold a secret and is never shown. */
internal class XboxRequest(
    val step: String, val method: String, val url: String, val headers: Map<String, String> = emptyMap(),
    val body: String? = null, val contentType: String = JSON, val limitMs: Long = 15_000,
) {
    override fun toString() = "$method $step"

    companion object {
        const val JSON = "application/json"
        const val FORM = "application/x-www-form-urlencoded"

        fun form(step: String, url: String, vararg fields: Pair<String, String>) = XboxRequest(step, "POST", url,
            body = fields.map { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }.joinToString("&"), contentType = FORM)

        fun json(step: String, url: String, headers: Map<String, String>, body: JsonObject) = XboxRequest(step, "POST", url, headers, body.toString())
    }
}

/** The port to the network: runs a request and reads its answer whole; IOException when there is none. Blocking. */
internal fun interface XboxHttp {
    @Throws(IOException::class)
    fun send(request: XboxRequest): HttpsAnswer
}

/**
 * The account client for the services of XBOX. It follows no redirect: a 307 or 308 would send a body with its tokens again, to any host and also
 * without HTTPS. None of these services redirects.
 */
internal val xboxClient: OkHttpClient by lazy { accountHttp.newBuilder().followRedirects(false).followSslRedirects(false).build() }

/** [XboxHttp] over [xboxClient]. An interrupt of the caller ends the call at once: it closes the connection, where a blocked read would go on waiting. */
internal class OkXboxHttp(private val client: OkHttpClient = xboxClient) : XboxHttp {
    override fun send(request: XboxRequest): HttpsAnswer {
        // The type goes on the raw bytes: a text body would get "; charset=utf-8" added
        val body = request.body?.toByteArray(Charsets.UTF_8)?.toRequestBody(request.contentType.toMediaType())
        val call = Request.Builder().url(request.url).method(request.method, body).apply { request.headers.forEach { (k, v) -> header(k, v) } }.build()
        val limited = if (request.limitMs == client.callTimeoutMillis.toLong()) client
            else client.newBuilder().callTimeout(request.limitMs, TimeUnit.MILLISECONDS).readTimeout(request.limitMs, TimeUnit.MILLISECONDS).build()
        return limited.newCall(call).answer { HttpsAnswer(it.code, it.body.string()) }
    }
}

/** Runs this call and [read]s its answer. Blocking; an interrupt ends it at once. [IOException] without an answer, or what [read] throws. */
internal fun <T> Call.answer(read: (Response) -> T): T {
    val answer = CompletableFuture<T>()
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            try { answer.complete(response.use(read)) } catch (e: Exception) { answer.completeExceptionally(e) }
        }
        override fun onFailure(call: Call, e: IOException) { answer.completeExceptionally(e) }
    })
    try {
        return answer.get()
    } catch (_: InterruptedException) {
        cancel()
        Thread.currentThread().interrupt()
        throw InterruptedIOException("interrupted")
    } catch (e: ExecutionException) {
        throw e.cause as? IOException ?: IOException(e)
    }
}

/**
 * Sends [request] and logs its step and status. No answer and 5xx are failures here ([XboxFailure.NO_NETWORK], [XboxFailure.SERVICE_DOWN]);
 * what any other status means is the caller's.
 */
internal fun XboxHttp.call(request: XboxRequest, log: XboxLog): HttpsAnswer {
    val answer = try {
        send(request)
    } catch (e: IOException) {
        // An interrupted call keeps the thread's flag set; a timed-out one does not
        if (Thread.currentThread().isInterrupted) throw XboxException(XboxFailure.CANCELLED, request.step)
        log.line("${request.step}: no answer (${e.javaClass.simpleName})")
        throw XboxException(XboxFailure.NO_NETWORK, request.step)
    }
    if (answer.code >= 500) {
        val code = errorCode(answer.body)
        log.line("${request.step}: HTTP ${answer.code}${code?.let { " $it" }.orEmpty()}")
        throw XboxException(XboxFailure.SERVICE_DOWN, request.step, answer.code, code)
    }
    return answer
}

/** The error code in a refused answer: OAuth's `error`, Xbox Live's `XErr`, or the streaming service's `code`; null without one. */
internal fun errorCode(body: String): String? {
    val o = parseObject(body) ?: return null
    val nested = o.child("errorDetails") ?: o.child("error")
    return XboxLog.code(o.text("error") ?: o.text("XErr") ?: o.text("code") ?: o.text("errorCode") ?: nested?.text("code"))
}

/** The answer of [step] as a JSON object, or the failure its status says. */
internal fun HttpsAnswer.objectOrFail(step: String, log: XboxLog, refused: XboxFailure = XboxFailure.REFUSED): JsonObject {
    if (!ok) {
        val code = errorCode(body)
        log.line("$step: HTTP ${this.code}${code?.let { " $it" }.orEmpty()}")
        throw XboxException(refused, step, this.code, code)
    }
    log.line("$step: HTTP ${this.code}")
    return parseObject(body) ?: throw XboxException(XboxFailure.UNREADABLE, step, this.code)
}
