package com.limelight.xbox

import com.limelight.online.HttpsAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The device-code sign-in and the token chain: every poll result, renewal, and which failures end the sign-in. */
class XboxSignInTest {
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val log = XboxLog { }
    private val signIn = XboxSignIn(service, clock, log)

    private fun fails(failure: XboxFailure, block: () -> Unit): XboxException =
        assertThrows(XboxException::class.java) { block() }.also { assertEquals(failure, it.failure) }

    @Test fun everyPollResultMeansWhatTheSpecificationSays() {
        data class Row(val status: Int, val error: String, val failure: XboxFailure?)
        for (row in listOf(
            Row(400, "authorization_pending", null), Row(400, "slow_down", null), Row(400, "expired_token", XboxFailure.CODE_EXPIRED),
            Row(400, "bad_verification_code", XboxFailure.CODE_EXPIRED), Row(400, "authorization_declined", XboxFailure.DECLINED),
            Row(400, "invalid_client", XboxFailure.REFUSED), Row(403, "anything_else", XboxFailure.REFUSED),
        )) {
            val poll = XboxSignIn.readPoll(FakeService.error(row.status, row.error), 0)
            assertEquals(row.error, row.failure, (poll as? XboxPoll.Failed)?.failure)
            if (poll is XboxPoll.Failed) { assertEquals(row.error, poll.code); assertEquals(row.status, poll.status) }
        }
        assertEquals(XboxPoll.SlowDown, XboxSignIn.readPoll(FakeService.error(400, "slow_down"), 0))
        val done = XboxSignIn.readPoll(FakeService.tokens("r"), 5_000) as XboxPoll.Done
        assertEquals(5_000 + 3_600_000L, done.token.expiresAt)
        assertEquals("r", done.token.refresh)
        // An answer that is no token answer is no sign-in
        assertEquals(XboxFailure.UNREADABLE, (XboxSignIn.readPoll(HttpsAnswer(200, "<html>"), 0) as XboxPoll.Failed).failure)
    }

    @Test fun slowDownAddsFiveSecondsAndAMissedPollIsNoFailure() {
        service.override = { r, before ->
            if (r.step != "sign-in") null else when (before) {
                0 -> FakeService.error(400, "slow_down")
                1 -> throw IOException("no network")
                2 -> HttpsAnswer(503, "")
                else -> FakeService.tokens(Secrets.REFRESH)
            }
        }
        assertEquals(Secrets.REFRESH, signIn.await(signIn.start()).refresh)
        assertEquals(listOf(5_000L, 10_000L, 10_000L, 10_000L), clock.sleeps)
    }

    @Test fun aCodeNobodyUsesExpiresByOurOwnClockToo() {
        service.override = { r, _ -> if (r.step == "sign-in") FakeService.error(400, "authorization_pending") else null }
        fails(XboxFailure.CODE_EXPIRED) { signIn.await(signIn.start()) }
    }

    @Test fun theQrCodeHoldsTheCodeWhenMicrosoftGivesNoCompleteAddress() {
        assertEquals("https://microsoft.example/link?otc=ABCD1234", signIn.start().qr)
        val complete = XboxSignIn.readDeviceCode(json("device_code" to "d", "user_code" to "u", "verification_uri" to "https://a", "verification_uri_complete" to "https://a?u"), 0)!!
        assertEquals("https://a?u", complete.qr)
        assertNull(XboxSignIn.readDeviceCode(json("user_code" to "u"), 0))
    }

    @Test fun theChainIsReusedWhileFreshAndRenewedNearItsEnd() {
        val store = FakeStore(refreshToken = Secrets.REFRESH)
        val tokens = XboxTokens(service, clock, store, log)
        assertEquals(Secrets.GS_TOKEN, tokens.streaming().token)
        assertEquals("a new refresh token replaces the kept one at once", Secrets.REFRESH_2, store.refreshToken)
        tokens.streaming()
        assertEquals(1, service.count("streaming login"))
        // Under a minute left of the four hours: the login again, with a renewed access token
        clock.sleep(14_400_000L - 59_000)
        tokens.streaming()
        assertEquals(2, service.count("streaming login"))
        assertEquals(2, service.count("token renewal"))
    }

