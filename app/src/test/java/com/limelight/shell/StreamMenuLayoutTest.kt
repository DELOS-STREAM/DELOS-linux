package com.limelight.shell

import com.limelight.binding.video.UpscalerStatus
import com.limelight.preferences.UpscalerMode
import com.limelight.shell.ui.Motion
import com.limelight.shell.settings.StreamMenuHelp
import com.limelight.utils.RumblePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.content.Context
import androidx.test.core.app.ApplicationProvider

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StreamMenuLayoutTest {
    private val res = ApplicationProvider.getApplicationContext<Context>().resources
    private val c = StreamMenuLayout

    @Test
    fun closingAPopoverReturnsTheFocusToItsTile() {
        for (page in MenuPage.entries.filter { it != MenuPage.MAIN && it.parent() == MenuPage.MAIN }) {
            assertEquals(PageExit(MenuPage.MAIN, page.barItem(), null), pageAfterBack(page))
            assertEquals(PageExit(MenuPage.MAIN, page.barItem(), null), pageAfterDismiss(page))
        }
        assertEquals(BarItem.BITRATE, pageAfterBack(MenuPage.UPSCALER)?.focusCircle)
        assertEquals(BarItem.UPSCALER, pageAfterBack(MenuPage.FRAME_GEN)?.focusCircle)
        assertEquals(BarItem.OVERLAY, pageAfterBack(MenuPage.OVERLAY)?.focusCircle)
        assertEquals(BarItem.BRIGHTNESS, pageAfterBack(MenuPage.BRIGHTNESS)?.focusCircle)
        assertEquals(BarItem.BRIGHTNESS, pageAfterBack(MenuPage.BITRATE)?.focusCircle)
        assertEquals(BarItem.MORE, pageAfterBack(MenuPage.MORE)?.focusCircle)
    }

    @Test
    fun pagesOpenedFromMoreGoBackToTheirRowAndATapOutsideClosesEverything() {
        assertEquals(PageExit(MenuPage.INPUT, null, "Send keys"), pageAfterBack(MenuPage.KEYS))
        assertEquals(PageExit(MenuPage.PC, null, "Commands"), pageAfterBack(MenuPage.COMMANDS))
        assertEquals(PageExit(MenuPage.INPUT, null, "Mouse mode"), pageAfterBack(MenuPage.MOUSE))
        assertEquals(PageExit(MenuPage.CONTROLLER, null, "Rumble feel"), pageAfterBack(MenuPage.RUMBLE))
        assertEquals(PageExit(MenuPage.TOUCH, null, "list_rumble_feel"), pageAfterBack(MenuPage.TOUCH_RUMBLE))
        assertEquals(BarItem.TOUCH, pageAfterDismiss(MenuPage.TOUCH_RUMBLE)?.focusCircle)
        for (page in listOf(MenuPage.KEYS, MenuPage.COMMANDS, MenuPage.MOUSE, MenuPage.RUMBLE)) {
            assertEquals(PageExit(MenuPage.MAIN, BarItem.MORE, null), pageAfterDismiss(page))
        }
    }

    @Test
    fun theDockItselfIsLeftOnlyByResumingAndATapOutsideNeverResumes() {
        assertNull(pageAfterBack(MenuPage.MAIN))
        assertNull(pageAfterDismiss(MenuPage.MAIN))
    }

    @Test
    fun everyPageWalksBackToTheDockInAtMostThreeSteps() {
        for (page in MenuPage.entries.filter { it != MenuPage.MAIN }) {
            var at = page
            var steps = 0
            while (at != MenuPage.MAIN) {
                at = pageAfterBack(at)!!.page
                steps++
            }
            // A page opened from a More category (e.g. Send keys) goes back through its category and More
            assertTrue("$page needs $steps steps", steps <= 3)
        }
    }

    @Test
    fun nineTilesOf150WithGapsOf44FillTheStageWith109OnEachSide() {
        assertEquals(1702f, c.TILES_WIDTH, 0f)
        assertEquals(109f, c.TILES_LEFT, 0f)
        assertEquals(109f, tileLeft(BarItem.RESUME), 0f)
        val last = tileLeft(BarItem.QUIT) + c.TILE
        assertEquals(c.STAGE_WIDTH - 109f, last, 0f)
        for (item in DockGeometry.PC_ITEMS) {
            assertEquals(109f + DockGeometry.PC_ITEMS.indexOf(item) * 194f, tileLeft(item), 0f)
            assertEquals(tileLeft(item) + 75f, tileCenterX(item), 0f)
        }
    }

    @Test
    fun aTouchscreensTenTilesKeepTheWidthOfNine() {
        val g = DockGeometry(c.STAGE_WIDTH, c.POPOVER_MARGIN, compact = false, items = DockGeometry.items(console = false, touch = true))
        assertEquals(10, g.items.size)
        assertEquals(109f, tileLeft(BarItem.RESUME, g), .01f)
        assertEquals(c.STAGE_WIDTH - 109f, tileLeft(BarItem.QUIT, g) + g.tile, .01f)
        // Everything of a tile keeps its proportions, and it stays larger than 130 px
        assertEquals(c.RING / c.TILE, g.ring / g.tile, .001f)
        assertEquals(c.TILE_GAP / c.TILE, g.gap / g.tile, .001f)
        assertTrue("${g.tile}", g.tile > 130f)
        // A console's row has room for the tile at full size
        assertEquals(1f, DockGeometry.tileScale(DockGeometry.items(console = true, touch = true).size), 0f)
        assertEquals(BarItem.TOUCH, pageAfterBack(MenuPage.TOUCH)?.focusCircle)
    }

    @Test
    fun aPlayStationRowOfEightTilesIsCentredWithoutTheKeyboardTile() {
        val g = DockGeometry.PlayStation
        assertEquals(DockGeometry.PC_ITEMS - BarItem.KEYBOARD, g.items)
        assertEquals(1508f, g.tilesWidth, 0f)
        assertEquals(206f, g.tilesLeft, 0f)
        g.items.forEachIndexed { index, item ->
            assertEquals("$item", 206f + index * 194f, tileLeft(item, g), 0f)
            assertEquals("$item", tileCenterX(item, g), ringLeft(item, g) + c.RING / 2f, 0f)
        }
        assertEquals(c.STAGE_WIDTH - 206f, tileLeft(BarItem.QUIT, g) + c.TILE, 0f)
        // A page's caret stands on its tile in this row too
        for (page in listOf(MenuPage.BRIGHTNESS, MenuPage.UPSCALER, MenuPage.FRAME_GEN, MenuPage.MORE)) {
            val p = popoverPlacement(page, g)!!
            assertEquals("$page", tileCenterX(page.barItem()!!, g), p.left + p.caretX, .01f)
        }
    }

    @Test
    fun theRingIsA186BoxCenteredOnItsTileAndReachesAbove() {
        for (item in DockGeometry.PC_ITEMS) assertEquals(tileCenterX(item), ringLeft(item) + c.RING / 2f, 0f)
        assertEquals(-18f, RING_TOP, 0f)
        // The focused tile at 1.12 is 168 wide: the ring is 9 px outside it
        assertEquals(9f, (c.RING - c.TILE * c.FOCUS_SCALE) / 2f, .001f)
    }

    @Test
    fun aPopoverSitsAboveItsOwnTileWithTheCaretPointingAtIt() {
        val touch = DockGeometry(c.STAGE_WIDTH, c.POPOVER_MARGIN, compact = false, items = DockGeometry.items(console = false, touch = true))
        for (g in listOf(DockGeometry.Standard, touch)) for (page in MenuPage.entries.filter { it.barItem() in g.items }) {
            val placement = popoverPlacement(page, g)!!
            val tile = tileCenterX(page.barItem()!!, g)
            // The caret is where the tile is, whatever the card had to move to stay inside the stage
            assertEquals("$page caret", tile, placement.left + placement.caretX, .01f)
            assertTrue("$page left ${placement.left}", placement.left >= c.POPOVER_MIN_LEFT)
            assertTrue("$page right", placement.left + placement.width <= c.POPOVER_MAX_RIGHT)
            assertTrue("$page caret inset", placement.caretX >= c.CARET_MIN_INSET && placement.caretX <= placement.width - c.CARET_MIN_INSET)
        }
        assertEquals(0f, popoverWidth(MenuPage.MAIN), 0f)
        assertNull(popoverPlacement(MenuPage.MAIN))
    }

    @Test
    fun theWidthsOfThePrototypeHold() {
        assertEquals(780f, popoverWidth(MenuPage.BRIGHTNESS), 0f)
        assertEquals(860f, popoverWidth(MenuPage.BITRATE), 0f)
        assertEquals(980f, popoverWidth(MenuPage.UPSCALER), 0f)
        for (page in listOf(MenuPage.MORE, MenuPage.KEYS, MenuPage.COMMANDS, MenuPage.MOUSE, MenuPage.RUMBLE)) assertEquals(920f, popoverWidth(page), 0f)
    }

    @Test
    fun pagesOpenedFromMoreAreAnchoredOverTheMoreTile() {
        for (page in listOf(MenuPage.KEYS, MenuPage.COMMANDS, MenuPage.MOUSE, MenuPage.RUMBLE, MenuPage.MORE)) {
            val placement = popoverPlacement(page)!!
            assertEquals("$page", tileCenterX(BarItem.MORE), placement.left + placement.caretX, .01f)
            assertEquals(popoverPlacement(MenuPage.MORE), placement)
        }
    }

    @Test
    fun theCardIsKeptInsideTheStageAndTheCaretOffItsCorners() {
        // A tile near the left end: the card stops at the margin (120) and the caret moves left inside it
        assertEquals(120f, popoverLeft(200f, 980f), 0f)
        assertEquals(200f - 120f, caretCenterX(200f, 120f, 980f), 0f)
        // Near the right end: it stops 120 from the right edge
        assertEquals(1800f - 920f, popoverLeft(1750f, 920f), 0f)
        // In the middle: centered on the anchor
        assertEquals(960f - 430f, popoverLeft(960f, 860f), 0f)
        // An anchor right at the card's corner is pulled in to 72
        assertEquals(72f, caretCenterX(100f, 120f, 800f), 0f)
        assertEquals(800f - 72f, caretCenterX(5000f, 120f, 800f), 0f)
        assertEquals(380f, caretCenterX(500f, 120f, 800f), 0f)
    }

    @Test
    fun theSideMarginsAreTheTopMarginAndEveryPageKeepsThem() {
        assertEquals(c.POPOVER_MARGIN, c.POPOVER_MIN_LEFT, 0f)
        assertEquals(c.STAGE_WIDTH - c.POPOVER_MARGIN, c.POPOVER_MAX_RIGHT, 0f)
        // A card at its height limit: its top edge is the margin below the stage's top
        assertEquals(c.POPOVER_MARGIN, popoverCardBottom(1080f) - popoverMaxHeight(1080f), 0f)
        assertEquals(614f, popoverMaxHeight(1080f), 0f)
        // A taller stage (16:10, 4:3) lets the card grow by the extra height, with the same margin and the same distance from the bottom
        assertEquals(734f, popoverMaxHeight(1200f), 0f)
        assertEquals(974f, popoverMaxHeight(1440f), 0f)
        assertEquals(c.POPOVER_MARGIN, popoverCardBottom(1440f) - popoverMaxHeight(1440f), 0f)
        assertEquals(1440f - c.POPOVER_BOTTOM - c.CARET_HEIGHT, popoverCardBottom(1440f), 0f)
        for (page in MenuPage.entries.filter { it != MenuPage.MAIN }) {
            val placement = popoverPlacement(page)!!
            val left = placement.left
            val right = c.STAGE_WIDTH - (placement.left + placement.width)
            assertTrue("$page left $left", left >= c.POPOVER_MARGIN - .001f)
            assertTrue("$page right $right", right >= c.POPOVER_MARGIN - .001f)
        }
        // Pushed against the right edge (the Disconnect tile): the gap to the edge is the gap to the top
        val atEdge = popoverLeft(tileCenterX(BarItem.DISCONNECT), popoverWidth(MenuPage.MORE))
        assertEquals(c.POPOVER_MARGIN, c.STAGE_WIDTH - (atEdge + popoverWidth(MenuPage.MORE)), 0f)
        // and the caret still points at the tile
        assertEquals(tileCenterX(BarItem.DISCONNECT), atEdge + caretCenterX(tileCenterX(BarItem.DISCONNECT), atEdge, popoverWidth(MenuPage.MORE)), .01f)
    }

    @Test
    fun theCaretTipClearsTheRingOfTheSunkTile() {
        val cardBottom = c.STAGE_HEIGHT - c.POPOVER_BOTTOM - c.CARET_HEIGHT
        val tip = cardBottom + c.CARET_HEIGHT
        val sunkRingTop = c.DOCK_TOP + c.DOCK_SHIFT + RING_TOP
        assertEquals(734f, cardBottom, 0f)
        assertTrue("tip $tip ring $sunkRingTop", tip < sunkRingTop)
        assertEquals(12f, sunkRingTop - tip, 1f)
    }

    @Test
    fun theUpscalerCardFollowsItsPearlInsetBetweenItsTwoHeights() {
        // The Odin (16:9): Sharpen only's card, and Pearl's with Supersampling's two inset rows
        val closed = popoverCardHeight(3, 1080f, subtitle = true)
        val open = popoverCardHeight(3, 1080f, subtitle = true, insetRows = 2)
        assertEquals(481.2f, closed, .01f)
        assertTrue(open > closed && open <= popoverMaxHeight(1080f))
        assertEquals(closed, upscalerCardHeight(0f, true, 1080f), 0f)
        assertEquals(open, upscalerCardHeight(1f, true, 1080f), 0f)
        assertEquals((closed + open) / 2f, upscalerCardHeight(.5f, true, 1080f), .01f)
        // The spring passing its end never takes the card past the shared limit, on a stage where Pearl's card reaches it
        val low = 900f
        assertEquals(popoverMaxHeight(low), popoverCardHeight(3, low, subtitle = true, insetRows = 2), 0f)
        assertEquals(popoverMaxHeight(low), upscalerCardHeight(1.02f, true, low), 0f)
        // Uncapped (no supersampling), the open inset adds the list's gap and its Neural model row inside its 6 px padding
        assertEquals(8f + 6f + 72f + 6f, upscalerCardHeight(1f, false, 1080f) - upscalerCardHeight(0f, false, 1080f), .01f)
    }

    @Test
    fun everyPageKeepsItsNaturalHeightUpToOneSharedLimitAndTheRowsScrollBeyondIt() {
        // A five-row page (the Upscaler page had one more row once) is 607.2 tall and fits the limit without scrolling
        assertEquals(607.2f, popoverCardHeight(5, 1080f), .01f)
        assertTrue(popoverFits(5, 1080f))
        assertTrue(popoverFits(4, 1080f))
        // Small pages stay small
        assertEquals(30f + 64f + 12f + rowsHeight(2) + 18f + popoverHelpHeight() + 24f, popoverCardHeight(2, 1080f), .01f)
        assertTrue(popoverCardHeight(2, 1080f) < popoverCardHeight(4, 1080f))
        // The More page, centered on its tile, ends exactly the margin from the stage's right edge
        val more = popoverPlacement(MenuPage.MORE)!!
        assertEquals(c.POPOVER_MARGIN, c.STAGE_WIDTH - (more.left + more.width), 0f)
        // More has 11 rows (with Mouse mode): the card stops at the shared limit and the rows scroll
        assertTrue(!popoverFits(11, 1080f))
        assertEquals(popoverMaxHeight(1080f), popoverCardHeight(11, 1080f), 0f)
        assertEquals(72f * 11 + 8f * 10, rowsHeight(11), 0f)
        assertEquals(0f, rowsHeight(0), 0f)
        // No page is ever taller than the limit
        for (rows in 0..20) assertTrue(popoverCardHeight(rows, 1080f) <= popoverMaxHeight(1080f))
        // The rows area keeps room for at least four rows beside the fixed header and help
        val fixed = c.POPOVER_PADDING_Y + c.POPOVER_HEAD_HEIGHT + c.POPOVER_GAP_AFTER_HEAD + c.POPOVER_HELP_GAP + popoverHelpHeight() + c.POPOVER_PADDING_BOTTOM
        assertTrue(popoverMaxHeight(1080f) - fixed >= rowsHeight(4))
    }

    @Test
    fun theHelpBoxesReserveTheirLines() {
        assertEquals(24f * 1.4f * 2f, popoverHelpHeight(), .01f)
        assertEquals(28f * 1.4f * 3f, captionHeight(), .01f)
    }

    @Test
    fun theCaptionSitsBelowTheLabelsAndEndsOnTheStage() {
        assertEquals(236.8f, captionTop(), .01f)
        for (lines in 1..2) {
            val g = DockGeometry.forStage(com.limelight.shell.ui.StageMetrics(1f, 1920f, 1080f, com.limelight.shell.ui.StageShape.STANDARD), labelLines = lines)
            assertEquals(lines, g.labelLines)
            // Labels on two lines push the caption down by their second line, and it still ends on the stage
            assertEquals(captionTop() + (lines - 1) * c.LABEL_SIZE * c.LABEL_LINE_HEIGHT, captionTop(g), .01f)
            assertTrue("lines $lines", c.DOCK_TOP + captionTop(g) + captionHeight() <= c.STAGE_HEIGHT)
            // The sunk dock (a popover is open) keeps both lines of its labels on the stage
            assertTrue("sunk lines $lines", c.DOCK_TOP + g.dockShift + g.tile + c.LABEL_GAP + c.LABEL_FOCUS_SHIFT +
                lines * c.LABEL_SIZE * c.LABEL_LINE_HEIGHT <= c.STAGE_HEIGHT)
        }
        // One line keeps the prototype's dock itself
        assertTrue(DockGeometry.forStage(com.limelight.shell.ui.StageMetrics(1f, 1920f, 1080f, com.limelight.shell.ui.StageShape.STANDARD)) === DockGeometry.Standard)
    }

    private val statuses = listOf(UpscalerStatus.OFF, UpscalerStatus.ON) + UpscalerMode.values().map { UpscalerStatus.on(it) } +
        listOf(UpscalerStatus.STARTING, UpscalerStatus.STOPPING, UpscalerStatus.UNAVAILABLE)

    private val problems = mutableListOf<String>()

    private fun assertFits(what: String, text: String, lineChars: Int, maxLines: Int) {
        val body = helpLineText(text)
        val lines = wrappedLineCount(body, lineChars)
        if (body.isBlank()) problems += "Empty help for $what"
        else if (lines > maxLines) problems += "Help for $what needs $lines lines (max $maxLines at $lineChars characters):\n$body"
    }

    @After
    fun everyHelpFits() {
        assertTrue("${problems.size} help texts do not fit:\n\n" + problems.joinToString("\n\n"), problems.isEmpty())
    }

    @Test
    fun everyHelpTheCaptionCanShowFitsItsThreeLines() {
        val chars = captionLineChars()
        for (item in BarItem.entries) for (supersampling in listOf(false, true)) for (status in statuses) {
            val key = circleHelpKey(item, supersampling)
            assertFits("tile $key ($status)", captionUnitsKept(streamMenuHelp(res, key, status, 0, 0)), chars, c.CAPTION_LINES)
        }
    }

    @Test
    fun theCaptionKeepsANumberWithItsUnit() {
        val nb = '\u00A0'
        assertEquals("Best with a game at 60${nb}fps; 30${nb}fps shows artefacts.", captionUnitsKept("Best with a game at 60 fps; 30 fps shows artefacts."))
        assertEquals("4.85${nb}ms and 30${nb}%", captionUnitsKept("4.85 ms and 30 %"))
        // Czech and other scripts: a letter of any language follows the number
        assertEquals("při 60${nb}snímcích", captionUnitsKept("při 60 snímcích"))
        // Two numbers in a row and a number at the end stay breakable
        assertEquals("1920 1080", captionUnitsKept("1920 1080"))
        assertEquals("version 2", captionUnitsKept("version 2"))
    }

    @Test
    fun everyHelpAPopoverCanShowFitsItsReservedLines() {
        val footerKeys = mapOf(
            MenuPage.MORE to listOf("More", "Zoom", MoreRow.RUMBLE, MoreRow.MOUSE, "Send clipboard", MoreRow.CREATE),
            MenuPage.DISPLAY to listOf("Zoom", "Screen brightness", MoreRow.VIDEO_SCALE_MODE),
            MenuPage.VISUALS to MoreRow.AMBIENT_ROWS,
            MenuPage.CONTROLLER to listOf(MoreRow.RUMBLE, MoreRow.RUMBLE_INTENSITY,
                MoreRow.GYRO, MoreRow.GYRO_DISABLED, MoreRow.GYRO_AIM, MoreRow.GYRO_AIM_H, MoreRow.GYRO_AIM_V),
            MenuPage.INPUT to listOf(MoreRow.MOUSE, "Touch sensitivity",
                MoreRow.ANDROID_KEYBOARD, MoreRow.KEYS),
            MenuPage.PC to listOf("Send clipboard", "Get clipboard", MoreRow.COMMANDS, "Task manager"),
            MenuPage.CONSOLE to listOf(MoreRow.CREATE, MoreRow.XBOX_BUTTON, MoreRow.MICROPHONE),
            // The labels of key combinations and commands come from the user and the host
            MenuPage.KEYS to listOf("Send keys", "Keys: Ctrl + Alt + Delete", "Keys: " + "K".repeat(40)),
            MenuPage.COMMANDS to listOf("Commands", "Command: Restart the game", "Command: " + "C".repeat(80)),
            MenuPage.OVERLAY to listOf(MenuKey.OVERLAY_ON, MenuKey.OVERLAY_MODE, MenuKey.OVERLAY_SIZE),
            MenuPage.BRIGHTNESS to listOf("Screen brightness"),
            MenuPage.BITRATE to listOf("Bitrate", "Apply bitrate"),
            MenuPage.UPSCALER to listOf("Upscaling", "Supersampling on", "Supersampling quality", "Mode", "Sharpness"),
            MenuPage.MOUSE to listOf("Touchscreen mode", "Local mouse cursor"),
            MenuPage.FRAME_GEN to listOf(MenuKey.FRAME_GEN_ON, MenuKey.MULTIPLIER),
            MenuPage.TOUCH to listOf(MenuKey.TOUCH),
            // Rumble feel page
            MenuPage.RUMBLE to listOf("Rumble feel") + RumblePresets.values().map { StreamMenuHelp.rumbleKey(it) },
            MenuPage.TOUCH_RUMBLE to RumblePresets.values().map { StreamMenuHelp.rumbleKey(it) },
        )
        assertEquals(MenuPage.entries.filter { it != MenuPage.MAIN }.toSet(), footerKeys.keys)
        // DELOS Geranos' rows say what Settings says of them, each choice its own
        val choices = mapOf("list_geranos_layout" to listOf("clean", "action", "gamepad"), "list_geranos_pins" to listOf("none", "shoulders", "dpad", "both"),
            "list_geranos_main" to listOf("a", "x", "rt"), "list_geranos_camera" to listOf("stick", "mouse"),
            "list_rumble_feel" to RumblePresets.values().map { it.value })
        for ((key, value) in com.limelight.binding.input.geranos.GeranosPrefs.DEFAULTS + mapOf("list_rumble_feel" to "", "seekbar_vibrate_fallback_strength" to 100)) for (v in choices[key] ?: listOf(value)) {
            val help = touchControlHelp(res, key, v)
            // Longer than the box, it travels through it (AutoScrollingHelp)
            assertNotEquals("$key $v", "", help)
        }
        for ((page, keys) in footerKeys) {
            val chars = popoverHelpLineChars(page)
            for (key in keys) for (status in statuses) for (mode in 0..4) for (mouse in 0..5) {
                assertFits("$page/$key ($status, mode $mode, mouse $mouse)", streamMenuHelp(res, key, status, mode, mouse), chars, HELP_LINES)
            }
            assertFits("$page default", streamMenuHelp(res, pageHelpKey(page), statuses.last(), 0, 0), chars, HELP_LINES)
        }
    }

    @Test
    fun aFailedBitrateChangeExplainsItselfInTheHelp() {
        val reasons = listOf(
            BitrateFailure.NOT_CONNECTED, BitrateFailure.UNSUPPORTED, BitrateFailure.DENIED, BitrateFailure.UNCONFIRMED,
            BitrateFailure.rejected(null), BitrateFailure.rejected("x".repeat(500)),
        ).map { it.text(res) }
        for (reason in reasons) {
            assertEquals(reason, streamMenuHelp(res, "Apply bitrate", UpscalerStatus.ON, 0, 0, reason))
            assertFits("bitrate failure", reason, popoverHelpLineChars(MenuPage.BITRATE), HELP_LINES)
        }
        assertTrue(BitrateFailure.rejected("x".repeat(500)).text(res).length < 100)
        // Without a failure the row has its own help
        assertEquals(StreamMenuHelp.description(res, "Apply bitrate"), streamMenuHelp(res, "Apply bitrate", UpscalerStatus.ON, 0, 0))
    }

    @Test
    fun aVeryLongCommandNameIsCutInItsHelp() {
        val help = StreamMenuHelp.description(res, "Command: " + "C".repeat(80))
        assertTrue(help, help.contains("C".repeat(35) + "\u2026"))
        assertTrue(help, !help.contains("C".repeat(36)))
        assertTrue(StreamMenuHelp.description(res, "Command: Sleep the PC").contains("Sleep the PC on the PC"))
    }

    @Test
    fun theApplyRowSaysWhatTheHostAnsweredOnTheRight() {
        assertNull(bitrateStatusText(res, false, null))
        assertEquals("Applying\u2026", bitrateStatusText(res, true, null))
        assertEquals("Applying\u2026", bitrateStatusText(res, true, BitrateResult.Accepted(50000)))
        assertEquals("Accepted 50 Mbps", bitrateStatusText(res, false, BitrateResult.Accepted(50000)))
        assertEquals("Limited by the host to 80 Mbps", bitrateStatusText(res, false, BitrateResult.Limited(80000)))
        assertEquals("Failed", bitrateStatusText(res, false, BitrateResult.Failed(BitrateFailure.DENIED)))
    }

    @Test
    fun theUpscalerTileShowsOneWordOfTheRenderersStatus() {
        assertEquals("On", UpscalerStatus.on(UpscalerMode.PEARL).pillText(res))
        assertEquals("On", UpscalerStatus.ON.pillText(res))
        assertEquals("Off", UpscalerStatus.OFF.pillText(res))
        assertEquals("Starting", UpscalerStatus.STARTING.pillText(res))
        assertEquals("Stopping", UpscalerStatus.STOPPING.pillText(res))
        assertEquals("Unavailable", UpscalerStatus.UNAVAILABLE.pillText(res))
    }

    @Test
    fun theUpscalerStatusReadsAsTheRendererUsedToSayIt() {
        assertEquals("Off", UpscalerStatus.OFF.statusText(res))
        assertEquals("On", UpscalerStatus.ON.statusText(res))
        assertEquals("On: Pearl", UpscalerStatus.on(UpscalerMode.PEARL).statusText(res))
        assertEquals("On: Sharpen only", UpscalerStatus.on(UpscalerMode.SHARPEN_ONLY).statusText(res))
        assertEquals("Starting", UpscalerStatus.STARTING.statusText(res))
        assertEquals("Stopping", UpscalerStatus.STOPPING.statusText(res))
        assertEquals("Unavailable; direct rendering is active", UpscalerStatus.UNAVAILABLE.statusText(res))
    }

    @Test
    fun theOnOffSwitchWaitsOnlyWhileTheOutputStageIsRebuilt() {
        assertTrue(UpscalerStatus.STARTING.isChanging)
        assertTrue(UpscalerStatus.STOPPING.isChanging)
        for (status in listOf(UpscalerStatus.OFF, UpscalerStatus.ON, UpscalerStatus.UNAVAILABLE) + UpscalerMode.values().map { UpscalerStatus.on(it) }) {
            assertFalse(status.toString(), status.isChanging)
        }
        assertEquals(UpscalerStatus.on(UpscalerMode.PEARL), UpscalerStatus.on(UpscalerMode.PEARL))
        assertNotEquals(UpscalerStatus.on(UpscalerMode.PEARL), UpscalerStatus.on(UpscalerMode.SHARPEN_ONLY))
        assertEquals(UpscalerStatus.ON, UpscalerStatus.on(null))
    }

    @Test
    fun everyKeyOfTheMenuHasHelpUnlessItsHelpComesFromElsewhere() {
        // These rows show help of another source: the Mouse mode row the catalog's choice, the Bitrate recommendation row
        // the link guidance, and Apply / Enabled use the help of the row they stand for (MenuKey.APPLY_BITRATE, UPSCALING)
        val elsewhere = setOf(MenuKey.TOUCHSCREEN_MODE, MenuKey.APPLY, MenuKey.ENABLED, RECOMMENDED_ROW)
        val keys = (MenuKey::class.java.declaredFields + MoreRow::class.java.declaredFields)
            .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.also { f -> f.isAccessible = true }.get(null) as String }
            .filter { it !in elsewhere } + RumblePresets.values().map { StreamMenuHelp.rumbleKey(it) }
        // the tiles and rows are known by 25 or more keys: a failing reflection would make the loop below vacuous
        assertTrue(keys.size >= 25)
        for (key in keys) {
            assertNotEquals("no help string for the menu key \"$key\" (stream_help_${com.limelight.shell.settings.slug(key)})", "", StreamMenuHelp.description(res, key))
        }
    }

    @Test
    fun theKeyboardAndRumbleHelpPlaceTheButtonNamesWhereTheTextSaysThem() {
        val keyboard = StreamMenuHelp.description(res, MenuKey.KEYBOARD)
        assertTrue(keyboard, keyboard.contains("A types, Start closes"))
        assertTrue(StreamMenuHelp.description(res, MoreRow.RUMBLE).endsWith("B goes back."))
    }

    @Test
    fun theHelpLineJoinsParagraphsOnOneLine() {
        assertEquals("Closes this menu.", helpLineText("Closes this menu."))
        assertEquals("On: SGSR2-DV (Normal) \u00B7 Applies live.", helpLineText("On: SGSR2-DV (Normal)\n\nApplies live."))
        assertEquals("Reuses frames. Applies live.", helpLineText("Reuses frames.\n\nApplies live."))
        assertEquals("", helpLineText("\n \n"))
    }

    @Test
    fun gyroSmoothingRowIsShownWhereTheSettingIsAndItsHelpSaysWhyItIsDisabled() {
        assertTrue(gyroSmoothingShown(33, hasDeviceSensors = false))
        assertTrue(gyroSmoothingShown(30, hasDeviceSensors = true))
        assertFalse(gyroSmoothingShown(30, hasDeviceSensors = false))
        assertEquals(MoreRow.GYRO, gyroSmoothingHelpKey(true))
        assertEquals(MoreRow.GYRO_DISABLED, gyroSmoothingHelpKey(false))
        assertNotEquals("", StreamMenuHelp.description(res, MoreRow.GYRO))
        assertTrue(StreamMenuHelp.description(res, MoreRow.GYRO_DISABLED).contains("Settings"))
    }

    @Test
    fun everyTileAndEveryPageHasHelp() {
        val circles = listOf("Resume", "Keyboard", "Overlay", "Brightness", "Bitrate", "DELOS Pearl", "Supersampling", "Touch controls", "More", "Disconnect", "Quit game")
        // The mouse page's help comes from the settings catalog (the active mode), not from StreamMenuHelp
        val pages = MenuPage.entries.filter { it != MenuPage.MOUSE }.map { pageHelpKey(it) }
        for (key in circles + pages) {
            assertNotEquals("no help for $key", "", StreamMenuHelp.description(res, key))
        }
    }

    @Test
    fun everyPageHasATitleAndTheRowsOfMoreThatOpenPagesAreNamed() {
        for (page in MenuPage.entries.filter { it != MenuPage.MAIN }) {
            assertNotEquals("$page", "", pageTitle(res, page, supersampling = false))
        }
        // The header is the product's name whether it upscales or supersamples (the tile says which)
        for (supersampling in listOf(false, true)) {
            assertEquals("DELOS Pearl", pageTitle(res, MenuPage.UPSCALER, supersampling))
        }
        for (page in MenuPage.entries.filter { it.parent() == MenuPage.MORE }) {
            assertTrue("$page has no row in More", page.openedByRow() != null)
        }
    }

    // ---- Motion: the delays and durations of the prototype's variables ----

    @Test
    fun theEntranceStaggersTheTilesBy42AndTheRingEntersWithItsTile() {
        assertEquals(100, StreamMenuMotion.tileDelay(0))
        assertEquals(100 + 8 * 42, StreamMenuMotion.tileDelay(8))
        assertTrue("the last of ten tiles", StreamMenuMotion.tileDelay(9) + Motion.ENTER <= StreamMenuMotion.ENTER_TOTAL)
        assertEquals(StreamMenuMotion.tileDelay(3) + 140, StreamMenuMotion.labelDelay(3))
        assertEquals(496, StreamMenuMotion.LABEL_DURATION)
        // The caption is now last; the ring no longer extends the entrance with its own delay.
        assertEquals(520 + 620, StreamMenuMotion.ENTER_TOTAL)
    }

    @Test
    fun theDockRingAndEveryTargetTileUseTheSameEntranceDelayDurationAndCurve() {
        for (index in BarItem.entries.indices) {
            val delay = StreamMenuMotion.tileDelay(index)
            for (time in 0..StreamMenuMotion.ENTER_TOTAL) {
                val expected = Motion.progress(time.toFloat(), delay, Motion.ENTER, com.limelight.shell.ui.EaseSpring)
                assertEquals(expected, StreamMenuMotion.tileProgress(time.toFloat(), index), 0f)
                if (time <= delay) assertEquals(0f, StreamMenuMotion.tileProgress(time.toFloat(), index), 0f)
                if (time >= delay + Motion.ENTER) assertEquals(1f, StreamMenuMotion.tileProgress(time.toFloat(), index), 0f)
            }
        }
    }

    @Test
    fun theExitStartsWithTheLastTileAndTheMenuClosesEightyMillisecondsAfterIt() {
        assertEquals(0, StreamMenuMotion.exitDelay(9))
        assertEquals(72, StreamMenuMotion.exitDelay(0))
        assertEquals(72 + 240, StreamMenuMotion.EXIT_TOTAL)
        assertEquals(240 + 80, StreamMenuMotion.CLOSE)
        assertTrue(StreamMenuMotion.EXIT_TOTAL <= StreamMenuMotion.CLOSE)
    }

    @Test
    fun thePrototypeDurationsHoldAfterMovingToTheSharedMotion() {
        val m = Motion
        assertEquals(620, m.ENTER)
        assertEquals(240, m.EXIT)
        assertEquals(420, m.FOCUS)
        assertEquals(560, m.RING)
        assertEquals(640, StreamMenuMotion.DOCK)
        assertEquals(560, m.POP_IN)
        assertEquals(240, m.POP_OUT)
        assertEquals(46, m.STAGGER_ROW)
        assertEquals(120, m.ROW_DELAY)
        assertEquals(420, m.ROW_IN)
        assertEquals(18f, m.RISE, 0f)
        assertEquals(420, m.CAPTION)
        assertEquals(280, m.FADE)
        assertEquals(336, m.CARD_FADE_IN)
        assertEquals(190f, m.GEO_STIFFNESS, 0f)
        assertEquals(.8f, m.GEO_DAMPING, 0f)
        assertEquals(c.POPOVER_HIDDEN_SCALE, m.POP_FROM_SCALE, 0f)
        assertEquals(c.FOCUS_SCALE, 1.12f, 0f)
    }

    @Test
    fun aConsoleHasNoKeyboardAndSleepsWhereAPcQuits() {
        assertEquals(listOf(BarItem.RESUME, BarItem.OVERLAY, BarItem.BRIGHTNESS, BarItem.BITRATE, BarItem.UPSCALER, BarItem.MORE, BarItem.DISCONNECT, BarItem.QUIT),
            DockGeometry.items(console = true))
        val sides = com.limelight.shell.side.PlatformSide.entries
        assertEquals("each side has its own word and its own help for it", listOf(sides.size, sides.size),
            listOf(sides.map(::quitLabel).toSet().size, sides.map { consoleHelp(MenuKey.QUIT_GAME, it) }.toSet().size))
        assertEquals("the cloud has one way out, and it quits the game", listOf(BarItem.MORE, BarItem.QUIT), DockGeometry.items(console = true, leavingQuits = true).takeLast(2))
        assertEquals(listOf(com.limelight.R.string.xbox_menu_quit_game, com.limelight.R.string.xbox_menu_help_quit_game),
            listOf(quitLabel(sides.last(), leavingQuits = true), consoleHelp(MenuKey.QUIT_GAME, sides.last(), leavingQuits = true)))
        assertEquals("what is the same on a console keeps the general help", null, consoleHelp(MenuKey.MORE, sides.last()))
    }
}
