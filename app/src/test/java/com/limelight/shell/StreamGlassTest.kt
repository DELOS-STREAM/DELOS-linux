package com.limelight.shell

import androidx.compose.ui.graphics.Color
import com.limelight.shell.ui.GLASS_LIFT_MEDIA
import com.limelight.shell.ui.GLASS_TINT_SHARE
import com.limelight.shell.ui.mediaGlassTint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stream menu's glass over the video (docs/DESIGN_SYSTEM.md G1, "Glass over the stream's video"). */
class StreamGlassTest {
    @Test
    fun theCopyUnderTheGlassIsBlurredAsTheWindowBlursThePicture() {
        // 50 window pixels over a copy stretched 8 times: 6.25 of its own pixels, the same blur once stretched
        assertEquals(6.25f, pictureCopyBlur(50f, 8f), 1e-4f)
        // The sharp pages (no window blur) and the start of the entrance keep the floor, so the copy's pixels never show
        assertEquals(PICTURE_COPY_MIN_BLUR, pictureCopyBlur(0f, 8f), 0f)
        assertEquals(PICTURE_COPY_MIN_BLUR, pictureCopyBlur(8f, 8f), 0f)
    }

    @Test
    fun glassOverTheVideoTakesTheScrimAtTheOneShare() {
        val scrim = Color.hsl(230f, .5f, .03f, .62f)
        val surface = Color.hsl(230f, .2f, .19f, .84f)
        val large = mediaGlassTint(surface, scrim, large = true)
        // Large glass: the scrim's colour at the one share of the surface token's alpha, never the surface's own colour
        assertEquals(scrim.copy(alpha = .84f * GLASS_TINT_SHARE), large)
        // Small glass: the same share, lifted to its lightness so the tiles do not read darker than the picture beside them
        val small = mediaGlassTint(surface, scrim, large = false)
        assertEquals(.84f * GLASS_TINT_SHARE, small.alpha, .005f)
        val lightness = (maxOf(small.red, small.green, small.blue) + minOf(small.red, small.green, small.blue)) / 2f
        assertEquals(GLASS_LIFT_MEDIA, lightness, .01f)
        assertTrue("keeps the scrim's blue", small.blue > small.red)
    }
}
