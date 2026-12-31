package com.limelight.shell

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.use
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.diag.Problem
import com.limelight.diag.ProblemKind
import com.limelight.display.SecondDisplayOverride
import com.limelight.nvstream.http.NvApp
import com.limelight.profiles.ProfilesManager
import com.limelight.shell.data.App
import com.limelight.shell.data.ArtFilters
import com.limelight.shell.data.ArtKind
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.Pc
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.data.SgdbGame
import com.limelight.shell.data.SgdbImage
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.ShellText
import com.limelight.shell.screens.streamLines
import com.limelight.shell.settings.Startup
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Motion
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertEquals

/** The real shell: the focus and the pad's buttons where one screen, layer or stream follows another. */
class ShellFocusSceneTest {
    private val pc = ShellScene.pc
    private val app = ShellScene.apps.first()

    @Test
    fun `a start that was cancelled gives the focus back once the window has it`() = ShellScene().use { scene ->
        assertEquals(true, scene.held)
        val had = scene.shell.startFocus
        // Remote input alone: the picture's settings would load the stream's native part, which no test has
        val input = App(1, "Input", hdr = false, running = false, NvApp("Input", "8CB5C136-DA67-4F99-B4A1-F9CD35005CF4", 1, false))
        scene.shell.launch = LaunchRequest(1, pc, input, Intent(), null, null)
        // The launch has an element of its own that takes the focus
        scene.frames(20)
        scene.leave()
        scene.frames(20)
        scene.shell.launch = null
        scene.frames(40)
        assertEquals(false, scene.held, "the stream's window has the focus still")
        scene.comeBack()
        scene.frames(20)
        assertEquals(true, scene.held)
        assertEquals(had, scene.shell.startFocus)
    }

    @Test
    fun `the start screen can take the focus back after the dashboard has left`() = ShellScene(Screen.Home).use { scene ->
        scene.shell.navigate(Screen.Start)
        scene.frames(60)
        assertEquals(true, scene.shell.restoreScreenFocus?.invoke())
    }

    /** Over the start screen a card takes the focus; the circle the player was on has it again, not the first one. */
    @Test
    fun `a card that goes gives the focus back to what had it`() = ShellScene().use { scene ->
        scene.pcs(pc, ShellScene.pc("other", "Other"))
        scene.frames(40)
        scene.press(Key.DirectionRight)
        assertEquals("other", scene.shell.startFocus)
        scene.shell.startFocus = null
        scene.shell.problem = Problem("p", ProblemKind.STREAM_FAILED, System.currentTimeMillis(), "Game", "")
        scene.frames(60)
        assertEquals(true, scene.back())
        assertEquals("other", scene.shell.startFocus)
    }

    @Test
    fun `a removed PC leaves the focus on the devices`() = ShellScene().use { scene ->
        scene.pcs(pc, ShellScene.pc("other", "Other"))
        scene.shell.navigate(Screen.Devices)
        scene.frames(40)
        scene.press(Key.DirectionRight)
        scene.press(Key.Enter)
        assertEquals(true, scene.shell.layer is Layer.Context)
        scene.shell.closeLayer()
        scene.pcs(pc)
        scene.frames(60)
        assertEquals(true, scene.held)
    }

    /** The search finds PCs while the player is on one: A pairs that one, wherever its circle moves. */
    @Test
    fun `a PC that is found does not take another one's focus`() = ShellScene().use { scene ->
        val second = ShellScene.pc("second", "Zed", paired = false)
        scene.pcs(second)
        scene.shell.navigate(Screen.PairPc(Screen.Start))
        scene.frames(40)
        scene.pcs(second, ShellScene.pc("first", "Alpha", paired = false))
        scene.frames(20)
        scene.press(Key.Enter, frames = 0)
        assertEquals("second", (scene.shell.screen as? Screen.Pin)?.pcUuid)
    }

    /** A shortcut that started the app: the service names the PCs a moment later. */
    @Test
    fun `a PC's shortcut waits for the PCs`() = ShellScene(link = ShellLink.OpenPc("pc"), known = emptyList()).use { scene ->
        assertEquals(null, scene.shell.portal)
        scene.pcs(pc)
        scene.frames(10)
        assertEquals(true, scene.shell.portal != null)
    }

    /** The PC that DELOS connects to by itself is not the one the player asked for. */
    @Test
    fun `a PC's shortcut goes to that PC alone`() = ShellScene(link = ShellLink.OpenPc("other"), known = emptyList(), startup = Startup("pc", skipStart = true)).use { scene ->
        scene.pcs(pc, ShellScene.pc("other", "Other"))
        scene.frames(10)
        val portal = scene.shell.portal
        assertEquals(1 to true, portal?.id to (portal?.label?.contains("Other") == true), "$portal")
    }

    @Test
    fun `Y opens the search of a console's settings as well`() {
        for ((settings, search) in listOf(Screen.Settings to Screen.SettingsSearch, Screen.PsSettings(true) to Screen.PsSettingsSearch(true)))
            ShellScene().use { scene ->
                scene.shell.navigate(settings)
                scene.frames(40)
                assertEquals(true, scene.button(ShellKeys.KEYCODE_BUTTON_Y), "$settings")
                assertEquals<Screen>(search, scene.shell.screen)
            }
    }

