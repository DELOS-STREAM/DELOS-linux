package com.limelight.shell.screens

import com.limelight.shell.ui.AnchorRow
import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.RoomShare
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.compactScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The start screen's L10 chain (owner, 2026-12-15, prototype `build/audit-protos/start`, variant B): today's column where it fits, else
 * the labels beside 176 px circles, then 144 px ones with floor gaps, then the notice beside the pill, and a scrolling column only as
 * the last resort. Both sides' parts are combined, so one layout serves the PC and the PlayStation side (#179). The parts are modelled
 * from the bundled Figtree's advance widths (fontTools, em per word; a space is .247 em, SemiBold .242) and the line heights the screen
 * draws with: Figtree 1.2 em, the notice and the note 1.4 em, Unbounded 1.24 em, in stage px; the interface size changes the stage.
 */
class StartFitTest {
    /** Every text of both sides per language: words in em, one array per paragraph. */
    private val words: Map<String, Map<String, List<FloatArray>>> = mapOf(
        "en" to mapOf(
                "pcSub" to listOf(floatArrayOf(3.451f, 1.482f, 1.3f, 0.958f, 1.847f, 1.346f)),
                "psSub" to listOf(floatArrayOf(3.451f, 1.482f, 5.085f, 0.958f, 1.847f, 1.346f)),
                "online" to listOf(floatArrayOf(2.89f, 0.254f, 3.269f)),
                "asleep" to listOf(floatArrayOf(3.046f, 0.254f, 2.791f, 1.149f)),
                "pairNew" to listOf(floatArrayOf(1.731f, 0.524f, 1.93f, 1.317f)),
                "pairMeta" to listOf(floatArrayOf(4.474f, 2.868f, 0.918f, 4.09f)),
                "pcPill" to listOf(floatArrayOf(1.317f, 3.678f)),
                "pcNotice" to listOf(floatArrayOf(3.19f, 0.698f, 0.51f, 2.025f, 5.721f, 1.692f, 1.287f, 4.466f, 2.96f, 2.138f, 2.002f, 1.526f, 1.974f, 1.138f, 4.747f), floatArrayOf(2.663f, 1.664f, 1.287f, 3.224f, 1.952f, 3.488f)),
                "psPair" to listOf(floatArrayOf(1.884f, 3.523f)),
                "psPairMeta" to listOf(floatArrayOf(1.768f, 0.254f, 3.527f, 1.835f)),
                "psMeta" to listOf(floatArrayOf(2.791f, 0.254f, 1.768f)),
                "psPill" to listOf(floatArrayOf(5.224f, 3.678f)),
                "psNotice" to listOf(floatArrayOf(4.318f, 5.075f, 1.9f, 1.732f, 3.952f, 1.952f, 0.918f, 4.206f, 1.112f, 2.278f, 4.818f, 6.631f, 5.745f, 0.698f, 0.51f, 4.563f, 4.542f, 0.918f, 4.542f, 0.949f, 2.278f, 4.818f, 6.423f, 1.578f)),
                "status" to listOf(floatArrayOf(3.573f, 1.847f, 1.318f, 0.254f, 4.071f, 1.832f, 0.61f, 1.138f, 0.79f, 5.085f, 3.611f))),
            "cs" to mapOf(
                "pcSub" to listOf(floatArrayOf(2.689f, 1.526f, 1.068f, 3.145f, 2.656f, 1.991f)),
                "psSub" to listOf(floatArrayOf(2.689f, 5.311f, 1.068f, 3.145f, 2.656f, 1.991f)),
                "online" to listOf(floatArrayOf(2.89f, 0.254f, 3.621f)),
                "asleep" to listOf(floatArrayOf(1.437f, 0.254f, 3.471f, 1.012f)),
                "pairNew" to listOf(floatArrayOf(4.13f, 2.24f, 1.317f)),
                "pairMeta" to listOf(floatArrayOf(4.474f, 2.868f, 2.27f, 4.09f)),
                "pcPill" to listOf(floatArrayOf(4.588f, 1.317f)),
                "pcNotice" to listOf(floatArrayOf(3.19f, 0.815f, 4.385f, 0.51f, 3.975f, 3.635f, 1.509f, 5.488f, 1.442f, 0.491f, 2.583f, 1.526f, 4.658f, 1.068f, 5.305f), floatArrayOf(2.157f, 1.037f, 2.691f, 0.466f, 3.321f, 3.488f)),
                "psPair" to listOf(floatArrayOf(2.716f, 3.211f)),
                "psPairMeta" to listOf(floatArrayOf(1.768f, 0.254f, 3.527f, 1.835f)),
                "psMeta" to listOf(floatArrayOf(4.799f, 0.254f, 1.768f)),
                "psPill" to listOf(floatArrayOf(4.588f, 5.224f)),
                "psNotice" to listOf(floatArrayOf(4.793f, 4.432f, 3.843f, 2.11f, 3.52f, 1.012f, 5.158f, 2.278f, 4.818f, 6.423f, 1.3f, 0.501f, 1.894f, 4.636f, 5.728f, 0.815f, 5.562f, 4.152f, 3.404f, 2.27f, 4.152f, 3.404f, 5.158f, 2.278f, 4.818f, 6.423f, 1.578f)),
                "status" to listOf(floatArrayOf(1.599f, 1.941f, 3.534f, 3.64f, 0.254f, 4.2f, 3.62f, 0.501f, 0.52f, 4.494f, 5.085f))),
            "de" to mapOf(
                "pcSub" to listOf(floatArrayOf(2.793f, 1.69f, 1.526f, 1.437f, 1.983f, 1.144f, 3.159f, 2.508f)),
                "psSub" to listOf(floatArrayOf(2.793f, 1.364f, 5.311f, 1.437f, 1.47f, 1.144f, 3.159f, 2.508f)),
                "online" to listOf(floatArrayOf(2.89f, 0.254f, 4.08f)),
                "asleep" to listOf(floatArrayOf(1.122f, 5.835f, 0.254f, 1.94f, 3.867f)),
                "pairNew" to listOf(floatArrayOf(3.004f, 1.317f, 3.643f)),
                "pairMeta" to listOf(floatArrayOf(4.474f, 2.868f, 2.05f, 4.09f)),
                "pcPill" to listOf(floatArrayOf(7.853f)),
                "pcNotice" to listOf(floatArrayOf(3.19f, 1.076f, 1.882f, 2.031f, 8.341f, 1.9f, 4.341f, 1.658f, 3.307f, 1.658f, 3.319f, 1.526f, 4.602f, 1.437f, 4.747f), floatArrayOf(3.013f, 2.028f, 1.144f, 1.461f, 3.19f, 3.197f)),
                "psPair" to listOf(floatArrayOf(3.623f, 5.083f)),
                "psPairMeta" to listOf(floatArrayOf(1.768f, 0.254f, 3.527f, 1.835f)),
                "psMeta" to listOf(floatArrayOf(4.697f, 0.254f, 1.768f)),
                "psPill" to listOf(floatArrayOf(11.76f)),
                "psNotice" to listOf(floatArrayOf(4.634f, 7.739f, 2.483f, 1.461f, 2.278f, 4.818f, 6.423f, 4.796f, 1.702f, 2.267f, 1.658f, 2.278f, 4.818f, 6.423f, 5.235f, 5.728f, 1.076f, 1.882f, 5.932f, 2.725f, 2.05f, 2.725f, 1.658f, 2.278f, 4.818f, 6.423f, 1.578f)),
                "status" to listOf(floatArrayOf(3.307f, 2.028f, 1.562f, 3.573f, 1.534f, 0.254f, 4.071f, 5.113f, 0.79f, 1.69f, 11.521f))),
            "fr" to mapOf(
                "pcSub" to listOf(floatArrayOf(3.255f, 0.766f, 1.3f, 1.362f, 2.668f, 2.499f)),
                "psSub" to listOf(floatArrayOf(3.255f, 0.73f, 5.085f, 1.362f, 3.398f, 2.499f)),
                "online" to listOf(floatArrayOf(1.15f, 2.143f, 0.254f, 1.427f, 2.948f)),
                "asleep" to listOf(floatArrayOf(1.15f, 2.284f, 0.254f, 1.012f, 3.169f)),
                "pairNew" to listOf(floatArrayOf(3.921f, 1.128f, 3.89f, 1.317f)),
                "pairMeta" to listOf(floatArrayOf(4.474f, 2.868f, 1.138f, 4.09f)),
                "pcPill" to listOf(floatArrayOf(4.158f, 1.156f, 1.317f)),
                "pcNotice" to listOf(floatArrayOf(3.19f, 1.39f, 1.662f, 1.692f, 1.922f, 0.924f, 2.275f, 3.029f, 2.067f, 3.973f, 1.598f, 1.848f, 2.979f, 1.516f, 1.526f, 2.655f, 1.362f, 4.747f), floatArrayOf(2.503f, 1.132f, 2.291f, 2.117f, 3.19f, 0.298f)),
                "psPair" to listOf(floatArrayOf(3.434f, 1.679f, 3.523f)),
                "psPairMeta" to listOf(floatArrayOf(1.768f, 0.254f, 3.527f, 1.835f)),
                "psMeta" to listOf(floatArrayOf(4.055f, 0.254f, 1.768f)),
                "psPill" to listOf(floatArrayOf(5.194f, 5.224f)),
                "psNotice" to listOf(floatArrayOf(5.11f, 7.011f, 1.696f, 4.063f, 1.578f, 2.129f, 0.79f, 3.025f, 0.509f, 2.278f, 4.818f, 6.423f, 0.79f, 4.781f, 1.439f, 1.74f, 0.551f, 5.085f, 0.551f, 1.39f, 1.662f, 3.381f, 3.863f, 1.138f, 1.662f, 3.381f, 5.756f, 1.132f, 2.278f, 4.818f, 6.423f, 1.578f)),
                "status" to listOf(floatArrayOf(1.619f, 1.439f, 3.534f, 4.327f, 0.254f, 4.465f, 0.509f, 3.065f, 2.12f, 5.063f, 5.085f)))
    )

