package com.limelight.shell.data

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.UUID

/** Real scaling and decoding: a fine pattern drawn small is even grey, and a cache keeps the large picture only where it is asked for. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SmallPictureBitmapsTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val store = ArtworkStore(context)
    private val pc = Pc("small-${UUID.randomUUID()}", "Test PC", "Test PC", true, true, 0, false, ComputerDetails())
    private val app = App(7, "Some game", false, false, NvApp())
    private val box = IntSize(55, 81)

    /** Lines two pixels wide, black and white: drawn 11 times smaller in one step they turn into broad bands. */
    private fun lines(width: Int = 600, height: Int = 900): Bitmap {
        val pixels = IntArray(width * height) { if ((it % width) / 2 % 2 == 0) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    /** How far the greys of [image] lie apart, without its outermost columns. */
    private fun spread(image: ImageBitmap): Int {
        val bitmap = image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
        val greys = (1 until bitmap.width - 1).map { Color.red(bitmap.getPixel(it, bitmap.height / 2)) }
        return greys.max() - greys.min()
    }

    private fun coverFile(bitmap: Bitmap) = File(context.filesDir, "artwork/${pc.uuid}/${app.id}/${ArtKind.COVER.file}").apply {
        parentFile!!.mkdirs()
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun aFinePatternBecomesEvenGreyWhereOneStepWouldBandIt() {
        val source = lines().asImageBitmap()
        val target = SmallPictures.target(600, 900, box)!!
        assertTrue(spread(scaledImage(source, box.width, box.height, keep = true)) > 60)
        val small = SmallPictures.halved(source, target, keep = true)
        assertEquals(target, IntSize(small.width, small.height))
        assertTrue("greys lie ${spread(small)} apart", spread(small) <= 8)
        assertFalse(source.asAndroidBitmap().isRecycled)
    }

    @Test fun aPictureInMemoryIsMadeOncePerSizeAndStays() = runBlocking {
        val source = lines().asImageBitmap()
        val target = SmallPictures.target(600, 900, box)!!
        val small = SmallPictures.of(source, target)
        assertNotNull(small)
        assertSame(small, SmallPictures.of(source, target))
        assertSame(small, SmallPictures.cached(source, target))
        assertFalse(source.asAndroidBitmap().isRecycled)
    }

    @Test fun aSmallCoverNeverKeepsTheLargeOne() = runBlocking {
        coverFile(lines())
        val result = store.loadResult(pc, app, ArtKind.COVER, box, whole = false)
        assertEquals(75, result.drawn!!.width)
        assertSame(result.drawn, result.image)
        assertNull(store.cachedResult(pc, app, ArtKind.COVER))
        assertSame(result.drawn, store.cachedResult(pc, app, ArtKind.COVER, box, whole = false)!!.drawn)
        // Whoever needs the whole one too does not take the small one for it
        assertNull(store.cachedResult(pc, app, ArtKind.COVER, box, whole = true))
    }

    @Test fun aTileGetsBothFromOneDecodeAndANewImageReplacesBoth() = runBlocking {
        val file = coverFile(lines())
        val result = store.loadResult(pc, app, ArtKind.COVER, box)
        assertEquals(600, result.image!!.width)
        assertEquals(75, result.drawn!!.width)
        assertSame(result.image, store.cachedResult(pc, app, ArtKind.COVER)!!.image)
        assertTrue(spread(result.drawn!!) <= 8)

        Bitmap.createBitmap(300, 450, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }.let { red ->
            file.outputStream().use { red.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        store.version.intValue++
        val changed = store.loadResult(pc, app, ArtKind.COVER, box, whole = false).drawn!!
        assertEquals(Color.RED, changed.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false).getPixel(20, 20))
    }

    @Test fun aCoverDrawnLargeIsDecodedAsBefore() = runBlocking {
        coverFile(lines())
        val result = store.loadResult(pc, app, ArtKind.COVER, IntSize(300, 450), whole = false)
        assertEquals(600, result.image!!.width)
        assertNull(result.drawn)
    }

    @Test fun boxArtFollowsTheSameRule() = runBlocking {
        val cache = BoxArtCache(context) { null }
        File(context.cacheDir, "boxart/${pc.uuid}/${app.id}.png").apply { parentFile!!.mkdirs() }
            .outputStream().use { lines().compress(Bitmap.CompressFormat.PNG, 100, it) }
        val small = cache.loadResult(pc, app, box, whole = false)!!
        assertEquals(75, small.drawn!!.width)
        assertNull(cache.cachedResult(pc, app, box, whole = true))
        val both = cache.loadResult(pc, app, box, whole = true)!!
        assertEquals(600, both.image!!.width)
        assertEquals(75, both.drawn!!.width)
        assertNull(cache.loadResult(pc, app, IntSize(400, 600), whole = false)!!.drawn)
    }

    @Test fun aBrokenOrMissingFileGivesNoPictureAndABuiltInCoverComesFromTheApp() = runBlocking {
        assertNull(store.loadResult(pc, app, ArtKind.COVER, box).image)
        coverFile(lines()).writeText("no picture")
        assertNull(store.loadResult(pc, app, ArtKind.COVER, box).image)
        val cache = BoxArtCache(context) { null }
        assertNull(cache.loadResult(pc, app, box, whole = true))

        val desktop = App(9, "Desktop", false, false, NvApp())
        val untitled = store.loadResult(pc, desktop, ArtKind.COVER, box, whole = false, titled = false)
        assertEquals("artwork/desktop/cover-untitled.jpg", untitled.bundledAsset)
        assertEquals(75, untitled.drawn!!.width)
        assertEquals("artwork/desktop/cover.jpg", store.loadResult(pc, desktop, ArtKind.COVER, box).bundledAsset)
        assertNull(store.loadResult(pc, desktop, ArtKind.LOGO, box).image)
        assertNull(store.cachedResult(pc, desktop, ArtKind.LOGO, box))
    }

    @Test fun aPictureFreedMeanwhileGivesNone() = runBlocking {
        val source = lines().asImageBitmap()
        source.asAndroidBitmap().recycle()
        assertNull(SmallPictures.of(source, IntSize(75, 112)))
    }

    @Test fun onlyAFewSizesOfAPictureAreKept() = runBlocking {
        val source = lines().asImageBitmap()
        for (width in listOf(300, 150, 75, 37)) SmallPictures.of(source, IntSize(width, width * 3 / 2))
        assertNull(SmallPictures.cached(source, IntSize(300, 450)))
        assertNotNull(SmallPictures.cached(source, IntSize(37, 55)))
    }
}
