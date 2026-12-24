package com.limelight.shell.companion

import com.limelight.shell.data.Playtime
import com.limelight.shell.ui.RowValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The pure parts of the settings help on the second panel: which published state the window shows, when the main screen gives up its description, the texts, the layout rules. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en")
class CompanionHelpTest {
    private fun help(identity: String = "row") = CompanionHelp(identity, "icon", "Title", "Body")

    private fun game() = CompanionGame(
        key = "pc/1", name = "Game", running = false, otherRunning = null, logo = null, year = null, studio = null, rating = null, playtime = Playtime.NONE, summary = null, genres = emptyList(),
        completionSeconds = null, hdr = null, onAction = {},
    )

    // ---- Which page wins ----

    private val context = ShellContext(null, welcome = false)

    @Test fun nothingPublishedIsTheClockNeverAnEmptyOne() {
        assertTrue(CompanionState.Shell("PC", emptyList(), context).page is FallbackPage)
        assertTrue(CompanionState.Shell("PC").page is FallbackPage)
    }

    @Test fun nothingPublishedWithoutAPcIsTheWelcomeCard() {
        assertTrue(CompanionState.Shell(null, emptyList(), context.copy(welcome = true)).page is WelcomePage)
    }

    @Test fun aFocusedGameShowsItsDetails() {
        assertTrue(CompanionState.Shell("PC", listOf(GamePage(game())), context).page is GamePage)
    }

    @Test fun theHelpOfASettingsScreenShowsOnItsOwn() {
        assertTrue(CompanionState.Shell("PC", listOf(SettingsHelpPage(help())), context).page is SettingsHelpPage)
    }

    @Test fun helpWinsOverAGameBecauseTheSettingsScreenIsOnTop() {
        assertTrue(CompanionState.Shell("PC", listOf(GamePage(game()), SettingsHelpPage(help())), context).page is SettingsHelpPage)
        assertTrue(CompanionState.Shell("PC", listOf(SettingsHelpPage(help()), GamePage(game())), context).page is SettingsHelpPage)
    }

    // ---- When the main screen gives its description's room to the list ----

    @Test fun theMainScreenKeepsItsDescriptionUntilAWindowShowsTheHelp() {
        // A second display that exists but whose window has not taken the help (or has none) never costs the description
        assertFalse(hidesDescription(windowShowsHelp = false, help = help()))
    }

    @Test fun theMainScreenGivesTheRoomWhenAWindowShowsTheHelp() {
        assertTrue(hidesDescription(windowShowsHelp = true, help = help()))
    }

    @Test fun withNothingPublishedThereIsNothingShownElsewhere() {
        assertFalse(hidesDescription(windowShowsHelp = true, help = null))
        assertFalse(hidesDescription(windowShowsHelp = false, help = null))
    }

    // ---- The source sentence ----

    @Test fun theValueReplacesTheMarkerAndIsKeptApartForBold() {
        val source = helpSource(true, "i", "Custom", "Profile value: %s \u00b7 press X", "%s", "720p")
        assertEquals("Profile value: ", source.before)
        assertEquals("720p", source.strong)
        assertEquals(" \u00b7 press X", source.after)
        assertTrue(source.custom)
    }

    @Test fun aSentenceWithoutAMarkerIsPlainText() {
        val source = helpSource(false, "i", "Title", "1 on Stream \u00b7 0 on Display", "", "")
        assertEquals("1 on Stream \u00b7 0 on Display", source.before)
        assertEquals("", source.strong)
        assertEquals("", source.after)
        assertEquals("plain", helpSource(false, "i", "t", "plain", "%s", "x").before)
    }

    // ---- What the page shows ----

    private val worst = "Requests a larger picture from the host. More pixels need more network bandwidth. A higher resolution can preserve fine detail. " +
        "The host must also render the requested picture. Lower the value when the connection is unstable. The profile value stays available when this game has an override."
    private val short = "Requests the host picture size."
    private val last = "See the main screen for details."
    private val width = PAGE_WIDTH - 80f