    /** The PC and console names the sides show (SemiBold em): GAMING-PC, STUDIO, PS5-842. */
    private val names = listOf(5.838f, 3.646f, 4.006f)

    /** The lines [paragraphs] take at [size] px in [width] px, broken between words; a word wider than the line takes one of its own. */
    private fun lines(paragraphs: List<FloatArray>, size: Float, width: Float, semi: Boolean = false): Int {
        val space = if (semi) .242f else .247f
        var count = 0
        for (words in paragraphs) {
            count++
            var line = -1f
            for (word in words) {
                val next = if (line < 0f) word else line + space + word
                if (line >= 0f && next * size > width) { count++; line = word } else line = next
            }
        }
        return count
    }

    /** The audit's shapes (StagePlanner): 16:9, 3:2 (1634 × 1089), 16:10, 20:9, 4:3 at 369 dpi, 1:1 and Thor's lower screen (compact). */
    private val shapes = listOf(
        "16:9" to TestPanel("16:9", 1920f, 1080f, 320f), "3:2" to TestPanel("3:2", 2160f, 1440f, 492f), "16:10" to TestPanel("16:10", 1920f, 1200f, 320f),
        "20:9" to TestPanel("20:9", 2400f, 1080f, 360f), "4:3" to TestPanels.FOUR_THREE, "1:1" to TestPanels.SQUARE, "thor" to TestPanels.THOR,
    )
    private val sizes = TestPanels.SIZES

