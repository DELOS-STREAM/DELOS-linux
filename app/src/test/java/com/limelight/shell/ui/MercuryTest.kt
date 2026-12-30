package com.limelight.shell.ui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The liquid focus border ([Mercury]): its outline, its drops' reach, its light, and that nothing of it ever jumps. */
class MercuryTest {
    private class Border(val name: String, val width: Float, val height: Float, val corner: Float, val band: Float, val drops: Float)

    private val borders = listOf(
        Border("circle", 220f, 220f, 110f, 5f, 1f),
        Border("cover", 310f, 460f, 32f, 5f, .95f),
        Border("pill", 300f, 84f, 42f, 4f, .93f),
        Border("row", 1500f, 96f, 25f, 3f, Mercury.ROW),
        Border("widest row", 1880f, 260f, 25f, 3f, Mercury.ROW),
        Border("key", 66f, 60f, 8f, 4f, .5f),
        Border("menu row", 420f, 61f, 27f, 3f, .5f),
        Border("almost nothing", 3f, 2f, 40f, 4f, 1f),
    )

    private val accent = 0xFFF0B429.toInt()
    private val light = 0xFFFFFFFF.toInt()
    private val dark = 0xFF000000.toInt()

    private fun MercuryShape.show(border: Border, motion: MercuryMotion, unit: Float = 1f, alpha: Float = 1f) {
        outline(border.width, border.height, border.corner)
        motion.place(length)
        build(motion, border.band, border.drops, unit, 0f, 0f, alpha, accent, light, dark)
    }

    @Test
    fun theOutlineIsClosedAndEvenRoundItsCorners() {
        for (b in borders) {
            val shape = MercuryShape()
            shape.outline(b.width, b.height, b.corner)
            val r = b.corner.coerceIn(1f, maxOf(1f, minOf(b.width, b.height) / 2f))
            val step = shape.length / shape.points
            for (i in 0 until shape.points) {
                val j = (i + 1) % shape.points
                val far = hypot(shape.pointX(j) - shape.pointX(i), shape.pointY(j) - shape.pointY(i))
                assertTrue("${b.name}: $far between two points $step apart", far <= step * 1.01f + .01f)
                assertEquals("${b.name}: a normal's length", 1f, hypot(shape.normalX(i), shape.normalY(i)), .001f)
                val turn = hypot(shape.normalX(j) - shape.normalX(i), shape.normalY(j) - shape.normalY(i))
                assertTrue("${b.name}: the normal turns by $turn at once", turn <= step / r * 1.01f + .001f)
            }
        }
        val circle = MercuryShape().apply { outline(200f, 200f, 100f) }
        assertEquals((200 * PI).toFloat(), circle.length, .01f)
        for (i in 0 until circle.points) assertEquals(100f, hypot(circle.pointX(i) - 100f, circle.pointY(i) - 100f), .01f)
    }

    @Test
    fun noDropReachesFartherThanItsShareOfAWholeOne() {
        for (b in borders) {
            val motion = MercuryMotion().apply { arrive(.12f) }
            val shape = MercuryShape()
            var highest = 0f
            repeat(60 * 40) {
                shape.outline(b.width, b.height, b.corner)
                motion.advance(1 / 60f, shape.length)
                if (it % 7 == 0) {
                    shape.show(b, motion)
                    for (i in 0 until shape.points) highest = maxOf(highest, shape.rise(i))
                }
            }
            val past = highest + Mercury.FILM * b.band - b.band / 2f
            assertTrue("${b.name}: $past past the border", past <= Mercury.past(b.band, b.drops) + .001f)
            // and they are there: a border of a film alone would be no waves
            assertTrue("${b.name}: only $highest high", highest >= .6f * Mercury.DROP * b.drops * MercuryMotion.scale(shape.length))
        }
    }