    private fun prose(text: String, height: Float, maxLines: Int = Int.MAX_VALUE, short: String = this.short) =
        ProseFit.fit(HelpFit.prepare(text), short, last, HelpFit.BODY_SIZES, width, height, maxLines, 1.45f) { SizedMetrics(it) }

    @Test fun aDescriptionIsSetSmallerBeforeAnythingOfItIsCut() {
        val roomy = prose(worst, 600f)
        assertEquals(Prose(worst, HelpFit.BODY_SIZES.first(), SizedMetrics(40).lines(worst, width)), roomy)
        val tight = prose(worst, roomy.lines * 40 * 1.45f - 1f)
        assertEquals(worst, tight.text)
        assertTrue("${tight.size}", tight.size < 40)
    }

    @Test fun aDescriptionTooLongForEverySizeKeepsWholeSentencesInTheRoom() {
        for (height in listOf(50f, 100f, 150f, 200f)) {
            val prose = prose(worst.repeat(3), height)
            assertTrue("$height: $prose", prose.lines * prose.size * 1.45f <= height + 1f && prose.lines >= 1)
            assertTrue("$height: $prose", prose.text == short || prose.text.endsWith(".") && HelpFit.prepare(worst.repeat(3)).startsWith(prose.text))
        }
        assertEquals("no room at all: nothing is drawn", 0, prose(worst, 20f).lines)
    }

    @Test fun aFirstSentenceTooLongFallsBackToTheShortFormThenToTheLastResort() {
        val long = "This single sentence is far too long for its room and it keeps going " + "on and ".repeat(40) + "on."
        assertEquals(short, prose(long, 100f).text)
        assertEquals(last, prose(long, 100f, short = long).text)
    }

    @Test fun whatARowShowsOfItselfTakesLinesFromTheDescription() {
        assertEquals(Int.MAX_VALUE, HelpFit.bodyLines(help().copy(value = "v")))
        assertEquals(3, HelpFit.bodyLines(help().copy(details = "x")))
        assertEquals(3, HelpFit.bodyLines(help().copy(swatches = listOf(HelpSwatch(androidx.compose.ui.graphics.Color.Red, "Red")))))
        assertEquals(3, HelpFit.bodyLines(help().copy(backdrop = HelpBackdrop("t", true, null, 0f, 0f, "i", 1f))))
    }

    @Test fun theLowestPanelHasRoomForMostOfTheWorstDescriptionUnderEverythingElse() {
        // A title and a source of two lines, the value's box and the three facts: four of its six sentences at least, never the short form
        val left = LOW_PAGE - 170f - 132f - 2 * CompanionCanvas.GAP - 60f - 104f - 2 * 33 * 1.3f - 2 * 24f
        val sentences = CompanionFit.sentences(prose(worst, left).text)
        assertTrue("$sentences", sentences.size >= 4)
        assertEquals(CompanionFit.sentences(worst).take(sentences.size), sentences)
    }

    @Test fun theSourceAlwaysKeepsItsTitleAndAtMostTwoLinesOfSentence() {
        val source = helpSource(true, "i", "Custom for this game", "Profile: %s. Press X on the main display to go back to the profile value. It is saved automatically for the next stream.", "%s", "1080p")
        val metrics = SizedMetrics(33)
        for (room in listOf(700f, 900f, width)) {
            val view = HelpFit.source(source, 2, room, metrics)
            assertEquals("Custom for this game", view.title)
            assertTrue("$room", metrics.lines("${view.title} ${view.before}${view.strong}${view.after}", room) <= 2)
            // Whole sentences: the first one is there, and the value stays bold inside it
            assertTrue("$room: $view", view.before.startsWith("Profile: ") && view.strong == "1080p" && view.after.startsWith("."))
        }
    }

    @Test fun aSourceWhoseFirstSentenceDoesNotFitKeepsOnlyItsTitle() {
        val source = HelpSource(false, "i", "Profile", "A sentence that is much too long to share two lines of a narrow card with its title, however it is wrapped around it.", "", "")
        val view = HelpFit.source(source, 2, 300f, SizedMetrics(33))
        assertEquals(SourceView("Profile", "", "", ""), view)
    }