    private fun stage(shape: String, size: Float): StageMetrics = shapes.toMap().getValue(shape).metrics(size)

    /** Both sides' parts on [stage] in [lang], as StartColumn measures them (the taller side's each). */
    private fun parts(lang: String, stage: StageMetrics): Pair<StartFit.Parts, StartFit.Stage> {
        val w = words.getValue(lang)
        // The sizes as the screen draws them, the device's smallest text included
        fun t(size: Float) = stage.textPx(size)
        val compact = stage.shape == StageShape.COMPACT
        val width = stage.stageWidth - 144f - (if (compact) 96f else 0f)
        val subWidth = if (compact) minOf(1000f, stage.stageWidth - 144f) else 1000f
        val heading = t(if (compact) 42f else 44f) * 1.24f + (if (compact) 10f else 14f) +
            maxOf(lines(w.getValue("pcSub"), t(26f), subWidth), lines(w.getValue("psSub"), t(26f), subWidth)) * t(26f) * 1.4f
        val status = lines(w.getValue("status"), t(20f), stage.stageWidth - 144f - 26f) * t(20f) * 1.4f
        // label, meta, whether the meta has the online dot (12 px and 8 apart)
        val items = listOf(
            Triple(listOf(floatArrayOf(names[0])), w.getValue("online"), true), Triple(listOf(floatArrayOf(names[1])), w.getValue("asleep"), false),
            Triple(w.getValue("pairNew"), w.getValue("pairMeta"), false), Triple(listOf(floatArrayOf(names[2])), w.getValue("psMeta"), false),
            Triple(w.getValue("psPair"), w.getValue("psPairMeta"), false),
        )
        val label = t(26f) * 1.2f
        val meta = t(20f) * 1.2f
        val below = items.maxOf { (l, m, dot) ->
            if (compact) label + 8f + 2f * meta
            else minOf(2, lines(l, t(26f), 220f, semi = true)) * label + 8f + 2f * meta
        }
        // Beside its circle a label is 28 px and its status 22 (CircleItemText)
        val beside = items.maxOf { (l, m, dot) ->
            minOf(2, lines(l, t(28f), 300f, semi = true)) * t(28f) * 1.2f + 8f + minOf(2, lines(m, t(22f), 300f - if (dot) 20f else 0f)) * t(22f) * 1.2f
        }
        // The notice is 20 px (startNoticeStyle)
        val noticeLine = t(20f) * 1.4f
        val notice = maxOf(lines(w.getValue("pcNotice"), t(20f), minOf(1200f, width)), lines(w.getValue("psNotice"), t(20f), minOf(1200f, width))) * noticeLine
        val pill = maxOf(w.getValue("pcPill")[0].sum() + .242f * (w.getValue("pcPill")[0].size - 1), w.getValue("psPill")[0].sum() + .242f * (w.getValue("psPill")[0].size - 1))
        val noticeWidth = StartFit.noticeWidth(width, 80f + t(32f) + 14f + pill * t(26f))
        val noticeBeside = maxOf(lines(w.getValue("pcNotice"), t(20f), noticeWidth), lines(w.getValue("psNotice"), t(20f), noticeWidth)) * noticeLine
        val area = SettingsLayout.area(stage).height
        return StartFit.Parts(heading, status, below, beside, notice, noticeBeside) to StartFit.Stage(compact, stage.compactScale, area, stage.stageWidth)
    }