    @Test
    fun theLightStaysOnTheMetalAndOutsideItIsOnlyTheAccentsGlow() {
        for (b in borders) {
            val motion = MercuryMotion().apply { arrive(0f) }
            val shape = MercuryShape()
            shape.outline(b.width, b.height, b.corner)
            repeat(200) { motion.advance(1 / 60f, shape.length) }
            shape.show(b, motion, unit = 2f)
            var lit = 0
            for (v in 0 until shape.vertexCount) {
                val p = (v / MercuryShape.ACROSS) % shape.points
                val x = shape.vertices[2 * v] / 2f
                val y = shape.vertices[2 * v + 1] / 2f
                val off = (x - shape.pointX(p)) * shape.normalX(p) + (y - shape.pointY(p)) * shape.normalY(p)
                val metal = off >= -b.band / 2f && off <= b.band * Mercury.FILM + shape.rise(p)
                val opaque = shape.colors[v] ushr 24 == 255
                assertEquals("${b.name}: metal at $off is solid, all else is not", metal, opaque)
                if (!metal) assertEquals("${b.name}: only the accent glows at $off", accent and 0xFFFFFF, shape.colors[v] and 0xFFFFFF)
                else if (shape.colors[v] != accent) lit++
            }
            if (b.width > 60f) assertTrue("${b.name}: nothing shines", lit > 0)
        }
    }

    @Test
    fun aBorderThatMovesAndChangesItsSizeNeverJumps() {
        // A pill's border glides to a wide row and on to a circle, as in one host, with every number of drops between
        val motion = MercuryMotion().apply { arrive(.3f) }
        var length = 560f
        repeat(300) { motion.advance(1 / 60f, length) }
        motion.place(length)
        fun drops() = (0 until motion.drops).map { motion.at[it] / length to motion.height[it] }
        var before = drops()
        val counts = mutableSetOf(before.size)
        for (frame in 0 until 300) {
            length = when { frame < 30 -> 560f + 3000f * frame / 30f; frame < 150 -> 3560f; frame < 180 -> 3560f - 3280f * (frame - 150) / 30f; else -> 280f }
            motion.advance(1 / 60f, length)
            motion.place(length)
            val now = drops()
            counts += now.size
            // Each drop was there a frame ago, about as high and close by on the outline; one that comes or goes does it from and to nothing
            fun missing(of: List<Pair<Float, Float>>, among: List<Pair<Float, Float>>) = of.filter { (at, height) ->
                height > 1f && among.none { (a, h) -> abs(h - height) < 1f && abs(a - at).let { minOf(it, 1f - it) } < .1f }
            }
            assertTrue("frame $frame: from nowhere ${missing(now, before)}", missing(now, before).isEmpty())
            assertTrue("frame $frame: gone at once ${missing(before, now)}", missing(before, now).isEmpty())
            before = now
        }
        assertTrue("$counts", counts.min() == Mercury.LEAST_DROPS && counts.max() >= 10)
    }

    /** How far the drops ran in each of [frames] on an outline [length] long, px; [each] is called before a frame. */
    private fun MercuryMotion.run(frames: Int, length: Float, each: (Int) -> Unit = {}): List<Float> = (0 until frames).map { frame ->
        each(frame)
        place(length)
        val before = at.copyOf(drops)
        advance(1 / 60f, length)
        place(length)
        assertEquals("the same drops", before.size, drops)
        // The way of the slowest: forwards at the shortest, so a step back would be nearly a whole round
        before.indices.minOf { (at[it] - before[it]).mod(length) }.also { way ->
            val longest = before.indices.maxOf { (at[it] - before[it]).mod(length) }
            assertTrue("frame $frame: a drop went back or jumped ($way to $longest px)", way > 0f && longest < length / 6f)
        }
    }

    private fun steady(length: Float) = MercuryMotion().apply { arrive(.3f); repeat(600) { advance(1 / 60f, length) } }

    /** A move within one screen: the border glides on from element to element and never appears anew (the owner saw no rush there, 2026-12-30). */
    @Test
    fun aGlidingBordersDropsRushOnEveryMoveTheSameWayAndComeBackToTheirSpeed() {
        for (length in listOf(280f, 830f, 1500f, 3400f)) {
            val wave = FocusWave(FocusWaves(FocusClock()) { false })
            wave.motion.takeOver(steady(length))
            val plain = steady(length).run(240, length)
            val ways = wave.motion.run(240, length) { if (it == 0) wave.moved(null) }
            assertTrue("$length: no slower than without a move", ways.indices.all { ways[it] >= plain[it] - .01f })
            val extra = ways.indices.map { ways[it] - plain[it] }
            val top = extra.indices.maxBy { extra[it] }
            assertTrue("$length: it is seen: ${ways[top]} against ${plain[top]}", ways[top] > 3f * plain[top])
            // A flywheel: it gathers speed softly, is fastest as the border lands, and coasts down for long
            assertTrue("$length: fastest in frame $top", top in 6..12)
            assertTrue("$length: a soft start: ${extra[0]} of ${extra[top]}", extra[0] < .35f * extra[top])
            assertTrue("$length: one rise", extra.take(top + 1).zipWithNext().all { (a, b) -> b >= a - .01f })
            assertTrue("$length: one fall", extra.drop(top).zipWithNext().all { (a, b) -> b <= a + .01f })
            val half = extra.drop(top).indexOfFirst { it < extra[top] / 2f }
            assertTrue("$length: half of it is gone $half frames after the top", half in 24..36)
            assertEquals("$length: it runs its way", Mercury.RUSH * minOf(length, Mercury.ROUND), extra.sum(), .02f * length)
            assertEquals("$length: back at the steady speed", plain.last(), ways.last(), .0005f * length)
        }
    }

