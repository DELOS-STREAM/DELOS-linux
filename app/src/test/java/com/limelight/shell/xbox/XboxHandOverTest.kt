package com.limelight.shell.xbox

import android.app.Activity
import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.limelight.DelosStreamActivity
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.StreamResult
import com.limelight.shell.StreamResultKind
import com.limelight.shell.playStationConsoleExtra
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.streamConsole
import com.limelight.shell.side.streamSide
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxOffering
import com.limelight.xbox.XboxStatus
import com.limelight.xbox.XboxTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class XboxHandOverTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val shell = ShellState(Screen.Start)
    private fun play(status: XboxStatus) = XboxHandOver.play(shell, Robolectric.buildActivity(Activity::class.java).get(), null, XboxEntry(XboxKept("id-1", "Living room", "XboxSeriesX"), status, emptySet()), XboxAccountState(signedIn = true))

    @Test fun aConsoleThatCanBeTriedStartsItsStreamAndAnotherSaysWhyNot() {
        play(XboxStatus.OFF)
        assertEquals(Screen.Xbox(XboxStep.Problem(XboxProblem.OFF, "Living room"), back = Screen.Start), shell.screen)
        assertNull(shadowOf(app).nextStartedActivity)
        play(XboxStatus.ASLEEP)
        val intent = shadowOf(app).nextStartedActivity
        assertEquals("id-1" to "Living room", intent.getStringExtra(XBOX_CONSOLE_EXTRA) to intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME))
        assertEquals(PlatformSide.XBOX to "id-1", intent.streamSide() to intent.streamConsole())
    }

    @Test fun anIntentWithoutAConsoleIsAPcs() {
        assertEquals(PlatformSide.PC to null, Intent().streamSide() to Intent().streamConsole())
        val playStation = Intent().putExtra(playStationConsoleExtra, "ps")
        assertEquals(PlatformSide.PLAYSTATION to "ps", playStation.streamSide() to playStation.streamConsole())
    }

    @Test fun onlyACloudGameThatEndsLeadsBackToTheLibrary() {
        fun ended(id: String, side: PlatformSide) = XboxHandOver.fromCloud(StreamResult(StreamResultKind.HOST_CLOSED, "t", "s", "", "", "Game", 0, "", id, side))
        assertTrue(ended(XboxTarget(XboxOffering.CLOUD, "TITLE").text, PlatformSide.XBOX))
        assertFalse("a console's stream", ended("id-1", PlatformSide.XBOX))
        assertFalse(ended("", PlatformSide.PC))
        assertFalse(ended("ps", PlatformSide.PLAYSTATION))
    }

    private val unreached = ArrayList<String>()
    private fun source(): XboxSource = object : XboxSource {
        override val account = kotlinx.coroutines.flow.MutableStateFlow(XboxAccountState(signedIn = true))
        override val kept = kotlinx.coroutines.flow.MutableStateFlow(emptyList<XboxKept>())
        override val player = kotlinx.coroutines.flow.MutableStateFlow<XboxPlayer?>(null)
        override fun signIn() = Unit
        override fun cancelSignIn() = Unit
        override fun refresh(all: Boolean) = Unit
        override fun unreached(id: String) { unreached += id }
        override fun signOut() = { }
        override fun add(console: com.limelight.xbox.XboxConsole) = Unit
        override fun rename(id: String, name: String) = Unit
        override fun remove(id: String) = { }
    }

    @Test fun anEndedStreamGoesToItsPageOrToTheResultOverlay() {
        fun result(problem: String?) = StreamResult(StreamResultKind.CONNECTION_LOST, "t", "s", "code 7", "", "Living room", 0, "", "id-1", PlatformSide.XBOX, problem)
        for (none in listOf(null, "NOTHING")) assertFalse(XboxHandOver.showProblem(shell, result(none), ::source))
        assertEquals(Screen.Start, shell.screen)
        assertTrue(XboxHandOver.showProblem(shell, result(XboxProblem.OTHER_DEVICE.name), ::source))
        assertEquals(Screen.Xbox(XboxStep.Problem(XboxProblem.OTHER_DEVICE, "Living room", "code 7", "id-1"), back = Screen.Start), shell.screen)
        assertEquals(emptyList<String>(), unreached)
        assertTrue(XboxHandOver.showProblem(shell, result(XboxProblem.UNREACHABLE.name), ::source))
        assertEquals("the console no longer shows as on", listOf("id-1"), unreached)
    }

    @Test fun whatKeepsAConsoleFromStarting() {
        val signedIn = XboxAccountState(signedIn = true)
        fun problem(status: XboxStatus, account: XboxAccountState = signedIn) = XboxHandOver.problem(status, account)
        assertNull(problem(XboxStatus.ON))
        assertNull("a sleeping console is woken", problem(XboxStatus.ASLEEP))
        assertNull("its state is still on the way", problem(XboxStatus.UNKNOWN))
        assertEquals(XboxProblem.OFF, problem(XboxStatus.OFF))
        assertEquals(XboxProblem.UNREACHABLE, problem(XboxStatus.UNREACHABLE))
        assertEquals(XboxProblem.SERVICE, problem(XboxStatus.UNKNOWN, signedIn.copy(failure = XboxFailure.SERVICE_DOWN)))
        val out = XboxAccountState(signedIn = false, failure = XboxFailure.SIGNED_OUT)
        assertTrue(XboxStatus.entries.all { problem(it, out) == XboxProblem.SIGN_IN })
    }

    @Test fun aGameFromTheCloudTakesItsProductAlongAndNothingOfACancelledStart() {
        com.limelight.shell.ui.LaunchHandoff.line = "Waking the PC"
        com.limelight.shell.ui.LaunchHandoff.progress = .4f
        val game = com.limelight.xbox.CloudGame("PRODUCT", com.limelight.xbox.XboxTarget(com.limelight.xbox.XboxOffering.CLOUD, "TITLE"), "Lantern", true)
        XboxHandOver.start(shell, Robolectric.buildActivity(Activity::class.java).get(), null, game)
        val intent = shadowOf(app).nextStartedActivity
        assertEquals("PRODUCT" to game.target.text, intent.getStringExtra(XBOX_PRODUCT_EXTRA) to intent.getStringExtra(XBOX_CONSOLE_EXTRA))
        assertEquals("Lantern", intent.getStringExtra(DelosStreamActivity.EXTRA_PC_NAME))
        assertNull(com.limelight.shell.ui.LaunchHandoff.line)
        assertEquals(0f, com.limelight.shell.ui.LaunchHandoff.progress)
    }

    private val cloud = com.limelight.xbox.XboxTarget(com.limelight.xbox.XboxOffering.CLOUD, "TITLE").text
    private fun again(problem: XboxProblem, target: String?) =
        XboxHandOver.again(shell, Robolectric.buildActivity(Activity::class.java).get(), null, XboxStep.Problem(problem, "Lantern", target = target, product = "P1"), source())

    @Test fun theProblemsButtonStartsWhatWasStarted() {
        again(XboxProblem.SERVICE, cloud)
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(cloud to "P1", intent.getStringExtra(XBOX_CONSOLE_EXTRA) to intent.getStringExtra(XBOX_PRODUCT_EXTRA))
        assertEquals(Screen.XboxCloud, shell.screen)
        again(XboxProblem.SERVICE, "id-1")
        assertEquals("id-1", shadowOf(app).nextStartedActivity.getStringExtra(XBOX_CONSOLE_EXTRA))
        assertEquals(Screen.Start, shell.screen)
        again(XboxProblem.OFF, null)
        assertNull("nothing was started", shadowOf(app).nextStartedActivity)
    }

    @Test fun theProblemsButtonNeverEndsAnotherDevicesGameByItself() {
        for (problem in listOf(XboxProblem.RUNNING, XboxProblem.OTHER_DEVICE)) {
            again(problem, cloud)
            assertEquals("the start card asks first", Screen.XboxCloud, shell.screen)
            assertNull(shadowOf(app).nextStartedActivity)
        }
        again(XboxProblem.SIGN_IN, cloud)
        assertEquals(Screen.Xbox(XboxStep.Code(XboxWant.CLOUD), back = Screen.Start), shell.screen)
        XboxHalves.cloud = true
        again(XboxProblem.PLAYTIME, cloud)
        assertEquals(Screen.Start to false, shell.screen to XboxHalves.cloud)
    }

    @Test fun theStartCardOfAProblemGivesTheFocusToThePageBehindIt() {
        val library = com.limelight.xbox.XboxLibraryFake(app, null)
        XboxWorld.preview = source()
        XboxWorld.previewLibrary = library
        try {
            val game = library.state.value.games.first()
            XboxHandOver.again(shell, Robolectric.buildActivity(Activity::class.java).get(), null, XboxStep.Problem(XboxProblem.RUNNING, "Lantern", target = cloud, product = game.id), source())
            assertEquals(com.limelight.shell.Layer.XboxCloud(XboxCloudSheet.Start(game, null)), shell.layer)
            shell.closeLayer()
            assertTrue("somebody takes the focus", shell.takeReturnFocus() != null)
        } finally {
            XboxWorld.preview = null
            XboxWorld.previewLibrary = null
        }
    }

    @Test fun backFromTheCloudsSettingsLeadsToTheCloud() {
        shell.navigate(Screen.XboxCloud)
        shell.navigate(Screen.XboxSettings())
        shell.navigate(Screen.Settings)
        shell.navigate(Screen.XboxSettings())
        shell.back()
        assertEquals("another page between them forgets nothing", Screen.XboxCloud, shell.screen)
        shell.navigate(Screen.Home)
        shell.navigate(Screen.XboxCloud)
    }
}