    @Test
    fun aTabletGrowsTheCirclesAndHoldsTheCardOfTheFocusedPc() {
        // The 11 in iPad Pro at 120 % and at 145 % of the Odin's size (build/tablet-proto, Start B), in every language
        for ((width, height) in TestPanels.TABLETS) for (lang in words.keys) {
            val (p, st) = parts(lang, StageMetrics(1f, width, height, StageShape.TALL))
            val fit = StartFit.choose(p, st)
            val name = "$lang $width × $height"
            assertEquals(name, StartFit.Layout.TABLET, fit.layout)
            assertFalse(name, fit.beside)
            assertEquals(name, CircleRowLayout.BIG_CIRCLE * RoomShare.of(width, st.area, RoomShare.COVER_CAP), fit.side, .01f)
            assertTrue(name, fit.side > CircleRowLayout.BIG_CIRCLE)
            // The whole column (the card and the notice included) stands in the content area, its gaps never under their floor
            assertTrue("$name: ${fit.height} of ${st.area}", fit.height <= StartFit.region(st) + .5f)
            assertTrue(name, fit.noticeGap >= StartFit.FLOOR && fit.cardCover >= StartFit.CARD_COVER_LEAST)
        }
        // The roomier stage keeps the full gaps and covers
        val (p, st) = parts("en", StageMetrics(1f, 2405f, 1680f, StageShape.TALL))
        val roomy = StartFit.choose(p, st)
        assertEquals(StartFit.TABLET_GAP, roomy.noticeGap, 0f)
        assertEquals(StartFit.CARD_COVER_H, roomy.cardCover, 0f)
        assertFalse(roomy.noticeBeside)
        // A 16:10 11 in tablet at 145 % (2052 × 1283): the gaps and covers at their floor and the notice beside the pill
        val (lowParts, low) = parts("en", StageMetrics(1f, 2052f, 1283f, StageShape.TALL))
        val lowFit = StartFit.choose(lowParts, low)
        assertEquals(StartFit.Layout.TABLET, lowFit.layout)
        assertTrue(lowFit.noticeBeside && !lowFit.beside)
        assertEquals(StartFit.CARD_COVER_LEAST, lowFit.cardCover, 0f)
        assertTrue("${lowFit.height} of ${low.area}", lowFit.height <= StartFit.region(low) + .5f)
        // Never on the Odin, a phone or Thor (TestPanels.notTablet)
        for ((panel, sizes) in TestPanels.notTablet) for (size in sizes) for (lang in words.keys) {
            val (pp, s) = parts(lang, panel.metrics(size))
            assertTrue("$lang $panel $size", StartFit.choose(pp, s).layout != StartFit.Layout.TABLET)
        }
    }

