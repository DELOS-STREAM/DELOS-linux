package com.limelight.shell.xbox

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.shell.FocusTracker
import com.limelight.shell.Layer
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.GlobalKeys
import com.limelight.shell.LocalShell
import com.limelight.shell.Portal
import com.limelight.shell.ScreenFocus
import com.limelight.shell.SceneMain
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.keepScreenFocus
import com.limelight.shell.rememberScreenFocus
import com.limelight.shell.platform.BackDispatcher
import com.limelight.shell.platform.Configuration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.LocalBackDispatcher
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.PortalOverlay
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.rowFirstNavigation
import com.limelight.xbox.CloudAccess
import com.limelight.xbox.CloudDetails
import com.limelight.xbox.CloudFacts
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudPicture
import com.limelight.xbox.CloudPlayTime
import com.limelight.xbox.CloudPlayed
import com.limelight.xbox.CloudRunning
import com.limelight.xbox.CloudTime
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxConsole
import com.limelight.xbox.XboxConsoleGames
import com.limelight.xbox.XboxKept
import com.limelight.xbox.XboxLibrary
import com.limelight.xbox.XboxOffering
import com.limelight.xbox.XboxTarget
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** The cloud's covers never lose the focus: after every change of the list a press of the D-pad goes on from the game it was on. */
class XboxCloudFocusSceneTest {
    /** 160 games, every third of them in the plan, so the whole catalogue puts a game far below its place in the plan's list. */
    private object Games : XboxLibrary {
        private val games = (100 until 260).map { CloudGame("g$it", XboxTarget(XboxOffering.CLOUD, "T$it"), "Game $it", it % 3 == 0, categories = listOf(if (it % 3 == 0) "Mine" else "Others")) }
        val whole = CloudLibrary(CloudAccess.ALLOWED, games = games, checkedAt = 1)
        override val state = MutableStateFlow(whole)
        override val playedChanges = MutableStateFlow(0)
        override fun shown() = Unit
        override fun glance() = Unit
        override fun refresh() = Unit
        override fun visible(ids: List<String>) = Unit
        override fun kept(address: String, kind: CloudPicture) = null
        override suspend fun picture(address: String, kind: CloudPicture) = null
        override suspend fun details(id: String): CloudDetails? = null
        override suspend fun facts(id: String, early: (CloudFacts?) -> Unit): CloudFacts? = null
        override fun played(id: String): CloudPlayTime? = null
        /** What the start card is told; nothing yet: it waits. */
        val answer = MutableStateFlow<CloudAnswer?>(null)
        override suspend fun wait(id: String): Int? = answer.filterNotNull().first { !it.asking }.wait
        override suspend fun running(): CloudRunning? = answer.filterNotNull().first().running
        override suspend fun endRunning() = true
        override suspend fun picturesSize() = 0L
        override suspend fun deletePictures() = Unit
    }

    private object NoSource : XboxSource {
        override val account = MutableStateFlow(XboxAccountState(signedIn = true))
        override val kept: MutableStateFlow<List<XboxKept>> = MutableStateFlow(emptyList())
        override val player = MutableStateFlow<XboxPlayer?>(null)
        override fun signIn() = Unit
        override fun cancelSignIn() = Unit
        override fun refresh(all: Boolean) = Unit
        override fun signOut(): () -> Unit = {}
        override fun add(console: XboxConsole) = Unit
        override fun rename(id: String, name: String) = Unit
        override fun remove(id: String): () -> Unit = {}
    }

    /** What the consoles answer. */
    private object Installed : XboxConsoleGames {
        override val state = MutableStateFlow<Map<String, Set<String>>>(emptyMap())
        override fun look(consoles: Collection<String>) = Unit
    }

    /** The page is in front: what it collects goes on. */
    private object InFront : LifecycleOwner {
        override val lifecycle = object : Lifecycle() {
            override val currentState = State.RESUMED
            override fun addObserver(observer: LifecycleObserver) {
                for (event in listOf(Event.ON_CREATE, Event.ON_START, Event.ON_RESUME)) (observer as? LifecycleEventObserver)?.onStateChanged(InFront, event)
            }
            override fun removeObserver(observer: LifecycleObserver) = Unit
        }
    }

