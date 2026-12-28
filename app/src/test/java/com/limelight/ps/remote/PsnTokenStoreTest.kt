package com.limelight.ps.remote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.online.TokenSeal
import com.limelight.ps.PsAccountId
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsTarget
import com.limelight.shell.ps.PsConsole
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Internet play's sign-in: opt-in, sealed at rest, used while fresh, refreshed near its end, kept while internet play is off and reused
 * when it is turned on again, forgotten when PSN refuses it, on sign-out or with the last console; another account's console matches go.
 */
@RunWith(RobolectricTestRunner::class)
class PsnTokenStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store get() = PsnTokenStore.get(context)
    private val prefs get() = context.getSharedPreferences("ps_psn", Context.MODE_PRIVATE)
    private val now = System.currentTimeMillis()

    /** A reversible stand-in for the Keystore (Robolectric has none): not plain text, and it can be made to fail. */
    private class FakeSeal : TokenSeal {
        var broken = false
        override fun seal(plain: ByteArray): ByteArray { if (broken) throw IllegalStateException("no key"); return plain.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() }
        override fun open(sealed: ByteArray): ByteArray { if (broken) throw IllegalStateException("no key"); return sealed.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() }
    }
    private val seal = FakeSeal()

    // The store is a process singleton: its own preferences are cleared too, whichever test application made it
    @Before fun clean() { PsnTokenStore.seal = seal; prefs.edit().clear().commit(); store.signOut() }
    @After fun restore() { PsnTokenStore.seal = null }

    private fun tokens(access: String, expiresAtMs: Long, account: String = "111") = PsnTokens(access, "refresh-1", expiresAtMs, "duid-1", account)

    @Test fun pairingSignInKeepsNothingAndInternetSignInKeepsTheTokensItGot() {
        val account = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
        // Pairing alone: the account id, no PSN call for tokens, nothing kept
        assertEquals(PsAccountId.toBase64(account) to false, store.signIn("code", null, accountId = { account }, exchange = { _, _ -> fail("exchanged"); null to account }))
        assertFalse(store.signedInFlow.value)
        // PSN answered without a refresh token: the console still pairs, internet play stays off
        assertEquals(PsAccountId.toBase64(account) to false, store.signIn("code", "duid-1", exchange = { _, _ -> null to account }))
        assertFalse(store.signedInFlow.value)
        // Internet play asked for and given: the tokens are kept
        val t = tokens("access-1", now + 3_600_000L)
        assertEquals(PsAccountId.toBase64(account) to true, store.signIn("code", "duid-1", exchange = { code, duid -> assertEquals("duid-1", duid); t to account }))
        assertEquals(t, store.tokens)
        assertTrue(store.onFlow.value)
    }

    @Test fun pairingWithAnotherAccountSignsTheOldOneOutAndTheSameAccountKeepsIt() {
        store.tokens = tokens("access-1", now + 3_600_000L, account = "111")
        store.setConsoleDuid("aabbccddeeff", "duid-console")
        store.turnOff()
        // Pairing again with the kept sign-in's account (internet play off) keeps it for turning internet play on
        store.signIn("code", null, accountId = { PsAccountId.fromUserId("111") })
        assertTrue(store.signedInFlow.value)
        assertEquals("duid-console", store.consoleDuid("aabbccddeeff"))
        // Another account: the old account's sign-in and console matches go, so internet play cannot come back on with them
        store.signIn("code", null, accountId = { PsAccountId.fromUserId("222") })
        assertFalse(store.signedInFlow.value)
        assertNull(store.tokens)
        assertNull(store.consoleDuid("aabbccddeeff"))
        assertFalse(store.turnOn { fail("refreshed the old account's sign-in"); it })
    }

    @Test fun anotherAccountWhoseTokensCannotBeKeptAlsoSignsTheOldOneOut() {
        store.tokens = tokens("access-1", now + 3_600_000L, account = "111")
        // Internet play asked for, but PSN gave no refresh token for the new account: the console still pairs with it
        assertEquals(PsAccountId.toBase64(PsAccountId.fromUserId("222")) to false,
            store.signIn("code", "duid-2", exchange = { _, _ -> null to PsAccountId.fromUserId("222") }))
        assertFalse(store.signedInFlow.value)
        assertFalse(store.onFlow.value)
    }

    @Test fun turningInternetPlayOffKeepsTheSignInAndTurningItOnAgainNeedsNoSignIn() {
        val t = tokens("access-1", now + 3_600_000L)
        store.tokens = t
        store.setConsoleDuid("aabbccddeeff", "duid-console")
        store.turnOff()
        assertFalse(store.onFlow.value)
        assertTrue(store.signedInFlow.value)
        assertEquals(t, store.tokens)
        assertEquals("duid-console", store.consoleDuid("aabbccddeeff"))
        // A fresh sign-in is used as it is: on again without asking PSN
        assertTrue(store.turnOn { fail("refreshed fresh tokens"); it })
        assertTrue(store.onFlow.value)
        assertEquals(t, store.tokens)
    }

    @Test fun turningOnRefreshesAnOldSignInSilently() {
        store.tokens = tokens("access-1", now - 1_000L)
        store.turnOff()
        val renewed = tokens("access-2", now + 3_600_000L)
        assertTrue(store.turnOn { renewed })
        assertTrue(store.onFlow.value)
        assertEquals(renewed, store.tokens)
    }

    @Test fun turningOnAfterPsnRefusedTheSignInAsksForANewOne() {
        store.tokens = tokens("access-1", now - 1_000L)
        store.turnOff()
        assertFalse(store.turnOn { throw PsnSignInNeeded("PSN token: HTTP 400") })
        assertFalse(store.onFlow.value)
        assertFalse(store.signedInFlow.value)
        assertNull(store.tokens)
        // Without any sign-in there is nothing to turn on
        assertFalse(store.turnOn { fail("refreshed without tokens"); it })
    }

    @Test fun turningOnWithoutANetworkKeepsTheSignInForTheNextStart() {
        val old = tokens("access-1", now - 1_000L)
        store.tokens = old
        store.turnOff()
        assertTrue(store.turnOn { throw IOException("no network") })
        assertTrue(store.onFlow.value)
        assertEquals(old, store.tokens)
    }

    @Test fun withoutASignInThereAreNoTokensAndNoRefresh() {
        assertFalse(store.signedInFlow.value)
        assertNull(store.validTokens { fail("refreshed without tokens"); it })
    }

    @Test fun freshTokensAreUsedAsTheyAreAndSignInTurnsInternetPlayOn() {
        val t = tokens("access-1", now + 3_600_000L)
        store.tokens = t
        assertTrue(store.signedInFlow.value)
        assertTrue(store.onFlow.value)
        assertEquals(t, store.validTokens { fail("refreshed fresh tokens"); it })
    }

    @Test fun theTokensAreNeverKeptAsPlainText() {
        store.tokens = tokens("access-secret", now + 3_600_000L)
        val stored = prefs.all.values.joinToString(" ")
        assertFalse(stored.contains("access-secret"))
        assertFalse(stored.contains("refresh-1"))
        assertEquals("access-secret", store.tokens?.access)
    }

    @Test fun aKeyThatCannotBeUsedMeansSignedOutNeverPlainText() {
        seal.broken = true
        store.tokens = tokens("access-1", now + 3_600_000L)
        assertNull(store.tokens)
        assertFalse(store.signedInFlow.value)
        assertFalse(prefs.all.values.joinToString(" ").contains("access-1"))
        // A record sealed before the key was lost is forgotten when it cannot be opened
        seal.broken = false
        store.tokens = tokens("access-2", now + 3_600_000L)
        seal.broken = true
        assertNull(store.tokens)
        assertFalse(store.signedInFlow.value)
    }

    @Test fun tokensNearTheirEndAreRefreshedAndKept() {
        store.tokens = tokens("access-1", now + PsnTokens.REFRESH_MARGIN_MS - 1_000L)
        val renewed = tokens("access-2", now + 3_600_000L)
        var seen: PsnTokens? = null
        assertEquals(renewed, store.validTokens { seen = it; renewed })
        assertEquals("refresh-1", seen?.refresh)
        // The next connection uses the stored new token without refreshing again
        assertEquals(renewed, store.validTokens { fail("refreshed again"); it })
    }

    @Test fun aRefusalForgetsTheTokensButNoNetworkKeepsThem() {
        val old = tokens("access-1", now - 1_000L)
        store.tokens = old
        try { store.validTokens { throw IOException("no network") }; fail() } catch (_: IOException) {}
        assertEquals(old, store.tokens)
        try { store.validTokens { throw PsnSignInNeeded("PSN token: HTTP 400") }; fail() } catch (_: PsnSignInNeeded) {}
        assertNull(store.tokens)
        assertFalse(store.signedInFlow.value)
        assertNull(store.validTokens { fail("refreshed after a refusal"); it })
    }

    @Test fun anotherAccountForgetsTheConsoleMatchesTheSameAccountKeepsThem() {
        store.tokens = tokens("access-1", now + 3_600_000L, account = "111")
        store.setConsoleDuid("aabbccddeeff", "duid-console")
        store.tokens = tokens("access-2", now + 3_600_000L, account = "111")
        assertEquals("duid-console", store.consoleDuid("aabbccddeeff"))
        store.tokens = tokens("access-3", now + 3_600_000L, account = "222")
        assertNull(store.consoleDuid("aabbccddeeff"))
    }

    @Test fun signingOutForgetsEverything() {
        store.tokens = tokens("access-1", now + 3_600_000L)
        store.setConsoleDuid("aabbccddeeff", "duid-console")
        store.pendingSession = "session-1"
        store.turnOff()
        store.signOut()
        assertNull(store.tokens)
        assertFalse(store.signedInFlow.value)
        assertFalse(store.onFlow.value)
        assertNull(store.consoleDuid("aabbccddeeff"))
        assertNull(store.pendingSession)
        assertTrue(prefs.all.isEmpty())
    }

    @Test fun removingAConsoleForgetsItsMatchAndTheLastOneTheSignIn() {
        store.tokens = tokens("access-1", now + 3_600_000L)
        store.setConsoleDuid("aa", "duid-a")
        store.setConsoleDuid("bb", "duid-b")
        store.consoleRemoved("aa", anyLeft = true)
        assertNull(store.consoleDuid("aa"))
        assertEquals("duid-b", store.consoleDuid("bb"))
        assertTrue(store.signedInFlow.value)
        // Also while internet play is off: the last PlayStation takes the sign-in with it
        store.turnOff()
        store.consoleRemoved("bb", anyLeft = false)
        assertNull(store.tokens)
        assertFalse(store.signedInFlow.value)
        assertNull(store.consoleDuid("bb"))
    }

    @Test fun internetPlayIsAvailableOnlyForAPs5WhileItIsOn() {
        fun console(target: PsTarget) = PsConsole("aabbccddeeff", "Living room", "192.0.2.5",
            PsRegisteredConsole(target, "0123abcd".toByteArray(), ByteArray(16), ByteArray(6), null, null))
        assertFalse(PsRemotePlay.available(context, console(PsTarget.PS5_1)))
        store.tokens = tokens("access-1", now + 3_600_000L)
        assertTrue(PsRemotePlay.available(context, console(PsTarget.PS5_1)))
        // A PS4 keeps the LAN path
        assertFalse(PsRemotePlay.available(context, console(PsTarget.PS4_10)))
        // Off with the sign-in kept is off; on again it is available without a new sign-in
        PsRemotePlay.turnOff(context)
        assertFalse(PsRemotePlay.available(context, console(PsTarget.PS5_1)))
        assertTrue(PsRemotePlay.turnOn(context))
        assertTrue(PsRemotePlay.available(context, console(PsTarget.PS5_1)))
        PsRemotePlay.signOut(context)
        assertFalse(PsRemotePlay.available(context, console(PsTarget.PS5_1)))
        assertFalse(PsRemotePlay.signedIn(context).value)
    }

    @Test fun aRouteClosedBeforeItOpensReachesNoConsole() {
        store.tokens = tokens("access-1", now + 3_600_000L)
        val c = PsConsole("aabbccddeeff", "Living room", "192.0.2.5",
            PsRegisteredConsole(PsTarget.PS5_1, "0123abcd".toByteArray(), ByteArray(16), ByteArray(6), null, null))
        val steps = ArrayList<String>()
        val route = PsRemotePlay.route(context, c) { steps += it }
        // Back before the start went anywhere: it ends after the sign-in check, without asking PSN for the consoles
        route.close()
        try { route.open(); fail("opened a closed route") } catch (e: com.limelight.ps.PsException) { assertTrue(e.message!!.contains("closed")) }
        assertEquals(1, steps.size)
        assertNull(store.consoleDuid(c.id))
    }

    /** Sony's token endpoints, answered in place (no network): the token answer [tokenBody], then the user id. */
    private fun sony(tokenBody: String) = OkHttpClient.Builder().addInterceptor { chain ->
        val r = chain.request()
        val body = if (r.url.encodedPath.endsWith("/token")) tokenBody else "{\"user_id\":\"1234567890\"}"
        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body(body.toResponseBody("application/json".toMediaType())).build()
    }.build()

    @Test fun aSignInWithoutARefreshTokenStillPairs() {
        // Pairing needs only the account id: an answer that cannot keep a sign-in gives it, without tokens
        val (tokens, account) = PsnAuth.exchange("code", "duid-1", sony("{\"access_token\":\"A\",\"expires_in\":3600}"), "https://auth.example")
        assertNull(tokens)
        assertArrayEquals(PsAccountId.fromUserId("1234567890"), account)
    }

    @Test fun aFullSignInKeepsTokensForItsAccount() {
        val (tokens, account) = PsnAuth.exchange("code", "duid-1",
            sony("{\"access_token\":\"A\",\"refresh_token\":\"R\",\"expires_in\":3600}"), "https://auth.example")
        assertNotNull(tokens)
        assertEquals("R", tokens!!.refresh)
        assertEquals("1234567890", tokens.account)
        assertEquals("duid-1", tokens.duid)
        assertEquals(8, account.size)
    }

    /** Starts [validTokens] on its own thread with a refresh that waits for [release]; returns once PSN is "asked" (the refresh began). */
    private fun refreshInFlight(release: CountDownLatch, answer: PsnTokens, result: AtomicReference<Any?>): Thread {
        val asked = CountDownLatch(1)
        val worker = thread {
            result.set(runCatching { store.validTokens { asked.countDown(); release.await(5, TimeUnit.SECONDS); answer } }.fold({ it }, { it }))
        }
        assertTrue("the refresh began", asked.await(2, TimeUnit.SECONDS))
        return worker
    }

    /** Runs [action] on its own thread; whether it finished within [ms] (a held lock would keep it waiting). */
    private fun finishesWithin(ms: Long, action: () -> Unit): Boolean {
        val done = CountDownLatch(1)
        thread { action(); done.countDown() }
        return done.await(ms, TimeUnit.MILLISECONDS)
    }

    @Test fun signingOutDuringARefreshNeitherWaitsForPsnNorIsUndoneByItsAnswer() {
        store.tokens = tokens("access-old", now + 1_000L)
        val release = CountDownLatch(1)
        val result = AtomicReference<Any?>()
        val worker = refreshInFlight(release, tokens("access-new", now + 3_600_000L), result)
        try {
            // Sign out of PSN (the settings row, on the main thread) and the screens' reads do not wait for PSN's answer
            assertTrue("sign-out waited for the refresh", finishesWithin(1_000) { store.signOut() })
            assertTrue("a read waited for the refresh", finishesWithin(1_000) { store.tokens })
        } finally {
            release.countDown()
            worker.join(5_000)
        }
        assertNull("the late answer does not sign in again", result.get())
        assertNull(store.tokens)
        assertFalse(store.signedInFlow.value)
    }

    @Test fun aSignInDuringARefreshStandsOverItsAnswer() {
        store.tokens = tokens("access-old", now + 1_000L)
        val release = CountDownLatch(1)
        val result = AtomicReference<Any?>()
        val worker = refreshInFlight(release, tokens("access-refreshed", now + 3_600_000L), result)
        val signedIn = tokens("access-signed-in", now + 3_600_000L, account = "222")
        try {
            assertTrue("the sign-in waited for the refresh", finishesWithin(1_000) { store.tokens = signedIn })
        } finally {
            release.countDown()
            worker.join(5_000)
        }
        assertEquals(signedIn, result.get())
        assertEquals(signedIn, store.tokens)
    }

    @Test fun refreshesRunOneAtATime() {
        store.tokens = tokens("access-old", now + 1_000L)
        val calls = AtomicInteger()
        val refreshed = tokens("access-new", now + 3_600_000L)
        val workers = List(4) { thread { store.validTokens { calls.incrementAndGet(); Thread.sleep(100); refreshed } } }
        workers.forEach { it.join(5_000) }
        assertEquals("one PSN refresh for every caller", 1, calls.get())
        assertEquals(refreshed, store.tokens)
    }
}
