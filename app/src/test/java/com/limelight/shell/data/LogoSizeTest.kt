package com.limelight.shell.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogoSizeTest {
    @Test fun aTallLogoIsFittedByItsHeight() {
        assertEquals(150 to 180, logoSize(1796, 2161, 900f, 180f))
    }

    @Test fun aWideLogoIsFittedByItsWidth() {
        assertEquals(900 to 135, logoSize(3000, 450, 900f, 180f))
    }

    @Test fun aLogoThatFitsIsKept() {
        assertNull(logoSize(600, 150, 900f, 180f))
        assertNull(logoSize(0, 0, 900f, 180f))
    }

    /** Filtering reads the nearest pixels only: a step below a half would leave some out and make the edges jagged. */
    @Test fun aLogoIsScaledDownByHalvesToTheTarget() {
        assertEquals(listOf(898 to 1080, 449 to 540, 224 to 270, 150 to 180), halvings(1796, 2161, 150, 180))
        assertEquals(listOf(827 to 620), halvings(1200, 900, 827, 620))
        assertEquals(listOf(600 to 450), halvings(1200, 900, 600, 450))
        assertEquals(emptyList<Pair<Int, Int>>(), halvings(300, 200, 300, 200))
    }

    @Test fun subsamplingNeverGoesBelowTheTarget() {
        assertEquals(8, sampleSize(1796, 2161, 150, 180))
        assertEquals(1, sampleSize(1796, 2161, 1000, 1000))
        assertEquals(2, sampleSize(3000, 450, 900, 135))
    }
}