    private val shell = ShellState(Screen.XboxCloud)
    private val home = kotlin.io.path.createTempDirectory("xboxcloud").toFile()
    private val context = Context(home, home, ShellText("en"))
    private val state = XboxCloudState.of(context, Games, Configuration().locales[0])
    private val back = BackDispatcher()
    private val tracker = FocusTracker()
    private val keys = GlobalKeys()
    private lateinit var screenFocus: ScreenFocus
    private val menuRow = FocusRequester()
    private var menu by mutableStateOf(false)
    private var card by mutableStateOf<XboxCloudSheet?>(null)
    private var inCard = false
    private var inBar = false
    private lateinit var focus: FocusManager
    private lateinit var scene: ImageComposeScene
    private var time = 0L

    @BeforeTest
    fun open() {
        SceneMain.open()
        ControllerGlyphs.preview(InputKind.CONTROLLER)
        XboxWorld.previewLibrary = Games
        XboxWorld.preview = NoSource
        state.zone = CloudZone.GRID
        state.focused = "g240"
        scene = ImageComposeScene(1920, 1080, Density(1f), SceneMain) {
            CompositionLocalProvider(
                LocalContext provides context, LocalDelosColors provides delosColors(Appearance(), null), LocalShell provides shell, LocalFocusTracker provides tracker, LocalBackDispatcher provides back,
                LocalLifecycleOwner provides InFront, LocalWindowInfo provides object : WindowInfo { override val isWindowFocused = true },
                LocalFeedback provides Feedback().apply { soundsEnabled = false }, LocalStage provides StageMetrics(dpPerPx = 1f), LocalReducedMotion provides true,
            ) {
                focus = LocalFocusManager.current
                screenFocus = rememberScreenFocus(shell, tracker)
                Box(Modifier.keepScreenFocus(screenFocus, shell, tracker, keys).rowFirstNavigation()) {
                    XboxCloudScreen(Appearance())
                    // The status bar's buttons
                    Box(Modifier.offset(900.dp, 20.dp).onFocusChanged { inBar = it.hasFocus }) { PillButton("bar", null, {}) }
                    Box(Modifier.onFocusChanged { inCard = it.hasFocus }) { XboxCloudLayer((shell.layer as? Layer.XboxCloud)?.sheet ?: card, dev.chrisbanes.haze.rememberHazeState()) { card = null } }
                    PortalOverlay(shell.portal, burst = false, haze = null, reducedMotion = true)
                }
                if (menu) Box(Modifier.size(10.dp).focusRequester(menuRow).focusable())
            }
        }
        frames(40)
        assertEquals("g243", right())
        focus.moveFocus(FocusDirection.Left)
        frames()
    }

    @AfterTest
    fun close() {
        state.info = null
        state.search(null)
        state.filter { CloudFilter() }
        state.setColumns(XboxCloudLayout.kind(StageMetrics(dpPerPx = 1f)), 6)
        scene.close()
        SceneMain.close()
        ControllerGlyphs.preview(InputKind.TOUCH)
        TvLook.preview = false
        Games.answer.value = null
        Games.state.value = Games.whole
        XboxWorld.previewLibrary = null
        XboxWorld.preview = null
        XboxWorld.previewGames = null
        NoSource.kept.value = emptyList()
        Installed.state.value = emptyMap()
        home.deleteRecursively()
    }

    private fun frames(count: Int = 30) = repeat(count) {
        time += 16
        SceneMain.run()
        scene.render(time * 1_000_000)
        // Delays run in real time, beside the frames
        Thread.sleep(8)
    }

    /** The game right of the focus; the page's own memory of the focus does not move without one. */
    private fun right(): String? {
        focus.moveFocus(FocusDirection.Right)
        frames()
        return state.focused
    }

    @Test
    fun `a longer list keeps the focus on its game`() {
        state.filter { it.copy(everything = true) }
        frames()
        assertEquals("g241", right())
    }

