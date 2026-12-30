package com.limelight.shell.xbox

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.shell.FocusTracker
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.screens.StartFocus
import com.limelight.shell.screens.StartItem
import com.limelight.shell.screens.StartSide
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.CueHaptic
import com.limelight.shell.ui.CuePads
import com.limelight.shell.ui.DesktopCuePads
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.delosColors
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxKept
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The XBOX side's focus and its two halves: every move is announced, however fast one follows the other, and the switch keeps the player's place. */
class XboxStartFocusSceneTest {
    private class Pads : CuePads {
        override val vibrating = MutableStateFlow(true)
        val played = mutableListOf<CueHaptic>()
        val ticks get() = played.count { it == CueHaptic.TICK }
        override fun play(haptic: CueHaptic) {
            played += haptic
        }
    }

    /** Nothing here follows the lifecycle: its collectors need a main dispatcher, which these tests have none of. */
    private object NoLifecycle : LifecycleOwner {
        override val lifecycle = object : Lifecycle() {
            override val currentState = State.DESTROYED
            override fun addObserver(observer: LifecycleObserver) = Unit
            override fun removeObserver(observer: LifecycleObserver) = Unit
        }
    }

    private object NoSource : XboxSource {
        override val account = MutableStateFlow(XboxAccountState(signedIn = true))
        override val kept = MutableStateFlow(emptyList<XboxKept>())
        override val player = MutableStateFlow<XboxPlayer?>(null)
        override fun signIn() = Unit
        override fun cancelSignIn() = Unit
        override fun refresh(all: Boolean) = Unit
        override fun signOut(): () -> Unit = {}
        override fun add(console: XboxConsole) = Unit
        override fun rename(id: String, name: String) = Unit
        override fun remove(id: String): () -> Unit = {}
    }

    private fun start(ids: List<String>, cloud: Boolean): XboxStart {
        val account = XboxAccountState(signedIn = true, listed = ids.map { XboxConsole(it, it, "XboxSeriesX", "On", awayWarning = false, wirelessWarning = false) })
        val content = com.limelight.xbox.XboxStartContent.of(account, ids.map { XboxKept(it, it, "XboxSeriesX") }, cloud)
        return XboxStart(NoSource, content, account, null, StartSide("sub", (ids + "add").map { StartItem(it, null) }, "settings", "notice"))
    }

    private val pads = Pads()
    private val shell = ShellState(Screen.Start)
    private val home = kotlin.io.path.createTempDirectory("xboxfocus").toFile()
    private lateinit var focus: FocusManager
    private lateinit var scene: ImageComposeScene
    private var time = 0L

    @BeforeTest
    fun start() {
        DesktopCuePads.pads = pads
        StartFocus.xbox = null
        XboxHalves.reset()
        open()
        assertEquals("a", shell.startFocus)
    }

    private fun open(cloud: Boolean = true) {
        scene = ImageComposeScene(1920, 1080, Density(1f)) {
            CompositionLocalProvider(
                LocalContext provides Context(home, home, ShellText("en")), LocalDelosColors provides delosColors(Appearance(), null), LocalShell provides shell, LocalFocusTracker provides FocusTracker(),
                LocalLifecycleOwner provides NoLifecycle, LocalWindowInfo provides object : WindowInfo { override val isWindowFocused = true },
                LocalFeedback provides Feedback().apply { soundsEnabled = false }, LocalStage provides StageMetrics(dpPerPx = 1f), LocalReducedMotion provides true,
            ) {
                focus = LocalFocusManager.current
                val start = start(listOf("a", "b", "c"), cloud)
                XboxStartContent("Hi", start, listOf(start.side), requestFocus = true)
            }
        }
        frames()
        // The first focus is silent for a while
        Thread.sleep(500)
        pads.played.clear()
    }

    @AfterTest
    fun close() {
        scene.close()
        StartFocus.xbox = null
        XboxHalves.reset()
        DesktopCuePads.pads = null
        home.deleteRecursively()
    }

    private fun frames() = repeat(6) {
        time += 16
        scene.render(time * 1_000_000)
    }

    private fun move(direction: FocusDirection) {
        // Past the guard against a cue asked for twice, far within the first focus' silence
        Thread.sleep(Feedback.REPEAT_GUARD_MS + 15)
        focus.moveFocus(direction)
        frames()
    }

    @Test
    fun `every move between the circles is announced`() {
        val seen = listOf(FocusDirection.Right, FocusDirection.Right, FocusDirection.Left, FocusDirection.Right).map { move(it); shell.startFocus }
        assertEquals(listOf<String?>("b", "c", "b", "c"), seen)
        assertEquals(4, pads.ticks)
    }

    private fun pull(direction: Int) {
        Thread.sleep(Feedback.REPEAT_GUARD_MS + 15)
        shell.onTrigger!!(direction)
        frames()
    }

    @Test
    fun `the triggers turn the halves and the focus comes back to the console left last`() {
        move(FocusDirection.Right)
        pull(1)
        assertEquals(true, XboxHalves.cloud)
        assertEquals<String?>(StartFocus.CARD, shell.startFocus)
        // A pull towards the half already shown does nothing
        val cues = pads.played.size
        pull(1)
        assertEquals(cues, pads.played.size)
        pull(-1)
        assertEquals(false, XboxHalves.cloud)
        assertEquals<String?>("b", shell.startFocus)
    }

    @Test
    fun `the switch has its own cue and the very next move is announced`() {
        pull(1)
        assertEquals(1, pads.played.size)
        move(FocusDirection.Down)
        assertEquals<String?>(StartFocus.SETTINGS, shell.startFocus)
        move(FocusDirection.Up)
        assertEquals<String?>(StartFocus.CARD, shell.startFocus)
        assertEquals(3, pads.played.size)
    }

    @Test
    fun `the focus on the settings stays there when the halves turn`() {
        move(FocusDirection.Down)
        pull(1)
        assertEquals<String?>(StartFocus.SETTINGS, shell.startFocus)
        move(FocusDirection.Up)
        assertEquals<String?>(StartFocus.CARD, shell.startFocus)
    }

    @Test
    fun `leaving the start screen and coming back keeps the half and the focus`() {
        pull(1)
        scene.close()
        shell.startFocus = null
        open()
        assertEquals(true, XboxHalves.cloud)
        assertEquals<String?>(StartFocus.CARD, shell.startFocus)
    }

    @Test
    fun `a tap on the switch turns the halves`() {
        // "Cloud gaming" is the right half of the switch, between the greeting and the circles
        val y = (150..330 step 6).firstOrNull { y ->
            tap(1010f, y.toFloat())
            XboxHalves.cloud
        }
        assertEquals(true, y != null)
        assertEquals<String?>(StartFocus.CARD, shell.startFocus)
    }

    private fun tap(x: Float, y: Float) {
        val at = androidx.compose.ui.geometry.Offset(x, y)
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press, at, timeMillis = time, type = androidx.compose.ui.input.pointer.PointerType.Touch)
        frames()
        scene.sendPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Release, at, timeMillis = time, type = androidx.compose.ui.input.pointer.PointerType.Touch)
        repeat(6) { frames() }
    }

    @Test
    fun `without the cloud there is nothing to turn`() {
        scene.close()
        open(cloud = false)
        assertEquals(null, shell.onTrigger)
        move(FocusDirection.Right)
        assertEquals<String?>("b", shell.startFocus)
    }
}