    private fun choose(lang: String, shape: String, size: Float): StartFit.Fit {
        val (p, st) = parts(lang, stage(shape, size))
        return StartFit.choose(p, st)
    }

    @Test
    fun englishAndCzechSixteenByNineAtFullSizeKeepTodaysColumn() {
        // 16:9 at 100 % stays the screen it is (the user's rule 7); with the zoomed bars its gaps give way toward the floor
        for (lang in listOf("en", "cs")) assertEquals(lang, StartFit.Layout.TODAY, choose(lang, "16:9", 1f).layout)
    }

    @Test
    fun theLargestSizeOnFullSizeStagesPutsTheLabelsBesideTheCircles() {
        // Fable's audit P1 #1: 16:9 and 3:2 with larger text overflowed by 56–99 px; the labels beside the circles fit them in every
        // language (with the zoomed bars and the larger texts a later beside step on 16:9)
        for (shape in listOf("16:9", "3:2", "20:9")) for (lang in words.keys) {
            val fit = choose(lang, shape, 1.2f)
            assertTrue("$lang $shape ${fit.layout}", fit.beside && fit.layout != StartFit.Layout.SCROLL)
        }
    }

    @Test
    fun aChosenLayoutFitsItsRegion() {
        // Every layout but the last resort stands inside the content area (compact: under the switch), so nothing reaches the bars
        for ((shape, _) in shapes) for (s in sizes) for (lang in words.keys) {
            val (p, st) = parts(lang, stage(shape, s))
            val fit = StartFit.choose(p, st)
            when (fit.layout) {
                // Today's column with its gaps as tightened by the chain (StartFit.todayGap)
                StartFit.Layout.TODAY -> assertTrue("$lang $shape $s", StartFit.todayFits(p, st, fit.todayGap))
                StartFit.Layout.SCROLL -> {}
                else -> assertTrue("$lang $shape $s: ${fit.height} of ${StartFit.region(st)}", fit.height <= StartFit.region(st) + .5f)
            }
        }
    }

    @Test
    fun onlyACompactStageAtALargerSizeScrolls() {
        // The owner accepted the scroll as the last resort on Thor's lower screen at 120–130 % and on 1:1 at 130 %
        for ((shape, _) in shapes) for (s in sizes) for (lang in words.keys) {
            val fit = choose(lang, shape, s)
            if (fit.layout == StartFit.Layout.SCROLL) assertTrue("$lang $shape $s", shape in listOf("thor", "1:1") && s >= 1.2f)
        }
        for (lang in words.keys) for (shape in listOf("4:3", "1:1", "thor")) assertTrue("$lang $shape", choose(lang, shape, 1f).layout != StartFit.Layout.SCROLL)
    }

    /** The width of a label (28 px) and its status line (22) beside their circle (one line each, the column at most [CircleRowLayout.BESIDE_TEXT]). */
    private fun besideText(label: List<FloatArray>, meta: List<FloatArray>, dot: Boolean): Float {
        fun width(words: FloatArray, size: Float, space: Float) = (words.sum() + space * (words.size - 1)) * size
        val l = label.maxOf { width(it, 28f, .242f) }
        val m = meta.maxOf { width(it, 22f, .247f) } + if (dot) 20f else 0f
        return minOf(CircleRowLayout.BESIDE_TEXT, maxOf(l, m))
    }

