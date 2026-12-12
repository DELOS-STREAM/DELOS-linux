package com.limelight.ps.remote

import com.google.gson.JsonParser
import com.limelight.ps.PsAccountId
import com.limelight.ps.PsException
import com.limelight.ps.PsOAuth
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * The PSN tokens of internet play (9.2), bound to the client [duid] they were signed in with, for the PSN user [account]. Credentials:
 * never logged, sealed at rest (PsnTokenStore).
 */
data class PsnTokens(val access: String, val refresh: String, val expiresAtMs: Long, val duid: String, val account: String = "") {
    /** Whether the access token is still good for [marginMs] from [nowMs]. */
    fun fresh(nowMs: Long = System.currentTimeMillis(), marginMs: Long = REFRESH_MARGIN_MS) = nowMs + marginMs < expiresAtMs

    companion object {
        /** A connection refreshes a token that would expire within this time. */
        const val REFRESH_MARGIN_MS = 5 * 60_000L
    }
}

/** Sign-in with a duid and token refresh (9.2). Blocking network calls. */
object PsnAuth {
    private const val DUID_PREFIX = "0000000700410080"
    private val rng = SecureRandom()
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

    /** A client duid: the fixed prefix, then 16 random bytes as 32 lower-case hex digits (48 characters). */
    fun newDuid(random: ByteArray = ByteArray(16).also { rng.nextBytes(it) }): String =
        DUID_PREFIX + random.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    /** Reads a token answer; [previousRefresh] stays when the answer has no new refresh token. */
    fun parse(body: String, duid: String, requestedAtMs: Long, previousRefresh: String? = null): PsnTokens {
        val o = runCatching { JsonParser.parseString(body).asJsonObject }.getOrNull() ?: throw PsException("PSN token: unreadable answer")
        val access = o.get("access_token")?.asString ?: throw PsException("PSN token: no access token")
        val refresh = o.get("refresh_token")?.asString ?: previousRefresh ?: throw PsException("PSN token: no refresh token")
        val expires = runCatching { o.get("expires_in").asLong }.getOrDefault(3600L)
        return PsnTokens(access, refresh, requestedAtMs + expires * 1000L, duid)
    }

    /** The token endpoint's answer to [form], and when it was asked; [PsnSignInNeeded] when PSN refuses it. */
    private fun token(form: FormBody, http: OkHttpClient = client, base: String = PsOAuth.BASE): Pair<String, Long> {
        val at = System.currentTimeMillis()
        http.newCall(Request.Builder().url("$base/token").header("Authorization", PsOAuth.basic).post(form).build()).execute().use { r ->
            val body = r.body.string()
            if (r.code == 400 || r.code == 401) throw PsnSignInNeeded("PSN token: HTTP ${r.code}")
            if (!r.isSuccessful) throw PsException("PSN token: HTTP ${r.code}", httpStatus = r.code)
            return body to at
        }
    }

    /**
     * The sign-in's code (from an authorize URL made with [duid]) → the tokens of internet play and the 8-byte account id. The tokens
     * are null when PSN's answer cannot keep a sign-in (no refresh token): the account id, which pairing needs, still comes back.
     */
    fun exchange(code: String, duid: String, http: OkHttpClient = client, base: String = PsOAuth.BASE): Pair<PsnTokens?, ByteArray> {
        val (body, at) = token(FormBody.Builder().add("grant_type", "authorization_code").add("code", code).add("scope", PsOAuth.SCOPE)
            .add("redirect_uri", PsOAuth.REDIRECT).build(), http, base)
        val access = runCatching { JsonParser.parseString(body).asJsonObject.get("access_token")?.asString }.getOrNull()
            ?: throw PsException("PSN token: no access token")
        val userId = http.newCall(Request.Builder().url("$base/token/$access").header("Authorization", PsOAuth.basic).build()).execute().use { r ->
            val answer = r.body.string()
            if (!r.isSuccessful) throw PsException("PSN user: HTTP ${r.code}")
            JsonParser.parseString(answer).asJsonObject.get("user_id")?.asString ?: throw PsException("PSN user: no user id")
        }
        val tokens = runCatching { parse(body, duid, at).copy(account = userId) }.getOrNull()
        return tokens to PsAccountId.fromUserId(userId)
    }

    /** New tokens from [tokens]' refresh token, for the same account; [PsnSignInNeeded] when PSN refuses it. */
    fun refresh(tokens: PsnTokens): PsnTokens {
        val (body, at) = token(FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", tokens.refresh)
            .add("scope", PsOAuth.SCOPE).add("redirect_uri", PsOAuth.REDIRECT).build())
        return parse(body, tokens.duid, at, tokens.refresh).copy(account = tokens.account)
    }
}
