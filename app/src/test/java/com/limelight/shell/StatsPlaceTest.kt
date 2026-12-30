package com.limelight.shell

import com.limelight.binding.input.geranos.GeranosButton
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
import kotlin.math.hypot

/** The statistics beside DELOS Geranos (design system, L19): never over a control, on every screen, with every layout and size of both. */
class StatsPlaceTest {
    /** A panel [width] x [height] pixels of [ppi] at density [dpi], with a camera [cutout] on its left, pixels. */
    private class Screen(val name: String, val width: Int, val height: Int, val dpi: Int, val ppi: Int, val cutout: Int = 0) {
        val stage: StageMetrics = StagePlanner.plan(width * 160f / dpi, height * 160f / dpi, StageSizing(25.4f / ppi * dpi / 160f, tv = false))
            .let { it.metrics(StageInsets(left = cutout / (width / it.stageWidth))) }

        private val stagePerMm = ppi / 25.4f * stage.stageWidth / width

        /** The layout with [room] wanted, stage px. */
        fun layout(settings: GeranosSettings, room: StatsRoom = StatsRoom.None) = GeranosLayout((width - cutout) * 25.4f / ppi, height * 25.4f / ppi, settings,
            room.want / stagePerMm, room.least / stagePerMm)

        /** The visible controls, as the overlay's view tells them. */
        fun controls(settings: GeranosSettings, drawer: Boolean, room: StatsRoom = StatsRoom.None): List<StageBox> {
            val inset = stage.safe.left
            val layout = layout(settings, room)
            val touch = GeranosTouch(layout)
            if (drawer) layout.controls.first { it.button.name == "MORE" }.let { touch.down(1, it.x, it.y, 0); touch.up(1, 50) }
            fun box(x: Float, y: Float, r: Float) = StageBox(inset + (x - r) * stagePerMm, (y - r) * stagePerMm, inset + (x + r) * stagePerMm, (y + r) * stagePerMm)
            val stick = GeranosLayout.STICK * layout.scale
            return layout.controls.filter { touch.shown(it) }.map { box(it.x, it.y, it.radius) } + box(layout.stickX, layout.stickY, stick) +
                if (layout.look) emptyList() else listOf(box(layout.rightX, layout.rightY, stick))
        }
    }

