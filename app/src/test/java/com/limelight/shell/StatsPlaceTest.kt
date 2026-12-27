package com.limelight.shell

import com.limelight.binding.input.geranos.GeranosKind
import com.limelight.binding.input.geranos.GeranosLayout
import com.limelight.binding.input.geranos.GeranosPin
import com.limelight.binding.input.geranos.GeranosSettings
import com.limelight.binding.input.geranos.GeranosTouch
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageSizing
import com.limelight.shell.ui.zoomed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The statistics beside DELOS Geranos (design system, L19): never over a control, on every screen, with every layout and size of both. */
class StatsPlaceTest {
    /** A panel [width] x [height] pixels of [ppi] at density [dpi], with a camera [cutout] on its left, pixels. */
    private class Screen(val name: String, val width: Int, val height: Int, val dpi: Int, val ppi: Int, val cutout: Int = 0) {
        val stage: StageMetrics = StagePlanner.plan(width * 160f / dpi, height * 160f / dpi, StageSizing(25.4f / ppi * dpi / 160f, tv = false))
            .let { it.metrics(StageInsets(left = cutout / (width / it.stageWidth))) }

        /** The visible controls, as the overlay's view tells them. */
        fun controls(settings: GeranosSettings, drawer: Boolean): List<StageBox> {
            val stagePerMm = ppi / 25.4f * stage.stageWidth / width
            val inset = stage.safe.left
            val layout = GeranosLayout((width - cutout) * 25.4f / ppi, height * 25.4f / ppi, settings)
            val touch = GeranosTouch(layout)
            if (drawer) layout.controls.first { it.button.name == "MORE" }.let { touch.down(1, it.x, it.y, 0) }
            fun box(x: Float, y: Float, r: Float) = StageBox(inset + (x - r) * stagePerMm, (y - r) * stagePerMm, inset + (x + r) * stagePerMm, (y + r) * stagePerMm)
            val stick = GeranosLayout.STICK * layout.scale
            return layout.controls.filter { touch.shown(it) }.map { box(it.x, it.y, it.radius) } + box(layout.stickX, layout.stickY, stick) +
                if (layout.look) emptyList() else listOf(box(layout.rightX, layout.rightY, stick))
        }
    }

    private val screens = listOf(
        Screen("16:9", 1920, 1080, 369, 319), Screen("20:9 phone", 2400, 1080, 420, 395), Screen("20:9 phone, camera", 2400, 1080, 420, 395, cutout = 96),
        Screen("4:3", 1440, 1080, 369, 319), Screen("small 4:3", 1280, 960, 430, 432), Screen("1240x1080", 1240, 1080, 420, 420),
        Screen("tablet", 2560, 1600, 320, 274),
    )
    private val english = StatsWords("Stats", listOf("Drawn", "Ping", "Total latency", "Frame loss"), listOf("FPS", "Ping", "Latency", "Loss"))
    private val languages = listOf(english, english.copy(tide = true),
        StatsWords("Statistik", listOf("Gerendert", "Ping", "Gesamtlatenz", "Bildverlust"), listOf("FPS", "Ping", "Latenz", "Verlust")))
    private val fullHeight = fullStatsHeight(StatsMetric.entries.toSet())

    private fun layouts(): List<Pair<GeranosSettings, Boolean>> = buildList {
        for (kind in GeranosKind.entries) for (size in listOf(.8f, 1f, 1.3f)) for (touchpad in listOf(false, true)) {
            val settings = GeranosSettings(kind = kind, size = size, touchpad = touchpad)
            add(settings to false)
            if (kind != GeranosKind.CLEAN) continue
            add(settings to true)
            add(settings.copy(pins = setOf(GeranosPin.LB, GeranosPin.RB, GeranosPin.DPAD)) to false)
        }
    }

    private fun place(screen: Screen, compact: Boolean, position: StatsPosition, taken: List<StageBox>, scale: Float = 1f, words: StatsWords = english,
                      height: Float = fullHeight) =
        statsPlace(compact, position, screen.stage.zoomed(scale), STATS_CONTROL_AIR / scale,
            taken.map { StageBox(it.left / scale, it.top / scale, it.right / scale, it.bottom / scale) }, height, words)

    /** Today's place, pixels of the overlay's stage. */
    private fun home(screen: Screen, compact: Boolean, position: StatsPosition, scale: Float, words: StatsWords): StageBox {
        val stage = screen.stage.zoomed(scale)
        val left = StreamMenuLayout.STATS_EDGE_INSET + stage.safe.left
        val right = stage.stageWidth - StreamMenuLayout.STATS_EDGE_INSET - stage.safe.right
        if (compact) return StageBox(left, stage.safe.top, right, stage.safe.top + compactStatsFit(right - left, words.sign, words.long, words.short).height)
        val x = if (position.start) left else right - StreamMenuLayout.STATS_FULL_WIDTH
        val y = if (position.top) StreamMenuLayout.STATS_EDGE_INSET + stage.safe.top else stage.stageHeight - StreamMenuLayout.STATS_EDGE_INSET - fullHeight
        return StageBox(x, y, x + StreamMenuLayout.STATS_FULL_WIDTH, y + fullHeight)
    }

