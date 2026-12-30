package com.limelight.shell.screens

import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

/**
 * The user's layout rules for the settings family, held on every stage the layout sheets are taken in (tools/layout/shapes.txt): the six
 * compact ones (Thor bottom, RG DDS top and bottom, Retroid Pocket Mini, a 1:1 panel, Pocket Micro), 16:9, 4:3 and 21:9.
 */
class FamilyLayoutTest {
    private fun stage(width: Float, height: Float, compact: Boolean) =
        StageMetrics(dpPerPx = .43f, stageWidth = width, stageHeight = height, shape = if (compact) StageShape.COMPACT else StageShape.STANDARD)

    private val compact = listOf(stage(1099f, 957f, true), stage(1488f, 893f, true), stage(1191f, 893f, true), stage(1108f, 831f, true), stage(1051f, 1051f, true), stage(1082f, 722f, true))
    private val micro = compact.last()
    private val standard = stage(1920f, 1080f, false)
    private val wide = listOf(standard, stage(1920f, 1440f, false), stage(2520f, 1080f, false))

    private fun name(stage: StageMetrics) = "${stage.stageWidth.roundToInt()}x${stage.stageHeight.roundToInt()}"

    // The description dock

    /**
     * The family's limits are the content area's (docs/DESIGN_SYSTEM.md L1–L3) at every interface size and with a cutout: the title (the compact
     * tab row) 48 px under the status bar with the header pills' focus reach, the list and the panel 48 px above the hint bar.
     */
    @Test fun theSettingsFamilyStartsAndEndsAtTheContentArea() {
        for (size in TestPanels.SIZES) for (panel in listOf(TestPanels.ODIN, TestPanels.THOR)) {
            val stage = panel.metrics(size, StageInsets(top = 30f, bottom = 20f))
            val n = "${name(stage)} ${stage.shape} at $size"
            // The bars are zoomed by BarZoom
            val zoom = com.limelight.shell.ui.BarZoom.DEFAULT
            assertEquals(n, 30f + (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * zoom + ScreenInsets.GAP_TOP + FocusSpacing.PILL.reach(PILL_HEIGHT), SettingsLayout.top(stage), .001f)
            assertEquals(n, 20f + (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * zoom + ScreenInsets.GAP_BOTTOM, SettingsLayout.bottom(stage), .001f)
            assertTrue("$n list top ${SettingsLayout.listTop(stage)}, header row ends ${SettingsLayout.top(stage) + SettingsLayout.TABS_HEIGHT}",
                SettingsLayout.listTop(stage) > SettingsLayout.top(stage) + SettingsLayout.TABS_HEIGHT)
            // The per-game header row starts where the settings' does; its banner holds it
            assertEquals(n, SettingsLayout.top(stage), GameSettingsLayout.headTop(stage), 0f)
            assertTrue(n, GameSettingsLayout.bannerHeight(stage) >= GameSettingsLayout.headTop(stage) + GameSettingsLayout.headHeight(stage))
            // The artwork's info strip ends at the content area's bottom, its grid starts under its toolbar
            assertTrue(n, ArtworkLayout.gridY(stage) > ArtworkLayout.toolbarY(stage) + ArtworkLayout.TOOLBAR_HEIGHT - .01f)
        }
    }

    @Test fun theDockIsAboutAQuarterOfTheStageAndTallerThanBefore() {
        compact.forEach { stage ->
            val dock = HelpDockLayout.height(stage.stageHeight)
            assertTrue("${name(stage)} dock $dock", dock in HelpDockLayout.MIN_HEIGHT..HelpDockLayout.MAX_HEIGHT)
            assertTrue("${name(stage)} dock $dock is over the old 168", dock > 168f)
            assertTrue("${name(stage)} dock $dock is a quarter at most", dock <= stage.stageHeight * .25f + .5f || dock == HelpDockLayout.MIN_HEIGHT)
        }
        assertEquals(239.25f, HelpDockLayout.height(957f), .01f)
        assertEquals(262.75f, HelpDockLayout.height(1051f), .01f)
        assertEquals(270f, HelpDockLayout.height(1440f), .01f)
    }

    /**
     * The lists above a dock: where their first row starts (under the tabs and the first section's heading in Settings, under the banner's
     * header per game, under the title and a heading in Debug info) and the hint bar's room under the dock.
     */
    private class Listing(val screen: String, val rowsTop: Float, val bottom: Float)

    private fun listings(stage: StageMetrics) = listOf(
        Listing("settings", SettingsLayout.listTop(stage) + 14f + SettingsLayout.SECTION_HEADING, SettingsLayout.bottom(stage)),
        Listing("game", GameSettingsLayout.listTop(stage) + GameSettingsLayout.COMPACT_LIST_INNER_TOP, SettingsLayout.bottom(stage)),
        Listing("debug", DebugLayout.compactListTop(stage) + 14f + SettingsLayout.SECTION_HEADING, SettingsLayout.bottom(stage)),
    )

    private fun dock(stage: StageMetrics, list: Listing) = HelpDockLayout.height(stage.stageHeight, list.rowsTop, list.bottom, SettingsLayout.tallRow(stage))

    private fun rows(stage: StageMetrics, list: Listing) = HelpDockLayout.wholeRows(stage.stageHeight, list.rowsTop, list.bottom, SettingsLayout.tallRow(stage))

    /**
     * The content area's gaps to the status bar and the hint bar (docs/DESIGN_SYSTEM.md L1) leave the 950 px stages two whole rows above a
     * 210 px dock at the default interface size; a third needs a layout variant (L6), not a smaller gap.
     */
    @Test fun theDockIsNeverUnder210AndTheListKeepsTwoWholeRowsWhereTheStageHasTheRoom() {
        compact.forEach { stage ->
            listings(stage).forEach {
                val dock = dock(stage, it)
                assertTrue("${name(stage)} ${it.screen} dock $dock", dock >= (if (stage.stageHeight < HelpDockLayout.SHORT_STAGE) 168f else 210f) && dock <= 270f)
                // The list keeps 16 px to the dock and the dock ends at the hint bar's room
                assertTrue(stage.stageHeight - it.bottom - dock - HelpDockLayout.LIST_GAP > it.rowsTop)
                if (stage.stageHeight >= 950f) assertTrue("${name(stage)} ${it.screen} shows ${rows(stage, it)} whole rows", rows(stage, it) >= 2)
            }
        }
    }

    /**
     * The stages under about 950 px high cannot hold a 210 px dock and three whole rows 18 px apart (the rows' focus spacing; the 893 px ones
     * are 46, 9 and 28 px short in Settings, per game and Debug info): the dock's height is the user's request, so the list shows fewer whole
     * rows with the next one fading over the dock.
     */
    @Test fun theShortStagesKeepTheDockAt210AndShowWhatRowsFit() {
        val rowsAt = { stage: StageMetrics -> listings(stage).map { rows(stage, it) } }
        // With the content area's gaps (L1) the short stages show one or two whole rows; the Pocket Micro's Settings and Debug info lists show
        // none above the dock (they scroll under it): that stage needs a layout variant (L6)
        assertEquals(listOf(1, 2, 1), rowsAt(compact[1]))
        assertEquals(listOf(1, 1, 1), rowsAt(compact[3]))
        assertEquals(listOf(0, 1, 0), rowsAt(micro))
        listOf(compact[3] to 210f, micro to 168f).forEach { (stage, expected) ->
            listings(stage).forEach { assertEquals("${it.screen} dock ${name(stage)}", expected, dock(stage, it), .01f) }
        }
    }

    @Test fun theDocksBodyHoldsTwoLinesOfHelpAtLeast() {
        // A line of the dock's help: 23 px text and a line height of 1.45
        val line = 23f * 1.45f
        compact.forEach { stage ->
            listings(stage).forEach {
                val body = HelpDockLayout.bodyHeight(dock(stage, it))
                assertTrue("${name(stage)} ${it.screen} body $body", body >= 2f * line)
            }
        }
    }

    @Test fun theLegendSitsInTheHeaderOnlyWhenTheWholeNameFitsBesideIt() {
        val inner = 1099f - 2f * 48f - 2f * HelpDockLayout.PAD_X
        val legend = 300f
        assertTrue(HelpDockLayout.legendInHeader(inner, 400f, legend))
        val widest = inner - HelpDockLayout.DISC - HelpDockLayout.TITLE_GAP - HelpDockLayout.LEGEND_GAP - legend
        assertTrue(HelpDockLayout.legendInHeader(inner, widest, legend))
        assertFalse(HelpDockLayout.legendInHeader(inner, widest + 1f, legend))
    }

    // Tab rows

    @Test fun aTabRowIsCentredOnTheStageWhileItStaysInsideTheContent() {
        (compact + wide).forEach { stage ->
            val margin = SettingsLayout.margin(stage)
            val row = 700f
            val x = TabRowLayout.x(stage.stageWidth, row, SHOULDER_OUTSET, margin, stage.stageWidth - margin)
            assertEquals("${name(stage)} left and right of the row", x, stage.stageWidth - (x + row), .001f)
        }
    }

    @Test fun aTvTabRowMovesOnlyForATabThatIsNotSeenWhole() {
        // A 2000 px row in a 1000 px room, 56 px to spare
        fun goTo(offset: Float, start: Float, end: Float) = TabRowLayout.intoView(offset, start, end, 1000f, 56f, 2000f)
        assertEquals(300f, goTo(300f, 500f, 700f), 0f)
        assertEquals(356f, goTo(0f, 1100f, 1300f), 0f)
        assertEquals(144f, goTo(400f, 200f, 400f), 0f)
        assertEquals(0f, goTo(400f, 0f, 200f), 0f)
        assertEquals(1000f, goTo(0f, 1800f, 2000f), 0f)
        assertEquals(444f, goTo(0f, 500f, 1600f), 0f)
        assertEquals(0f, TabRowLayout.intoView(0f, 500f, 700f, 1000f, 56f, 800f), 0f)
    }

    @Test fun aTabRowThatWouldLeaveTheContentIsFlushWithItsRightEdge() {
        // The compact settings: the tabs beside the search circle
        compact.forEach { stage ->
            val margin = SettingsLayout.margin(stage)
            val right = stage.stageWidth - margin - SettingsLayout.searchSize(stage) - SettingsLayout.SEARCH_GAP
            listOf(600f, 760f, 820f, 900f).forEach { row ->
                val x = TabRowLayout.x(stage.stageWidth, row, SHOULDER_OUTSET, margin, right)
                val centred = (stage.stageWidth - row) / 2f
                val visibleRight = x + row - SHOULDER_OUTSET
                if (x == centred) assertTrue("${name(stage)} $row centred clear of the circle", visibleRight <= right)
                else assertEquals("${name(stage)} $row flush against the circle's room", right, visibleRight, .001f)
                // Nothing in between
                assertTrue(x == centred || x == TabRowLayout.flushRight(row, SHOULDER_OUTSET, right))
            }
        }
        // A row narrow enough is centred on every compact stage: the search circle stays clear of it
        compact.forEach { stage ->
            val margin = SettingsLayout.margin(stage)
            val right = stage.stageWidth - margin - SettingsLayout.searchSize(stage) - SettingsLayout.SEARCH_GAP
            assertEquals((stage.stageWidth - 700f) / 2f, TabRowLayout.x(stage.stageWidth, 700f, SHOULDER_OUTSET, margin, right), .001f)
        }
    }

    /** 16:9 settings: the row is 12 px wider than the content and has always been centred (L1 begins 6 px before the title): it stays so, untightened. */
    @Test fun aRowThatOverhangsTheContentByAFewPixelsStaysCentredAndKeepsItsWidth() {
        val natural = 1632f + 2f * SHOULDER_OUTSET
        val p = TabRowLayout.place(1920f, natural, SHOULDER_OUTSET, 150f, 1770f)
        assertEquals(natural, p.width, .001f)
        assertEquals((1920f - natural) / 2f, p.x, .001f)
        assertFalse(p.scrolls)
    }

    /** Not compact: a Settings row 40 px wider than its content (both badges, all tabs) stays centred on the stage, unclipped and unscrolled. */
    @Test fun aRoomyStageNeverScrollsARowThatFitsTheStage() {
        listOf(1920f, 2520f, 1920f).forEach { stageWidth ->
            val natural = 1700f
            val p = TabRowLayout.place(stageWidth, natural, SHOULDER_OUTSET, 150f, stageWidth - 150f.coerceAtMost(150f), centred = true, spill = true)
            assertFalse(p.scrolls)
            assertEquals((stageWidth - natural) / 2f, p.x, .001f)
        }
        // Artwork (flush right): the R1 badge's edge on the content's right edge, nothing scrolled
        val a = TabRowLayout.place(1920f, 1500f, SHOULDER_OUTSET, 150f, 1770f, centred = false, spill = true)
        assertFalse(a.scrolls)
        assertEquals(1770f, a.x + a.width - SHOULDER_OUTSET, .001f)
        // A row wider than the stage still scrolls
        assertTrue(TabRowLayout.place(1920f, 2000f, SHOULDER_OUTSET, 150f, 1770f, centred = true, spill = true).scrolls)
    }

    /** A row wider than its room neither tightens nor overhangs nor runs left of the content: it scrolls in the room between the edges. */
    @Test fun aRowWiderThanItsRoomScrollsBetweenTheContentsEdges() {
        (compact + wide).forEach { stage ->
            val margin = SettingsLayout.margin(stage)
            val right = stage.stageWidth - margin
            listOf(true, false).forEach { centred ->
                val room = right - margin
                val p = TabRowLayout.place(stage.stageWidth, room + 2f * SHOULDER_OUTSET + 400f, SHOULDER_OUTSET, margin, right, centred)
                assertTrue("${name(stage)} scrolls", p.scrolls)
                assertEquals("${name(stage)} left edge", margin, p.x + SHOULDER_OUTSET, .001f)
                assertEquals("${name(stage)} right edge", right, p.x + p.width - SHOULDER_OUTSET, .001f)
                assertTrue("never negative", p.x >= 0f)
            }
        }
        // The counterexample of the review: 1830 wide against 150..1770 has the room, not x = -50
        val p = TabRowLayout.place(1920f, 1830f, SHOULDER_OUTSET, 150f, 1770f, centred = false)
        assertTrue(p.scrolls)
        assertEquals(140f, p.x, .001f)
        // Just under the overhang that is allowed stays unscrolled
        assertFalse(TabRowLayout.place(1920f, 1640f + 2f * SHOULDER_OUTSET - 8f, SHOULDER_OUTSET, 150f, 1770f).scrolls)
        assertTrue(TabRowLayout.place(1920f, 1640f + 2f * SHOULDER_OUTSET + 8f, SHOULDER_OUTSET, 150f, 1770f).scrolls)
    }

    @Test fun theArtworkTabsEndExactlyAtTheContentsRightEdge() {
        wide.forEach { stage ->
            val right = stage.stageWidth - SettingsLayout.margin(stage)
            listOf(820f, 905.5f, 1050f).forEach { row ->
                val x = TabRowLayout.flushRight(row, SHOULDER_OUTSET, right)
                assertEquals("${name(stage)} R1's edge", right, x + row - SHOULDER_OUTSET, .001f)
            }
        }
        // 16:9: the R1 badge ended near x 1705 before, the Filter pill at 1770
        assertEquals(1770f, TabRowLayout.flushRight(880f, SHOULDER_OUTSET, 1770f) + 880f - SHOULDER_OUTSET, .001f)
    }

    // The Artwork grid

    private class Kind(val name: String, val ratio: Float, val columns: Int, val compactMin: Float, val compactMax: Float = Float.MAX_VALUE)

    private val kinds = listOf(
        Kind("cover", 600f / 900f, 7, ArtworkLayout.COVER_MIN, ArtworkLayout.COVER_MAX), Kind("wide", 920f / 430f, 4, ArtworkLayout.WIDE_MIN),
        Kind("hero", 1920f / 620f, 3, ArtworkLayout.HERO_MIN), Kind("logo", 2f, 5, ArtworkLayout.LOGO_MIN),
    )

    private fun compactGrid(stage: StageMetrics, kind: Kind): ArtGrid {
        val width = stage.stageWidth - 2f * SettingsLayout.margin(stage)
        val viewport = ArtworkLayout.viewport(stage, ArtworkLayout.hasInfo(width, stage))
        return ArtGridLayout.compact(width, viewport, kind.ratio, kind.compactMin, kind.compactMax)
    }

    /** The columns of a stage that is not compact, as `ArtTab.columnsFor` counts them. */
    private fun wideGrid(stage: StageMetrics, kind: Kind): ArtGrid =
        ArtGridLayout.grid(stage.stageWidth - 300f, kind.ratio, (kind.columns * (stage.stageWidth - 200f) / 1720f).roundToInt().coerceAtLeast(1))

    private fun grids(): List<Triple<String, StageMetrics, ArtGrid>> =
        compact.flatMap { stage -> kinds.map { Triple("${name(stage)} ${it.name}", stage, compactGrid(stage, it)) } } +
            wide.flatMap { stage -> kinds.map { Triple("${name(stage)} ${it.name}", stage, wideGrid(stage, it)) } }

    @Test fun theRoomBetweenTilesIsTheFocusSpacingRulesOnBothAxes() {
        grids().forEach { (name, _, grid) ->
            val needX = ArtGridLayout.LOOK.minGap(grid.tileWidth)
            val needY = ArtGridLayout.LOOK.minGap(grid.tileHeight)
            assertTrue("$name gap ${grid.gapX} of $needX", grid.gapX >= needX - .01f)
            assertTrue("$name row gap ${grid.gapY} of $needY", grid.gapY >= needY - .01f)
            assertTrue("$name gaps of 28 px at least", grid.gapX >= ArtGridLayout.MIN_GAP - .01f && grid.gapY >= ArtGridLayout.MIN_GAP - .01f)
            // So the focused tile's ring keeps 8 px clear of a focused neighbour's on every side
            assertTrue("$name ring ${grid.ringX}", 2f * grid.ringX + FocusSpacing.CLEAR <= grid.gapX + .01f)
            assertTrue("$name ring ${grid.ringY}", 2f * grid.ringY + FocusSpacing.CLEAR <= grid.gapY + .01f)
        }
    }

    @Test fun theTilesAndTheirGapsFillTheContentWidthAndKeepTheOuterMargin() {
        grids().forEach { (name, stage, grid) ->
            val width = stage.stageWidth - 2f * SettingsLayout.margin(stage)
            assertEquals("$name fills", width + 2f * grid.overhang, grid.columns * grid.tileWidth + (grid.columns - 1) * grid.gapX, .01f)
            // Layout rule 2: the outer margin stays 48 px or more
            assertTrue("$name margin", SettingsLayout.margin(stage) - grid.overhang >= SettingsLayout.COMPACT_MARGIN - .01f)
        }
        // The compact margin has nothing to give: the compact grids fill the content's width exactly
        compact.forEach { stage -> kinds.forEach { assertEquals(0f, compactGrid(stage, it).overhang, .01f) } }
        compact.forEach { stage -> kinds.forEach { assertEquals(it.ratio, compactGrid(stage, it).let { g -> g.tileWidth / g.tileHeight }, .0001f) } }
    }

    @Test fun theFirstRowKeepsItsFocusSpacingUnderTheToolbarAndTheFilterStrip() {
        compact.forEach { stage ->
            kinds.forEach { kind ->
                val grid = compactGrid(stage, kind)
                assertTrue("${name(stage)} ${kind.name}", grid.padTop - grid.ringY >= ArtGridLayout.BLOCK_GAP - .001f)
                assertTrue("${name(stage)} ${kind.name} under the tile's spacing", grid.padTop >= ArtGridLayout.LOOK.minGap(grid.tileHeight) - .001f)
                assertTrue("${name(stage)} ${kind.name} under the pills' spacing", grid.padTop >= FocusSpacing.PILL.minGap(ArtworkLayout.TOOLBAR_HEIGHT) - .001f)
            }
        }
        // Not compact: the strip breathes under the toolbar; the grid starts 4 px under the strip at rest and pads its first row by 46 px,
        // enough while the strip has moved down by all it opens
        val stripToRow = ArtworkLayout.WIDE_GRID_BELOW_TOOLBAR + ArtworkLayout.WIDE_GRID_PAD - (ArtworkLayout.WIDE_STRIP_BELOW_TOOLBAR + ArtworkLayout.STRIP_HEIGHT) -
            ArtworkLayout.WIDE_STRIP_GAP.opening(1f, 1f)
        wide.forEach { stage ->
            kinds.forEach { kind ->
                val grid = wideGrid(stage, kind)
                assertTrue(stripToRow - grid.ringY >= ArtGridLayout.BLOCK_GAP)
                assertTrue("${name(stage)} ${kind.name}", stripToRow >= ArtGridLayout.LOOK.minGap(grid.tileHeight))
            }
        }
    }

    @Test fun theFocusedTilesGlowEndsInsideTheGridsViewport() {
        grids().forEach { (name, stage, grid) ->
            // The grid's box is the stage's width and the tiles are padded in by the margin, so nothing but the screen's own edge is there to
            // cut the glow: the widest compact tiles (the backgrounds, two of them on a row) send the last 8 px of its blur past the 48 px margin
            assertTrue("$name glow ${grid.glowSide} at the side", grid.glowSide <= SettingsLayout.margin(stage) - grid.overhang + 8f)
            assertTrue("$name glow under the last row", grid.glowBottom <= grid.padBottom)
            // The compact viewport starts 8 px under the toolbar: the first row's glow still ends inside it
            assertTrue("$name glow above the first row", grid.glowTop <= grid.padTop - ArtworkLayout.GRID_INSET)
        }
        wide.forEach { stage -> kinds.forEach { kind -> assertTrue(wideGrid(stage, kind).let { it.glowTop <= ArtworkLayout.WIDE_GRID_PAD && it.glowBottom <= 96f }) } }
    }

    /**
     * The covers are 190 to 210 px wide where the stage's height holds a focused row of them whole (the room left over goes into the gaps):
     * under the content area's gaps (L1) and the zoomed bars the 1051 px stage. The others take smaller ones (the 1191 × 893 stage 188),
     * never under 72 % of 190.
     */
    @Test fun theCompactCoversAreAboutTwoHundredWideWhereTheStageIsTallEnough() {
        listOf(compact[4]).forEach { stage ->
            val grid = compactGrid(stage, kinds[0])
            assertTrue("${name(stage)} cover ${grid.tileWidth}", grid.tileWidth in ArtworkLayout.COVER_MIN..ArtworkLayout.COVER_MAX + .01f)
            // The gaps take what the cap leaves: more than the rule needs, the rows' own spacing under it
            assertTrue("${name(stage)} gap ${grid.gapX}", grid.gapX >= 38f)
        }
        // The columns: the 1051 px stage four, the 1488 x 893 one six, the 957 px one five (its viewport is shorter with the zoomed bars)
        assertEquals(mapOf("1051x1051" to 4, "1488x893" to 6, "1099x957" to 5),
            listOf(compact[4], compact[1], compact[0]).associate { name(it) to compactGrid(it, kinds[0]).columns })
        compact.forEach { stage ->
            kinds.forEach { kind -> assertTrue("${name(stage)} ${kind.name}", compactGrid(stage, kind).tileWidth >= kind.compactMin * ArtGridLayout.SHORT_SHARE - .01f) }
            assertTrue("${name(stage)} never over the cap", compactGrid(stage, kinds[0]).tileWidth <= ArtworkLayout.COVER_MAX + .01f)
        }
    }

    /**
     * The rule's gaps never make a compact tile smaller: 1191 x 893 took 6, 4, 3 and 5 columns of 158, 248, 338 and 194 px before them
     * (its covers, 4 of 210 before the zoomed bars, are 5 of 188.5 now: the shorter viewport, [aViewportTooShortForARowTakesSmallerTilesDownToTheFloor]).
     */
    @Test fun theCompactGridTakesAColumnFewerRatherThanSmallerTiles() {
        val expected = listOf(5 to 188.5f, 3 to 335.0f, 2 to 519.4f, 4 to 243.9f)
        val actual = kinds.map { kind -> compactGrid(compact[2], kind).let { it.columns to Math.round(it.tileWidth * 10f) / 10f } }
        assertEquals(expected, actual)
    }

    /**
     * A focused row shows whole with its ring and with its glow or a peek of the next row under it on every compact stage, but for the covers
     * of the stages under 950 px and every kind on the Pocket Micro: with the content area's gaps (L1) their row has no room for the peek,
     * and the Pocket Micro's covers not even for the ring. Those stages need a layout variant of the grid (L6).
     */
    @Test fun aFocusedRowShowsWholeWithAPeekOfTheNextOnEveryCompactStage() {
        compact.forEach { stage ->
            val width = stage.stageWidth - 2f * SettingsLayout.margin(stage)
            val viewport = ArtworkLayout.viewport(stage, ArtworkLayout.hasInfo(width, stage))
            kinds.forEach { kind ->
                val grid = compactGrid(stage, kind)
                val covers = kind == kinds[0]
                if (stage != micro || !covers) assertTrue("${name(stage)} ${kind.name} ring", grid.padTop + grid.tileHeight + grid.ringY <= viewport)
                if (stage.stageHeight >= 950f || (!covers && stage != micro)) assertTrue("${name(stage)} ${kind.name} needs ${grid.rowRoom} of $viewport", grid.rowRoom <= viewport)
                assertTrue(grid.rowRoom >= grid.padTop + grid.tileHeight + grid.gapY + ArtGridLayout.PEEK - .01f)
            }
        }
    }

    /** Under the content area's gaps the stages under 950 px high have no room for the info strip. */
    @Test fun onlyTheShortStagesHaveNoRoomForTheInfoStrip() {
        val without = setOf(compact[1], compact[2], compact[3], micro)
        val expected = compact.associate { name(it) to (it !in without) }
        val actual = compact.associate { stage -> name(stage) to ArtworkLayout.hasInfo(stage.stageWidth - 2f * SettingsLayout.margin(stage), stage) }
        assertEquals(expected, actual)
    }

    @Test fun aViewportTooShortForARowTakesSmallerTilesDownToTheFloor() {
        val normal = ArtGridLayout.compact(986f, 400f, 2f / 3f, ArtworkLayout.COVER_MIN, ArtworkLayout.COVER_MAX)
        val short = ArtGridLayout.compact(986f, 330f, 2f / 3f, ArtworkLayout.COVER_MIN, ArtworkLayout.COVER_MAX)
        assertTrue(normal.tileWidth <= ArtworkLayout.COVER_MAX + .01f)
        assertTrue(short.columns > normal.columns)
        assertTrue(short.padTop + short.tileHeight + short.ringY <= 330f)
        // Nothing under 72 % of the kind's least width, however short the viewport is
        val shortest = ArtGridLayout.compact(986f, 100f, 2f / 3f, ArtworkLayout.COVER_MIN, ArtworkLayout.COVER_MAX)
        assertTrue(shortest.tileWidth >= ArtworkLayout.COVER_MIN * ArtGridLayout.SHORT_SHARE - .01f)
    }

    @Test fun sixteenByNineKeepsItsColumnsAndTilesWithTheRulesGaps() {
        val expected = listOf(7 to 203.8f, 4 to 373.2f, 3 to 506.4f, 5 to 293.9f)
        kinds.forEachIndexed { i, kind ->
            val grid = wideGrid(standard, kind)
            assertEquals(kind.name, expected[i].first, grid.columns)
            assertEquals(kind.name, expected[i].second, grid.tileWidth, .1f)
        }
        // Before: 32.2 and 38.3, which left a focused cover's ring short of a focused neighbour's by 5 px; 37.2 kept only 22.6 px of focus air. The 150 px margin gives the 19 px
        assertEquals(38.6f, wideGrid(standard, kinds[0]).gapX, .1f)
        assertEquals(43.3f, wideGrid(standard, kinds[0]).gapY, .1f)
        assertEquals(19.1f, wideGrid(standard, kinds[0]).overhang, .1f)
    }

    @Test fun theArtworkSheetRowsKeepTheFocusSpacing() {
        assertTrue(ArtworkLayout.SHEET_ROWS.gap >= ArtworkLayout.SHEET_ROWS.minGap)
    }

    // The Artwork toolbar

    @Test fun theChipDropsItsCountBeforeTheNameIsCut() {
        assertTrue(ArtToolbarLayout.showsCount(inner = 400f, nameWidth = 120f, countWidth = 130f, gap = 16f))
        assertTrue(ArtToolbarLayout.showsCount(inner = 266f, nameWidth = 120f, countWidth = 130f, gap = 16f))
        assertFalse(ArtToolbarLayout.showsCount(inner = 265f, nameWidth = 120f, countWidth = 130f, gap = 16f))
    }

    @Test fun theSearchPillTakesTheLongestLabelThatFits() {
        val labels = listOf(300f, 150f, 85f)
        assertEquals(0, ArtToolbarLayout.label(available = 1000f, fixed = 700f, labels = labels))
        assertEquals(1, ArtToolbarLayout.label(available = 1000f, fixed = 701f, labels = labels))
        assertEquals(2, ArtToolbarLayout.label(available = 1000f, fixed = 851f, labels = labels))
        // Nothing fits (the filter chips scroll): the shortest
        assertEquals(2, ArtToolbarLayout.label(available = 1000f, fixed = 5000f, labels = labels))
    }

}