    private val screens = listOf(
        Screen("16:9", 1920, 1080, 369, 319), Screen("20:9 phone", 2400, 1080, 420, 395), Screen("20:9 phone, camera", 2400, 1080, 420, 395, cutout = 96),
        Screen("4:3", 1440, 1080, 369, 319), Screen("small 4:3", 1280, 960, 430, 432), Screen("1240x1080", 1240, 1080, 420, 420),
        Screen("5 inch phone", 1280, 720, 320, 294), Screen("20:9 phone of 6.1 inch", 2400, 1080, 440, 431), Screen("flip cover", 748, 720, 340, 306),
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

    private fun place(screen: Screen, position: StatsPosition, taken: List<StageBox>, scale: Float = 1f, words: StatsWords = english,
                      height: Float = fullHeight) =
        statsPlace(position, screen.stage.zoomed(scale), STATS_CONTROL_AIR / scale,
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
    fun theFullStatisticsNeverComeNearAControl() {
        for (screen in screens) for ((settings, drawer) in layouts()) for (scale in listOf(.8f, 1f, 1.2f))
            for (position in StatsPosition.entries) for (words in languages) {
                val case = "${screen.name} ${settings.kind} ${settings.size} touchpad=${settings.touchpad} pins=${settings.pins.size} drawer=$drawer $scale $position ${words.sign} ${words.tide}"
                val taken = screen.controls(settings, drawer)
                val place = place(screen, position, taken, scale, words)
                val zoomed = place?.box ?: home(screen, false, position, scale, words)
                val box = StageBox(zoomed.left * scale, zoomed.top * scale, zoomed.right * scale, zoomed.bottom * scale)
                for (control in taken) assertFalse("$case: $box $control", box.near(control, STATS_CONTROL_AIR - .05f))
                val stage = screen.stage
                assertTrue("$case: $box", box.left >= stage.safe.left && box.top >= stage.safe.top && box.right <= stage.stageWidth && box.bottom <= stage.stageHeight)
                if (place == null) continue
                assertEquals(case, stage.stageHeight, place.stageHeight * scale, .1f)
                assertTrue("$case shows a reading", place.full || place.pins >= 1)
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

    /** Stage px at size 100 % the compact form asks for, as the panel does. */
    private fun room(screen: Screen, scale: Float, words: StatsWords) = compactStatsRoom(screen.stage.zoomed(scale), scale, words) * scale

    private val upper = setOf(GeranosButton.BACK, GeranosButton.GUIDE, GeranosButton.START, GeranosButton.TOUCHPAD, GeranosButton.MORE, GeranosButton.L3, GeranosButton.R3)
    private val corners = setOf(GeranosButton.LT, GeranosButton.LB, GeranosButton.RT, GeranosButton.RB)

    private fun GeranosLayout.of(button: GeranosButton) = controls.first { it.button == button }

    /** The controls and the sticks at rest: x, y, radius. */
    private fun discs(layout: GeranosLayout) = layout.controls.map { Triple(it.x, it.y, it.radius) } +
        Triple(layout.stickX, layout.stickY, GeranosLayout.STICK * layout.scale) +
        if (layout.look) emptyList() else listOf(Triple(layout.rightX, layout.rightY, GeranosLayout.STICK * layout.scale))

    private fun gap(a: Triple<Float, Float, Float>, b: Triple<Float, Float, Float>) = hypot(a.first - b.first, a.second - b.second) - a.third - b.third
    private fun closest(layout: GeranosLayout) = discs(layout).let { all -> all.indices.flatMap { i -> (0 until i).map { gap(all[i], all[it]) } }.min() }

    @Test
    fun theCompactStatisticsStandAsWithoutTouchControlsEverywhere() {
        for (screen in screens) for ((settings, drawer) in layouts()) for (scale in listOf(.8f, 1f, 1.2f)) for (words in languages) {
            val case = "${screen.name} ${settings.kind} ${settings.size} touchpad=${settings.touchpad} pins=${settings.pins.size} drawer=$drawer $scale ${words.sign}"
            val room = room(screen, scale, words)
            val before = screen.layout(settings)
            val after = screen.layout(settings, room)
            // The place without touch controls, and at least the least air below it
            val box = home(screen, true, StatsPosition.TOP_LEFT, scale, words)
            for (control in screen.controls(settings, drawer, room)) assertTrue("$case $control", control.top >= box.bottom * scale + 12f - .1f)
            // Nothing gets too close to anything, and nothing leaves the screen
            assertTrue("$case: ${closest(after)}", closest(after) >= minOf(1.3f, closest(before) * after.scale / before.scale) - .01f)
            for ((x, y, r) in discs(after)) assertTrue(case, x - r >= 0f && x + r <= after.width && y + r <= after.height)
            if (after.scale != before.scale) {
                assertTrue(case, after.scale < before.scale)
                continue
            }
            // In the same size only what stood in the way goes, straight down
            for ((a, b) in before.controls.zip(after.controls)) {
                assertTrue(case, a.button == b.button && a.x == b.x && a.radius == b.radius && b.y >= a.y)
                val may = a.y < before.height / 2 && (a.button in upper || settings.kind == GeranosKind.GAMEPAD && a.button in corners)
                if (!may) assertEquals("$case ${a.button}", a.y, b.y, 0f)
            }
            assertTrue(case, before.stickX == after.stickX && before.stickY == after.stickY && before.rightX == after.rightX && before.rightY == after.rightY)
        }
    }

    @Test
    fun theLayoutGetsSmallerOnlyWhereNothingElseHelps() {
        val smaller = LinkedHashMap<String, Int>()
        for (screen in screens) for ((settings, drawer) in layouts()) for (scale in listOf(.8f, 1f, 1.2f)) {
            if (drawer || settings.touchpad || settings.pins.isNotEmpty()) continue
            val before = screen.layout(settings).scale
            val after = screen.layout(settings, room(screen, scale, english)).scale
            if (after < before) smaller["${screen.name} ${settings.kind} ${settings.size} stats $scale"] = Math.round((1 - after / before) * 1000)
        }
        // At the usual sizes of both only the layout like a gamepad on a small phone, and never by more than an eighth
        val usual = smaller.filterKeys { "1.3" !in it && "stats 1.2" !in it }
        assertTrue("$usual", usual.isNotEmpty() && usual.all { (case, by) -> case.startsWith("20:9 phone of 6.1 inch GAMEPAD") && by < 40 })
        assertTrue("$smaller", smaller.values.max() < 125)
    }

    /** A 20:9 phone [mm] high with the layout like a gamepad in [size]; the statistics' line of 64 of its 1080 with 24 below it, at least 12. */
    private fun phone(mm: Float, size: Float = 1f) = GeranosLayout(mm * 20 / 9, mm, GeranosSettings(kind = GeranosKind.GAMEPAD, size = size), 88f * mm / 1080f, 76f * mm / 1080f)

    @Test
    fun theStepsForTheStatisticsFollowEachOther() {
        fun shoulders(layout: GeranosLayout) = layout.of(GeranosButton.RB).y - layout.of(GeranosButton.RT).y
        fun gaps(layout: GeranosLayout) = listOf(GeranosButton.RT, GeranosButton.Y).map { other ->
            val rb = layout.of(GeranosButton.RB)
            layout.of(other).let { hypot(rb.x - it.x, rb.y - it.y) - rb.radius - it.radius }
        }
        val heights = (5500..7500 step 5).map { it / 100f }
        val steps = heights.map { mm ->
            val layout = phone(mm)
            when {
                layout.scale < GeranosLayout(layout.width, layout.height, layout.settings).scale -> 4
                layout.of(GeranosButton.RT).let { it.y - it.radius } < layout.top - .01f -> 3
                shoulders(layout) < 12f * layout.scale - .01f -> 2
                else -> 1
            }
        }
        assertEquals("$steps", setOf(1, 2, 3, 4), steps.toSet())
        assertEquals("each only where the one before does not do", steps.sortedDescending(), steps)
        for ((mm, step) in heights.zip(steps)) if (step == 2) gaps(phone(mm)).let { (rt, y) ->
            assertEquals("$mm", rt, y, .01f)
            assertTrue("$mm", rt >= 1.29f)
        }
    }

    @Test
    fun withoutControlsNothingMoves() {
        for (screen in screens) for (position in StatsPosition.entries) assertNull(place(screen, position, emptyList()))
    }

    @Test
    fun aFreePlaceIsKeptAndTheSmallestMoveIsMadeInTheChosenHalf() {
        val screen = screens[0]
        val far = StageBox(900f, 1000f, 1000f, 1070f)
        assertNull(place(screen, StatsPosition.TOP_LEFT, listOf(far)))
        val corner = StageBox(0f, 0f, 120f, 100f)
        val moved = place(screen, StatsPosition.TOP_LEFT, listOf(corner), height = 500f)!!
        assertTrue(moved.full)
        assertEquals(StageBox(46f, 124f, 706f, 624f), moved.box)
        for (position in StatsPosition.entries) {
            val taken = listOf(StageBox(0f, 0f, 60f, 60f), StageBox(1860f, 0f, 1920f, 60f), StageBox(0f, 1020f, 60f, 1080f), StageBox(1860f, 1020f, 1920f, 1080f))
            val box = place(screen, position, taken, height = 500f)!!.box
            assertTrue("$position $box", if (position.start) box.right <= 960f else box.left >= 960f)
        }
    }

    @Test
    fun fullGivesWayToTwoLinesOnItsSide() {
        val screen = screens[0]
        // The middle of the height is taken on both sides: no room for a panel, a free band above it
        val taken = listOf(StageBox(0f, 300f, 1920f, 800f), StageBox(930f, 0f, 990f, 60f))
        for (position in StatsPosition.entries) {
            val place = place(screen, position, taken, height = 500f)!!
            assertTrue("$position", place.twoLines && !place.full && place.pins == 4)
            assertTrue("$position ${place.box}", if (position.start) place.box.left == 46f else place.box.right == 1874f)
        }
    }

    @Test
    fun gapsShrinkBeforeReadingsLeave() {
        val screen = screens[0]
        /** The top edge is free for [width] beside the left margin, and nothing else is. */
        fun beside(width: Float) = place(screen, StatsPosition.TOP_LEFT, listOf(StageBox(46f + width + 24f, 0f, 1920f, 1080f), StageBox(0f, 88f, 1920f, 1080f)))!!
        val places = (1500 downTo 170 step 10).map { beside(it.toFloat()) }
        assertTrue(places.first().sign && places.first().pins == 4 && places.first().hangs)
        assertEquals("one leaves after the other", listOf(4, 3, 2, 1), places.map { it.pins }.distinct())
        assertEquals("the gaps first", 9f, places.last { it.pins == 4 }.gap, 1.5f)
        assertEquals(20f, places.first { !it.sign }.gap, 1.5f)
        assertTrue("no room, no statistics", beside(60f).none)
    }
}
