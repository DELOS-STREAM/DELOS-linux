package com.limelight.xbox

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.test.core.app.ApplicationProvider
import com.limelight.online.HttpsAnswer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
    private var thrown: Throwable? = null
    private val scope = CoroutineScope(Dispatchers.Unconfined + CoroutineExceptionHandler { _, e -> thrown = e })
    private val profileStore = FakeProfiles()
    private val pictures = ArrayList<String>()
    private var picture: () -> ByteArray = { byteArrayOf(1, 2, 3) }
    private var pictureVersion: String? = null
    private var wall = 1_800_000_000_000L

    private class FakeProfiles(var kept: XboxKeptProfile? = null) : XboxProfileStore {
        override fun read() = kept
        override fun write(profile: XboxKeptProfile?) { kept = profile }
    }

    /** A picture as wide as its file is long. */
    private class FakeImage(override val width: Int) : ImageBitmap {
        override val height = 1
        override val colorSpace = ColorSpaces.Srgb
        override val hasAlpha = false
        override val config = ImageBitmapConfig.Argb8888
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) = Unit
        override fun prepareToDraw() = Unit
    }

    private fun profiles(http: XboxHttp = service) = XboxProfiles(http, { url, version -> pictures += url; if (version != null && version == pictureVersion) null else XboxPictureFile(picture(), pictureVersion) }, XboxLog { lines += it }) { if (it.isEmpty()) null else FakeImage(it.size) }

    /** Calls run where they are made, so each function of the account has finished when it returns. */
    private fun account(io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Unconfined, http: XboxHttp = service) =
        XboxAccount(scope, http, clock, store, kept, profiles(http), profileStore, XboxLog { lines += it }, io, { wall })

    @After fun nothingSecretWasLogged() {
        scope.cancel()
        thrown?.let { throw it }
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
        assertEquals(Secrets.GAMERTAG, status(account).profile?.gamertag)
        account.signOut()
        assertNull("the name goes with the sign-in", status(account).profile)
        assertNull(profileStore.kept)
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

    @Test fun leavingAfterTheApprovalLeavesNoHalfSignIn() {
        val account = account()
        var asked = 0
        service.override = { r, _ ->
            if (r.step == "console list" && asked++ == 0) {
                assertEquals(XboxSignInState.Finishing, status(account).signIn)
                account.cancelSignIn()
                account.signIn()
            }
            null
        }
        account.signIn()
        assertEquals("no second code", 1, service.count("sign-in code"))
        assertEquals(Triple(true, XboxSignInState.Idle, 1), status(account).run { Triple(signedIn, signIn, listed?.size) })
    }

    @Test fun anotherAccountStartsWithoutTheConsolesOfTheOneBefore() {
        val account = signedIn()
        kept.add(status(account).listed!!.single())
        // The sign-in ends by itself, and another account signs in
        fun live(xid: String) = FakeService.ok(json("Token" to Secrets.XSTS, "DisplayClaims" to json("xui" to listOf(json("uhs" to Secrets.HASH, "gtg" to Secrets.GAMERTAG, "xid" to xid)))))
        service.override = { r, _ -> if (r.step in setOf("user token", "web token", "streaming token")) live(Secrets.USER_ID) else null }
        account.signIn()
        assertEquals("the same account keeps them", 1, kept.consoles.value.size)
        service.override = { r, _ -> if (r.step in setOf("user token", "web token", "streaming token")) live("2533274899999999") else null }
        account.signIn()
        assertTrue(kept.consoles.value.isEmpty())
    }

    @Test fun theConsolesOfTheAccountBeforeGoAlsoWhenTheFirstListFails() {
        val account = signedIn()
        kept.add(status(account).listed!!.single())
        fun live(xid: String) = FakeService.ok(json("Token" to Secrets.XSTS, "DisplayClaims" to json("xui" to listOf(json("uhs" to Secrets.HASH, "gtg" to Secrets.GAMERTAG, "xid" to xid)))))
        service.override = { r, _ -> if (r.step in setOf("user token", "web token", "streaming token")) live(Secrets.USER_ID) else null }
        account.signIn()
        service.override = { r, _ -> if (r.step in setOf("user token", "web token", "streaming token")) live("2533274899999999") else if (r.step == "console list") throw java.io.IOException("offline") else null }
        account.signIn()
        assertEquals("the list did fail", XboxFailure.NO_NETWORK, account.state.value.failure)
        assertTrue(kept.consoles.value.isEmpty())
    }

    /** The app opens before its Wi-Fi is there, or comes back hours later: a console must not stay unknown or off until the player asks for a new list himself. */
    @Test fun aListThatDidNotComeOrIsOldIsAskedForWhenTheSideShows() {
        store.refreshToken = Secrets.REFRESH
        service.override = { _, _ -> throw IOException("offline") }
        val account = account()
        account.open()
        assertEquals(XboxFailure.NO_NETWORK to null, status(account).run { failure to listed })
        service.override = { _, _ -> null }
        account.sideShown()
        assertEquals(null to "On", status(account).run { failure to listed?.single()?.power })
        // Asked for a moment ago
        val asked = service.count("console list")
        service.power = "Off"
        account.sideShown()
        clock.sleep(4 * 60_000L)
        account.sideShown()
        assertEquals(asked, service.count("console list"))
        clock.sleep(60_000L)
        account.sideShown()
        assertEquals("Off" to asked + 1, status(account).listed?.single()?.power to service.count("console list"))
        // Not beside a sign-in, which it would end
        clock.sleep(5 * 60_000L)
        service.override = { r, _ -> if (r.step == "sign-in code") account.sideShown(); null }
        account.signIn()
        assertEquals(XboxSignInState.Idle to true, status(account).run { signIn to signedIn })
    }

    /** Microsoft ends the sign-in in the cloud library or a stream, with the same tokens: the start side must not go on as signed in. */
    @Test fun aSignInThatEndedElsewhereEndsHereWhenTheSideShows() {
        store.refreshToken = Secrets.REFRESH
        val tokens = XboxTokens(service, clock, store, XboxLog {})
        val account = XboxAccount(scope, service, clock, store, kept, profiles(service), profileStore, XboxLog { lines += it }, Dispatchers.Unconfined, { wall }) { tokens }.also { it.open() }
        service.override = { r, _ -> if (r.step == "token renewal") FakeService.error(400, "invalid_grant") else null }
        clock.sleep(5 * 60 * 60_000L)
        org.junit.Assert.assertThrows(XboxException::class.java) { tokens.web() }
        assertEquals("nobody told it yet", true, account.state.value.signedIn)
        account.sideShown()
        assertEquals(false to XboxFailure.SIGNED_OUT, account.state.value.run { signedIn to failure })
        assertNull(account.state.value.profile)
    }

    /** The app may be closed right after: nothing of the sign-in stays while a login still waits, and its late answer brings nothing back. */
    @Test fun aSignOutDuringALoginIsDoneAtOnce() {
        store.refreshToken = Secrets.REFRESH
        val tokens = XboxTokens(service, clock, store, XboxLog {})
        var during: String? = "not asked"
        service.override = { r, _ ->
            if (r.step == "token renewal") {
                val out = kotlin.concurrent.thread { tokens.signOut() }
                val until = System.nanoTime() + 5_000_000_000
                while (store.refreshToken != null && System.nanoTime() < until) Thread.sleep(2)
                during = store.refreshToken
                assertTrue("the rest waits for the login", out.isAlive)
            }
            null
        }
        assertEquals(XboxFailure.SIGNED_OUT, org.junit.Assert.assertThrows(XboxException::class.java) { tokens.web() }.failure)
        assertNull(during)
        assertNull(store.refreshToken)
        assertFalse(tokens.signedIn)
    }

    @Test fun aSignInWithoutARefreshTokenDoesNotGoOnAsTheAccountBefore() {
        store.refreshToken = "of the account before"
        val tokens = XboxTokens(service, clock, store, XboxLog {})
        store.account = "before"
        tokens.signIn(XboxAccessToken("access", null, clock.now() + 1))
        assertNull(store.refreshToken)
        assertNull(store.account)
        assertFalse(tokens.signedIn)
        assertEquals(XboxFailure.SIGNED_OUT, org.junit.Assert.assertThrows(XboxException::class.java) { tokens.web() }.failure)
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

    private fun signedIn(): XboxAccount {
        store.refreshToken = Secrets.REFRESH
        return account().also { it.open() }
    }

    @Test fun theProfileIsAskedForWhenTheSideShowsAndNotTwiceInFiveMinutes() {
        val account = signedIn()
        assertEquals("not before the side shows", 0, service.count("profile"))
        account.sideShown()
        val profile = status(account).profile!!
        assertEquals(48250, profile.gamerscore)
        assertEquals(3, profile.picture?.width)
        assertEquals("over HTTPS, in the circle's size", listOf("https://images-eds-ssl.xboxlive.com/image?url=pictureOfTheOwner..&format=png&w=424&h=424"), pictures)
        val request = service.requests.single { it.step == "profile" }
        assertEquals("2", request.headers["x-xbl-contract-version"])
        wall += 4 * 60_000L
        account.sideShown()
        account.refresh(all = false)
        assertEquals("fresh for some minutes", 1, service.count("profile"))
        // The next run of the app has it at once, without the network
        val next = account()
        next.open()
        assertEquals(profile.gamertag, status(next).profile?.gamertag)
        assertEquals(3, status(next).profile?.picture?.width)
        next.sideShown()
        assertEquals(1, service.count("profile"))
        val shown = status(next).profile?.picture
        wall += 2 * 60_000L
        service.override = { r, _ -> if (r.step == "profile") FakeService.profile(score = "48300") else null }
        next.sideShown()
        assertEquals(2, service.count("profile"))
        assertEquals(48300, status(next).profile?.gamerscore)
        assertSame("the same picture is not drawn anew", shown, status(next).profile?.picture)
    }

    @Test fun aChangedPictureIsThereAfterFiveMinutesAndOnThePlayersOwnRefreshAtOnce() {
        val account = signedIn()
        account.sideShown()
        // The address may stay the same for a new picture
        picture = { ByteArray(5) }
        account.sideShown()
        assertEquals(3, status(account).profile?.picture?.width)
        wall += 6 * 60_000L
        clock.sleep(6 * 60_000L)
        account.sideShown()
        assertEquals(5, status(account).profile?.picture?.width)
        picture = { ByteArray(7) }
        account.refresh()
        assertEquals(7, status(account).profile?.picture?.width)
        assertEquals(7, profileStore.kept?.picture?.size)
        assertEquals(3, service.count("profile"))
        // A failed try does not hold up the player's wish
        service.override = { r, _ -> if (r.step == "profile") throw IOException("offline") else null }
        account.refresh()
        assertEquals("the old one stays", 7, status(account).profile?.picture?.width)
        service.override = { _, _ -> null }
        account.refresh()
        assertEquals(5, service.count("profile"))
    }

    @Test fun aPictureOfTheSameVersionIsNotFetchedAgain() {
        pictureVersion = "v1"
        val account = signedIn()
        account.sideShown()
        val shown = status(account).profile?.picture
        picture = { error("fetched again") }
        account.refresh()
        assertSame(shown, status(account).profile?.picture)
        assertEquals(3, profileStore.kept?.picture?.size)
        assertEquals(wall, profileStore.kept?.at)
        // The version belongs to its address
        picture = { ByteArray(4) }
        service.override = { r, _ -> if (r.step == "profile") FakeService.profile(picture = "https://images-eds-ssl.xboxlive.com/image?url=pictureOfTheOwner2") else null }
        account.refresh()
        assertEquals(4, status(account).profile?.picture?.width)
    }

    @Test fun aSignOutDuringTheRequestLeavesNothingBehind() {
        val pool = Executors.newFixedThreadPool(2)
        try {
            val asked = CountDownLatch(1)
            val answer = CountDownLatch(1)
            val slow = XboxHttp { request ->
                if (request.step == "profile") { asked.countDown(); try { answer.await() } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw IOException(e) } }
                service.send(request)
            }
            store.refreshToken = Secrets.REFRESH
            val account = account(pool.asCoroutineDispatcher(), slow)
            account.open()
            val until = System.nanoTime() + 5_000_000_000
            while (status(account).listed == null && System.nanoTime() < until) Thread.sleep(5)
            account.sideShown()
            assertTrue(asked.await(5, TimeUnit.SECONDS))
            account.signOut()
            while (store.refreshToken != null && System.nanoTime() < until) Thread.sleep(5)
            answer.countDown()
            assertNull(store.refreshToken)
            assertNull(profileStore.kept)
            assertNull(status(account).profile)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun anAccountWithoutAPictureLosesTheOldOne() {
        profileStore.kept = XboxKeptProfile("old", 1, 0, byteArrayOf(9))
        val account = signedIn()
        assertEquals("the old one is there at once", 1, status(account).profile?.picture?.width)
        service.override = { r, _ -> if (r.step == "profile") FakeService.profile(picture = "") else null }
        account.sideShown()
        assertNull(status(account).profile?.picture)
        assertNull(profileStore.kept?.picture)
        assertEquals(48250, status(account).profile?.gamerscore)
        assertTrue(pictures.isEmpty())
    }

    @Test fun theRealNameStandsBesideTheGamertagOnlyWhereItIsAnotherOne() {
        fun nameOf(display: String?, own: () -> HttpsAnswer = { FakeService.ownName(null) }): String? {
            profileStore.kept = null
            service.requests.clear()
            service.override = { r, _ -> if (r.step == "profile") FakeService.profile(name = display) else if (r.step == "profile name") own() else null }
            return signedIn().also { it.sideShown() }.let { status(it).profile!! }.also { assertEquals(Secrets.GAMERTAG to 48250, it.gamertag to it.gamerscore) }.name
        }
        assertEquals(Secrets.REAL_NAME, nameOf(Secrets.REAL_NAME))
        assertEquals("nothing more is asked for", 0, service.count("profile name"))
        assertNull(nameOf(null))
        assertNull("the gamertag again is no name", nameOf(" ${Secrets.GAMERTAG.lowercase()} "))
        assertEquals("his privacy shows others the gamertag, his own name comes alone", Secrets.REAL_NAME, nameOf(Secrets.GAMERTAG) { FakeService.ownName(Secrets.REAL_NAME) })
        assertNull(nameOf(Secrets.GAMERTAG) { FakeService.ownName(Secrets.GAMERTAG) })
        for (refused in listOf<() -> HttpsAnswer>({ HttpsAnswer(400, "") }, { HttpsAnswer(403, "") }, { HttpsAnswer(200, "?") }, { throw IOException("offline") }))
            assertNull("a refusal costs nothing else", nameOf(Secrets.GAMERTAG, refused))
        for (name in listOf("Žofie Říhová", "山田 花子", "Олена Шевченко", "김민지")) assertEquals(name, nameOf(name))
        assertEquals("one line", "Quiet Owner", nameOf(" Quiet\n\u200EOwner\t"))
        assertEquals(XboxProfiles.LONGEST_NAME, nameOf("Long ".repeat(400))!!.length.let { if (it == XboxProfiles.LONGEST_NAME - 1) it + 1 else it })
    }

    @Test fun aNameThatIsNotAnsweredStaysWithItsGamertag() {
        service.override = { r, _ -> if (r.step == "profile") FakeService.profile(name = null) else if (r.step == "profile name") HttpsAnswer(500, "") else null }
        for ((gamertag, name) in listOf(Secrets.GAMERTAG to Secrets.REAL_NAME, "Somebody else" to null)) {
            profileStore.kept = XboxKeptProfile(gamertag, 1, 0, null, name = Secrets.REAL_NAME)
            assertEquals(name, signedIn().also { it.sideShown() }.let { status(it).profile!!.name })
        }
    }

    @Test fun withoutAnAnswerTheOldProfileStaysAndIsAskedForAgain() {
        for (answer in listOf<() -> HttpsAnswer>({ throw IOException("offline") }, { HttpsAnswer(403, "") }, { HttpsAnswer(200, """{"profileUsers":[]}""") })) {
            profileStore.kept = XboxKeptProfile("old", 1, 0, byteArrayOf(9))
            val account = signedIn()
            service.requests.clear()
            service.override = { r, _ -> if (r.step == "profile") answer() else null }
            account.sideShown()
            assertEquals("old", status(account).profile?.gamertag)
            assertEquals(1, status(account).profile?.picture?.width)
            assertEquals("a refused profile is no end of the sign-in", true, status(account).signedIn)
            account.sideShown()
            assertEquals("not on every showing", 1, service.count("profile"))
            service.override = { _, _ -> null }
            clock.sleep(6 * 60_000L)
            account.sideShown()
            assertEquals(3, status(account).profile?.picture?.width)
        }
    }

    @Test fun aPictureThatDoesNotLoadLeavesTheOldOneAndIsAskedForAgain() {
        for (broken in listOf<() -> ByteArray>({ throw IOException("HTTP 500") }, { ByteArray(0) })) {
            profileStore.kept = XboxKeptProfile("old", 1, 0, byteArrayOf(9))
            picture = broken
            val account = signedIn()
            account.sideShown()
            assertEquals(48250, status(account).profile?.gamerscore)
            assertEquals(1, status(account).profile?.picture?.width)
            picture = { byteArrayOf(1, 2, 3) }
            account.refresh()
            assertEquals(3, status(account).profile?.picture?.width)
        }
    }

    @Test fun theProfileGoesWithTheSignIn() {
        val account = signedIn()
        account.sideShown()
        val undo = account.signOut()
        assertNull(status(account).profile)
        assertNull(profileStore.kept)
        undo()
        assertEquals(3, status(account).profile?.picture?.width)
        assertEquals(48250, profileStore.kept?.gamerscore)
        // Microsoft ends the sign-in
        wall += 25 * 60 * 60_000L
        clock.sleep(2 * 60 * 60_000L)
        service.override = { r, _ -> if (r.step == "token renewal") FakeService.error(400, "invalid_grant") else null }
        account.sideShown()
        assertEquals(false, status(account).signedIn)
        assertNull(status(account).profile)
        assertNull(profileStore.kept)
        // A rest of an account that is gone
        profileStore.kept = XboxKeptProfile("old", 1, wall, null)
        account().open()
        assertNull(profileStore.kept)
    }

    @Test fun onlyMicrosoftsPictureHostsOverHttps() {
        assertEquals("https://images-eds-ssl.xboxlive.com/image?url=a..b&format=png&w=424&h=424", XboxProfiles.pictureAddress("https://images-eds-ssl.xboxlive.com/image?url=a..b"))
        for (other in listOf("https://example.com/a.png", "https://xboxlive.com.example.com/a", "https://evilxboxlive.com/a", "ftp://images-eds.xboxlive.com/a", "https://user@images-eds.xboxlive.com/a",
            "https://images-eds.xboxlive.com:8443/a", "not an address", "/a")) assertNull(other, XboxProfiles.pictureAddress(other))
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
            val account = XboxAccount(own, blocking, clock, store, kept, profiles(), profileStore, XboxLog { synchronized(lines) { lines += it } }, pool.asCoroutineDispatcher())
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
