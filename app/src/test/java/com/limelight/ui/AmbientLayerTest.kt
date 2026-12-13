package com.limelight.ui

import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import com.limelight.binding.video.AmbientSettings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Ambient mode's view in the stream (#174): shown only while the mode is on and the picture leaves bars on the screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AmbientLayerTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val room = FrameLayout(context)
    private val fill = TextureView(context).also { room.addView(it, FrameLayout.LayoutParams(-1, -1)) }
    private val picture = View(context).also { room.addView(it) }
    private val layer = AmbientLayer(fill, picture, AmbientSettings(enabled = true))

    @After fun tearDown() = layer.release()

    /** A [width] × [height] screen with the picture at [left], [top] of [pictureWidth] × [pictureHeight]. */
    private fun place(width: Int, height: Int, left: Int, top: Int, pictureWidth: Int, pictureHeight: Int) {
        room.layout(0, 0, width, height)
        fill.layout(0, 0, width, height)
        picture.layout(left, top, left + pictureWidth, top + pictureHeight)
        layer.onPreDraw()
    }

    @Test fun theFillShowsOnlyWhileTheModeIsOnAndThePictureLeavesBars() {
        // A 16:9 picture on a 4:3 screen: bars above and below
        place(2048, 1536, 0, 192, 2048, 1152)
        assertEquals(View.VISIBLE, fill.visibility)
        // The same picture filling a 16:9 screen: no bars
        place(1920, 1080, 0, 0, 1920, 1080)
        assertEquals(View.GONE, fill.visibility)
        place(2048, 1536, 0, 192, 2048, 1152)
        layer.setSettings(AmbientSettings(enabled = false))
        assertEquals(View.GONE, fill.visibility)
    }

    @Test fun removeLetterboxingShowsTheFillOverAPictureThatFillsTheScreen() {
        // A 16:9 picture filling a 16:9 screen: the game's own bars inside it may still be filled (#289)
        layer.setSettings(AmbientSettings(enabled = true, removeLetterbox = true))
        place(1920, 1080, 0, 0, 1920, 1080)
        assertEquals(View.VISIBLE, fill.visibility)
        // Clear where the picture shows: the stream is seen through it
        assertEquals(false, fill.isOpaque)
        layer.setSettings(AmbientSettings(enabled = false, removeLetterbox = true))
        assertEquals(View.GONE, fill.visibility)
    }

    @Test fun aZoomedPictureThatCoversTheScreenLeavesNoBars() {
        place(2048, 1536, 0, 192, 2048, 1152)
        picture.scaleX = 1.5f
        picture.scaleY = 1.5f
        layer.onPreDraw()
        assertEquals(View.GONE, fill.visibility)
    }
}