    @Test
    fun `another number of covers a row keeps it too`() {
        for (step in listOf(1, 1, -1)) {
            shell.onTrigger!!(step)
            frames()
        }
        assertEquals("g243", right())
    }

    /** Whatever the service answers, now or later, and whatever the card's button says then: it has the focus, and a press never reaches the page behind. */
    @Test
    fun `the start card keeps the focus through every verdict`() {
        val before = state.focused
        val game = state.page.games.first { it.id == before }
        fun held(what: String) {
            frames(12)
            assertEquals(true, inCard, "$what: the card has the focus")
            for (way in listOf(FocusDirection.Right, FocusDirection.Down, FocusDirection.Up, FocusDirection.Left)) focus.moveFocus(way)
            frames(4)
            assertEquals(true, inCard, "$what: the arrows stay in the card")
            assertEquals(before, state.focused, "$what: the page behind did not move")
        }
        val none = CloudRunning(null, 0)
        val answers = mapOf("offline" to CloudAnswer(null, null), "no wait" to CloudAnswer(none, 0), "a queue" to CloudAnswer(none, 40), "another device" to CloudAnswer(CloudRunning(null, 2), null))
        for ((what, answer) in answers) for (back in listOf(false, true)) {
            Games.answer.value = null
            card = XboxCloudSheet.Start(game, null)
            held("not answered yet")
            // The card's second button keeps it as well
            if (back) for (way in listOf(FocusDirection.Right, FocusDirection.Down)) focus.moveFocus(way)
            Games.answer.value = answer
            held(what)
            for (minutes in listOf(0, 90)) {
                Games.state.value = Games.whole.copy(time = CloudTime(minutes, 600))
                held("$what, then $minutes minutes left")
            }
            card = null
            frames()
            Games.state.value = Games.whole
        }
        card = XboxCloudSheet.Start(Games.whole.games.first { !it.playable }, null)
        held("outside the plan, without a genre")
    }

    /** What a stream brought waits while a game's info is open: its new order must not take the focus into the covers behind. */
    private fun consoles(vararg ids: String) {
        XboxWorld.previewGames = Installed
        NoSource.kept.value = ids.map { XboxKept(it, "Console $it", "XboxSeriesX") }
    }

    /** The cloud and the consoles answer in any order while the card is open: its rows change, the focus stays in it. */
    @Test
    fun `the rows for cloud and consoles keep the focus through every answer`() {
        consoles("a", "b")
        val before = state.focused
        card = XboxCloudSheet.Start(state.page.games.first { it.id == before }, null)
        fun held(what: String) {
            frames(12)
            assertEquals(true, inCard, "$what: the card has the focus")
            for (way in listOf(FocusDirection.Down, FocusDirection.Down, FocusDirection.Down, FocusDirection.Right, FocusDirection.Up, FocusDirection.Up, FocusDirection.Up, FocusDirection.Left)) { focus.moveFocus(way); frames(2) }
            assertEquals(true, inCard, "$what: the arrows stay in it")
            assertEquals(before, state.focused, "$what: the page behind did not move")
        }
        held("nothing is known")
        for (installed in listOf(mapOf("a" to emptySet()), mapOf("a" to emptySet(), "b" to setOf("G240")), emptyMap())) {
            Installed.state.value = installed
            held("$installed")
        }
        for (minutes in listOf(90, 0, 90, 0)) {
            // From the cloud's row, which closes when the hours are gone
            repeat(3) { focus.moveFocus(FocusDirection.Up); frames(2) }
            Games.state.value = Games.whole.copy(time = CloudTime(minutes, 600))
            held("$minutes minutes left")
        }
        Games.answer.value = CloudAnswer(null, null)
        held("offline")
    }

