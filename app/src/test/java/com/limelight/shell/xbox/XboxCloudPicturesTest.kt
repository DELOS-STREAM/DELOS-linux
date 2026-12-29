package com.limelight.shell.xbox

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

/** A decoded picture is as large as it is shown: no larger, which costs memory, and never enlarged, which softens it. */
class XboxCloudPicturesTest {
    @Test fun aPictureIsDecodedToTheSizeItIsShownIn() {
        val cover = IntSize(480, 720)
        assertEquals(IntSize(320, 480), fittedSize(cover, 320))
        assertEquals("nearly its own size: as it is", cover, fittedSize(cover, 450))
        assertEquals("never enlarged", cover, fittedSize(cover, 900))
        assertEquals("no size asked for: whole", cover, fittedSize(cover, 0))
        assertEquals("a strip keeps a line", IntSize(10, 1), fittedSize(IntSize(1000, 20), 10))
    }
}
