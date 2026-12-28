package com.limelight.shell.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure parts of the launch / connect flow pages (docs/DUAL_SCREEN.md, "Launch and connect"): the stage of a start and its steps, when Cancel
 * exists, and that the loader, the result and the problem fit the lowest canvas, with the 610-character worst error.
 */
class CompanionFlowPagesTest {
    /** The prototype's 610-character error. */
    private val worstError = "The connection to the extraordinarily long living-room gaming workstation timed out while waiting for the first video frame after the host " +
        "accepted the launch request. The host remained reachable during the initial handshake but did not deliver a usable video frame before the connection deadline. " +
        "The game may still be running on the host and its status must be refreshed rather than inferred from this timeout. This example intentionally contains a long " +
        "technical explanation and repeated context that must not take over the companion screen. Check the host service, firewall and network before trying again."

    // ---- The stage and its steps ----

    @Test fun theWorstErrorIsAsLongAsThePrototypeSays() {
        assertEquals(610, worstError.length)
    }

    @Test fun aStartAdvancesOnlyForward() {
        assertEquals(StartStage.CONNECTING, StartStage.LAUNCHING.launchAccepted())
        // Every later stage that completes is a native one: it changes nothing
        assertEquals(StartStage.CONNECTING, StartStage.CONNECTING.launchAccepted())
        assertEquals(StartStage.CONNECTED, StartStage.CONNECTED.launchAccepted())
        assertEquals(StartStage.CONNECTED, StartStage.LAUNCHING.connectionStarted())
        assertEquals(StartStage.CONNECTED, StartStage.CONNECTING.connectionStarted())
    }

    @Test fun everyStageHasExactlyOneCurrentStepWithTheDoneOnesBeforeItAndThePendingOnesAfter() {
        for (stage in StartStage.entries) {
            val marks = FlowSteps.steps(stage).map { it.second }
            assertEquals("$stage: $marks", 1, marks.count { it == StepMark.CURRENT })
            val current = marks.indexOf(StepMark.CURRENT)
            marks.forEachIndexed { i, mark ->
                assertEquals("$stage step $i", if (i < current) StepMark.DONE else if (i == current) StepMark.CURRENT else StepMark.PENDING, mark)
            }
            // The host was found whenever a start runs at all
            assertEquals(StepKind.HOST_FOUND, FlowSteps.steps(stage).first().first)
            assertTrue(FlowSteps.steps(stage).first().second == StepMark.DONE || current == 0)
        }
    }

    @Test fun theStepsFollowWhatTheAppObserves() {
        fun current(stage: StartStage) = FlowSteps.steps(stage).first { it.second == StepMark.CURRENT }.first
        assertEquals(StepKind.LAUNCH_ACCEPTED, current(StartStage.LAUNCHING))
        assertEquals(StepKind.WAITING_VIDEO, current(StartStage.CONNECTING))
        assertEquals(StepKind.STREAM_READY, current(StartStage.CONNECTED))
        assertEquals(4, StepKind.entries.size)
    }

    @Test fun theLoaderFitsTheLowestPanelWithATitleOfTwoLines() {
        val title = 2 * GameFit.LOADER_SIZES.first() * 1.05f
        // Four steps of 108 with 14 between them, Cancel, and the gaps between the title, the steps and the button; the spacer over the title has no height
        val used = title + 4 * 108f + 3 * 14f + 150f + 3 * CompanionCanvas.GAP
        assertTrue("$used of $LOW_PAGE", used <= LOW_PAGE)
        // The line under a title of one line costs less than the second line does
        assertTrue(12f + 32 * 1.2f <= title / 2)
    }

    // ---- Cancel ----

    @Test fun theLaunchSceneCancelsUntilTheStreamWindowOwnsTheStart() {
        assertTrue(FlowCancel.launch(launchShown = true, diving = false))
        assertFalse(FlowCancel.launch(launchShown = true, diving = true))
        assertFalse(FlowCancel.launch(launchShown = false, diving = false))
    }

    @Test fun theStreamStartCancelsOnlyOnceTheMenuItRunsIsBound() {
        assertTrue(FlowCancel.streamStart(menuBound = true))
        assertFalse(FlowCancel.streamStart(menuBound = false))
    }

    // ---- The loader's lines ----

    @Test fun theRequestedSettingsComeInTheirLongFormThenShorterOnes() {
        assertEquals(listOf("1920 \u00d7 1080 \u00b7 HEVC \u00b7 120 FPS", "1920 \u00d7 1080 \u00b7 120 FPS", "1920 \u00d7 1080"), FlowText.requestedForms("1920 \u00d7 1080 \u00b7 HEVC \u00b7 120 FPS"))
        assertEquals(listOf("1920 \u00d7 1080"), FlowText.requestedForms("1920 \u00d7 1080"))
        assertEquals(emptyList<String>(), FlowText.requestedForms(null))
        assertEquals(emptyList<String>(), FlowText.requestedForms("  "))
    }

    @Test fun theLoaderLineKeepsTheSettingsWhenTheyFit() {
        val metrics = SizedMetrics(32)
        val requested = "1920 \u00d7 1080 \u00b7 HEVC \u00b7 120 FPS"
        assertEquals("Gaming PC \u00b7 $requested", FlowText.requestedLine("Gaming PC", requested, 1150f, metrics))
        // Unknown settings: the PC alone; a console's name is the title already
        assertEquals("Gaming PC", FlowText.requestedLine("Gaming PC", null, 1150f, metrics))
        assertEquals(requested, FlowText.requestedLine("", requested, 1150f, metrics))
        // A PC's name too long for the line leaves the settings, and a narrow line drops the codec first
        assertEquals(requested, FlowText.requestedLine("The extraordinarily long living-room gaming workstation for everyone", requested, 1150f, metrics))
        assertEquals("Gaming PC \u00b7 1920 \u00d7 1080 \u00b7 120 FPS", FlowText.requestedLine("Gaming PC", requested, 640f, metrics))
        assertNull(FlowText.requestedLine("", null, 1150f, metrics))
    }