    /** A row says all it does: a finger needs one tap, as on a button, also on a row without the focus. */
    @Test
    fun `one tap on a way to play takes it`() {
        consoles("a")
        card = XboxCloudSheet.Start(state.page.games.first { it.id == state.focused }, null)
        frames(60)
        focus.moveFocus(FocusDirection.Down)
        frames()
        val console = tracker.bounds()!!.center
        focus.moveFocus(FocusDirection.Up)
        frames()
        check(tracker.bounds()!!.center != console) { "the cloud's row has the focus" }
        for (type in listOf(PointerEventType.Press, PointerEventType.Release)) {
            scene.sendPointerEvent(type, console, timeMillis = time, type = PointerType.Touch)
            frames(3)
        }
        frames(40)
        assertEquals(null, card)
    }

    @Test
    fun `the buttons for cloud and consoles keep the focus in the info`() {
        consoles("a")
        state.info = state.page.games.first { it.id == "g240" }
        frames(60)
        fun starts() = XboxCloudBar.hints.first().label
        val start = starts()
        Games.state.value = Games.whole.copy(time = CloudTime(0, 600))
        frames()
        assertEquals(start, starts(), "the console's button took the focus from the cloud's")
        assertEquals("g240", state.focused)
        Installed.state.value = mapOf("a" to emptySet())
        frames()
        check(starts() != start) { "it says now that it downloads" }
        assertEquals(true, shell.restoreScreenFocus?.invoke(), "after a card the info's open way takes the focus")
    }

    /** Game info with its two buttons, the focus on the console's "Download". */
    private fun downloads(): String {
        consoles("a")
        Installed.state.value = mapOf("a" to emptySet())
        state.info = state.page.games.first { it.id == "g240" }
        frames(60)
        val cloud = XboxCloudBar.hints.first().label
        press(Key.DirectionRight)
        check(XboxCloudBar.hints.first().label != cloud) { "the console's button has the focus" }
        return cloud
    }

    /** The portal that ends a stream took the focus and nothing gave it back: the D-pad was dead in Game info (owner, 2026-12-30). */
    @Test
    fun `back from a stream the info's used button has the focus`() {
        val cloud = downloads()
        val used = XboxCloudBar.hints.first().label
        shell.portal = Portal(-1, "", "Disconnecting", "", cancellable = false, arriving = true)
        frames(40)
        shell.portal = null
        frames(5)
        assertEquals(true, screenFocus.held)
        frames(60)
        assertEquals(true, screenFocus.held, "also once the portal has faded out")
        assertEquals(used, XboxCloudBar.hints.first().label)
        press(Key.DirectionLeft)
        assertEquals(cloud, XboxCloudBar.hints.first().label, "and the D-pad goes on from it")
        assertEquals("g240", state.focused, "no cover behind took it")
    }

    @Test
    fun `back from a stream that closed the used button the info goes on with the next`() {
        downloads()
        val console = XboxCloudBar.hints.first().label
        press(Key.DirectionLeft)
        shell.portal = Portal(-1, "", "Disconnecting", "", cancellable = false, arriving = true)
        frames(20)
        Games.state.value = Games.whole.copy(time = CloudTime(0, 600))
        frames(20)
        shell.portal = null
        frames(60)
        assertEquals(true, screenFocus.held)
        assertEquals(console, XboxCloudBar.hints.first().label, "the console's button")
    }

    /** What is told under a button can need another room, and the buttons change from beside each other to below each other: each is built anew. */
    @Test
    fun `buttons laid out anew keep the focus in the info`() {
        val cloud = downloads()
        val beside = tracker.bounds()!!.top
        NoSource.kept.value = listOf(XboxKept("a", "The living room's ".repeat(5), "XboxSeriesX"))
        frames(12)
        assertEquals(true, screenFocus.held)
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        check(tracker.bounds()!!.top > beside + 40f) { "the buttons stand below each other" }
        press(Key.DirectionUp)
        assertEquals(cloud, XboxCloudBar.hints.first().label)
    }

