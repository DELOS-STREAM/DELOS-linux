package com.limelight.online

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/*
 * The HTTPS calls of the online accounts (PlayStation Network, Xbox). They carry tokens, so nothing here logs, and a caller logs at most
 * its own name of the step, the status and the service's error code: never an address, a header or a body.
 */

/** The client of the account calls: a call that takes longer than 15 s failed. */
val accountHttp: OkHttpClient by lazy { OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build() }

/** An answer read whole. */
class HttpsAnswer(val code: Int, val body: String) {
    val ok: Boolean get() = code in 200..299

    /** Without the body: it may hold tokens. */
    override fun toString() = "HTTP $code"
}

/** Runs [request] and reads its answer; throws IOException without one. Blocking. */
fun OkHttpClient.fetch(request: Request): HttpsAnswer = newCall(request).execute().use { HttpsAnswer(it.code, it.body.string()) }