    @Test fun aConsolesStreamIsNamedAfterTheConsole() {
        // As `launchPsStream` starts it: the platform as the app's name and no PC
        val console = FlowLoader("PlayStation", "PS5-Living room", "", null, StartStage.LAUNCHING)
        assertEquals(com.limelight.shell.side.PlatformSide.PLAYSTATION, LoaderPage(console, null).side)
        assertEquals("PS5-Living room", console.title)
        // An app of that name on a PC is still an app of a PC
        val app = FlowLoader("PlayStation", "Gaming PC", "uuid", null, StartStage.LAUNCHING)
        assertEquals(com.limelight.shell.side.PlatformSide.PC, LoaderPage(app, null).side)
        assertEquals("PlayStation", app.title)
        assertNull(FlowLoader(" ", "Gaming PC", "uuid", null, StartStage.LAUNCHING).title)
    }

    @Test fun theStreamsLoaderGoesOnWithTheShellsPictureOfTheSameGame() {
        val art = LoaderArt("uuid", "Asterfall", null)
        LoaderArt.last = art
        try {
            assertEquals(art, LoaderArt.of(FlowLoader("Asterfall", "Gaming PC", "uuid", null, StartStage.CONNECTING)))
            assertNull(LoaderArt.of(FlowLoader("Hades", "Gaming PC", "uuid", null, StartStage.CONNECTING)))
            assertNull(LoaderArt.of(FlowLoader("Asterfall", "Other PC", "other", null, StartStage.CONNECTING)))
        } finally {
            LoaderArt.last = null
        }
    }

    // ---- The result and the problem ----

    @Test fun theCodeIsTheShortTechnicalLineWithANumber() {
        val sentence = "The PC didn't answer in time."
        assertEquals("Failed to start video stream (error -408)", FlowText.code("Failed to start video stream (error -408)\n\nConnection Timeout", sentence))
        assertEquals("Error code: -100", FlowText.code("The connection was terminated.\n\nError code: -100", sentence))
        assertEquals("Connection Timeout", FlowText.code("Connection Timeout", sentence))
        // Nothing technical, the sentence again, or a paragraph: no chip
        assertNull(FlowText.code(null, sentence))
        assertNull(FlowText.code(" \n ", sentence))
        assertNull(FlowText.code(sentence, sentence))
        assertNull(FlowText.code(worstError, sentence))
    }

    @Test fun theWorstErrorKeepsWholeSentencesAndTheMessageFitsEveryPanel() {
        val sentences = CompanionFit.sentences(worstError)
        for (page in listOf(LOW_PAGE, THOR_PAGE)) for (titleLines in 1..2) for (extra in listOf(0f, chipsHeight(1))) {
            val room = messageRoom(page)
            val prose = ProseFit.fit(worstError, "Check the network.", "last", listOf(MessageFit.TEXT), MessageFit.TEXT_WIDTH, MessageFit.textRoom(room, titleLines, extra), MessageFit.TEXT_LINES, MessageFit.TEXT_LINE) { SizedMetrics(it) }
            val leading = sentences.indices.map { sentences.take(it + 1).joinToString(" ") }
            assertTrue("$page: ${prose.text}", prose.text in leading)
            val used = messageHeight(room, titleLines, prose.lines, extra)
            assertTrue("$page, $titleLines lines of title, extra $extra: $used of $room", used <= room + .5f)
        }
    }

    @Test fun theIconGetsSmallerThenGoesBeforeTheTextLosesALine() {
        val low = messageRoom(LOW_PAGE, head = true)
        // Under a device's head on the lowest panel two lines of text stay whole, the icon takes what is left
        assertTrue(ProseFit.capacity(MessageFit.textRoom(low, 1, 0f), MessageFit.TEXT, MessageFit.TEXT_LINE) >= 3)
        assertTrue(MessageFit.icon(low, 1, 2, 0f) in MessageFit.ICON_MIN..MessageFit.ICON - 1f)
        assertEquals(0f, MessageFit.icon(low, 2, 3, 0f), 0f)
        assertEquals(MessageFit.ICON, MessageFit.icon(messageRoom(THOR_PAGE), 1, 2, 0f), 0f)
        for (lines in 0..4) assertTrue(messageHeight(low, 1, minOf(lines, 3), 0f) <= low)
    }

    @Test fun thePinFitsTheLowestPanelUnderATitleOfTwoLines() {
        val room = messageRoom(LOW_PAGE)
        assertTrue(MessageFit.textRoom(room, 2, 300f) >= 2 * MessageFit.TEXT * MessageFit.TEXT_LINE)
    }

    @Test fun aPortalSaysNothingAboutTheControllersButton() {
        assertEquals("Wake-up signal sent", FlowText.portalNote("Wake-up signal sent \u00b7 B cancels", cancellable = true))
        assertEquals("Testing 80 Mbps \u00b7 stay on Wi-Fi", FlowText.portalNote("Testing 80 Mbps \u00b7 stay on Wi-Fi \u00b7 B cancels", cancellable = true))
        assertEquals("Vibepollo \u00b7 paired", FlowText.portalNote("Vibepollo \u00b7 paired", cancellable = false))
        assertEquals("", FlowText.portalNote("", cancellable = true))
    }
}