    @Test fun aShortSourceIsNotCut() {
        val source = helpSource(false, "i", "Profile", "%s.", "%s", "1080p")
        assertEquals(SourceView("Profile", "", "1080p", "."), HelpFit.source(source, 2, 900f, SizedMetrics(33)))
    }

    @Test fun aTextValueKeepsItsEndWhenItDoesNotFit() {
        val metrics = SizedMetrics(28)
        assertEquals("My PC", HelpFit.value("My PC", 2, 400f, metrics))
        val path = "/storage/emulated/0/Android/media/io.github.meitoncz.delos/backgrounds/summer-2026/very-long-folder-name/picture.png"
        val cut = HelpFit.value(path, 1, 400f, metrics)
        assertTrue(cut, cut.startsWith("\u2026") && path.endsWith(cut.removePrefix("\u2026")) && metrics.lines(cut, 400f) <= 1)
    }

    @Test fun debugDetailsAreWholeLinesInTheRowBudgetAndTheRestIsCounted() {
        val text = (1..8).joinToString("\n") { "line $it" }
        assertEquals(DetailsView(text, 0), HelpFit.details(text, 8, 40))
        val cut = HelpFit.details(text, 3, 40)
        assertEquals(DetailsView("line 1\nline 2", 6), cut)
        // A long line wraps and takes the rows it needs
        val wrapped = HelpFit.details("x".repeat(100) + "\nshort\nlast", 4, 40)
        assertEquals(DetailsView("x".repeat(100), 2), wrapped)
        assertEquals(DetailsView("", 3), HelpFit.details("x".repeat(100) + "\nshort\nlast", 3, 40))
    }

    @Test fun everyLineOfADescriptionEndsInASentenceMarkSoItCanBeCutThere() {
        assertEquals("Balanced.\nSmooths frame delivery.", HelpFit.prepare("Balanced\nSmooths frame delivery."))
        assertEquals("Already marked!\nAsk?\nA list:", HelpFit.prepare("Already marked!\nAsk?\nA list:"))
        assertEquals("標準\u3002\n説明です\u3002", HelpFit.prepare("標準\n説明です\u3002"))
        assertEquals(listOf("Balanced.", "Smooths frame delivery."), CompanionFit.sentences(HelpFit.prepare("Balanced\nSmooths frame delivery.")))
    }

    @Test fun anotherValueOfTheSameRowKeepsTheKeySoThePageDoesNotFade() {
        val row = help("row").copy(value = "one")
        assertEquals(SettingsHelpPage(row).key, SettingsHelpPage(row.copy(value = "two")).key)
        assertEquals(SettingsHelpPage(row).key, SettingsHelpPage(row.copy(body = "Other body", short = "Other")).key)
        assertTrue(SettingsHelpPage(row).key != SettingsHelpPage(help("another")).key)
    }

    @Test fun theShortFormIsTheCatalogSummaryThenTheFirstSentenceThenTheTitle() {
        assertEquals("Summary.", helpShort("Summary.", "Body one. Body two.", "Title"))
        assertEquals("Body one.", helpShort("  ", "Body one. Body two.", "Title"))
        assertEquals("Body one.", helpShort(null, "Body one. Body two.", "Title"))
        assertEquals("Title", helpShort(null, "", "Title"))
    }

    @Test fun theValueReadsAsTheRowItself() {
        val res = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>().resources
        assertEquals("On", settingValue(res, RowValue.Toggle(true) {}))
        assertEquals("Balanced", settingValue(res, RowValue.Choice("Balanced", {})))
        assertEquals("50 Mbit/s", settingValue(res, RowValue.Slider(50_000, 1000, 300_000, 1000, " Mbit/s", 1000) {}))
        assertEquals("Off", settingValue(res, RowValue.Slider(0, 0, 100, 5, " %", minText = "Off") {}))
        assertNull(settingValue(res, RowValue.Action {}))
        assertNull(settingValue(res, RowValue.Text(" ") {}))
        assertNull(settingValue(res, null))
    }
}