    /** The owner, 2026-12-30: right on the circles, far too long round a settings row and in Game info, where a round is four times as long. */
    @Test
    fun roundALargeElementTheDropsRushAsFarAndAsFastAsRoundACircle() {
        fun extra(length: Float): List<Float> {
            val plain = steady(length).run(240, length)
            val moved = steady(length)
            return moved.run(240, length) { if (it == 0) moved.rush() }.mapIndexed { i, way -> way - plain[i] }
        }
        val circle = extra(Mercury.ROUND)
        for (length in listOf(1500f, 2600f, 4300f)) extra(length).forEachIndexed { i, way -> assertEquals("$length, frame $i", circle[i], way, 1f) }

        // The same where a border appears: how far the drops that part run at most in the first second
        fun longest(length: Float): Float {
            val motion = MercuryMotion().apply { arrive(.12f); advance(0f, length); place(length) }
            val ways = FloatArray(motion.drops)
            repeat(60) {
                val before = motion.at.copyOf(motion.drops)
                motion.advance(1 / 60f, length)
                motion.place(length)
                for (i in ways.indices) ways[i] += (motion.at[i] - before[i]).mod(length)
            }
            return ways.max()
        }
        for (length in listOf(1500f, 2600f, 4300f)) {
            // A drop wanders on its own by up to twice WANDER
            assertTrue("$length: ${longest(length)}", longest(length) <= longest(Mercury.ROUND) + 2f * Mercury.WANDER)
        }
    }

    @Test
    fun movesInARowNeverAddUp() {
        val once = steady(830f).run(1, 830f)[0]
        val most = Mercury.RUSH / Mercury.PART * Mercury.TEMPO / 60f * 830f
        val held = steady(830f)
        // A held direction: a move every 150 ms, then in every frame
        val ways = held.run(120, 830f) { if (it % 9 == 0 || it > 90) held.rush() }
        assertTrue("$once, $most: ${ways.max()}", ways.max() < most + 1.5f * once)
        assertTrue("it stays up between the moves: ${ways.subList(9, 90).min()}", ways.subList(9, 90).min() > 3f * once)
    }

    @Test
    fun noDropEverGoesBackNotEvenWhenTheyPartOrTheirNumberChanges() {
        val motion = MercuryMotion().apply { arrive(.12f); advance(0f, 1500f) }
        motion.run(240, 1500f) { if (it == 100) motion.rush() }
        for (length in listOf(560f, 3500f, 900f, 280f, 2000f)) {
            // The change of the outline itself moves every place on it; from then on all go one way
            motion.advance(1 / 60f, length)
            var before: FloatArray? = null
            repeat(120) {
                motion.advance(1 / 60f, length)
                motion.place(length)
                val now = motion.at.copyOf(motion.drops)
                val was = before
                if (was != null && was.size == now.size) for (i in now.indices) {
                    val way = (now[i] - was[i]).mod(length)
                    assertTrue("$length px, drop $i: $way", way in 0.0001f..(length / 3f))
                }
                before = now
            }
        }
    }

    @Test
    fun anotherBorderTakesTheDropsOverWhereTheyAre() {
        val card = MercuryMotion().apply { arrive(.5f) }
        repeat(100) { card.advance(1 / 60f, 1500f) }
        val flight = MercuryMotion().apply { arrive(0f); takeOver(card) }
        card.place(1500f)
        flight.place(1500f)
        assertEquals(card.drops, flight.drops)
        for (i in 0 until card.drops) {
            assertEquals(card.at[i], flight.at[i], 0f)
            assertEquals(card.height[i], flight.height[i], 0f)
        }
    }