    @Test
    fun `the D-pad brings a lost focus back to the screen and nowhere else`() {
        val cloud = downloads()
        fun dispatch(action: Int) = keys.dispatch(KeyEvent(0L, 0L, action, ShellKeys.KEYCODE_DPAD_LEFT, 0))
        assertEquals(false, dispatch(KeyEvent.ACTION_DOWN), "with a focus the press is the page's")
        focus.clearFocus(force = true)
        frames(5)
        assertEquals(false, screenFocus.held)
        shell.portal = Portal(1, "", "Waiting", "", cancellable = true)
        assertEquals(false, dispatch(KeyEvent.ACTION_DOWN), "never under what stands over the screen")
        shell.portal = null
        assertEquals(true, dispatch(KeyEvent.ACTION_DOWN))
        assertEquals(false, dispatch(KeyEvent.ACTION_UP))
        frames(5)
        assertEquals(true, screenFocus.held)
        check(XboxCloudBar.hints.first().label != cloud) { "the press only brought it back" }
        press(Key.DirectionLeft)
        assertEquals(cloud, XboxCloudBar.hints.first().label)
    }

    @Test
    fun `a list that waited stays out of an open info`() {
        val before = state.page.number
        state.info = state.page.games.first { it.id == "g240" }
        frames()
        Games.state.value = Games.whole.copy(recent = listOf(CloudPlayed("g150", 5)))
        frames()
        state.settle()
        frames()
        assertEquals(before, state.page.number, "nothing moves under the info")
        for (way in listOf(FocusDirection.Left, FocusDirection.Up)) focus.moveFocus(way)
        frames()
        assertEquals("g240", state.focused, "and no cover takes the focus")
        // A card over it gives the focus back to the info, not to the page
        assertEquals(true, shell.restoreScreenFocus?.invoke())
        frames()
        assertEquals("g240", state.focused)
        back.back()
        frames()
        assertEquals(null, state.info)
        right()
        check(state.focused != "g240") { "the covers have the focus again" }
    }

    @Test
    fun `the info of a search result opened from the options gives it back`() {
        state.search("Game 2")
        state.zone = CloudZone.GRID
        frames()
        val found = state.page.games
        menu = true
        frames(2)
        menuRow.requestFocus()
        tracker.focused(menuRow, null, null, false)
        menu = false
        state.focused = found[0].id
        state.info = found[0]
        frames()
        back.back()
        frames()
        assertEquals(found[1].id, right())
    }

    @Test
    fun `the filter keeps the focus when a choice or X takes its chip away`() {
        state.filter { it.copy(everything = true) }
        shell.openLayer(Layer.XboxCloud(XboxCloudSheet.Filter), tracker)
        card = XboxCloudSheet.Filter
        frames(60)
        assertEquals(true, inCard)
        // Down through all of it: X works from every chip, also from one that only the whole catalogue has, and from the button that rests then
        for (steps in 0..9) {
            repeat(steps) { focus.moveFocus(FocusDirection.Down); frames(2) }
            for (side in 0..1) {
                if (side == 1) { focus.moveFocus(FocusDirection.Right); frames(2) }
                XboxCloudBar.clearFilter(shell, Feedback().apply { soundsEnabled = false })
                frames(10)
                assertEquals(true, inCard, "$steps down, $side right")
                state.filter { it.copy(everything = true) }
                frames(10)
                assertEquals(true, inCard)
            }
        }
    }

    @Test
    fun `the info opened from the options gives it back`() {
        menu = true
        frames(2)
        menuRow.requestFocus()
        tracker.focused(menuRow, null, null, false)
        menu = false
        state.info = state.page.games.first { it.id == state.focused }
        frames()
        back.back()
        frames()
        assertEquals(null, state.info)
        assertEquals("g243", right())
    }

    @Test
    fun `the tabs next to an empty one and back to it keep it`() {
        val before = state.page.number
        state.filter { it.copy(genres = setOf("none")) }
        frames()
        check(state.page.number != before && state.page.games.isEmpty())
        // The message's button has the focus and brings the games back
        state.filter { it.copy(genres = emptySet()) }
        frames()
        assertEquals(state.page.games[1].id, right())
    }

    // ---- Unless on a TV, a controller skips the row of tabs and tools (owner, 2026-12-29) ----

