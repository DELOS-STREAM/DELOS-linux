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
        for (item in BarItem.entries) {
            assertEquals(109f + item.ordinal * 194f, tileLeft(item), 0f)
            assertEquals(tileLeft(item) + 75f, tileCenterX(item), 0f)
        }
    }

    @Test
    fun aPlayStationRowOfEightTilesIsCentredWithoutTheKeyboardTile() {
        val g = DockGeometry.PlayStation
        assertEquals(BarItem.entries - BarItem.KEYBOARD, g.items)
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
        for (item in BarItem.entries) assertEquals(tileCenterX(item), ringLeft(item) + c.RING / 2f, 0f)
        assertEquals(-18f, RING_TOP, 0f)
        // The focused tile at 1.12 is 168 wide: the ring is 9 px outside it
        assertEquals(9f, (c.RING - c.TILE * c.FOCUS_SCALE) / 2f, .001f)
    }

    @Test
    fun aPopoverSitsAboveItsOwnTileWithTheCaretPointingAtIt() {
        for (page in MenuPage.entries.filter { it != MenuPage.MAIN }) {
            val placement = popoverPlacement(page)!!
            val tile = tileCenterX(page.barItem()!!)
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
        // The Odin (16:9, text scale 1.2): Sharpen only's card, and Pearl's capped at the shared limit (its rows scroll)
        val closed = popoverCardHeight(3, 1.2f, 1080f, subtitle = true)
        val open = popoverCardHeight(3, 1.2f, 1080f, subtitle = true, insetRows = 2)
        assertEquals(524.88f, closed, .01f)
        assertEquals(popoverMaxHeight(1080f), open, 0f)
        assertEquals(closed, upscalerCardHeight(0f, true, 1.2f, 1080f), 0f)
        assertEquals(open, upscalerCardHeight(1f, true, 1.2f, 1080f), 0f)
        assertEquals((closed + open) / 2f, upscalerCardHeight(.5f, true, 1.2f, 1080f), .01f)
        // The spring passing its end never takes the card past the shared limit
        assertEquals(popoverMaxHeight(1080f), upscalerCardHeight(1.02f, true, 1.2f, 1080f), 0f)
        // Uncapped (no supersampling, text scale 1.0), the open inset adds the list's gap and its Neural model row inside its 6 px padding
        assertEquals(8f + 6f + 72f + 6f, upscalerCardHeight(1f, false, 1f, 1080f) - upscalerCardHeight(0f, false, 1f, 1080f), .01f)
    }

    @Test
    fun everyPageKeepsItsNaturalHeightUpToOneSharedLimitAndTheRowsScrollBeyondIt() {
        // A five-row page (the Upscaler page had one more row once) is 601.6 tall at
        // text scale 1.0 and fits the limit without scrolling, also at 1.15 (610.8); at 1.3 the three-line help
        // makes it scroll
        assertEquals(601.6f, popoverCardHeight(5, 1f, 1080f), .01f)
        assertTrue(popoverFits(5, 1f, 1080f))
        assertEquals(610.84f, popoverCardHeight(5, 1.15f, 1080f), .01f)
        assertTrue(popoverFits(5, 1.15f, 1080f))
        assertTrue(!popoverFits(5, c.MAX_TEXT_SCALE, 1080f))
        assertTrue(popoverFits(4, c.MAX_TEXT_SCALE, 1080f))
        // Small pages stay small
        assertEquals(30f + 64f + 12f + rowsHeight(2) + 18f + popoverHelpHeight(1f) + 24f, popoverCardHeight(2, 1f, 1080f), .01f)
        assertTrue(popoverCardHeight(2, 1f, 1080f) < popoverCardHeight(4, 1f, 1080f))
        // The More page, centered on its tile, ends exactly the margin from the stage's right edge
        val more = popoverPlacement(MenuPage.MORE)!!
        assertEquals(c.POPOVER_MARGIN, c.STAGE_WIDTH - (more.left + more.width), 0f)
        // More has 11 rows (with Mouse mode): the card stops at the shared limit and the rows scroll
        assertTrue(!popoverFits(11, 1f, 1080f))
        assertEquals(popoverMaxHeight(1080f), popoverCardHeight(11, 1f, 1080f), 0f)
        assertEquals(72f * 11 + 8f * 10, rowsHeight(11), 0f)
        assertEquals(0f, rowsHeight(0), 0f)
        // No page is ever taller than the limit, at any text scale
        for (scale in listOf(1f, 1.15f, 1.3f)) for (rows in 0..20) assertTrue(popoverCardHeight(rows, scale, 1080f) <= popoverMaxHeight(1080f))
        // The rows area keeps room for at least four rows beside the fixed header and help, even at the largest text scale
        val fixed = c.POPOVER_PADDING_Y + c.POPOVER_HEAD_HEIGHT + c.POPOVER_GAP_AFTER_HEAD + c.POPOVER_HELP_GAP + popoverHelpHeight(c.MAX_TEXT_SCALE) + c.POPOVER_PADDING_BOTTOM
        assertTrue(popoverMaxHeight(1080f) - fixed >= rowsHeight(4))
    }

    @Test
    fun theHelpBoxesReserveTheirLinesAtEveryTextScale() {
        assertEquals(2, helpLines(1f))
        assertEquals(2, helpLines(1.15f))
        assertEquals(3, helpLines(1.3f))
        assertEquals(22f * 1.4f * 2f, popoverHelpHeight(1f), .01f)
        assertEquals(22f * 1.3f * 1.4f * 3f, popoverHelpHeight(1.3f), .01f)
        assertEquals(28f * 1.4f * 3f, captionHeight(1f), .01f)
    }

    @Test
    fun theCaptionSitsBelowTheLabelsAndEndsOnTheStageAtEveryTextScale() {
        assertEquals(236.8f, captionTop(1f), .01f)
        for (scale in listOf(1f, 1.15f, c.MAX_TEXT_SCALE)) {
            assertTrue("scale $scale", c.DOCK_TOP + captionTop(scale) + captionHeight(scale) <= c.STAGE_HEIGHT)
        }
    }

    /**
     * The width of the labels in Figtree SemiBold, in em, measured with the font file (Pillow ImageFont, Figtree.ttf at
     * weight 600): what the budget of the tiles' cells is checked with. The upscaler tile is called Upscaler or
     * Supersampling.
     */
    private val labelEm = mapOf(
        "Resume" to 3.63f, "Keyboard" to 4.39f, "Overlay" to 3.55f, "Brightness" to 4.83f, "Bitrate" to 3.07f,
        "Upscaler" to 4.0f, "Supersampling" to 6.78f, "More" to 2.34f, "Disconnect" to 5.14f, "Quit game" to 4.76f,
    )

    @Test
    fun neighbouringLabelsKeepTheirClearanceAtEveryTextScale() {
        val pitch = c.TILE + c.TILE_GAP
        for (scale in listOf(1f, 1.15f, c.MAX_TEXT_SCALE)) for (upscaler in listOf("Upscaler", "Supersampling")) {
            val labels = listOf("Resume", "Keyboard", "Overlay", "Brightness", "Bitrate", upscaler, "More", "Disconnect", "Quit game")
            val widths = labels.map { labelEm.getValue(it) * c.LABEL_SIZE * scale }
            for (i in 0 until widths.size - 1) {
                val clear = pitch - widths[i] / 2f - widths[i + 1] / 2f
                assertTrue("${labels[i]} / ${labels[i + 1]} at $scale: $clear", clear >= 28f)
            }
        }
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
        for (scale in listOf(1f, 1.15f, c.MAX_TEXT_SCALE)) {
            val chars = captionLineChars(scale)
            for (item in BarItem.entries) for (supersampling in listOf(false, true)) for (status in statuses) {
                val key = circleHelpKey(item, supersampling)
                assertFits("tile $key ($status) at $scale", streamMenuHelp(res, key, status, 0, 0), chars, c.CAPTION_LINES)
            }
        }
    }

    @Test
    fun everyHelpAPopoverCanShowFitsItsReservedLines() {
        val footerKeys = mapOf(
            MenuPage.MORE to listOf("More", "Zoom", MoreRow.RUMBLE, MoreRow.MOUSE, "Send clipboard", MoreRow.CREATE),
            MenuPage.DISPLAY to listOf("Zoom", "Screen brightness", MoreRow.VIDEO_SCALE_MODE),
            MenuPage.VISUALS to MoreRow.AMBIENT_ROWS,
            MenuPage.CONTROLLER to listOf(MoreRow.RUMBLE, MoreRow.RUMBLE_INTENSITY,
                MoreRow.GYRO, MoreRow.GYRO_DISABLED, MoreRow.GYRO_AIM, MoreRow.GYRO_AIM_H, MoreRow.GYRO_AIM_V),
            MenuPage.INPUT to listOf(MoreRow.MOUSE, "Touch sensitivity", "On-screen controls",
                MoreRow.OSC_OPACITY, MoreRow.ANDROID_KEYBOARD, MoreRow.KEYS),
            MenuPage.PC to listOf("Send clipboard", "Get clipboard", MoreRow.COMMANDS, "Task manager"),
            MenuPage.CONSOLE to listOf(MoreRow.CREATE, MoreRow.MICROPHONE),
            // The labels of key combinations and commands come from the user and the host
            MenuPage.KEYS to listOf("Send keys", "Keys: Ctrl + Alt + Delete", "Keys: " + "K".repeat(40)),
            MenuPage.COMMANDS to listOf("Commands", "Command: Restart the game", "Command: " + "C".repeat(80)),
            MenuPage.BRIGHTNESS to listOf("Screen brightness"),
            MenuPage.BITRATE to listOf("Bitrate", "Apply bitrate"),
            MenuPage.UPSCALER to listOf("Upscaling", "Supersampling on", "Supersampling quality", "Mode", "Sharpness"),
            MenuPage.MOUSE to listOf("Touchscreen mode", "Local mouse cursor"),
            MenuPage.FRAME_GEN to listOf(MenuKey.FRAME_GEN_ON, MenuKey.MULTIPLIER),
            // Rumble feel page
            MenuPage.RUMBLE to listOf("Rumble feel") + RumblePresets.values().map { StreamMenuHelp.rumbleKey(it) },
        )
        assertEquals(MenuPage.entries.filter { it != MenuPage.MAIN }.toSet(), footerKeys.keys)
        for (scale in listOf(1f, 1.15f, c.MAX_TEXT_SCALE)) for ((page, keys) in footerKeys) {
            val chars = popoverHelpLineChars(page, scale)
            val lines = helpLines(scale)
            for (key in keys) for (status in statuses) for (mode in 0..4) for (mouse in 0..5) {
                assertFits("$page/$key ($status, mode $mode, mouse $mouse) at $scale", streamMenuHelp(res, key, status, mode, mouse), chars, lines)
            }
            assertFits("$page default at $scale", streamMenuHelp(res, pageHelpKey(page), statuses.last(), 0, 0), chars, lines)
        }
    }

    @Test
    fun aFailedBitrateChangeExplainsItselfInTheHelp() {
        val reasons = listOf(
            BitrateFailure.NOT_CONNECTED, BitrateFailure.UNSUPPORTED, BitrateFailure.DENIED, BitrateFailure.UNCONFIRMED,
            BitrateFailure.rejected(null), BitrateFailure.rejected("x".repeat(500)),
        ).map { it.text(res) }
        for (scale in listOf(1f, 1.15f, c.MAX_TEXT_SCALE)) for (reason in reasons) {
            assertEquals(reason, streamMenuHelp(res, "Apply bitrate", UpscalerStatus.ON, 0, 0, reason))
            assertFits("bitrate failure at $scale", reason, popoverHelpLineChars(MenuPage.BITRATE, scale), helpLines(scale))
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
        assertTrue(keyboard, keyboard.contains("A types, B closes"))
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
        val circles = listOf("Resume", "Keyboard", "Overlay", "Brightness", "Bitrate", "DELOS Pearl", "Supersampling", "More", "Disconnect", "Quit game")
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
        assertEquals(0, StreamMenuMotion.exitDelay(8))
        assertEquals(64, StreamMenuMotion.exitDelay(0))
        assertEquals(64 + 240, StreamMenuMotion.EXIT_TOTAL)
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
}
