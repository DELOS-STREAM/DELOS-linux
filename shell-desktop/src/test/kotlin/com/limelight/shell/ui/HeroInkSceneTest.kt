package com.limelight.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.system.WifiStatus
import org.jetbrains.skia.Bitmap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The ink over the real game background ([Backdrop]): it follows the picture that is shown, sharp or blurred, and nothing that was shown before it. */
class HeroInkSceneTest {
    private object NoLifecycle : LifecycleOwner {
        override val lifecycle = object : Lifecycle() {
            override val currentState = State.DESTROYED
            override fun addObserver(observer: LifecycleObserver) = Unit
            override fun removeObserver(observer: LifecycleObserver) = Unit
        }
    }

    private val colors = delosColors(Appearance(), null)
    private val home = kotlin.io.path.createTempDirectory("heroink").toFile()
    private var hero by mutableStateOf<GameArt?>(null)
    private var deep by mutableStateOf(false)
    private lateinit var scene: ImageComposeScene
    private var time = 0L

    private fun picture(color: Color) = ImageBitmap(480, 300).also { Canvas(it).drawRect(0f, 0f, 480f, 300f, Paint().apply { this.color = color }) }.finished()

    /** A game of its own for every test: what is measured is kept for the life of the process. */
    private fun game(name: String, color: Color?) = GameArt("$name ${System.nanoTime()}", 200f, 235f, Symbols.SPORTS_ESPORTS, color?.let(::picture))

    private fun open(blur: Int, width: Int = 1920, height: Int = 1080, stage: StageMetrics = StageMetrics(dpPerPx = 1f), content: @Composable () -> Unit) {
        scene = ImageComposeScene(width, height, Density(1f)) {
            CompositionLocalProvider(
                LocalContext provides Context(home, home, ShellText("en")), LocalDelosColors provides colors, LocalStage provides stage, LocalReducedMotion provides true,
                LocalLifecycleOwner provides NoLifecycle, LocalShownHero provides { hero?.let { ShownHero(it.id, 1f, it.image != null, deep) } },
            ) {
                Backdrop(Appearance(background = BackgroundKind.STILL, heroBlur = blur, heroOpacity = 100), colors, hero)
                content()
            }
        }
    }

    @AfterTest
    fun close() {
        scene.close()
        home.deleteRecursively()
    }

    private fun frame() {
        Snapshot.sendApplyNotifications()
        time += 16
        scene.render(time * 1_000_000).close()
    }

    /** Draws until [done], the measurement being made on a thread of its own; false after twenty seconds, which only a busy machine needs. */
    private fun until(done: () -> Boolean): Boolean {
        repeat(2000) { frame(); if (done()) return true; Thread.sleep(10) }
        return false
    }

    /** The status bar as the shell draws it: larger than the stage ([ZoomedBar]). */
    @Composable
    private fun Bar() = ZoomedBar { StatusBar(null, null, pcOnline = false, wifi = WifiStatus(4), battery = null, clock = "12:34") }

    /** The darkest and the brightest pixel where the clock stands, in a window [width] wide whose stage pixel is [px] large. */
    private fun clock(width: Int = 1920, px: Float = 1f): Pair<Float, Float> {
        time += 16
        val image = scene.render(time * 1_000_000)
        val shot = Bitmap().apply { allocN32Pixels(image.width, image.height); image.readPixels(this, 0, 0) }
        val lights = ((width - 130 * px).toInt() until (width - 72 * px).toInt()).flatMap { x -> ((40 * px).toInt() until (80 * px).toInt()).map { y -> Color(shot.getColor(x, y)).luminance() } }
        return lights.min() to lights.max()
    }

    /** Windows whose stages are no round numbers too: the zoomed bar's stage divides them once more. */
    @Test
    fun `the status bar's signs turn dark over a bright sky, blurred or sharp, in every window`() {
        var open = false
        for ((width, height) in listOf(1920 to 1080, 1280 to 800, 2340 to 1080, 2048 to 1536, 1913 to 871)) for (blur in listOf(5, 0)) {
            if (open) scene.close()
            open = true
            val stage = StagePlanner.plan(width.toFloat(), height.toFloat(), StageSizing(tv = false)).metrics()
            hero = game("sky", SKY)
            open(blur, width, height, stage) { Bar() }
            fun signs() = clock(width, stage.dpPerPx)
            // Dark signs and nothing white left: before the picture is there the theme's dark ground holds white ones
            assertTrue(until { signs().let { (darkest, brightest) -> darkest < .1f && brightest < .8f } }, "$width x $height, blur $blur: ${signs()}")
        }
    }

