package com.limelight.shell.ui

import com.limelight.shell.DockGeometry
import com.limelight.shell.StreamMenuLayout
import com.limelight.shell.keyboard.KeyboardMetrics
import com.limelight.shell.screens.ArtGridLayout
import com.limelight.shell.screens.ArtworkLayout
import com.limelight.shell.screens.CreateProfileFit
import com.limelight.shell.screens.HomeCompact
import com.limelight.shell.screens.ChipFocus
import com.limelight.shell.screens.LibraryFilterLayout
import com.limelight.shell.screens.LetterPicker
import com.limelight.shell.screens.OverviewGaps
import com.limelight.shell.screens.TabFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The focus spacing rule (docs/GUI.md, "Focus spacing"): every group of focusable siblings is at least twice its focus look's reach
 * plus 8 px apart, so a focused element's ring and lift never touch its neighbour; and the focus air (docs/DESIGN_SYSTEM.md): the
 * focused element's outer focus edge keeps 24 px from a neighbour at rest and from its own label.
 */
class FocusSpacingTest {
    /** Lists whose rows share one gliding plate and grids of keys: they keep the clear space, not the focus air (owner, 2026-12-15). */
    private val dense = setOf(
        "settings rows", "context menu rows", "row picker options", "letter picker keys", "letter picker keys, compact", "keyboard keys",
        "PlayStation PIN keys",
    )

    /** The groups with a fixed gap, by name. */
    private val groups = mapOf(
        "home covers" to HomeCompact.COVER,
        "circles" to CircleRowLayout.GAP,
        "create profile" to CreateProfileFit.GAP,
        "settings rows" to SETTING_ROWS,
        "context menu rows" to ContextMenuLayout.ROWS,
        "row picker options" to PickerLayout.OPTIONS,
        "letter picker keys" to LetterPicker.KEYS,
        "letter picker keys, compact" to LetterPicker.COMPACT_KEYS,
        "keys to results, compact" to LetterPicker.COMPACT_KEYS_TO_RESULTS,
        "artwork sheet rows" to ArtworkLayout.SHEET_ROWS,
        "overview about" to OverviewGaps.ABOUT,
        "overview media" to OverviewGaps.MEDIA,
        "overview similar" to OverviewGaps.SIMILAR,
        "overview links across" to OverviewGaps.LINKS_ACROSS,
        "overview links down" to OverviewGaps.LINKS_DOWN,
        "stream menu tiles" to StreamMenuLayout.TILES,
        "keyboard keys" to KeyboardMetrics.KEYS,
        "PlayStation PIN keys" to com.limelight.shell.ps.PinKey.KEYS,
    )

    @Test
    fun everyGroupKeepsTwiceItsReachPlusTheClearSpaceBetweenItsElements() {
        val short = groups.filter { (_, group) -> group.gap < group.look.clearGap(group.size) - EPSILON }
            .map { (name, group) -> "$name: gap ${group.gap} < ${group.look.clearGap(group.size)}" }
        assertTrue(short.joinToString("\n"), short.isEmpty())
    }

    @Test
    fun theFocusedEdgeKeepsTheFocusAirFromItsNeighbourAtRest() {
        val tight = groups.filter { (name, group) -> name !in dense && group.air < FocusSpacing.AIR - EPSILON }
            .map { (name, group) -> "$name: air ${group.air}" }
        assertTrue(tight.joinToString("\n"), tight.isEmpty())
        for ((name, group) in groups) if (name !in dense) assertTrue(name, group.gap >= group.minGap - EPSILON)
    }

