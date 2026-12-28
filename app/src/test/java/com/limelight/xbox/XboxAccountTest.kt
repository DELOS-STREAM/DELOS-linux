package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.online.HttpsAnswer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Signing in, the consoles and signing out as the interface sees them, against the scripted service. */
@RunWith(RobolectricTestRunner::class)
class XboxAccountTest {
    private val clock = FakeClock()
    private val service = FakeService(clock)
    private val store = FakeStore()
    private val kept = XboxConsoleStore(ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("xbox", Context.MODE_PRIVATE).also { it.edit().clear().commit() })
    private val lines = ArrayList<String>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** Calls run where they are made, so each function of the account has finished when it returns. */
    private fun account(io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined, http: XboxHttp = service) =
        XboxAccount(scope, http, clock, store, kept, XboxLog { lines += it }, io)

    @After fun nothingSecretWasLogged() {
        scope.cancel()
        for (secret in Secrets.all) assertFalse(secret, lines.any { it.contains(secret, ignoreCase = true) })
    }

    private fun status(account: XboxAccount) = account.state.value

    @Test fun aSignInGoesFromTheCodeToTheConsoles() {
        val account = account()
        account.open()
        assertEquals(false, status(account).signedIn)
        val shown = ArrayList<XboxSignInState>()
        service.override = { r, _ -> if (r.step == "sign-in") shown += status(account).signIn; null }
        account.signIn()
        val waiting = shown.first() as XboxSignInState.Waiting
        assertEquals(Secrets.USER_CODE, waiting.code.userCode)
        assertEquals(XboxSignInState.Idle, status(account).signIn)
        assertEquals(true, status(account).signedIn)
        assertFalse(status(account).loading)
        assertEquals(listOf(Secrets.CONSOLE_ID), status(account).listed?.map { it.id })
        assertEquals(Secrets.REFRESH, store.refreshToken)
        assertTrue("nothing is chosen for the player", kept.consoles.value.isEmpty())
        assertEquals(Secrets.GAMERTAG, status(account).gamertag)
        account.signOut()
        assertNull("the name goes with the sign-in", status(account).gamertag)
    }

    @Test fun theTimeLeftCountsDownToZero() {
        val waiting = XboxSignInState.Waiting(XboxDeviceCode("d", "u", "p", "q", expiresAt = 900_000, intervalMs = 5_000))
        assertEquals(listOf(900, 900, 899, 1, 0, 0), listOf(0L, 1L, 1_000L, 899_999L, 900_000L, 950_000L).map(waiting::secondsLeft))
    }

    @Test fun howASignInEndsWithoutOne() {
        data class Row(val step: String, val answer: () -> HttpsAnswer, val end: XboxSignInState)
        for (row in listOf(
            Row("sign-in", { FakeService.error(400, "expired_token") }, XboxSignInState.Expired),
            Row("sign-in", { FakeService.error(400, "authorization_pending") }, XboxSignInState.Expired),
            Row("sign-in", { FakeService.error(400, "authorization_declined") }, XboxSignInState.Refused("authorization_declined")),
            Row("sign-in code", { throw IOException("offline") }, XboxSignInState.Failed(XboxFailure.NO_NETWORK)),
            Row("sign-in code", { HttpsAnswer(503, "") }, XboxSignInState.Failed(XboxFailure.SERVICE_DOWN)),
            // Approved, but the account has no XBOX profile
            Row("streaming token", { HttpsAnswer(401, """{"XErr":2148916233}""") }, XboxSignInState.Refused("2148916233")),
        )) {
            service.override = { r, _ -> if (r.step == row.step) row.answer() else null }
            val account = account()
            account.signIn()
            assertEquals(row.end, status(account).signIn)
            assertTrue("${row.end}", status(account).signedIn != true)
            assertNull("${row.end}", store.refreshToken)
            // And from there a new code works
            service.override = { _, _ -> null }
            account.signIn()
            assertEquals(true, status(account).signedIn)
            store.refreshToken = null
        }
    }