    @Test
    fun theBesideRowLinesUpWithTheStatusBar() {
        // Odin, 2026-12-15: four PCs beside their labels on 16:9 with larger text started next to the screen's edge, and at the end the
        // last label was cut. The owner: the row lines up with the DELOS logo, above all while focused. So the focused circle's ring
        // reaches out to the logo's left edge (the bar's 72 px, zoomed) and, at the end, the last item's label ends at the clock's right edge; it
        // glides there like the home row (the focused item to the anchor) and never stands in a fade. Owner, 2026-12-15: the compact
        // stages (Thor's lower screen, 1:1) line up the same way
        val pcs = listOf(names[0] to "online", names[1] to "asleep", 3.773f to "online", 6.798f to "asleep") // + LAPTOP, LIVING-ROOM
        var checked = 0
        for (shape in listOf("16:9", "3:2", "20:9", "thor", "1:1")) for (s in sizes) for (count in listOf(2, 4)) for (lang in words.keys) {
            val case = "$lang $shape $s $count PCs"
            val st = stage(shape, s)
            val fit = choose(lang, shape, s)
            if (!fit.beside) continue
            checked++
            val w = words.getValue(lang)
            val texts = pcs.take(count).map { (name, meta) -> besideText(listOf(floatArrayOf(name)), w.getValue(meta), meta == "online") } +
                besideText(w.getValue("pairNew"), w.getValue("pairMeta"), false)
            val reach = CircleRowLayout.LOOK.reach(fit.side)
            // Owner, 2026-12-15: at rest the label stands the prototype's gap from its circle (the focused ring's reach and 16 px); when
            // the circle is focused its label alone slides right until it has the focus air from the ring's outer edge (the circle grown
            // to 1.16 and the 5 px band 5 px outside it): 24 stage px at every interface size (L11), into the gap after it, clear of the
            // next circle's reach
            val ringOuter = (1.16f - 1f) * fit.side / 2f + 10f
            assertEquals(case, ringOuter, reach, .01f)
            val labelGap = CircleRowLayout.labelGap(fit.side)
            assertEquals(case, ringOuter + 16f, labelGap, .01f)
            val slide = CircleRowLayout.LABEL_SLIDE
            assertEquals("$case: focused ring to label", 24f, labelGap + slide - ringOuter, .01f)
            val gap = CircleRowLayout.GAP.gap
            assertTrue("$case: the slid label reaches the next circle's ring", slide + reach + 8f <= gap + .01f)
            // An item at rest: its circle, the label gap and the label column; measured from the circle's left edge to the label's end
            val sizes = texts.map { fit.side + labelGap + it }
            val width = st.stageWidth
            // The status bar (Bars.kt): its content 72 px from the edges
            val logo = 72f * com.limelight.shell.ui.BarZoom.DEFAULT + st.safe.left
            val clock = width - 72f * com.limelight.shell.ui.BarZoom.DEFAULT - st.safe.right
            val start = CircleRowLayout.logoStart(st.safe.left, fit.side)
            val end = CircleRowLayout.clockEnd(st.safe.right, slide)
            val content = sizes.sum() + gap * (sizes.size - 1)
            // LogoRow: centred while it fits with the start's room at both ends
            if (content + 2f * start <= width) {
                val left = (width - content) / 2f
                assertTrue("$case: ring at ${left - reach}", left - reach >= logo - .5f)
                assertTrue("$case: the last label, focused, ends at ${left + content + slide}", left + content + slide <= clock + .5f)
                continue
            }
            // Scrolling: the focus walks right from the first item and each step glides the focused circle to the anchor, as far as
            // the row's ends allow (FocusScroller stops at 0 and at the end); a row that only fits from the anchor does not move
            val max = maxOf(0f, start + content + end - width)
            val fade = CircleRowLayout.logoStartFade(st.safe.left)
            var x = start
            for ((i, size) in sizes.withIndex()) {
                val scroll = (x - start).coerceIn(0f, max)
                val ring = x - scroll - reach
                // The focused item's label, slid
                val label = x - scroll + size + slide
                if (scroll < max) {
                    assertEquals("$case item $i: the focused ring at the logo", logo, ring, .5f)
                    assertTrue("$case item $i: label end $label in the end fade", label <= width - AnchorRow.END_SOLID + .5f)
                }
                assertTrue("$case item $i: ring $ring left of the logo", ring >= logo - .5f)
                assertTrue("$case item $i: ring $ring in the start fade", scroll == 0f || ring >= fade - .5f)
                assertTrue("$case item $i: label end $label past the clock", label <= clock + .5f)
                x += size + gap
            }
            // At the end the last item's label, focused and slid, ends at the clock's right edge
            if (max > 0f) assertEquals(case, clock, x - gap - max + slide, .5f)
        }
        assertTrue("beside rows checked: $checked", checked > 0)
    }

