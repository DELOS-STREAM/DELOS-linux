package com.limelight.shell.data

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SmallPicturesTest {
    @Test fun aPictureDrawnAtHalfItsSizeOrMoreIsDrawnItself() {
        assertNull(SmallPictures.target(600, 900, IntSize(300, 450)))
        assertNull(SmallPictures.target(600, 900, IntSize(900, 1350)))
        assertEquals(IntSize(300, 450), SmallPictures.target(600, 900, IntSize(299, 448)))
    }

    /** The whole picture is made, so whoever draws it crops it as before. */
    @Test fun theSmallestHalfThatIsStillLargerIsTaken() {
        assertEquals(IntSize(75, 112), SmallPictures.target(600, 900, IntSize(55, 81)))
        assertEquals(IntSize(230, 107), SmallPictures.target(920, 430, IntSize(100, 80)))
        assertEquals(IntSize(115, 53), SmallPictures.target(920, 430, IntSize(100, 80), fit = true))
        // Cropped, the box needs more than half of it; whole, it does not
        assertNull(SmallPictures.target(920, 430, IntSize(100, 215)))
    }

    @Test fun nothingIsMadeBeforeTheSizeIsKnownAndASliverKeepsAPixel() {
        assertNull(SmallPictures.target(600, 900, IntSize.Zero))
        assertNull(SmallPictures.target(0, 0, IntSize(10, 10)))
        assertEquals(IntSize(500, 2), SmallPictures.target(4000, 20, IntSize(10, 10), fit = true))
    }
}