    /** Game info's Play stood still for good once the cover's flight had ended without landing (owner, 2026-12-30). */
    @Test
    fun aFlightThatIsNoLongerDrawnHoldsNoOtherBorder() {
        val clock = FocusClock()
        val wave = FocusWave(FocusWaves(clock) { false })
        assertTrue("it takes off", clock.fly(wave))
        var nanos = 0L
        repeat(60) {
            clock.seen()
            clock.tick(nanos++)
            assertFalse("still the same flight", clock.fly(wave))
            assertTrue(clock.flight === wave)
        }
        repeat(3) { clock.seen(); clock.tick(nanos++) }
        assertTrue("over without landing", clock.flight == null)
        assertTrue("the next one takes off again", clock.fly(wave))
        wave.land()
        assertTrue(clock.flight == null)
    }

    @Test
    fun theDropsStartWhereTheFocusComesFrom() {
        val shape = MercuryShape().apply { outline(300f, 100f, 50f) }
        val hit = shape.nearest(900f, 50f)
        val motion = MercuryMotion().apply { repeat(500) { advance(1 / 60f, 700f) }; arrive(hit); advance(0f, 700f) }
        shape.show(Border("", 300f, 100f, 50f, 4f, 1f), motion)
        val top = (0 until shape.points).maxBy { shape.rise(it) }
        assertTrue("at ${shape.pointX(top)}", shape.pointX(top) > 290f)
    }

    @Test
    fun theClockRunsOnlyWhileABorderIsDrawn() {
        val clock = FocusClock()
        assertFalse(clock.running)
        clock.seen()
        assertTrue(clock.running)
        for (i in 1L..20L) {
            assertTrue(clock.tick(i * 16_000_000L))
            clock.seen()
        }
        var left = 0
        while (clock.tick(1_000_000_000L + left)) left++
        assertTrue("$left frames after the last border", left <= 4)
        assertFalse(clock.running)
        clock.seen()
        assertTrue(clock.running && clock.tick(2_000_000_000L))
    }

    /**
     * One border goes and the next is drawn in the very frame the clock gives up: every border of the app stood still from then on, until a
     * restart (owner, 2026-12-30, in Game info and after a console's start he had cancelled).
     */
    @Test
    fun aBorderDrawnAsTheClockStopsStartsItAgain() {
        // The main thread's queue: what a frame resumes goes on only after the frame
        val queue = ArrayDeque<Runnable>()
        val main = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { queue += block }
        }
        fun runCurrent() { while (queue.isNotEmpty()) queue.removeFirst().run() }
        val frames = BroadcastFrameClock()
        val clock = FocusClock()
        val job = CoroutineScope(main + frames).launch { clock.run() }
        var nanos = 0L
        fun frame(drawn: Boolean) {
            nanos += 20_000_000L
            frames.sendFrame(nanos)
            // The frame's drawing, before the clock's own coroutine goes on
            if (drawn) clock.seen()
            Snapshot.sendApplyNotifications()
            runCurrent()
        }
        runCurrent()
        for (gap in 1..8) {
            repeat(5) { frame(drawn = true) }
            repeat(gap) { frame(drawn = false) }
            repeat(3) { frame(drawn = true) }
            val before = clock.now
            repeat(3) { frame(drawn = true) }
            assertTrue("after $gap frames without a border it runs: $before to ${clock.now}", clock.now > before)
        }
        job.cancel()
    }

    @Test
    fun bordersAreStillWithReducedMotionOnATvAndInBatterySaver() {
        assertTrue(focusBordersMove(reduced = false, tv = false, saver = false))
        assertFalse(focusBordersMove(reduced = true, tv = false, saver = false))
        assertFalse(focusBordersMove(reduced = false, tv = true, saver = false))
        assertFalse(focusBordersMove(reduced = false, tv = false, saver = true))
    }

    @Test
    fun aBorderUnderAnotherLevelIsCovered() {
        var layer = false
        var picker = false
        val page = FocusWaves(FocusClock()) { false }.under { layer }
        val over = page.under { picker }
        assertFalse(page.covered() || over.covered())
        picker = true
        assertTrue(!page.covered() && over.covered())
        picker = false
        layer = true
        assertTrue(page.covered() && over.covered())
    }
}
