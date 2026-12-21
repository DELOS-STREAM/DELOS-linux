package com.limelight.shell.screens

import com.limelight.R
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.GlyphText
import com.limelight.shell.ui.HintBox
import com.limelight.shell.ui.HintCaretOutline
import com.limelight.shell.ui.HintLayout
import com.limelight.shell.ui.HintPlace
import com.limelight.shell.ui.HintSize
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.ceil

/**
 * The tutorial remaster's pages and hints in their content areas (owner, 2026-12-16): every lesson page of every input on 16:9, Thor,
 * 1:1 and a TV at every interface size in English, Czech and German stays clear of the header and the page's hint bar (L1), its try pill
 * takes at most two lines with no lone last word, and every hint stays in its content area and off its anchor. Texts are the app's own
 * (read from the resources) and wrap as Figtree (≈ .48 em a character) and Unbounded (≈ .7 em) do in stage px; a glyph token counts as
 * 1.4 em.
 */
class TutorialRemasterFitTest {
    private class Shape(val name: String, val width: Float, val height: Float, val compact: Boolean, val square: Boolean)

    private val shapes = listOf(TestPanels.ODIN, TestPanel("TV", 3840f, 2160f, 640f), TestPanels.THOR, TestPanels.SQUARE).flatMap { panel ->
        TestPanels.SIZES.map { size ->
            val plan = panel.plan(size)
            Shape("$panel at $size (${plan.stageWidth} × ${plan.stageHeight})", plan.stageWidth, plan.stageHeight, plan.shape == StageShape.COMPACT,
                panel == TestPanels.SQUARE)
        }
    }
    private val languages = listOf("values", "values-cs", "values-de")
    // Ids only: the desktop's R.string is an object, its INSTANCE field is no id
    private val names: Map<Int, String> = R.string::class.java.fields.filter { it.type == Int::class.javaPrimitiveType }.associate { it.getInt(null) to it.name }
    private val strings = HashMap<String, Map<String, String>>()