    @Test fun aFailedListKeepsTheSignInAndTheLastConsoles() {
        store.refreshToken = Secrets.REFRESH
        val account = account()
        account.open()
        assertEquals(1, status(account).listed?.size)
        service.override = { r, _ -> if (r.step == "console list") throw IOException("offline") else null }
        account.refresh()
        assertEquals(XboxFailure.NO_NETWORK, status(account).failure)
        assertEquals(1, status(account).listed?.size)
        assertEquals(true, status(account).signedIn)
        service.override = { _, _ -> null }
        account.refresh()
        assertNull(status(account).failure)
    }

    @Test fun aSignInMicrosoftNoLongerAcceptsEnds() {
        store.refreshToken = Secrets.REFRESH
        service.override = { r, _ -> if (r.step == "token renewal") FakeService.error(400, "invalid_grant") else null }
        val account = account()
        account.open()
        assertEquals(false, status(account).signedIn)
        assertEquals(XboxFailure.SIGNED_OUT, status(account).failure)
        assertNull(store.refreshToken)
        service.requests.clear()
        account.refresh()
        assertTrue("signed out there is nothing to ask for", service.requests.isEmpty())
    }

    @Test fun aStartThatDidNotReachTheConsoleShowsUntilTheNextList() {
        store.refreshToken = Secrets.REFRESH
        val account = account()
        account.open()
        account.startFailed("a", XboxFailure.TIMED_OUT)
        assertTrue(status(account).unreachable.isEmpty())
        account.startFailed("a", XboxFailure.CONSOLE_OFFLINE)
        account.startFailed("b", XboxFailure.REMOTE_FEATURES_OFF)
        assertEquals(setOf("a", "b"), status(account).unreachable)
        account.refresh()
        assertTrue(status(account).unreachable.isEmpty())
    }

    @Test fun signingOutForgetsEverythingAndCanBeUndone() {
        store.refreshToken = Secrets.REFRESH
        val account = account()
        account.open()
        kept.add(status(account).listed!!.single())
        val held = store.refreshToken
        val undo = account.signOut()
        assertEquals(XboxAccountState(signedIn = false), status(account))
        assertNull(store.refreshToken)
        assertTrue(kept.consoles.value.isEmpty())
        undo()
        assertEquals(true, status(account).signedIn)
        assertEquals(1, status(account).listed?.size)
        assertEquals(1, kept.consoles.value.size)
        assertTrue(held != null && store.refreshToken != null)
    }

    @Test fun undoDoesNotReplaceANewSignIn() {
        store.refreshToken = "first"
        val account = account()
        account.open()
        val undo = account.signOut()
        account.signIn()
        val now = store.refreshToken
        undo()
        assertEquals(now, store.refreshToken)
        assertEquals(Secrets.REFRESH, now)
    }

    /** With real threads: a wait for the player is ended by leaving, and a sign-out by nothing. */
    @Test fun leavingEndsTheWaitAndASignOutAlwaysFinishes() {
        val pool = Executors.newFixedThreadPool(4)
        try {
            val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
            val waiting = CountDownLatch(1)
            val stopped = CountDownLatch(1)
            val blocking = XboxHttp { request ->
                if (request.step == "sign-in") {
                    waiting.countDown()
                    try { Thread.sleep(10_000) } catch (e: InterruptedException) { stopped.countDown(); Thread.currentThread().interrupt(); throw IOException(e) }
                }
                service.send(request)
            }
            store.refreshToken = Secrets.REFRESH
            val own = CoroutineScope(main)
            val account = XboxAccount(own, blocking, clock, store, kept, XboxLog { synchronized(lines) { lines += it } }, pool.asCoroutineDispatcher())
            account.signIn()
            assertTrue(waiting.await(5, TimeUnit.SECONDS))
            account.cancelSignIn()
            assertTrue("the wait goes on", stopped.await(5, TimeUnit.SECONDS))
            assertEquals(XboxSignInState.Idle, status(account).signIn)
            // Work that begins right after a sign-out waits for it
            account.signOut()
            account.signIn()
            account.cancelSignIn()
            val until = System.nanoTime() + 5_000_000_000
            while (store.refreshToken != null && System.nanoTime() < until) Thread.sleep(5)
            assertNull(store.refreshToken)
            own.cancel()
            main.close()
        } finally {
            pool.shutdownNow()
        }
    }
}
