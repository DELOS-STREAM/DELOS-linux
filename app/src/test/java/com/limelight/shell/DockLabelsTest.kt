package com.limelight.shell

import com.limelight.R
import com.limelight.shell.side.PlatformSide
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * The dock's tile labels in every language at every interface size (owner, 2026-12-15: two lines rather than overlapping): with the
 * real tile order of every row, neighbouring labels keep [DockLabels.CLEARANCE] between them, no label takes more than two lines,
 * and a row whose labels fit on one line keeps them there.
 */
class DockLabelsTest {
    /**
     * Advances of Figtree SemiBold (figtree.ttf at weight 600, fontTools, no kerning) in em for the characters the labels use.
     * Figtree has no Cyrillic, CJK or Hangul: Cyrillic is taken at 0.6 em (the fallback font, estimated), CJK and Hangul at 1 em.
     */
    private val advances: Map<Char, Float> = run {
        val chars = " -.ABCDEFGHJKLMOPQRSTUVabcdefghijklmnopqrstuvyzáéíóýčůž’ã"
        val em = floatArrayOf(
            .242f, .412f, .233f, .7f, .612f, .723f, .695f, .59f, .55f, .75f, .75f, .538f, .644f, .53f, .853f, .783f, .594f, .785f, .638f, .609f,
            .572f, .705f, .711f, .524f, .592f, .544f, .592f, .551f, .384f, .595f, .565f, .25f, .282f, .517f, .236f, .863f, .564f, .581f, .597f,
            .587f, .363f, .466f, .393f, .564f, .542f, .556f, .482f, .521f, .553f, .25f, .581f, .556f, .544f, .564f, .482f, .204f, .521f,
        )
        chars.indices.associate { chars[it] to em[it] }
    }

    private fun em(text: String): Float = text.sumOf { c ->
        (advances[c] ?: if (c.code >= 0x2E80) 1f else if (c in '\u0400'..'\u04FF') .6f else error("no advance for '$c' in \"$text\"")).toDouble()
    }.toFloat()

    private val languages = listOf("", "-cs", "-es", "-pt-rBR", "-fr", "-de", "-uk", "-ja", "-ko", "-zh-rCN")
    private val scales = listOf(1f, 1.2f, 1.3f)