    /** The trials of the decoders answer half a second after the page came and after every change of a video mode. */
    @Test
    fun `an app's settings keep the focus on the row the player is on`() = ShellScene(Screen.Home).use { scene ->
        scene.shell.navigate(Screen.GameSettings(pc, app))
        scene.frames(60)
        repeat(2) { scene.press(Key.DirectionDown) }
        val row = scene.focusedRow()
        scene.frames(120)
        assertEquals(row, scene.focusedRow())
        scene.press(Key.DirectionRight)
        scene.frames(120)
        assertEquals(row, scene.focusedRow(), "after a change")
    }

    /** SteamGridDB, which answers what [slow] waits for only once the player has gone on. */
    private class SlowArtwork(context: Context, private val known: Boolean) : ArtworkStore(context) {
        val slow = CountDownLatch(1)
        val applied = ArrayList<ArtKind>()
        init { apiKey = "key" }
        override fun matched(pc: Pc, app: App) = if (known) SgdbGame(1, app.name, null) else null
        override fun searched(pc: Pc, app: App) = known
        override suspend fun fetch(pc: Pc, app: App, refresh: Boolean): Boolean = withContext(Dispatchers.IO) { slow.await(); true }
        override suspend fun choices(pc: Pc, app: App, kind: ArtKind, filters: ArtFilters): List<SgdbImage> = withContext(Dispatchers.IO) {
            if (kind == ArtKind.WIDE) slow.await()
            emptyList()
        }
        override suspend fun apply(pc: Pc, app: App, kind: ArtKind, image: SgdbImage?) { applied += kind }
    }

    @Test
    fun `an answer for the kind of artwork that was left is no failure of the shown one`() {
        lateinit var store: SlowArtwork
        ShellScene(Screen.Home, artworkOf = { SlowArtwork(it, known = true).also { made -> store = made } }).use { scene ->
            scene.shell.navigate(Screen.Artwork(pc, app))
            scene.frames(60)
            scene.shell.onShoulder!!(1)
            scene.frames(60)
            scene.shell.onShoulder!!(-1)
            scene.frames(60)
            store.slow.countDown()
            scene.frames(40)
            scene.press(Key.Enter)
            assertEquals(listOf(ArtKind.COVER), store.applied, "the first choice has the focus still, not the search a failure offers")
        }
    }

    @Test
    fun `leaving the artwork during its first lookup reports no failure`() {
        lateinit var store: SlowArtwork
        ShellScene(Screen.Home, artworkOf = { SlowArtwork(it, known = false).also { made -> store = made } }).use { scene ->
            scene.shell.navigate(Screen.Artwork(pc, app))
            scene.frames(40)
            scene.shell.navigate(Screen.Home)
            scene.frames(20)
            store.slow.countDown()
            scene.frames(20)
            assertEquals(null, scene.shell.toast)
        }
    }

    /** The start screen's card of a tablet stands there while the player changes the profile beside it. */
    @Test
    fun `the video line is the current profile's`() {
        val home = kotlin.io.path.createTempDirectory("lines").toFile()
        val context = Context(home, home, ShellText("en"))
        ProfilesManager.getInstance().load(context)
        val profiles = ProfileStore(context)
        val first = profiles.create("One", 0)
        profiles.settings().edit().putString("list_fps", "60").commit()
        profiles.create("Two", 1)
        profiles.settings().edit().putString("list_fps", "120").commit()
        var lines = emptyList<String>()
        ImageComposeScene(10, 10) {
            CompositionLocalProvider(LocalContext provides context, LocalConfiguration provides context.resources.configuration, LocalLifecycleOwner provides ShellScene.InFront) { lines = streamLines(profiles) }
        }.use { scene ->
            fun shown(): String { for (i in 1L..5L) { scene.render(i * 16_000_000); Thread.sleep(10) }; return lines[1] }
            assertEquals("120 FPS", shown())
            profiles.switchTo(first.id)
            assertEquals("60 FPS", shown())
        }
        profiles.streamProfiles.close()
        home.deleteRecursively()
    }

    /** What a menu says stays until it has faded out, also when its reason has gone with the click that closed it. */
    @Test
    fun `a closing menu keeps what it was opened with`() {
        var open by mutableStateOf(true)
        var now by mutableStateOf("XBOX")
        var shown = ""
        ImageComposeScene(10, 10) { shown = asOpened(open, now) }.use { scene ->
            var time = 0L
            fun after(ms: Long): String { val end = System.nanoTime() + ms * 1_000_000; do { time += 16_000_000; scene.render(time); Thread.sleep(8) } while (System.nanoTime() < end); return shown }
            assertEquals("XBOX", after(20))
            open = false
            now = "PC"
            assertEquals("XBOX", after(60))
            assertEquals("PC", after(Motion.EXIT + 200L))
            now = "XBOX"
            open = true
            assertEquals("XBOX", after(20))
        }
    }

    /** One window holds the interface and the stream: a second display has no role to choose. */
    @Test
    fun `the desktop offers no second display`() = ShellScene().use { scene ->
        scene.shell.navigate(Screen.Settings)
        scene.shell.settings(PlatformSide.PC).open(SecondDisplayOverride.KEY)
        scene.frames(60)
        assertEquals(false, scene.focusedRow() in listOf(null, SecondDisplayOverride.KEY))
    }
}
