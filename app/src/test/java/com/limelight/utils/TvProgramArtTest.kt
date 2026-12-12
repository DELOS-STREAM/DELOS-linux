package com.limelight.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.http.NvApp
import com.limelight.utils.TvRecentGames.ArtSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvProgramArtTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val pc = "pc-1"

    @After fun tearDown() {
        File(context.filesDir, "artwork").deleteRecursively()
        File(context.filesDir, TvProgramArt.DIR).deleteRecursively()
        File(context.cacheDir, "boxart").deleteRecursively()
    }

    private fun png(file: File, width: Int, height: Int, color: Int) {
        file.parentFile!!.mkdirs()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun card(appId: Int): Bitmap {
        val file = TvProgramArt.file(context.filesDir, pc, appId)
        val bitmap = BitmapFactory.decodeFile(file.path)
        assertNotNull(bitmap)
        return bitmap
    }

    private fun assertWide(card: Bitmap) {
        assertEquals(TvProgramArt.WIDTH, card.width)
        assertEquals(TvProgramArt.HEIGHT, card.height)
    }

    @Test fun theSteamGridDbWideCoverShowsWholeOnItsOwnColors() {
        // SteamGridDB's wide covers are 920 x 430, wider than 16:9: whole, with bands of its blurred colors above and below
        png(File(context.filesDir, "artwork/$pc/7/wide"), 920, 430, Color.RED)
        png(File(context.cacheDir, "boxart/$pc/7.png"), 200, 300, Color.BLUE)
        assertEquals(ArtSource.WIDE, TvProgramArt.render(context, pc, NvApp("Celeste", null, 7, false)))
        val card = card(7)
        assertWide(card)
        val center = card.getPixel(card.width / 2, card.height / 2)
        assertNear(255, Color.red(center))
        assertNear(0, Color.blue(center))
        val band = card.getPixel(card.width / 2, 4)
        assertTrue(Color.red(band) in 120..200)
        assertNear(0, Color.blue(band))
    }

    @Test fun aHostUtilityUsesItsBuiltInWideArt() {
        png(File(context.filesDir, "artwork/$pc/3/wide"), 920, 430, Color.RED)
        assertEquals(ArtSource.BUNDLED_WIDE, TvProgramArt.render(context, pc, NvApp("Desktop", null, 3, false)))
        assertWide(card(3))
    }

    @Test fun withoutAWideCoverThePosterSitsOnTheGamesColors() {
        png(File(context.cacheDir, "boxart/$pc/8.png"), 200, 300, Color.BLUE)
        assertEquals(ArtSource.POSTER_CARD, TvProgramArt.render(context, pc, NvApp("Hades", null, 8, false)))
        val card = card(8)
        assertWide(card)
        // The poster stands at the right edge, inset like the library's placeholder title
        val poster = card.getPixel(card.width - 100, card.height / 2)
        assertNear(255, Color.blue(poster))
        assertNear(0, Color.red(poster))
    }

    @Test fun aLandscapeBoxArtLeavesRoomForTheName() {
        // A PC may send box art of any shape: it takes at most 40 % of the card's width
        png(File(context.cacheDir, "boxart/$pc/8.png"), 1600, 900, Color.BLUE)
        assertEquals(ArtSource.POSTER_CARD, TvProgramArt.render(context, pc, NvApp("Hades", null, 8, false)))
        val card = card(8)
        assertNear(255, Color.blue(card.getPixel(720, card.height / 2)))
        assertTrue(Color.blue(card.getPixel(300, card.height / 2)) < 200)
    }

    @Test fun anUnreadableWideCoverFallsBackToTheTitleCard() {
        val broken = File(context.filesDir, "artwork/$pc/9/wide")
        broken.parentFile!!.mkdirs()
        broken.writeText("not an image")
        assertEquals(ArtSource.TITLE_CARD, TvProgramArt.render(context, pc, NvApp("Tunic", null, 9, false)))
        assertWide(card(9))
    }

    @Test fun aNewCardReplacesTheOldOne() {
        assertEquals(ArtSource.TITLE_CARD, TvProgramArt.render(context, pc, NvApp("Celeste", null, 7, false)))
        png(File(context.filesDir, "artwork/$pc/7/wide"), 920, 430, Color.RED)
        assertEquals(ArtSource.WIDE, TvProgramArt.render(context, pc, NvApp("Celeste", null, 7, false)))
        assertNear(255, Color.red(card(7).getPixel(TvProgramArt.WIDTH / 2, TvProgramArt.HEIGHT / 2)))
        assertEquals(listOf("card.jpg"), TvProgramArt.file(context.filesDir, pc, 7).parentFile!!.list()!!.toList())
    }

    private fun assertNear(expected: Int, actual: Int) = org.junit.Assert.assertEquals(expected.toFloat(), actual.toFloat(), 6f)
}
