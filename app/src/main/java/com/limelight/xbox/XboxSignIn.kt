package com.limelight.xbox

import com.google.gson.JsonObject
import com.limelight.online.HttpsAnswer
import java.net.URLEncoder

/** A code the player enters on Microsoft's page [page]; [qr] is the address that already holds it. Never logged. */
internal class XboxDeviceCode(val deviceCode: String, val userCode: String, val page: String, val qr: String, val expiresAt: Long, val intervalMs: Long)

/** Microsoft's tokens. Credentials: never logged, only [refresh] is kept (sealed). [expiresAt] is on the [XboxClock]. */
internal class XboxAccessToken(val access: String, val refresh: String?, val expiresAt: Long)

/** What one poll of the token endpoint said (2.2, "Step 2, poll results"). */
internal sealed interface XboxPoll {
    data object Pending : XboxPoll
    data object SlowDown : XboxPoll
    class Done(val token: XboxAccessToken) : XboxPoll
    class Failed(val failure: XboxFailure, val status: Int, val code: String?) : XboxPoll
}

/** The device-code sign-in (2.2, steps 1 and 2): the player approves on any device, DELOS never sees the password. Blocking. */
internal class XboxSignIn(private val http: XboxHttp, private val clock: XboxClock, private val log: XboxLog) {
    /** Asks for a new code. */
    fun start(): XboxDeviceCode {
        val step = "sign-in code"
        val asked = clock.now()
        val answer = http.call(XboxRequest.form(step, XboxConstants.DEVICE_CODE_URL, "client_id" to XboxConstants.CLIENT_ID, "scope" to XboxConstants.SCOPE), log)
        val code = readDeviceCode(answer.objectOrFail(step, log), asked) ?: throw XboxException(XboxFailure.UNREADABLE, step, answer.code)
        log.hide(code.deviceCode, code.userCode, code.userCode.filter(Char::isLetterOrDigit), code.qr)
        return code
    }

    /** Waits until the player approved [code]; fails when he refused, or the code expired. A missed poll (no network for a while) is no failure. */
    fun await(code: XboxDeviceCode): XboxAccessToken {
        var interval = code.intervalMs
        while (true) {
            clock.sleep(interval)
            val asked = clock.now()
            if (asked >= code.expiresAt) throw XboxException(XboxFailure.CODE_EXPIRED, STEP)
            val answer = try {
                http.call(XboxRequest.form(STEP, XboxConstants.TOKEN_URL, "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    "client_id" to XboxConstants.CLIENT_ID, "device_code" to code.deviceCode), log)
            } catch (e: XboxException) {
                if (e.failure == XboxFailure.NO_NETWORK || e.failure == XboxFailure.SERVICE_DOWN) continue
                throw e
            }
            when (val poll = readPoll(answer, asked)) {
                XboxPoll.Pending -> {}
                XboxPoll.SlowDown -> interval += 5_000
                is XboxPoll.Done -> {
                    log.hide(poll.token.access, poll.token.refresh)
                    log.line("$STEP: approved")
                    return poll.token
                }
                is XboxPoll.Failed -> {
                    log.line("$STEP: HTTP ${poll.status} ${poll.code ?: "unknown error"}")
                    throw XboxException(poll.failure, STEP, poll.status, poll.code)
                }
            }
        }
    }

    companion object {
        private const val STEP = "sign-in"

        fun readDeviceCode(o: JsonObject, askedAt: Long): XboxDeviceCode? {
            val user = o.text("user_code") ?: return null
            val page = o.text("verification_uri") ?: return null
            val qr = o.text("verification_uri_complete")
                ?: "$page?otc=${URLEncoder.encode(user.filterNot { it == '-' || it.isWhitespace() }, "UTF-8")}"
            return XboxDeviceCode(o.text("device_code") ?: return null, user, page, qr,
                askedAt + (o.long("expires_in") ?: 900) * 1000, (o.long("interval") ?: 5).coerceAtLeast(1) * 1000)
        }

        /** Reads a token answer; [askedAt] is when it was asked for. Null when it holds no access token. */
        fun readToken(body: String, askedAt: Long): XboxAccessToken? {
            val o = parseObject(body) ?: return null
            return XboxAccessToken(o.text("access_token") ?: return null, o.text("refresh_token"), askedAt + (o.long("expires_in") ?: 3600) * 1000)
        }

        fun readPoll(answer: HttpsAnswer, askedAt: Long): XboxPoll {
            if (answer.ok) return readToken(answer.body, askedAt)?.let { XboxPoll.Done(it) } ?: XboxPoll.Failed(XboxFailure.UNREADABLE, answer.code, null)
            return when (val code = errorCode(answer.body)) {
                "authorization_pending" -> XboxPoll.Pending
                "slow_down" -> XboxPoll.SlowDown
                "expired_token", "bad_verification_code" -> XboxPoll.Failed(XboxFailure.CODE_EXPIRED, answer.code, code)
                "authorization_declined" -> XboxPoll.Failed(XboxFailure.DECLINED, answer.code, code)
                else -> XboxPoll.Failed(XboxFailure.REFUSED, answer.code, code)
            }
        }
    }
}