    private fun text(lang: String, id: Int, arg: String? = null): String {
        val table = strings.getOrPut(lang) {
            // app/ under Gradle's Android tests, the repository's root or linux-desktop/ on the desktop
            val dir = listOf(File("src/main/res"), File("app/src/main/res"), File("../app/src/main/res")).first { it.isDirectory }.resolve(lang)
            dir.listFiles { f -> f.name.startsWith("strings") }.orEmpty().flatMap { f ->
                Regex("""<string name="([a-z0-9_]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(f.readText()).map { it.groupValues[1] to it.groupValues[2] }.toList()
            }.toMap()
        }
        val name = names.getValue(id)
        val raw = table[name] ?: strings.getValue("values")[name] ?: error("no string $name")
        return GlyphText.plain(raw.replace("%1\$s", arg ?: "Ctrl+Shift+M").replace("\\'", "'")) { "XX" }
    }

    private fun lines(text: String, em: Float, size: Float, width: Float) = ceil(text.length * em * size / width).coerceAtLeast(1f)

    /** The lesson's text column [width] wide: kicker, title, body, the try pill, the Continue line. */
    private fun column(kicker: String, title: String, body: String, pill: Boolean, width: Float, compact: Boolean): Float {
        val gap = if (compact) 16f else 24f
        val titleSize = if (compact) 50f else 68f
        val bodySize = if (compact) 28f else 31f
        val head = lines(kicker, .75f, 22f, width) * 22f * 1.2f
        val heading = lines(title, .7f, titleSize, width) * titleSize * 1.08f
        // A body with a glyph has lines GlyphText.LINE_EM apart (its glyphs' air)
        val text = lines(body, .48f, bodySize, width) * bodySize * maxOf(1.45f, GlyphText.LINE_EM)
        val pillHeight = if (pill) gap + 18f + 32f + 2 * 30f * 1.2f + 48f else 0f
        val continueLine = gap + TutorialText.CONTINUE_GAP + maxOf(TutorialText.CONTINUE_GLYPH, TutorialText.CONTINUE_SIZE * 1.2f)
        return head + gap + heading + gap + text + pillHeight + continueLine
    }

    private val inputs = listOf(
        TutorialInput.CONTROLLER to TutorialDevice(pad = PadKind.XBOX), TutorialInput.CONTROLLER to TutorialDevice(pad = PadKind.PLAYSTATION),
        TutorialInput.CONTROLLER to TutorialDevice(pad = PadKind.HANDHELD), TutorialInput.CONTROLLER to TutorialDevice(pad = PadKind.DECK, deviceBack = false),
        TutorialInput.TOUCH to TutorialDevice(), TutorialInput.KEYBOARD to TutorialDevice(keyboard = true, deviceBack = false),
        TutorialInput.REMOTE to TutorialDevice(tv = true, touchscreen = false),
        TutorialInput.CONTROLLER to TutorialDevice(tv = true, touchscreen = false, menuButtons = setOf(108, 109)),
    )

    @Test
    fun everyLessonPageStaysInItsContentArea() {
        for (shape in shapes) for (lang in languages) for ((input, device) in inputs) {
            val area = contentArea(shape.height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR)
            val pages = TutorialPlan.pages(input, device, TutorialRun.FIRST).filterIsInstance<Page.Learn>()
            for (page in pages) {
                val lesson = TutorialPlan.lesson(page.lesson, input, device)
                val kicker = text(lang, page.lesson.group) + " · ${page.index + 1} / ${page.count}"
                val title = text(lang, lesson.title)
                val body = text(lang, lesson.body, lesson.bodyArg ?: "Select + Start") + (lesson.extra?.let { " " + text(lang, it) } ?: "")
                val width = if (shape.compact) shape.width - 2 * Compact.MARGIN else shape.width
                val height = area.height
                val where = "${shape.name} $lang $input ${device.pad} ${page.lesson}"
                val stacked = if (shape.compact) width else width - 2 * Compact.MARGIN
                val scene = sceneNeed(page.lesson)
                val compactChain = {
                    lessonFit(true, stacked, height, column(kicker, title, body, true, stacked, true), column(kicker, title, body, false, stacked, true), 8f,
                        { f -> column(kicker, title, body, false, stacked * f, true) }, scene)
                }
                val fit = if (shape.compact) compactChain()
                else standardLessonFit(width, height, { w, pill -> column(kicker, title, body, pill, w, false) }, scene, compactChain)
                when (fit.layout) {
                    LessonLayout.SIDE -> assertTrue(where, column(kicker, title, body, fit.pill, fit.textWidth, false) <= height - LessonSize.PROGRESS_ROOM)
                    LessonLayout.TODAY -> assertTrue(where, column(kicker, title, body, true, stacked, true) + 2 * LessonSize.GAP + 8f + scene.height <= height)
                    LessonLayout.C -> assertTrue(where, column(kicker, title, body, false, stacked, true) + 2 * LessonSize.GAP + 8f + scene.height * scene.minScale <= height)
                    LessonLayout.A2 -> assertTrue(where, column(kicker, title, body, false, stacked * fit.textFraction, true) + LessonSize.GAP + 8f <= height)
                }
                // The try pill: at most two balanced lines, never a lone last word
                for (step in lesson.steps) {
                    val label = text(lang, step.action, step.arg ?: "Select + Start")
                    val inner = TryPill.MAX_WIDTH - 52f
                    val charWidth = .48f * 30f
                    fun wrap(w: Int): List<String> = wrapWords(label, w / charWidth)
                    val balanced = TryPill.balancedWidth(label, inner.toInt()) { wrap(it).size }
                    val wrapped = wrap(balanced)
                    assertTrue("$where pill \"$label\": ${wrapped.size} lines", wrapped.size <= 2)
                    if (wrapped.size == 2) assertFalse("$where pill \"$label\": lone word ${wrapped.last()}", !wrapped.last().contains(' ') && label.contains(' ') && label.split(' ').size > 2)
                }
            }
        }
    }

    @Test
    fun onlyThePillLessLessonCanUseThe960Column() {
        val attempts = mutableListOf<Pair<Float, Boolean>>()
        val fit = standardLessonFit(1920f, 830f, { width, pill ->
            attempts += width to pill
            if (width == 960f && !pill) 700f else 900f
        }, LessonSize.COVERS) { error("The widest column fits") }
        assertEquals(listOf(700f to true, 820f to true, 700f to false, 820f to false, 960f to false), attempts)
        assertEquals(960f, fit.textWidth, 0f)
        assertFalse(fit.pill)
    }

    @Test
    fun inputAndEndPageKeepTheirContentBetweenTheBars() {
        for (shape in shapes) for (lang in listOf("values", "values-cs")) {
            val area = contentArea(shape.height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR)
            val width = shape.width - 2 * Compact.MARGIN
            val headingSize = if (shape.compact) TutorialInputFit.COMPACT_HEADING else 82f
            val heading = lines(text(lang, R.string.tutorial_input), .7f, headingSize, width) * headingSize
            val intro = lines(text(lang, R.string.tutorial_input_note), .48f, 30f, width) * 36f
            val kicker = 26.4f
            val cardWidth = TutorialInputFit.stackWidth(shape.width, 0f)
            val choices = listOf(R.string.tutorial_controller to R.string.tutorial_controller_note,
                R.string.tutorial_keyboard to R.string.tutorial_keyboard_note, R.string.tutorial_touch to R.string.tutorial_touch_note)
            val where = "${shape.name} $lang"
            for (count in 2..3) {
                val fit = TutorialInputFit.stackFit(area.top, area.height, heading + intro + kicker, cardWidth, TutorialInputFit.STACK_ICON) { w ->
                    choices.take(count).map { (title, note) ->
                        val label = text(lang, title)
                        TutorialInputFit.StackText(minOf(w, label.length * 22f), lines(label, .7f, 36f, w) * 42f,
                            lines(text(lang, note), .48f, 24f, w) * 29f)
                    }
                }
                val card = fit.cards.first().height
                if (fit.fit.block >= 1f) {
                    val total = TutorialInputFit.stackHeight(heading + intro + kicker, card, count)
                    assertTrue(where, fit.fit.top >= area.top)
                    assertTrue(where, fit.fit.top + total <= shape.height - area.bottom + .01f)
                } else {
                    // The clipped viewport must have space for a whole focused row under the heading.
                    assertTrue(where, heading + card + 2f * TutorialInputFit.LOOK.reach(card) < area.height)
                }
            }
            val endArea = contentArea(shape.height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR,
                if (shape.compact) EndSize.BUTTON_REACH else 0f)
            val titleSize = if (shape.compact) 60f else 84f
            val title = lines(text(lang, R.string.tutorial_end_benchmark), .7f, titleSize, width) * titleSize * 1.15f
            val note = lines(text(lang, R.string.tutorial_end_benchmark_note), .48f, 30f, minOf(width, EndSize.NOTE_MAX)) * 36f
            val scale = if (shape.compact) (shape.height / 1080f).coerceIn(.62f, 1f) else 1f
            val room = if (shape.compact) 0f else EndSize.BUTTON_ROOM
            val end = endPageFit(endArea.height, scale, kicker, title, note, room)
            assertTrue(where, endPageHeight(end, kicker, title, note, room) <= endArea.height + .01f)
        }
    }

    @Test
    fun compactInputTitlesKeepWholeWordsAtEveryInterfaceSize() {
        val locales = listOf("values", "values-cs", "values-de", "values-es", "values-fr",
            "values-ja", "values-ko", "values-pt-rBR", "values-uk", "values-zh-rCN")
        val choices = listOf(R.string.tutorial_controller, R.string.tutorial_touch, R.string.tutorial_keyboard, R.string.tutorial_remote)
        for (shape in shapes.filter { it.compact }) for (lang in locales) {
            val area = contentArea(shape.height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR)
            val cardWidth = TutorialInputFit.stackWidth(shape.width, 0f)
            val scale = TutorialInputFit.STACK_MIN_SCALE
            val icon = TutorialInputFit.STACK_ICON
            val room = TutorialInputFit.stackTextWidth(cardWidth, icon, scale)
            val width = shape.width - 2 * Compact.MARGIN
            val heading = text(lang, R.string.tutorial_input)
            val kicker = text(lang, R.string.tutorial_input_kicker)
            val intro = text(lang, R.string.tutorial_input_note)
            val headingWidth = heading.length * .7f * TutorialInputFit.COMPACT_HEADING
            val kickerWidth = kicker.length * .85f * 22f
            val introWidth = intro.take(TutorialInputFit.INTRO_MEASURE).length * .7f * 30f
            assertTrue("${shape.name} $lang", TutorialInputFit.headerFits(width, headingWidth, kickerWidth, introWidth))
            assertFalse(TutorialInputFit.headerFits(introWidth - 1f, 0f, 0f, introWidth))
            assertEquals(shape.name, shape.square, TutorialInputFit.preferStack(shape.width, shape.height))
            fun width(word: String) = word.sumOf { if (it.code >= 0x3000) 1.0 else .7 }.toFloat() * TutorialInputFit.COMPACT_TITLE
            val cards = choices.map { id ->
                val title = text(lang, id)
                val where = "${shape.name} $lang: $title"
                val widest = title.split(' ').maxOf(::width)
                assertTrue(where, width(title) <= room)
                assertFalse(where, TutorialInputFit.titleFits(title, widest - 1f, ::width))
                assertTrue(where, TutorialInputFit.titleFits(title, room, ::width))
                val rows = wrapWords(title, room / TutorialInputFit.COMPACT_TITLE).size
                TutorialInputFit.StackText(widest, rows * TutorialInputFit.COMPACT_TITLE * 1.2f, 0f, brief = true)
            }
            val height = TutorialInputFit.stack(cardWidth, icon, cards, scale).first().height
            val reach = TutorialInputFit.LOOK.reach(height)
            val headerHeight = TutorialInputFit.COMPACT_HEADING * 1.15f + 26.4f +
                lines(intro, .7f, 30f, width) * 36f + TutorialInputFit.GAP_TITLE + TutorialInputFit.GAP_NOTE
            assertTrue("${shape.name} $lang", headerHeight + height + 2f * reach + TutorialInputFit.STACK_GAP_CARDS < area.height)
            assertTrue(TutorialInputFit.stackGap(height) >= reach + 24f)
        }
    }

    /** Words of [text] on lines of at most [chars] characters. */
    private fun wrapWords(text: String, chars: Float): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        for (word in text.split(' ')) {
            val next = if (line.isEmpty()) word else "$line $word"
            if (next.length <= chars || line.isEmpty()) line = next else { out += line; line = word }
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    @Test
    fun everyHintStaysInItsContentAreaAndOffItsAnchor() {
        for (shape in shapes) {
            val area = contentArea(shape.height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
            val bottom = shape.height - area.bottom
            // A focused cover at the row's start (Home), the stream menu's Upscaler tile, the Game info cue
            val anchors = listOf(HintBox(150f, bottom - 360f, 450f, bottom), HintBox(shape.width / 2f - 75f, bottom - 150f, shape.width / 2f + 75f, bottom),
                HintBox(shape.width / 2f - 200f, bottom - 40f, shape.width / 2f + 200f, bottom))
            for (place in listOf<HintPlace>(HintPlace.Bottom, HintPlace.Center(), HintPlace.Center(200f), HintPlace.AboveEnd,
                HintPlace.Above)) for (anchor in anchors) {
                val width = minOf(HintLayout.width(place, shape.width, 0f, 0f), HintSize.MAX_WIDTH)
                val height = 2 * 25f * GlyphText.LINE_EM + 16f * 1.2f + 34f + 36f + HintSize.CARET / 2f
                val box = HintLayout.place(place, shape.width, area.top, bottom, 0f, 0f, width, height, anchor)
                val where = "${shape.name} $place"
                assertTrue(where, box.left >= HintSize.SIDE - .01f && box.right <= shape.width - HintSize.SIDE + .01f)
                assertTrue(where, box.top >= area.top - .01f && box.bottom <= bottom + .01f)
                // Over its anchor never; beside or above it, it lands onto it by HintSize.ONTO_SHARE at most
                if (place is HintPlace.Above || place is HintPlace.AboveEnd) assertTrue("$where over its anchor $anchor: $box (content area ${area.top}..$bottom)",
                    HintLayout.landsOn(box, anchor))
            }
        }
    }

    /**
     * A first PlayStation stream (owner, 2026-12-19): the PlayStation card centred in the stream's content area, in the room above the
     * stream menu's hint where both show, never over it and never above the area's top (the statistics, the stage's top), on every shape.
     */
    @Test
    fun theCentredStreamHintStandsAboveTheBottomOne() {
        for (shape in shapes) {
            val area = contentArea(shape.height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.EDGE)
            val bottom = shape.height - area.bottom
            val width = 800f
            val streamHint = 150f
            val card = 360f
            val low = HintLayout.place(HintPlace.Bottom, shape.width, area.top, bottom, 0f, 0f, width, streamHint, null)
            val alone = HintLayout.place(HintPlace.Center(), shape.width, area.top, bottom, 0f, 0f, width, card, null)
            assertEquals(shape.name, alone.top - area.top, bottom - alone.bottom, .01f)
            assertEquals(shape.name, shape.width / 2f, (alone.left + alone.right) / 2f, .01f)
            // Alone it takes no room below; with the stream's hint it waits for that one's height, then stands above it
            assertEquals(0f, HintLayout.stackBelow(false, null))
            assertEquals(null, HintLayout.stackBelow(true, null))
            val both = HintLayout.place(HintPlace.Center(HintLayout.stackBelow(true, low.height)!!), shape.width, area.top, bottom, 0f, 0f, width, card, null)
            assertTrue(shape.name, both.top >= area.top - .01f)
            assertTrue("${shape.name}: $both over $low", both.bottom <= low.top - HintSize.STACK_GAP + .01f)
            assertEquals(shape.name, both.top - area.top, low.top - HintSize.STACK_GAP - both.bottom, .01f)
        }
    }

    @Test
    fun theCaretIsOneOutlineInsideTheHint() {
        for (caret in listOf(-50f, 0f, 120f, 400f, 2000f)) {
            val commands = HintCaretOutline.commands(800f, 140f, caret, 11f)
            assertEquals("one contour", 1, commands.count { it is HintCaretOutline.Command.Move })
            val points = commands.flatMap {
                when (it) {
                    is HintCaretOutline.Command.Move -> listOf(it.x to it.y)
                    is HintCaretOutline.Command.Line -> listOf(it.x to it.y)
                    is HintCaretOutline.Command.Quad -> listOf(it.cx to it.cy, it.x to it.y)
                    is HintCaretOutline.Command.Cubic -> listOf(it.c1x to it.c1y, it.c2x to it.c2y, it.x to it.y)
                }
            }
            assertTrue(points.all { (x, y) -> x in 0f..800f && y in 0f..140f })
            // The tail's tip reaches the bottom on the straight edge, away from the round ends (half the box's 129 px height)
            val tip = points.maxBy { it.second }
            assertTrue("caret $caret tip ${tip.first}", tip.first in 64.5f..735.5f)
        }
    }

    /** The outline has no corner (owner, 2026-12-18: the pointer's joint read jagged): every piece leaves where the one before arrives. */
    @Test
    fun theCaretOutlineHasNoCorner() {
        for ((height, tip) in listOf(140f to 11f, 120f to 16f, 96f to 16f)) {
            val commands = HintCaretOutline.commands(800f, height, 400f, tip)
            // Each piece as (start direction, end direction), from the point the previous one ended at
            var at = 0f to 0f
            val dirs = mutableListOf<Pair<Pair<Float, Float>, Pair<Float, Float>>>()
            fun d(a: Pair<Float, Float>, b: Pair<Float, Float>) = (b.first - a.first) to (b.second - a.second)
            for (c in commands) when (c) {
                is HintCaretOutline.Command.Move -> at = c.x to c.y
                is HintCaretOutline.Command.Line -> { val to = c.x to c.y; if (kotlin.math.hypot(to.first - at.first, to.second - at.second) > 1e-3f) dirs += d(at, to) to d(at, to); at = to }
                is HintCaretOutline.Command.Quad -> { val q = c.cx to c.cy; val to = c.x to c.y; dirs += d(at, q) to d(q, to); at = to }
                is HintCaretOutline.Command.Cubic -> { val to = c.x to c.y; dirs += d(at, c.c1x to c.c1y) to d(c.c2x to c.c2y, to); at = to }
            }
            for (i in dirs.indices) {
                val (ax, ay) = dirs[i].second
                val (bx, by) = dirs[(i + 1) % dirs.size].first
                val angle = Math.toDegrees(kotlin.math.atan2((ax * by - ay * bx).toDouble(), (ax * bx + ay * by).toDouble()))
                assertEquals("height $height tip $tip joint $i", 0.0, angle, .5)
            }
        }
    }

    /** The box's ends are half circles of half its height (a capsule): a quarter's middle lies on the circle, not outside it. */
    @Test
    fun theCaretOutlineCornersAreRound() {
        val r = 50f
        val corner = HintCaretOutline.commands(800f, 2 * r + 16f, 400f, 16f).filterIsInstance<HintCaretOutline.Command.Cubic>().first()
        val x = .125f * (750f) + .375f * corner.c1x + .375f * corner.c2x + .125f * corner.x
        val y = .125f * 0f + .375f * corner.c1y + .375f * corner.c2y + .125f * corner.y
        assertEquals(r.toDouble(), kotlin.math.hypot((x - 750f).toDouble(), (y - r).toDouble()), .1)
    }

    @Test
    fun aButtonTokenIsItsGlyphAndAWordInStarsIsBold() {
        val parts = GlyphText.parse("{DOWN} on a game: Game info. {B} always goes back, **touch and hold**.")
        assertEquals(GlyphText.Part.Button(com.limelight.shell.ui.Glyph.DPAD_DOWN), parts[0])
        assertTrue(parts.contains(GlyphText.Part.Button(com.limelight.shell.ui.Glyph.B)))
        assertTrue(parts.contains(GlyphText.Part.Bold("touch and hold")))
        assertFalse(GlyphText.plain("{B} goes back").contains("{"))
        // An unknown token stays as written
        assertEquals(listOf(GlyphText.Part.Plain("{NOPE}")), GlyphText.parse("{NOPE}"))
    }
}