    @Test fun aRefusedAccessTokenIsRenewedOnce() {
        val tokens = XboxTokens(service, clock, FakeStore(Secrets.REFRESH), log)
        service.override = { r, before -> if (r.step == "user token" && before == 0) HttpsAnswer(401, "") else null }
        tokens.streaming()
        assertEquals(2, service.count("token renewal"))
        // Refused again: reported, not repeated forever
        service.override = { r, _ -> if (r.step == "user token") HttpsAnswer(401, "") else null }
        assertEquals(401, fails(XboxFailure.REFUSED) { tokens.streaming(anyway = true) }.status)
    }

    @Test fun onlyInvalidGrantEndsTheSignIn() {
        data class Row(val answer: () -> HttpsAnswer, val failure: XboxFailure, val kept: Boolean)
        for (row in listOf(
            Row({ FakeService.error(400, "invalid_grant") }, XboxFailure.SIGNED_OUT, false),
            Row({ FakeService.error(400, "temporarily_unavailable") }, XboxFailure.REFUSED, true),
            Row({ HttpsAnswer(500, "") }, XboxFailure.SERVICE_DOWN, true),
            Row({ throw IOException("offline") }, XboxFailure.NO_NETWORK, true),
        )) {
            val store = FakeStore(Secrets.REFRESH)
            val tokens = XboxTokens(service, clock, store, log)
            service.override = { r, _ -> if (r.step == "token renewal") row.answer() else null }
            fails(row.failure) { tokens.streaming() }
            assertEquals(row.failure.name, row.kept, store.refreshToken != null)
            assertEquals(row.failure.name, row.kept, tokens.signedIn)
        }
    }

    @Test fun anAccountRefusalCarriesItsCode() {
        val tokens = XboxTokens(service, clock, FakeStore(Secrets.REFRESH), log)
        service.override = { r, _ -> if (r.step == "streaming token") HttpsAnswer(401, """{"XErr":2148916233,"Message":"for ${Secrets.GAMERTAG}"}""") else null }
        val e = fails(XboxFailure.REFUSED) { tokens.streaming() }
        assertEquals("2148916233", e.code)
        assertEquals("streaming token", e.step)
    }

    @Test fun theTransferTokenNeverReplacesTheSignInUnlessItBringsANewOne() {
        val store = FakeStore(Secrets.REFRESH)
        val tokens = XboxTokens(service, clock, store, log)
        assertEquals(Secrets.TRANSFER, tokens.transferToken())
        assertEquals(Secrets.REFRESH, store.refreshToken)
        service.override = { r, _ -> if (r.step == "transfer token") FakeService.tokens("rotated") else null }
        tokens.transferToken()
        assertEquals("rotated", store.refreshToken)
        service.override = { r, _ -> if (r.step == "transfer token") FakeService.error(400, "invalid_grant") else null }
        fails(XboxFailure.REFUSED) { tokens.transferToken() }
        assertTrue(tokens.signedIn)
    }

    @Test fun theStreamingTokenGoesOnlyToTheServicesHosts() {
        for ((address, ours) in listOf("https://a.b.xboxlive.com" to true, "http://a.xboxlive.com" to false, "https://xboxlive.com.evil.example" to false,
            "https://evilxboxlive.com" to false, "https://x.xboxlive.com@evil.example" to false, "nonsense" to false)) {
            assertEquals(address, ours, XboxTokens.isServiceHost(address))
        }
    }

    @Test fun theConsoleListTriesOtherRegionsThenTheDeviceList() {
        val tokens = XboxTokens(service, clock, FakeStore(Secrets.REFRESH), log)
        val empty = FakeService.ok(json("results" to emptyList<String>()))
        service.override = { r, before -> if (r.step == "console list" && before == 0) empty else null }
        val api = XboxApi(service, tokens, XboxIdentity.WINDOWS, log)
        assertEquals(Secrets.CONSOLE_ID, api.consoles().single().id)
        assertEquals("https://second.xboxlive.com", api.base)
        service.override = { r, _ -> when (r.step) {
            "console list" -> empty
            "device list" -> FakeService.ok(json("result" to listOf(json("id" to "x1", "name" to "Box", "powerState" to "ConnectedStandby"))))
            else -> null
        } }
        val asleep = api.consoles().single()
        assertEquals("Box ConnectedStandby unknown", "${asleep.name} ${asleep.power} ${asleep.type}")
        assertEquals("https://first.xboxlive.com", api.base)
    }
}
