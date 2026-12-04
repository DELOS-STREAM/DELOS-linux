package com.limelight.shell.platform

import com.limelight.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTextTest {
    @Test fun englishAndCzechTextsWithFallback() {
        assertEquals("Skip to home", ShellText("en").getString(R.string.firstrun_boot_skip))
        assertTrue(ShellText("cs").getString(R.string.firstrun_boot_skip) != "Skip to home")
    }

    @Test fun czechPluralFormsFollowTheNumber() {
        val cs = ShellText("cs")
        assertEquals("Celkem 1 obal", cs.getQuantityString(R.plurals.artwork_count_all_cover, 1, 1))
        assertEquals("Celkem 3 obaly", cs.getQuantityString(R.plurals.artwork_count_all_cover, 3, 3))
        assertEquals("Celkem 5 obalů", cs.getQuantityString(R.plurals.artwork_count_all_cover, 5, 5))
    }

    @Test fun ukrainianUsesFewAndMany() {
        assertEquals("few", PluralRules.category("uk", 22))
        assertEquals("many", PluralRules.category("uk", 11))
        assertEquals("one", PluralRules.category("uk", 21))
    }

    @Test fun arraysResolveStringReferences() {
        assertTrue(ShellText("en").getStringArray(R.array.stream_loader_lines_platform).isNotEmpty())
    }
}