    /**
     * L11 (owner, 2026-12-30): the drops of the liquid border run into the focus air, but at least 12 px of it stay to a neighbour at rest, a label or a
     * clip; in a dense group they stay clear of the neighbour. The stream menu's border is still.
     */
    @Test
    fun theDropsLeaveTwelvePixelsToTheNeighbourAndTouchNothingInADenseGroup() {
        val tight = (groups - "stream menu tiles").filter { (name, group) -> group.gap - group.look.tip(group.size) < (if (name in dense) 2f else Mercury.AIR) - EPSILON }
            .map { (name, group) -> "$name: ${group.gap - group.look.tip(group.size)}" }
        assertTrue(tight.joinToString("\n"), tight.isEmpty())
        // What breathes open to the focus air: the looks its gaps are made for
        val open = listOf(FocusSpacing.TILE, FocusSpacing.PILL, FIELD_LOOK, DETAILS_LOOK, CircleRowLayout.LOOK, ChipFocus.LOOK, TabFocus.LOOK, OverviewGaps.BUTTONS, FocusSpacing.overview(1.06f, 6f))
        for (look in open) assertTrue("$look: ${look.tip(100f) - look.reach(100f)}", FocusSpacing.AIR - (look.tip(100f) - look.reach(100f)) >= Mercury.AIR - EPSILON)
        // and the clips: a scrolling chip row's room, the room round a list's rows and round a popup's options
        assertTrue(ChipFocus.LOOK.tip(ChipFocus.HEIGHT) <= ChipFocus.ROW_ROOM)
        assertTrue(PickerLayout.OPTION_LOOK.tip(PickerLayout.OPTION) <= PickerLayout.LIST_ROOM)
        assertTrue(SETTING_ROW_LOOK.tip(1000f) - SETTING_ROW_LOOK.reach(1000f) + 13f <= SETTING_LIST_ROOM)
        assertTrue(ContextMenuLayout.ROW_LOOK.tip(ContextMenuLayout.ROW_HEIGHT) <= ContextMenuLayout.ROW_GLOW)
    }

    /** The breathing pairs (docs/DESIGN_SYSTEM.md, "Breathing row") of the screens that place their parts themselves, by name. */
    private val breathing = mapOf(
        "dialog fields" to DIALOG_FIELDS,
        "dialog buttons" to DIALOG_BUTTONS,
        "dialog alternative" to DIALOG_ALTERNATIVE,
        "stream result details" to RESULT_DETAILS,
        "problem card rows" to PROBLEM_ROWS,
        "search field to keys" to LetterPicker.FIELD_TO_KEYS,
        "search field to keys, compact" to LetterPicker.COMPACT_FIELD_TO_KEYS,
        "keys to pills" to LetterPicker.KEYS_TO_PILLS,
        "search circles, compact" to LetterPicker.COMPACT_CIRCLES,
        "artwork sheet header" to ArtworkLayout.SHEET_HEADER,
        "artwork toolbar to strip" to ArtworkLayout.WIDE_STRIP_GAP,
        "artwork tabs to toolbar" to ArtworkLayout.WIDE_TABS,
        "artwork compact rows" to ArtworkLayout.COMPACT_ROWS,
        "PlayStation sign-in" to com.limelight.shell.ps.PsPills.signIn(447f, 610f),
    )

    @Test
    fun everyBreathingPairRestsAtTheFocusAirAndKeepsItInEveryFrame() {
        fun case(look: FocusLook?, size: Float) = look?.let {
            val field = it == FIELD_LOOK
            BreathingTest.Case("$it", it, if (field) Motion.FOCUS else Motion.FOCUS_RING_IN, if (field) Motion.FOCUS else Motion.FOCUS_RING_OUT, listOf(size))
        }
        for ((name, pair) in breathing) {
            assertTrue("$name rests ${pair.rest}", pair.rest >= FocusSpacing.AIR)
            val least = BreathingTest.leastAir(pair, case(pair.before, pair.beforeSize), case(pair.after, pair.afterSize))
            assertTrue("$name: least air $least", least >= FocusSpacing.AIR - EPSILON)
        }
    }

    @Test
    fun aFocusedDockTileKeepsTheFocusAirFromItsLabel() {
        val c = StreamMenuLayout
        val shapes = listOf(StageMetrics(1f, 1920f, 1080f, StageShape.STANDARD)) +
            listOf(960f to 600f, 1280f to 720f, 1600f to 720f).map { (w, h) -> StageMetrics(1f, w, h, StageShape.COMPACT) }
        for (stage in shapes) {
            val g = DockGeometry.forStage(stage)
            val ringBelow = (g.ring - g.tile) / 2f
            assertTrue("$stage", c.LABEL_GAP + c.labelFocusShift(g.tile, g.ring) - ringBelow >= FocusSpacing.AIR - EPSILON)
        }
        assertEquals(18f, c.LABEL_FOCUS_SHIFT, EPSILON)
    }

