package com.limelight.shell.screens

import com.limelight.shell.ui.BarZoom
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home on a compact stage (`HomeCompact.layout`): the gaps the user asked for hold on every compact stage, the covers keep their ratio and a second game shows. */
class HomeCompactLayoutTest {
    private val c = HomeCompact

    /** The compact stages of the handhelds at the Automatic size (docs/HANDHELD_DEVICES.md): Thor bottom, RG DDS top and bottom, Retroid Pocket Mini, a 1:1 panel, Pocket Micro. */
    private val handhelds = listOf(1099f to 957f, 1488f to 893f, 1191f to 893f, 1108f to 831f, 1051f to 1051f, 1082f to 722f)

    /** Every compact stage of the handhelds and the standard panels at every interface size (a larger interface makes the Odin's stage compact). */
    private val stages = (TestPanels.ALL + TestPanel("RG DDS top", 1200f, 720f, 300f) + TestPanel("RG DDS bottom", 960f, 720f, 300f))
        .flatMap { panel -> TestPanels.SIZES.map { panel.plan(it) } }.filter { it.shape == StageShape.COMPACT }.map { it.stageWidth to it.stageHeight }

    private fun name(stage: Pair<Float, Float>) = "${stage.first.toInt()}x${stage.second.toInt()}"

    @Test
    fun theBlocksFollowEachOtherFromTheStatusBarToTheHintBar() {
        for (stage in stages) {
            val l = c.layout(stage.first, stage.second)
            val n = name(stage)
            // The bars' visible content, zoomed by BarZoom
            assertEquals("$n status bar", (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * BarZoom.DEFAULT, l.statusBottom, .01f)
            assertEquals("$n hint bar", stage.second - (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * BarZoom.DEFAULT, l.hintTop, .01f)
            assertTrue("$n order", l.statusBottom <= l.titleTop && l.titleBottom <= l.infoTop && l.infoBottom <= l.coverTop && l.coverBottom <= l.hintTop)
            // The four gaps, the three blocks and the two ring reaches fill the room between the bars exactly
            val used = l.statusGap + l.titleBox + l.titleGap + l.infoHeight + l.chipsGap + 2f * l.ringReach + l.coverHeight + l.hintGap
            assertEquals("$n fills the room", l.hintTop - l.statusBottom, used, .05f)
        }
    }

    @Test
    fun theGapsTheUserAskedFor() {
        for (stage in stages) {
            val l = c.layout(stage.first, stage.second)
            val n = name(stage)
            // The content area's gap to both bars (docs/DESIGN_SYSTEM.md L1), at least 16 from the title to the info row
            assertTrue("$n status bar to title ${l.statusGap}", l.statusGap >= c.GAP_STATUS - .05f)
            assertTrue("$n title to the info row ${l.titleGap}", l.titleGap >= c.GAP_TITLE - .05f)
            // The left-over room grows the gap above the title and the one under it by the same
            assertEquals("$n even", l.statusGap - c.GAP_STATUS, l.titleGap - c.GAP_TITLE, .01f)
            assertTrue("$n chips to the focused cover's ring ${l.chipsGap}", l.chipsGap >= 24f - .05f)
            assertTrue("$n ring to the hint bar ${l.hintGap}", l.hintGap >= c.GAP_HINT - .05f)
            // The left-over room is not piled above the title: the gap above the covers and the one under them get four times as much
            assertTrue("$n more above the covers than above the title", l.chipsGap - 24f >= (l.statusGap - c.GAP_STATUS) * 4f - .05f)
            assertTrue("$n more under the covers than above the title", l.hintGap - c.GAP_HINT >= (l.statusGap - c.GAP_STATUS) * 4f - .05f)
            // The title box holds the title's line and at most the logo's 120
            assertTrue("$n title box ${l.titleBox}", l.titleBox >= 64f - .01f && l.titleBox <= 160f + .01f)
        }
    }

    @Test
    fun theInfoRowIsAsTallAsTheBlockBesideTheBadgesOnEveryHandheldStage() {
        for (stage in stages) {
            val l = c.layout(stage.first, stage.second)
            val n = name(stage)
            // The block (StatLines.row high) sits beside the badges: no row of its own is reserved
            assertTrue("$n beside", !l.blockAbove)
            assertEquals("$n info row", c.blockHeight, l.infoHeight, .01f)
        }
    }

    @Test
    fun theBlockHasGenerousAirBeforeTheFirstBadge() {
        // Generous air between the block and the first pill; there is no divider between them
        assertTrue(c.BLOCK_GAP_X in 28f..32f)
    }

    @Test
    fun onAVeryNarrowStageTheBlockStandsAboveTheBadgesAndStillFits() {
        // The block's widest form, 30 and 160 of badges: under that (and the 144 of margins) it goes above
        assertEquals(460f + 30f + 160f, c.BESIDE_WIDTH, .01f)
        assertTrue(c.blockAbove(c.BESIDE_WIDTH - 1f))
        assertTrue(!c.blockAbove(c.BESIDE_WIDTH))
        val narrow = c.layout(2f * Compact.SIDE + c.BESIDE_WIDTH - 1f, 1080f)
        val wide = c.layout(2f * Compact.SIDE + c.BESIDE_WIDTH, 1080f)
        assertTrue("above", narrow.blockAbove && !wide.blockAbove)
        assertEquals(c.infoHeight(true), narrow.infoHeight, .01f)
        assertEquals(c.blockHeight + c.BLOCK_ABOVE_GAP + c.CHIP_ROW, narrow.infoHeight, .01f)
        assertTrue("gaps: ${narrow.statusGap} ${narrow.chipsGap} ${narrow.hintGap}", narrow.statusGap >= 16f - .05f && narrow.chipsGap >= 24f - .05f && narrow.hintGap >= 28f - .05f)
    }

    @Test
    fun theRingIsTheFocusedCoversGrowthAndItsRing() {
        // A 450 px cover at 1.055 grows 12.375 px up and down; the 10 px ring grows with it
        assertEquals(12.375f + 10.55f, c.ringReach(450f), .001f)
        for (stage in stages) {
            val l = c.layout(stage.first, stage.second)
            assertEquals(c.ringReach(l.coverHeight), l.ringReach, .001f)
        }
    }

    @Test
    fun theCoverIsNeverNeedlesslyHugeAndNeverUnderTheFloor() {
        for (stage in stages) {
            val l = c.layout(stage.first, stage.second)
            val n = name(stage)
            assertEquals("$n the cover keeps 2:3", 450f * l.coverScale, l.coverHeight, .01f)
            assertTrue("$n at most 0.40 of the height: ${l.coverHeight}", l.coverHeight <= stage.second * .40f + .01f)
            assertTrue("$n not larger than the prototype's", l.coverScale <= 1f)
            // No minimum but the floor: the comfortable gaps come first and the cover takes what is left (the 722-high stage: the floor). Only where
            // the floor and the least gaps do not fit together (with the streaming-time block's room) the cover gives way, down to the hard floor
            val gapsFit = l.statusGap >= 16f - .05f && l.hintGap >= 28f - .05f && l.chipsGap >= 24f - .05f
            assertTrue("$n at least the floor: ${l.coverScale}", l.coverScale >= c.FLOOR - .0002f || (gapsFit && l.coverScale >= c.HARD_FLOOR))
        }
    }

    @Test
    fun aSecondGameIsAlwaysClearlyThere() {
        for (stage in stages) {
            val l = c.layout(stage.first, stage.second)
            val s = l.coverScale
            val tile = c.TILE * s
            // The focused wide cover (its left edge on the side margin, grown), a whole cover and at least a third of the next one are in
            // sight: the cover size is reckoned with the prototype's gaps and a PEEK_EDGE, which the wider focus-rule gaps take back
            val shown = stage.first - (Compact.SIDE + c.WIDE * c.FOCUS_SCALE * s + c.coverGap(s) + tile + c.coverGap(s))
            assertTrue("${name(stage)} shows $shown of a $tile cover", shown >= tile / 3f - .5f)
            // The focused first cover's ring (10 px beyond its edge) keeps the 48 px margin
            assertTrue("${name(stage)} ring margin", c.rowStart(s) - c.WIDE * s * (c.FOCUS_SCALE - 1f) - c.ringReach(0f) >= 48f)
        }
    }

    @Test
    fun aFocusedCoverKeepsItsRingOffItsNeighbour() {
        // focusEffects' look: 1.055 and a 10 px ring that grows with the cover; the wide first cover grows to the left only, so a 300 px
        // cover's reach is the one toward a neighbour
        assertEquals(FocusSpacing.TILE, c.COVER.look)
        assertEquals(c.TILE, c.COVER.size, 0f)
        assertEquals(45.6f, c.COVER.minGap, .001f)
        assertTrue(c.COVER.gap >= c.COVER.minGap)
        for (s in listOf(.3f, .45f, .5f, .6f, .7f, .8f, 1f)) {
            assertTrue("scale $s gap ${c.coverGap(s)}", c.coverGap(s) >= c.COVER.look.minGap(c.TILE * s) - .001f)
            assertTrue("scale $s never under the prototype's gap scaled", c.coverGap(s) >= c.COVER.gap * s)
        }
        // The prototype's size: 46; at 0.6 the ring, which does not shrink with the cover, and the focus air set it (46 scaled would be
        // 27.6): 15.5 reach and 24
        assertEquals(46f, c.coverGap(1f), .001f)
        assertEquals(39.5f, c.coverGap(.6f), .01f)
        for (s in listOf(.3f, .45f, .6f, .8f, 1f)) {
            assertTrue("scale $s air", c.COVER.look.air(c.TILE * s, c.coverGap(s)) >= FocusSpacing.AIR - .001f)
        }
    }

    @Test
    fun theNumbersOfTheSixStages() {
        // Cover scale: the width rule where the stage is tall for its width, the comfortable gaps on the lower ones, the least gaps on the
        // lowest (all with the content area's 64 / 56 px to both bars' visible content)
        // (with the zoomed bars the 893 and 831 px stages give up some of their covers: .6991 and .5685 before)
        val expected = mapOf("1099x957" to .6554f, "1488x893" to .646f, "1191x893" to .646f, "1108x831" to .5154f, "1051x1051" to .624f, "1082x722" to .45f)
        assertEquals(expected, handhelds.associate { name(it) to Math.round(c.layout(it.first, it.second).coverScale * 10000f) / 10000f })
        // The lowest stage's cover is at the floor and the least gaps (and the 64 px title box) are kept
        val low = c.layout(1082f, 722f)
        assertTrue(low.titleBox >= 64f - .1f && low.statusGap >= c.GAP_STATUS - .1f && low.chipsGap >= 24f - .1f && low.hintGap >= c.GAP_HINT - .1f)
        // The others give the logo's box its 160 px (a logo up to 140 high)
        for (stage in handhelds.filter { it.second > 800f }) assertEquals(name(stage), 160f, c.layout(stage.first, stage.second).titleBox, .01f)
    }

    @Test
    fun theCutoutMovesTheBars() {
        val l = c.layout(1099f, 957f, safeTop = 30f, safeBottom = 20f)
        assertEquals(30f + (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * BarZoom.DEFAULT, l.statusBottom, .001f)
        assertEquals(957f - 20f - (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * BarZoom.DEFAULT, l.hintTop, .001f)
        assertTrue(l.statusGap >= c.GAP_STATUS && l.hintGap >= c.GAP_HINT)
    }
}