    @Test
    fun theStatisticsNeverComeNearAControl() {
        for (screen in screens) for ((settings, drawer) in layouts()) for (compact in listOf(true, false)) for (scale in listOf(.8f, 1f, 1.2f))
            for (position in if (compact) listOf(StatsPosition.TOP_LEFT) else StatsPosition.entries) for (words in languages) {
                val case = "${screen.name} ${settings.kind} ${settings.size} touchpad=${settings.touchpad} pins=${settings.pins.size} drawer=$drawer compact=$compact $scale $position ${words.sign} ${words.tide}"
                val taken = screen.controls(settings, drawer)
                val place = place(screen, compact, position, taken, scale, words)
                val zoomed = place?.box ?: home(screen, compact, position, scale, words)
                val box = StageBox(zoomed.left * scale, zoomed.top * scale, zoomed.right * scale, zoomed.bottom * scale)
                for (control in taken) assertFalse("$case: $box $control", box.near(control, STATS_CONTROL_AIR - .05f))
                val stage = screen.stage
                assertTrue("$case: $box", box.left >= stage.safe.left && box.top >= stage.safe.top && box.right <= stage.stageWidth && box.bottom <= stage.stageHeight)
                if (place == null) continue
                assertEquals(case, stage.stageHeight, place.stageHeight * scale, .1f)
                assertTrue("$case shows a reading", place.full || place.pins >= 1)
                if (compact) assertFalse(case, place.full || place.twoLines)
                if (!place.full) assertTrue("$case: its readings fit", readings(place, words) <= place.box.right - place.box.left + .05f)
            }
    }

    /** What the pinned readings, their gaps and what stands beside them need. */
    private fun readings(place: StatsPlace, words: StatsWords): Float {
        val labels = if (place.shortPins) words.short else words.long
        return 2 * place.padding + (place.pins - 1) * place.gap +
            (0 until place.pins).sumOf { pinWidth(if (it == 0 && words.tide) "FPS" else labels[it], if (it == 0 && words.tide) 9 else StatsMetric.pins[it].slots).toDouble() }.toFloat() +
            if (place.sign) signWidth(words.sign) + if (place.twoLines) 0f else COMPACT_STATS_RUN else 0f
    }

    @Test
    fun withoutControlsNothingMoves() {
        for (screen in screens) for (compact in listOf(true, false)) for (position in StatsPosition.entries)
            assertNull(place(screen, compact, position, emptyList()))
    }

    @Test
    fun aFreePlaceIsKeptAndTheSmallestMoveIsMadeInTheChosenHalf() {
        val screen = screens[0]
        val far = StageBox(900f, 1000f, 1000f, 1070f)
        assertNull(place(screen, false, StatsPosition.TOP_LEFT, listOf(far)))
        assertNull(place(screen, true, StatsPosition.TOP_LEFT, listOf(far)))
        val corner = StageBox(0f, 0f, 120f, 100f)
        val moved = place(screen, false, StatsPosition.TOP_LEFT, listOf(corner), height = 500f)!!
        assertTrue(moved.full)
        assertEquals(StageBox(46f, 124f, 706f, 624f), moved.box)
        for (position in StatsPosition.entries) {
            val taken = listOf(StageBox(0f, 0f, 60f, 60f), StageBox(1860f, 0f, 1920f, 60f), StageBox(0f, 1020f, 60f, 1080f), StageBox(1860f, 1020f, 1920f, 1080f))
            val box = place(screen, false, position, taken, height = 500f)!!.box
            assertTrue("$position $box", if (position.start) box.right <= 960f else box.left >= 960f)
        }
    }

    @Test
    fun fullGivesWayToTwoLinesOnItsSide() {
        val screen = screens[0]
        // The middle of the height is taken on both sides: no room for a panel, a free band above it
        val taken = listOf(StageBox(0f, 300f, 1920f, 800f), StageBox(930f, 0f, 990f, 60f))
        for (position in StatsPosition.entries) {
            val place = place(screen, false, position, taken, height = 500f)!!
            assertTrue("$position", place.twoLines && !place.full && place.pins == 4)
            assertTrue("$position ${place.box}", if (position.start) place.box.left == 46f else place.box.right == 1874f)
        }
    }

    @Test
    fun gapsShrinkBeforeReadingsLeave() {
        val screen = screens[0]
        /** The top edge is free for [width] beside the left margin, and nothing else is. */
        fun beside(width: Float) = place(screen, true, StatsPosition.TOP_LEFT, listOf(StageBox(46f + width + 24f, 0f, 1920f, 1080f), StageBox(0f, 88f, 1920f, 1080f)))!!
        val places = (1500 downTo 170 step 10).map { beside(it.toFloat()) }
        assertTrue(places.first().sign && places.first().pins == 4 && places.first().hangs)
        assertEquals("one leaves after the other", listOf(4, 3, 2, 1), places.map { it.pins }.distinct())
        assertEquals("the gaps first", 9f, places.last { it.pins == 4 }.gap, 1.5f)
        assertEquals(20f, places.first { !it.sign }.gap, 1.5f)
        assertTrue("no room, no statistics", beside(60f).none)
    }
}
