package com.limelight.shell.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextLayoutsTest {
    private val pages = TextLayouts.all.flatMap { layout ->
        listOf(false, true).flatMap { secret ->
            listOf(layout.letterRows(false, secret), layout.letterRows(true, secret), layout.symbolRows(secret))
        }
    } + listOf(TextLayouts.digitRows(false), TextLayouts.digitRows(true))

    @Test
    fun aLanguageTagFindsItsLayoutWhateverItsRegionOrSpelling() {
        val expected = mapOf(
            "en" to "en", "en-GB" to "en", "cs" to "cs", "de-AT" to "de", "es-419" to "es", "fr" to "fr", "pt-BR" to "pt-BR",
            "pt_BR" to "pt-BR", "pt" to "pt-BR", "uk-UA" to "uk", "UK" to "uk",
        )
        expected.forEach { (tag, layout) -> assertEquals(tag, layout, TextLayouts.forTag(tag)?.tag) }
    }

    @Test
    fun languagesThatNeedCompositionAndUnknownOnesHaveNoLayout() {
        for (tag in listOf("ja", "ko", "zh-CN", "zh-Hant-TW", "zh_CN", "pl", "")) assertNull(tag, TextLayouts.forTag(tag))
    }

    @Test
    fun everyKeyOfAPageHasItsOwnCode() {
        for (rows in pages) {
            val codes = rows.flatten().map { it.code }
            assertEquals("$codes", codes.size, codes.toSet().size)
        }
    }

    @Test
    fun theRowsOfAPageLineUp() {
        fun widths(rows: List<List<KeyDef>>) = rows.map { row -> row.sumOf { it.weight.toDouble() } }
        for (layout in TextLayouts.all) assertEquals(layout.tag, 1, widths(layout.letterRows(false, true)).toSet().size)
        // The number and bottom rows keep their width on the pages whose rows between are stretched (Ukrainian's Latin and symbols)
        for (rows in pages) assertEquals("$rows", widths(rows).first(), widths(rows).last(), 0.0)
    }

    @Test
    fun everyPageCanBeEditedFinishedAndMovedIn() {
        for (rows in pages) {
            val codes = rows.flatten().map { it.code }
            assertTrue(codes.containsAll(listOf(TextKeys.BACKSPACE, TextKeys.LEFT, TextKeys.RIGHT, TextKeys.DONE)))
        }
    }

    @Test
    fun onlySecretFieldsHaveTheEye() {
        val reveal = { rows: List<List<KeyDef>> -> rows.flatten().any { it.code == TextKeys.REVEAL } }
        for (layout in TextLayouts.all) {
            assertTrue(reveal(layout.letterRows(false, true)) && reveal(layout.symbolRows(true)))
            assertTrue(!reveal(layout.letterRows(false, false)) && !reveal(layout.symbolRows(false)))
        }
        assertTrue(reveal(TextLayouts.digitRows(true)) && !reveal(TextLayouts.digitRows(false)))
    }

    @Test
    fun aStripStartsWithItsKeyAndRepeatsNothing() {
        for (layout in TextLayouts.all) {
            for (char in layout.letters.rows.joinToString("") + "?!") {
                val variants = layout.letters.variants(char) ?: continue
                assertEquals(char, variants.first())
                assertEquals("${layout.tag} $variants", variants.length, variants.toSet().size)
            }
        }
    }

    @Test
    fun thePrototypesL2LayerIsWhole() {
        fun layer(tag: String) = TextLayouts.forTag(tag)!!.letters.let { letters ->
            letters.rows.joinToString("").toList().mapNotNull(letters::second).sorted().joinToString("")
        }
        assertEquals("", layer("en"))
        assertEquals("áčďěíňóřšťůýž".toList().sorted().joinToString(""), layer("cs"))
        assertEquals("ßäöü", layer("de"))
        assertEquals("áéíñóú", layer("es"))
        assertEquals("ґ", layer("uk"))
        assertNotNull(TextLayouts.forTag("fr")!!.letters.second('c'))
        assertNotNull(TextLayouts.forTag("pt")!!.letters.second('c'))
    }
}