    @Test
    fun tabsOnATvStandFarEnoughApartForAFocusedOne() {
        // Their callers' least room and the TV's room on both sides hold a focused tab's edge and the focus air: no tab moves aside
        assertEquals(2f * (TabFocus.CALLER_PAD + TabFocus.TV_PAD), TabFocus.TV_REST, 0f)
        for (width in listOf(66f, 160f, 280f, 420f)) {
            assertTrue("tab $width", TabFocus.TV_REST - TabFocus.LOOK.peakReach(width) >= FocusSpacing.AIR - EPSILON)
        }
    }

    @Test
    fun aFocusedAvatarKeepsTheFocusAirFromTheNamesAboveIt() {
        var side = CreateProfileFit.AVATAR * .5f
        while (side <= CreateProfileFit.AVATAR + EPSILON) {
            assertTrue("avatar $side", CircleRowLayout.LOOK.air(side, CreateProfileFit.rowGap(side)) >= FocusSpacing.AIR - EPSILON)
            side += 4f
        }
        assertTrue(CircleRowLayout.LOOK.air(CreateProfileFit.AVATAR, CreateProfileFit.ROW_GAP) >= FocusSpacing.AIR - EPSILON)
    }

    @Test
    fun theReachIsTheGrowthAtTheEdgePlusTheRing() {
        // A 300 px cover at 1.055 with its 5 px band 5 px out, both inside the scaled layer: 8.25 + 10.55
        assertEquals(18.8f, FocusSpacing.TILE.reach(300f), EPSILON)
        assertEquals(45.6f, FocusSpacing.TILE.minGap(300f), EPSILON)
        // The overview's ring is drawn around the scaled bounds: 15.6 growth + 6 + 4
        assertEquals(25.6f, FocusSpacing.overview(1.06f, 6f).reach(520f), EPSILON)
        // No ring: only the growth
        assertEquals(3.36f, FocusLook(1.12f).reach(56f), EPSILON)
        // A ring inside the element reaches inward: a 4 px band 1 px in
        assertEquals(-1f, FocusLook(1f, outset = -5f, band = 4f).reach(60f), EPSILON)
    }

    @Test
    fun theComputedGapsFollowTheRuleAtEveryScale() {
        var s = .3f
        while (s <= 1f + EPSILON) {
            assertTrue("cover gap at $s", HomeCompact.coverGap(s) >= FocusSpacing.TILE.minGap(HomeCompact.TILE * s) - EPSILON)
            if (s >= .62f) {
                assertTrue("circle gap at $s", CircleRowLayout.tightGap(s) >= CircleRowLayout.LOOK.minGap(CircleRowLayout.BIG_CIRCLE * s) - EPSILON)
            }
            s += .01f
        }
        assertEquals(46f, HomeCompact.coverGap(1f), EPSILON)
        var tile = 120f
        while (tile <= 700f) {
            assertTrue("artwork gap at $tile", ArtGridLayout.gap(tile) >= ArtGridLayout.LOOK.minGap(tile) - EPSILON)
            assertTrue("artwork air at $tile", ArtGridLayout.LOOK.air(tile, ArtGridLayout.gap(tile)) >= FocusSpacing.AIR - EPSILON)
            tile += 10f
        }
    }

    @Test
    fun wrappedRowsKeepTheirFocusClearanceVertically() {
        val links = OverviewGaps.LINKS_DOWN
        assertTrue(links.gap >= links.look.minGap(OverviewGaps.LINK_H) - EPSILON)
        assertTrue(ArtworkLayout.SHEET_ROWS.gap >= ChipFocus.BASE_GAP)
        assertTrue(ArtworkLayout.SHEET_ROWS.gap >= ChipFocus.LOOK.minGap(ChipFocus.HEIGHT) - EPSILON)
        for (scale in listOf(.65f, .82f, 1f)) {
            val clearance = (LibraryFilterLayout.SECTION_GAP + LibraryFilterLayout.HEADING_HEIGHT + LibraryFilterLayout.HEADING_GAP) * scale + 2f * ChipFocus.ROW_ROOM
            assertTrue("library rows at $scale", clearance >= ChipFocus.BASE_GAP)
            assertTrue("library focus at $scale", clearance >= ChipFocus.LOOK.minGap(ChipFocus.HEIGHT) - EPSILON)
        }
        // Tags and age badges are labels inside a focusable group, not independently growing controls.
        assertTrue(OverviewGaps.TAG_GAP >= FocusSpacing.CLEAR)
        assertTrue(OverviewGaps.BADGE_GAP >= FocusSpacing.CLEAR)
    }

    private companion object {
        const val EPSILON = .01f
    }
}
