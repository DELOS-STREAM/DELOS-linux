package com.limelight.shell.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The screen without its camera cutout (#166): what Beside the cutout streams as the native resolution. */
class CameraCutoutTest {
    @Test fun aPunchHoleTakesItsBandOffEitherLandscapeAndUpright() {
        // 2340 x 1080 with a 96 px deep hole: 2244 rounded down to the encoders' step of 8
        assertEquals(2240 to 1080, CameraCutout.freeSize(2340, 1080, 96, 0, 0, 0))
        assertEquals(2240 to 1080, CameraCutout.freeSize(2340, 1080, 0, 0, 96, 0))
        assertEquals(2240 to 1080, CameraCutout.freeSize(1080, 2340, 0, 96, 0, 0))
    }

    @Test fun aNotchReportedOnBothSidesTakesBoth() {
        // An iPhone 15 Pro in landscape reports the Dynamic Island's 59 pt on both sides (177 px at 3x) of its 2556 x 1179 panel
        assertEquals(2200 to 1176, CameraCutout.freeSize(2556, 1179, 177, 0, 177, 0))
    }

    @Test fun theSizeAlwaysSuitsAnEncoder() {
        val size = CameraCutout.freeSize(2400, 1080, 101, 0, 0, 0)!!
        assertEquals(0, size.first % CameraCutout.ALIGN)
        assertEquals(0, size.second % CameraCutout.ALIGN)
        assertTrue(size.first <= 2400 - 101)
    }

    @Test fun noCutoutHasNoSize() {
        assertNull(CameraCutout.freeSize(2340, 1080, 0, 0, 0, 0))
        assertNull(CameraCutout.freeSize(100, 50, 100, 0, 0, 0))
    }

    @Test fun onlyBesideKeepsThePictureBesideIt() {
        assertTrue(CameraCutout.beside(mapOf(CameraCutout.KEY to CameraCutout.BESIDE)))
        assertFalse(CameraCutout.beside(mapOf(CameraCutout.KEY to CameraCutout.WHOLE)))
        assertFalse(CameraCutout.beside(emptyMap<String, Any>()))
    }
}
