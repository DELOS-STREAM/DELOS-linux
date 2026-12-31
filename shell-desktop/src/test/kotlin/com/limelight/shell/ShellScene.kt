package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.profiles.ProfilesManager
import com.limelight.shell.companion.SettingsHelpPage
import com.limelight.shell.data.App
import com.limelight.shell.data.ArtworkStore
import com.limelight.shell.data.BoxArtCache
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.GameMetadataStore
import com.limelight.shell.data.IgdbImageCache
import com.limelight.shell.data.Library
import com.limelight.shell.data.Pc
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.BackDispatcher
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.LocalActivity
import com.limelight.shell.platform.LocalBackDispatcher
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.GpuFitStore
import com.limelight.shell.settings.Startup
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.settings.TutorialStore
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.InputKind
import com.limelight.update.Updates
import kotlinx.coroutines.flow.MutableStateFlow

/** The whole shell of a player with one profile and one PC with a few games, drawn by hand with a controller in use: nothing of it reaches a network. */
@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class ShellScene(screen: Screen = Screen.Start, link: ShellLink? = null, known: List<Pc> = listOf(pc), artworkOf: (Context) -> ArtworkStore = ::ArtworkStore, startup: Startup = Startup()) : AutoCloseable {
    private val home = kotlin.io.path.createTempDirectory("shell").toFile()
    val context = Context(home, home, ShellText("en"))
    val profiles: ProfileStore
    val shell = ShellState(screen)
    val keys = GlobalKeys()
    private var windowFocused by mutableStateOf(true)
    /** Whether anything of the shell has the focus. */
    var held = false
        private set
    private val scene: ImageComposeScene
    private val repo: PcRepository
    private val back = BackDispatcher()
    private lateinit var focus: FocusManager
    private var time = 0L

    init {
        SceneMain.open()
        ControllerGlyphs.preview(InputKind.CONTROLLER)
        ProfilesManager.getInstance().load(context)
        Updates.store(context).enabled = false
        GpuFitStore(context).markDeviceBenchmarkSeen()
        TutorialStore(context).markSeen()
        profiles = ProfileStore(context)
        profiles.create("Player", 2)
        profiles.settings().edit().putBoolean("ui_reduced_motion", true).putBoolean("ui_sounds", false).commit()
        val appearance = AppearanceStore(profiles::settings)
        repo = PcRepository(context, profiles::settings)
        pcs(*known.toTypedArray())
        repo.field<MutableStateFlow<Library>>("_library").value = Library.Ready(pc, apps, emptySet(), 0)
        val metadata = GameMetadataStore(context, profiles::settings)
        val (boxArt, artwork, images) = Triple(BoxArtCache(context) { null }, artworkOf(context), IgdbImageCache(context))
        val launcher = GameLauncher(context, repo)
        val setup = PcSetup(context, repo, profiles)
        val startups = StartupStore(profiles::settings).apply { update { startup } }
        val window = object : WindowInfo { override val isWindowFocused get() = windowFocused }
        scene = ImageComposeScene(480, 270, Density(.25f), SceneMain) {
            focus = LocalFocusManager.current
            CompositionLocalProvider(
                LocalContext provides context, LocalActivity provides context, LocalConfiguration provides context.resources.configuration, LocalBackDispatcher provides back,
                LocalLifecycleOwner provides InFront, LocalWindowInfo provides window,
            ) {
                Box(Modifier.fillMaxSize().onFocusChanged { held = it.hasFocus }) {
                    ShellRoot(appearance, Feedback(), keys, repo, boxArt, artwork, metadata, images, launcher, profiles, startups, setup, MutableStateFlow(link), MutableStateFlow(null), shell)
                }
            }
        }
        frames(60)
    }

    fun frames(count: Int = 30) = repeat(count) {
        time += 16
        SceneMain.run()
        scene.render(time * 1_000_000)
        // Delays run in real time, beside the frames
        Thread.sleep(8)
    }

    /** The PCs the service knows, in the order it met them. */
    fun pcs(vararg pcs: Pc) { repo.field<MutableStateFlow<List<Pc>>>("_pcs").value = pcs.toList() }

    /** Another window takes the focus, as a stream's does; what had it in this one has it no more. */
    fun leave() {
        windowFocused = false
        focus.clearFocus(force = true)
    }

    fun comeBack() { windowFocused = true }

    /** Back: B of a pad, Escape. */
    fun back(): Boolean = back.back().also { frames(60) }

    /** The settings row with the focus, as the page names it to the companion screen that would show its help. */
    fun focusedRow(): String? = shell.companionPages.values.firstNotNullOfOrNull { it as? SettingsHelpPage }?.help?.identity

    /** A press of a pad's button that the shell takes everywhere ([GlobalKeys]); returns whether it did. */
    fun button(code: Int): Boolean {
        val taken = keys.dispatch(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0)) or keys.dispatch(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, code, 0))
        frames()
        return taken
    }

    fun press(key: Key, frames: Int = 12) {
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, KeyEventType.KeyDown))
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, KeyEventType.KeyUp))
        frames(frames)
    }

    /** The shell is in front: what it collects goes on. */
    object InFront : LifecycleOwner {
        override val lifecycle = object : Lifecycle() {
            override val currentState = State.RESUMED
            override fun addObserver(observer: LifecycleObserver) {
                for (event in listOf(Event.ON_CREATE, Event.ON_START, Event.ON_RESUME)) (observer as? LifecycleEventObserver)?.onStateChanged(InFront, event)
            }
            override fun removeObserver(observer: LifecycleObserver) = Unit
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> Any.field(name: String): T = javaClass.getDeclaredField(name).apply { isAccessible = true }.get(this) as T

    companion object {
        val pc = pc("pc", "Desk")
        fun pc(id: String, name: String, paired: Boolean = true) =
            Pc(id, name, name, online = true, paired = paired, runningGameId = 0, canWake = false, details = ComputerDetails())
        val apps = (7..12).map { App(it, "Game $it", hdr = false, running = false, NvApp("Game $it", null, it, false)) }
    }

    override fun close() {
        scene.close()
        profiles.streamProfiles.close()
        SceneMain.close()
        ControllerGlyphs.preview(InputKind.TOUCH)
        home.deleteRecursively()
    }
}
