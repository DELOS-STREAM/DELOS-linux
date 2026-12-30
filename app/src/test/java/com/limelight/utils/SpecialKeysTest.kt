package com.limelight.utils

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SpecialKeysTest {
    @Test
    fun importedShortcutsTakeHexCodesAndKeyMapperNamesInTheirOrder() {
        val options = ArrayList<SpecialKeys.Combination>()
        SpecialKeys.imported("""{"data":[{"id":"a","name":"Save","keys":["VK_LCONTROL","0x53"]},{"id":"b","name":"Menu","keys":["VK_ESCAPE"]}]}""", options)
        assertEquals(listOf("Save", "Menu"), options.map { it.label })
        assertArrayEquals(shortArrayOf(0xA2, 0x53), options[0].keys)
        assertArrayEquals(shortArrayOf(0x1B), options[1].keys)
    }

    /** Until 1.7 the key grid held a "sticky" shortcut down; a file that says so still imports, and Send keys presses it once like any other. */
    @Test
    fun aStickyShortcutIsOneLikeAnyOther() {
        val options = ArrayList<SpecialKeys.Combination>()
        SpecialKeys.imported("""{"data":[{"id":"a","name":"Run","sticky":true,"keys":["VK_LSHIFT","0x57"]},{"id":"b","name":"Walk","sticky":false,"keys":["0x57"]}]}""", options)
        assertEquals(listOf("Run", "Walk"), options.map { it.label })
        assertArrayEquals(shortArrayOf(0xA0, 0x57), options[0].keys)
    }

    @Test
    fun aShortcutWithAnUnknownKeyStopsTheImportAfterTheOnesBeforeIt() {
        val options = ArrayList<SpecialKeys.Combination>()
        assertThrows(IllegalArgumentException::class.java) {
            SpecialKeys.imported("""{"data":[{"name":"Ok","keys":["0x41"]},{"name":"Bad","keys":["CTRL"]},{"name":"Later","keys":["0x42"]}]}""", options)
        }
        assertEquals(listOf("Ok"), options.map { it.label })
    }
}