    /** Only what lies behind the signs decides: a picture bright there alone turns them, one dark there alone does not. */
    @Test
    fun `the status bar measures the picture where its signs stand`() {
        /** A picture of the hero area's shape, [there] in its upper right corner (from 72 % across, 17 % down) and [other] elsewhere. */
        fun corner(there: Color, other: Color) = ImageBitmap(500, 300).also {
            val canvas = Canvas(it)
            canvas.drawRect(0f, 0f, 500f, 300f, Paint().apply { color = other })
            canvas.drawRect(360f, 0f, 500f, 50f, Paint().apply { color = there })
        }.finished()
        hero = game("bright corner", null).copy(image = corner(SKY, NIGHT))
        open(0) { Bar() }
        assertTrue(until { clock().first < .1f && clock().second > .5f }, "dark signs on the bright corner: ${clock()}")
        hero = game("dark corner", null).copy(image = corner(NIGHT, SKY))
        assertTrue(until { HeroBitmaps.luma(hero!!.id, HeroArea.Standard) != null })
        repeat(5) { frame() }
        assertTrue(clock().second > .8f, "white signs on the dark corner: ${clock()}")
    }

    @Test
    fun `an app without a picture has the theme's ink again`() {
        var bar = Color.Unspecified
        var tag = Color.Unspecified
        val words = colors.text2
        open(5) {
            bar = colors.overHero(1400f, 26f, 1800f, 78f).text
            Tag(1100, 200, words) { tag = it }
        }
        hero = game("sky", SKY)
        assertTrue(until { bar.luminance() < .1f && tag.luminance() < .1f }, "$bar $tag")
        hero = game("no picture", null)
        frame(); frame()
        assertEquals(colors.text, bar)
        assertEquals(words, tag)
    }

    @Test
    fun `the ink comes back over a dark picture`() {
        var bar = Color.Unspecified
        open(0) { bar = colors.overHero(1400f, 26f, 1800f, 78f).text }
        hero = game("sky", SKY)
        assertTrue(until { bar.luminance() < .1f }, "$bar")
        hero = game("night", NIGHT)
        assertTrue(until { bar == colors.text }, "$bar")
    }

    /** Game info's page brings a darker copy of the picture: bright enough for dark signs at its top, too dark for them further down. */
    @Test
    fun `the ink follows the darkened picture under a scrolled page`() {
        var bar = Color.Unspecified
        open(0) { bar = colors.overHero(1400f, 26f, 1800f, 78f).text }
        hero = game("haze", Color(0xFFA8A8A8))
        assertTrue(until { bar.luminance() < .1f }, "$bar")
        deep = true
        assertTrue(until { bar == colors.text }, "$bar")
        deep = false
        assertTrue(until { bar.luminance() < .1f }, "$bar")
        hero = game("sky", SKY)
        deep = true
        frame(); frame()
        assertTrue(until { bar.luminance() < .1f }, "a white sky stays bright when darkened: $bar")
    }

    @Test
    fun `a tag is judged with the fades it lies on, in Game info with those of its page`() {
        val places = listOf(40, 200, 360, 520, 680, 1100)
        val home = HashMap<Int, Color>()
        val info = HashMap<Int, Color>()
        open(5) {
            for (x in places) {
                Tag(x, 330, colors.text2) { home[x] = it }
                Tag(x, 330, colors.text2, overview = true) { info[x] = it }
            }
        }
        hero = game("sky", SKY)
        assertTrue(until { home[1100]!!.luminance() < .1f }, "$home")
        assertEquals(colors.text2, home[40], "under the left fade the theme's words read")
        assertTrue(places.any { home[it] != info[it] }, "$home\n$info")
    }

    /** The settings' preview renders the same game for another crop (a phone is no 16:9 stage). */
    @Test
    fun `another crop of the picture does not change what is measured for the stage`() {
        open(5) {}
        val game = game("tall", SKY)
        val tall = HeroArea.of(1920f, 1440f)
        fun measured(area: HeroArea) = HeroBitmaps.luma(game.id, area)
        HeroBitmaps.render(game.id, game.image!!, 5, tall)
        assertTrue(until { measured(tall) != null })
        val before = measured(tall)
        HeroBitmaps.render(game.id, game.image!!, 5, HeroArea.Standard)
        assertTrue(until { measured(HeroArea.Standard) != null })
        assertSame(before, measured(tall))
        HeroBitmaps.measure(game.id, game.image!!, tall)
        assertFalse(until { measured(tall) !== before }, "a picture is measured once")
    }

    @Test
    fun `a tag's rim turns with its words`() {
        val rim = Color(0x40FF8040)
        var turned = Color.Unspecified
        var own = Color.Unspecified
        open(5) {
            turned = tagRim(rim, Color(0xFF10202A))
            own = tagRim(rim, Color(0xFFE0E8F0))
        }
        frame()
        assertNotEquals(rim, turned)
        assertEquals(rim, own)
    }

    @Composable
    private fun Tag(x: Int, y: Int, words: Color, overview: Boolean = false, ink: (Color) -> Unit) {
        val (place, color) = rememberTagInk(words, colors.surface, overview = overview)
        ink(color)
        Box(Modifier.offset(x.dp, y.dp).then(place).size(120.dp, 40.dp))
    }

    private companion object {
        val SKY = Color(0xFFDCE4EA)
        val NIGHT = Color(0xFF101820)
    }
}