    @Test
    fun theStepsShrinkTheCircleAndTheGapsInOrder() {
        // Each step is lower than the one before, so the chain only moves on when it must
        val (p, st) = parts("cs", stage("thor", 1.2f))
        val heights = listOf(StartFit.Layout.BESIDE, StartFit.Layout.BESIDE_SMALL).map { StartFit.fit(it, p, st).height }
        assertTrue(heights.toString(), heights[1] < heights[0])
        assertEquals(StartFit.SMALL_CIRCLE * st.compactScale, StartFit.fit(StartFit.Layout.BESIDE_NOTICE, p, st).side, .001f)
    }

    /** Devices, Pair a PC and the PlayStation find step on a compact stage: smaller circles, then the labels beside them, before a scroll (L12). */
    private val phone = StartFit.Stage(compact = true, compactScale = .67f, area = 520f)
    private fun page(heading: Float, below: Float = 100f, beside: Float = 70f, stage: StartFit.Stage = phone) =
        StartFit.row(listOf(StartFit.RowStep(heading, CircleRowLayout.BIG_CIRCLE, below)), beside, gap = 48f, stage)

    @Test fun aPageOfCirclesThatFitsKeepsTheirSize() {
        assertEquals(StartFit.RowFit(0, 220f * .67f, beside = false), page(heading = 100f))
    }

    @Test fun aPageOfCirclesGetsSmallerCirclesOnlyAsFarAsItNeeds() {
        val fit = page(heading = 140f)
        assertFalse(fit.beside)
        assertTrue("${fit.side}", fit.side < 220f * .67f && fit.side >= StartFit.MIN_CIRCLE)
        fun height(side: Float) = 140f + 48f * .67f + side + CircleRowLayout.labelGap(side) + 100f + 2f * CircleRowLayout.RING_AIR + 2f * StartFit.RING_ROOM
        assertTrue(height(fit.side) <= 520.5f)
        assertTrue("one more pixel would not fit", height(fit.side + 1f) > 520.5f)
    }

    @Test fun underTheLeastCircleTheLabelsGoBesideThemAndOnlyThenThePageScrolls() {
        val beside = page(heading = 220f)
        assertTrue(beside.beside)
        assertFalse(beside.scrolls)
        assertTrue(beside.side in StartFit.MIN_CIRCLE..StartFit.SMALL_CIRCLE)
        assertEquals(StartFit.RowFit(0, StartFit.MIN_CIRCLE, beside = true, scrolls = true), page(heading = 400f))
    }

    @Test fun aHeadingGivesWayBeforeTheCirclesGoUnderTheirNormalSize() {
        val steps = listOf(StartFit.RowStep(200f, 220f, 100f), StartFit.RowStep(170f, 176f, 80f), StartFit.RowStep(110f, 176f, 80f))
        fun step(area: Float) = StartFit.row(steps, 70f, 44f, phone.copy(area = area))
        assertEquals(0, step(620f).step)
        assertEquals(StartFit.RowFit(1, 176f * .67f, beside = false), step(520f))
        assertEquals(StartFit.RowFit(2, 176f * .67f, beside = false), step(460f))
        val small = step(440f)
        assertTrue(small.step == 2 && !small.beside && small.side < 176f * .67f)
    }
}