    /** One press of the D-pad, as the shell gets it. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun press(key: Key) {
        for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, type))
        frames(20)
    }

    /** Eight games were played last; the focus is on the first cover. */
    private fun playedLast() {
        Games.state.value = Games.whole.copy(recent = Games.whole.games.filter { it.playable }.take(8).map { CloudPlayed(it.id, 5) })
        frames(10)
        state.settle()
        frames(20)
        toFirst()
    }

    /** [playedLast], and a second tab with nine new games. */
    private fun withNew() {
        playedLast()
        Games.state.value = Games.state.value.copy(new = Games.whole.games.filter { it.playable }.takeLast(9).map { it.id })
        frames(10)
        state.settle()
        frames()
    }

    /** From anywhere in the covers to the first one. */
    private fun toFirst() {
        back.back()
        frames(60)
        if (state.zone == CloudZone.BOX) {
            assertEquals(0, state.recent, "B goes to the first card, whichever was used last")
            press(Key.DirectionDown)
            // On a TV the tabs and tools lie between
            if (state.zone == CloudZone.BAR) press(Key.DirectionDown)
        }
        assertEquals(CloudZone.GRID, state.zone)
        // On a TV it is the one under the tool
        if (!TvLook.preview) assertEquals(state.page.games[0].id, state.focused)
    }

    @Test
    fun `up from the covers goes to the nearest card and down back to the cover, one press each`() {
        state.recent = 1
        playedLast()
        repeat(4) { right() }
        val cover = state.page.games[4].id
        assertEquals(cover, state.focused)
        press(Key.DirectionUp)
        assertEquals(CloudZone.BOX, state.zone)
        val card = state.recent
        val layout = state.page.layout!!
        val middle = layout.left + 4 * (layout.coverWidth + layout.gapX) + layout.coverWidth / 2
        assertEquals((0..7).minBy { abs(layout.left + it * (layout.cardWidth + layout.cardGap) + layout.cardWidth / 2 - middle) }, card)
        press(Key.DirectionDown)
        assertEquals(CloudZone.GRID to cover, state.zone to state.focused)
        press(Key.DirectionUp)
        assertEquals(CloudZone.BOX to card, state.zone to state.recent, "and to the same card again: the row does not wander")
        press(Key.DirectionDown)
        focus.moveFocus(FocusDirection.Left)
        frames()
        assertEquals(state.page.games[3].id, state.focused, "the focus is really there")
    }

    @Test
    fun `without games played last up shows the page's head and the focus stays`() {
        toFirst()
        state.page.grid.requestScrollToItem(0, 40)
        frames()
        inBar = false
        press(Key.DirectionUp)
        assertEquals(CloudZone.GRID to state.page.games[0].id, state.zone to state.focused)
        assertEquals(false, inBar)
        assertEquals(0, state.page.grid.firstVisibleItemScrollOffset)
        press(Key.DirectionUp)
        assertEquals(true, inBar, "the head is there: on to the status bar's buttons")
        press(Key.DirectionDown)
        assertEquals(false, inBar)
        assertEquals(CloudZone.GRID, state.zone)
    }

    /** On a TV nothing is skipped, with a remote as with a pad: the arrows alone reach every tab, tool and game (owner, 2026-12-29). */
    @Test
    fun `on a TV the arrows reach every part of the page`() {
        scene.close()
        TvLook.preview = true
        open()
        withNew()
        val tabs = CloudShelf.entries.count { it.tab && it in state.catalog.shelves(false) }
        assertEquals(2, tabs)
        press(Key.DirectionUp)
        assertEquals(CloudZone.BAR, state.zone)
        val stops = HashSet<Any?>()
        for (way in listOf(FocusDirection.Right, FocusDirection.Left)) repeat(tabs + 3) {
            stops += tracker.bounds()?.center?.x?.toInt()?.div(8)
            focus.moveFocus(way)
            frames(20)
        }
        assertEquals(tabs + 3, stops.size, "the tabs and the three tools: $stops")
        press(Key.DirectionUp)
        assertEquals(CloudZone.BOX, state.zone)
        press(Key.DirectionDown)
        assertEquals(CloudZone.BAR, state.zone)
        shell.onScreenX!!()
        frames(40)
        assertEquals("", state.search, "X searches from the row, as before")
        back.back()
        frames(40)
        if (state.search != null) back.back()
        frames(40)
        assertEquals(CloudZone.GRID, state.zone)
    }