    private fun res(): File = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    private fun strings(suffix: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (file in File(res(), "values$suffix").listFiles { f -> f.name.startsWith("strings") && f.name.endsWith(".xml") }.orEmpty()) {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as? Element ?: continue
                if (node.tagName == "string") out[node.getAttribute("name")] = node.textContent.replace("\\'", "'")
            }
        }
        return out
    }

    private val names: Map<Int, String> = R.string::class.java.fields.associate { it.getInt(null) to it.name }

    /** Every row the dock shows: a PC's and a console's, without DELOS Pearl and / or DELOS Tide, each with either name of the Pearl tile. */
    private fun rows(): List<Pair<String, List<Pair<BarItem, PlatformSide>>>> = buildList {
        for (side in PlatformSide.entries) for (upscaler in listOf(true, false)) for (frameGen in listOf(true, false)) for (touch in listOf(false, true)) for (supersampling in listOf(false, true)) {
            if (!upscaler && supersampling) continue
            val items = DockGeometry.items(side != PlatformSide.PC, upscaler, frameGen, touch)
            add("$side upscaler=$upscaler frameGen=$frameGen touch=$touch supersampling=$supersampling" to items.map { it to side })
        }
    }

    private fun labels(row: List<Pair<BarItem, PlatformSide>>, supersampling: Boolean, table: Map<String, String>): List<String> =
        row.map { (item, side) -> table.getValue(names.getValue(DockLabels.labelRes(item, side, supersampling))) }

    @Test
    fun neighbouringLabelsKeepTheirClearanceInEveryLanguageAndSize() {
        for (language in languages) {
            val table = strings(language)
            for (ts in scales) for ((name, row) in rows()) {
                val labels = labels(row, name.endsWith("supersampling=true"), table)
                val width = { text: String -> em(text) * StreamMenuLayout.LABEL_SIZE * ts }
                val pitch = DockLabels.PITCH * DockGeometry.tileScale(labels.size)
                val fits = DockLabels.fit(labels.map(width), labels.map { DockLabels.twoLineWidth(it, width) }, pitch)
                val where = "values$language at $ts, $name"
                for (i in 0 until fits.size - 1) {
                    val clear = pitch - fits[i].width / 2f - fits[i + 1].width / 2f
                    assertTrue("$where: ${labels[i]} / ${labels[i + 1]} $clear", clear >= DockLabels.CLEARANCE - .01f)
                }
                for (i in fits.indices) {
                    assertTrue("$where: ${labels[i]} lines ${fits[i].lines}", fits[i].lines in 1..2)
                    // A label is set narrower than its words only where it has no place to wrap (a single long word); Ukrainian's
                    // widths are estimated, so it is held to the clearance and the two lines only
                    if (fits[i].broken && language != "-uk") assertTrue("$where: ${labels[i]} broken though it can wrap", DockLabels.breaks(labels[i]).isEmpty())
                }
            }
        }
    }

    @Test(timeout = 20_000)
    fun everyRowSettlesWhateverItsWordsAre() {
        // Widths from a short word to one far wider than the row, with and without a place to wrap: the fit ends and holds the clearance
        val widths = listOf(20f, 90f, 146f, 160f, 205f, 290f, 700f)
        for (pitch in listOf(DockLabels.PITCH, DockLabels.PITCH * DockGeometry.tileScale(10)))
            for (a in widths) for (b in widths) for (c in widths) for (mask in 0 until 8) {
                val one = listOf(a, b, c)
                val fits = DockLabels.fit(one, one.mapIndexed { i, w -> if (mask shr i and 1 == 1) w * .6f else null }, pitch)
                for (i in 0 until 2) assertTrue("$one $mask $pitch", pitch - fits[i].width / 2f - fits[i + 1].width / 2f >= DockLabels.CLEARANCE - .01f)
                assertTrue("$one $mask", fits.all { it.width > 0f })
            }
    }

    @Test
    fun aRowThatFitsOnOneLineKeepsIt() {
        // English at 100 %: every row as it was, one line each, the labels at their own widths
        val table = strings("")
        for ((name, row) in rows()) {
            val labels = labels(row, name.endsWith("supersampling=true"), table)
            val width = { text: String -> em(text) * StreamMenuLayout.LABEL_SIZE }
            val fits = DockLabels.fit(labels.map(width), labels.map { DockLabels.twoLineWidth(it, width) }, DockLabels.PITCH * DockGeometry.tileScale(labels.size))
            assertEquals(name, List(labels.size) { 1 }, fits.map { it.lines })
            assertEquals(name, labels.map(width), fits.map { it.width })
        }
    }

    @Test
    fun theWidestLabelThatCanWrapGoesOnTwoLines() {
        // Spanish at 120 %, a PC's row: "Gen. fotogramas" wraps between its words, its neighbours stay on one line
        val w = { text: String -> em(text) * StreamMenuLayout.LABEL_SIZE * 1.2f }
        val labels = listOf("Bitrate", "Escalador", "Gen. fotogramas", "Más")
        val fits = DockLabels.fit(labels.map(w), labels.map { DockLabels.twoLineWidth(it, w) })
        assertEquals(listOf(1, 1, 2, 1), fits.map { it.lines })
        assertEquals(maxOf(w("Gen."), w("fotogramas")), fits[2].width, .01f)
        // With Supersampling the one word "Supermuestreo" cannot wrap: it is set as wide as its neighbours leave it, broken
        val ss = listOf("Bitrate", "Supermuestreo", "Gen. fotogramas", "Más")
        val ssFits = DockLabels.fit(ss.map(w), ss.map { DockLabels.twoLineWidth(it, w) })
        assertNull(DockLabels.twoLineWidth("Supermuestreo", w))
        assertTrue(ssFits[1].broken && ssFits[1].width < w("Supermuestreo"))
        assertEquals(DockLabels.CLEARANCE, DockLabels.PITCH - ssFits[1].width / 2f - ssFits[2].width / 2f, .01f)
        // A hyphen and CJK characters are places to wrap; a small kana or the long-vowel mark does not start a line
        assertEquals(listOf("Frame-" to "gen"), DockLabels.breaks("Frame-gen"))
        assertTrue(DockLabels.breaks("スーパー").none { it.second.first() == 'ー' })
    }
}