    @Test
    fun `a keyboard follows the controller's rule`() {
        playedLast()
        ControllerGlyphs.preview(InputKind.KEYBOARD)
        frames(5)
        press(Key.DirectionUp)
        assertEquals(CloudZone.BOX, state.zone)
    }

    /** A finger or the mouse presses the tools, and the pad goes on from the covers. */
    @Test
    fun `the tools still take a tap and never the focus`() {
        playedLast()
        ControllerGlyphs.preview(InputKind.TOUCH)
        val layout = state.page.layout!!
        // The covers have the focus, so the row stands under the status bar
        fun tap(fromEnd: Int) {
            val at = Offset(layout.left + layout.width - 30f - fromEnd * 76f, layout.top + XboxCloudLayout.TABS_HEIGHT / 2)
            scene.sendPointerEvent(PointerEventType.Press, at, timeMillis = time)
            frames(3)
            scene.sendPointerEvent(PointerEventType.Release, at, timeMillis = time)
            frames(40)
        }
        tap(0)
        assertEquals(Layer.XboxCloud(XboxCloudSheet.Filter), shell.layer, "the filter")
        assertEquals(CloudZone.GRID, state.zone)
        shell.closeLayer()
        frames()
        assertEquals(true, shell.restoreScreenFocus?.invoke())
        ControllerGlyphs.preview(InputKind.CONTROLLER)
        frames()
        assertEquals(state.page.games[1].id, right())
        ControllerGlyphs.preview(InputKind.TOUCH)
        tap(1)
        assertEquals("", state.search, "the search")
    }

    @Test
    fun `an empty list keeps the focus on its button`() {
        // The cards give the message their room here
        playedLast()
        state.filter { it.copy(genres = setOf("none")) }
        frames(40)
        press(Key.DirectionUp)
        assertEquals(true, inBar, "nothing lies between it and the status bar's buttons")
        press(Key.DirectionDown)
        assertEquals(false to CloudZone.MESSAGE, inBar to state.zone)
        press(Key.Enter)
        assertEquals(false, state.page.games.isEmpty(), "its button still has the focus")
    }

    @Test
    fun `the shoulders turn the tabs from the covers and from the box`() {
        withNew()
        shell.onShoulder!!(1)
        frames(40)
        assertEquals(CloudShelf.NEW, state.filter.shelf)
        assertEquals(state.page.games[1].id, right())
        press(Key.DirectionUp)
        assertEquals(CloudZone.BOX, state.zone)
        shell.onShoulder!!(-1)
        frames(40)
        assertEquals(CloudShelf.ALL to CloudZone.BOX, state.filter.shelf to state.zone)
        press(Key.DirectionDown)
        assertEquals(CloudZone.GRID, state.zone)
    }

    @Test
    fun `the filter's title line opens the search and the covers have the focus after it`() {
        playedLast()
        shell.onSettingsSearch!!()
        frames(60)
        assertEquals(true, inCard)
        val first = tracker.bounds()
        press(Key.DirectionUp)
        check(tracker.bounds() != first) { "Up goes to the search" }
        press(Key.DirectionDown)
        assertEquals(first, tracker.bounds(), "Down goes back to the first question")
        press(Key.DirectionUp)
        press(Key.Enter)
        frames(40)
        assertEquals(null, shell.layer)
        assertEquals("" to CloudZone.SEARCH, state.search to state.zone)
        back.back()
        frames(40)
        if (state.search != null) back.back()
        frames(60)
        assertEquals(null, state.search)
        assertEquals(CloudZone.GRID, state.zone)
        assertEquals(state.page.games[1].id, right())
    }
}
