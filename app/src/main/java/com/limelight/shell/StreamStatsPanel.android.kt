package com.limelight.shell

import com.limelight.shell.platform.Activity
import android.graphics.RectF
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.view.doOnAttach
import androidx.core.view.doOnPreDraw
import com.limelight.ps.PsConnection
import com.limelight.shell.side.streamSide
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.systemAccentHue
import com.limelight.shell.ui.zoomed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.limelight.shell.ui.LocalDelosColors
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.StagePlan
import com.limelight.shell.ui.StagePlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Frees the top edge for the compact statistics: [make] takes pixels of the stream's window ([StatsRoom]), 0 for none any more. */
fun interface StatsRoomMaker { fun make(top: Float, least: Float, glide: Boolean) }

/**
 * The statistics panel ([StreamStatsContent]) in the stream's performance overlay container, so showing and hiding it with the
 * overlay setting or the stream menu's Overlay works as before. The stream menu's window blurs everything below it, so while the menu is
 * open Full in the top-left corner is drawn by a second view in the menu's window ([menuOpening]). Both views read one [StatsRoll],
 * animated on one clock, and each window lets go of the panel only once the other one shows it: no frame is without it and the roll-up
 * never restarts.
 */
class StreamStatsPanel internal constructor(
    private val view: ComposeView,
    private val container: ViewGroup,
    private val position: StatsPosition,
    compact: Boolean,
    private val colors: DelosColors = delosColors(Appearance(), null),
    initiallyEnabled: Boolean = true,
    private val appearance: Appearance = Appearance(),
    /** Whether the stream is on screen already (the debug previews); the stream's panel waits for [onStreamArrived]. */
    arrivedAtStart: Boolean = true,
    /** The overlay's size in percent ([StatsSize]). */
    size: Int = StatsSize.DEFAULT,
) {
    private val content = StreamStatsContent(position, compact, colors, hidden = !arrivedAtStart)
    private val enabled = mutableStateOf(initiallyEnabled)
    private val size = androidx.compose.runtime.mutableIntStateOf(StatsSize.clamp(size))

    /** The overlay's zoom ([StatsSize.scale]): its stage is zoomed by it, the menu's boxes for it grow by it. */
    private val scale: Float get() = StatsSize.scale(size.intValue)
    private val menuOpen = mutableStateOf(false)
    private val arrived = mutableStateOf(arrivedAtStart)

    /** The stage the rest of the new UI is laid out on, set by [attach]. */
    private lateinit var plan: StagePlan

    /** The stream window's safe-drawing insets as the stream's view last laid the panel out: the menu's copy keeps that place. */
    private var streamSafe: StageInsets? = null

    /** The copy in the stream menu's window while it is open. */
    private var menuCopy: ComposeView? = null

    /** The stream's view has handed the panel over to the menu's copy: it draws nothing (and a Compact capsule's own window is gone). */
    private val streamHidden = mutableStateOf(false)

    /** Where the visible controls of DELOS Geranos stand, pixels of the stream's window; empty without them. */
    private val controls = mutableStateOf<List<RectF>>(emptyList())

    /** The size of the frame the controls and the statistics lie on, pixels: [plan] may have been made for a window without its system bars. */
    private val frame = mutableStateOf(IntSize.Zero)

    /** The open menu lies over the controls, until it is about to close: what stays over it has its own place there. */
    private val menuCovers = mutableStateOf(false)

    /** Who makes room for the compact form at the top edge, what that takes (pixels of [frame]) and what was asked for last. */
    private var roomMaker: StatsRoomMaker? = null
    private var room = StatsRoom.None
    private var askedRoom = StatsRoom.None
    private var placingJob: Job? = null
    private var placedCompact = compact

    /** Counts the menu's openings and closings: a hand-over waiting for frames gives up once the next one started. */
    private var menuStep = 0

    private val rollScope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private var rollJob: Job? = null
    private var rollShown = true
    private var presenceJob: Job? = null

    init {
        // The panel shows once the stream has arrived, while the overlay is on and, with the menu open, where it stays over the menu
        // (owner, 2026-12-05); it appears and goes with its animation (StatsPresence), on the clock every view of it shares
        rollScope.launch {
            snapshotFlow { wanted() }.collect { show -> present(show) }
        }
        // The controls go back once the compact form has gone, not under it
        rollScope.launch { snapshotFlow { content.presence.visible }.collect { askForRoom() } }
    }

    /** The stream's window is gone: nothing watches its views any more, or they (and the stream's activity) would stay in memory. */
    fun close() { rollScope.cancel() }

    private fun wanted(): Boolean =
        enabled.value && arrived.value && (!menuOpen.value || staysInMenu(streamSafe ?: plan.frame))

    private fun present(show: Boolean, replay: Boolean = false) {
        presenceJob?.cancel()
        presenceJob = rollScope.launch { content.presence.to(show, appearance.reducedMotion, replay) }
    }

    /** The visible controls of DELOS Geranos stand at [places] now (pixels of the stream's window): the statistics keep clear of them. */
    fun setControls(places: List<RectF>) {
        controls.value = places
    }

    /** [maker] makes room for the compact form at the top edge from now on (DELOS Geranos; design system, L19). */
    fun setRoomMaker(maker: StatsRoomMaker) {
        roomMaker = maker
        askedRoom = StatsRoom.None
        askForRoom()
    }

    /**
     * Asks for the compact form's room while it shows or is about to: also under the open menu, so nothing moves behind it. The controls
     * answer with their places at once ([setControls]), before anything is drawn.
     */
    private fun askForRoom() {
        val wanted = if (content.compactState.value && (enabled.value || content.presence.visible)) room else StatsRoom.None
        if (wanted == askedRoom) return
        askedRoom = wanted
        roomMaker?.make(wanted.want, wanted.least, glide = !appearance.reducedMotion)
    }

    /** The panel goes to [place] with its animation; at once where nobody sees it go, and where its form was switched ([present] replays then). */
    private fun place(place: StatsPlace?, compact: Boolean) {
        val switched = compact != placedCompact
        placedCompact = compact
        placingJob?.cancel()
        placingJob = rollScope.launch { content.placing.to(place, atOnce = appearance.reducedMotion || switched || !content.presence.visible) }
    }

    fun setEnabled(visible: Boolean) {
        enabled.value = visible
        askForRoom()
    }

    /** The stream's picture is on screen: the launch arrival has handed over to the video (StreamLoader). The overlay fades in. */
    fun onStreamArrived() {
        arrived.value = true
    }

    /**
     * Full in the top-left corner stays over the open menu, rolled up to its header (owner, 2026-12-05), where the header touches no
     * part of the menu ([fullStatsClearOfMenu]).
     */
    private fun fullStaysInMenu(safe: StageInsets): Boolean {
        if (!(position.top && position.start)) return false
        val stage = stageFor(safe)
        return fullStatsClearOfMenu(safe, plan.stageWidth, plan.stageHeight, DockGeometry.forStage(stage), scale)
    }

    private fun stageFor(safe: StageInsets) = plan.metrics(safe)

    /** The Compact notch stays over the open menu where it touches no part of it ([compactStatsClearOfMenu]). */
    private fun compactStaysInMenu(safe: StageInsets): Boolean =
        compactStatsClearOfMenu(safe.top, plan.stageHeight, DockGeometry.forStage(stageFor(safe)), scale)

    /** Whether the panel lies at the top edge: the Compact notch always does, Full by its corner. */
    private val atTop: Boolean get() = position.top || content.compactState.value

    /** Whether the panel as it is now (Full or Compact) stays over the open menu. */
    private fun staysInMenu(safe: StageInsets): Boolean = if (content.compactState.value) compactStaysInMenu(safe) else fullStaysInMenu(safe)

    /**
     * Where the statistics that stay over the open menu lie, stage pixels; null while none do. The menu's Screenshot button keeps clear
     * of them. Reads the overlay's state: call it while composing.
     */
    internal fun menuBox(): StageBox? {
        if (!enabled.value || content.stats.value == null) return null
        val safe = streamSafe ?: plan.frame
        return if (staysInMenu(safe)) statsMenuBox(content.compactState.value, safe, plan.stageWidth, scale) else null
    }

    /** The overlay's size in percent ([StatsSize]), from the stream menu's Overlay page: it redraws at once. */
    fun setSize(percent: Int) {
        size.intValue = StatsSize.clamp(percent)
    }

    /**
     * The stream menu opens in [root], the content of its own window, at [index]. What stays over the menu (Full in the top-left corner,
     * Compact at the top edge where it touches no part of the menu, [compactStatsClearOfMenu]) is drawn again there, in front of the
     * blur; everything else hides (owner, 2026-12-05). Full rolls up to its header once that window has drawn; the stream's view lets go
     * of the panel only after the menu's window has surely shown it.
     */
    fun menuOpening(root: ViewGroup, index: Int) {
        val step = ++menuStep
        menuOpen.value = true
        menuCovers.value = true
        if (!atTop) {
            roll(false)
            return
        }
        val copy = ComposeView(root.context).apply { setContent { Hosted(inMenu = true) } }
        menuCopy = copy
        root.addView(copy, index, FrameLayout.LayoutParams(view.width.takeIf { it > 0 } ?: ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT))
        // The copy lies exactly over the stream's view
        copy.doOnPreDraw {
            val at = IntArray(2)
            val origin = IntArray(2)
            view.getLocationOnScreen(at)
            root.getLocationOnScreen(origin)
            copy.translationX = (at[0] - origin[0]).toFloat()
            copy.translationY = (at[1] - origin[1]).toFloat()
        }
        // The menu's first frame (its whole composition) is done on the next one: the roll-up starts there, on a free main thread
        copy.doOnAttach {
            afterFrames(0, 0) {
                if (step != menuStep) return@afterFrames
                roll(false)
                afterFrames(OPEN_HANDOVER_FRAMES, OPEN_HANDOVER_MS) {
                    // Nothing that stays over the menu: the stream's view lets its panel go with its own animation, under the blur
                    if (step != menuStep || !(enabled.value && staysInMenu(streamSafe ?: plan.frame))) return@afterFrames
                    streamHidden.value = true
                    view.visibility = View.INVISIBLE
                }
            }
        }
    }

    /**
     * The stream menu is about to close: the panel unrolls and the stream's view draws it again; [close] removes the menu's window (and
     * its copy) once that view has surely reached the screen. A Compact capsule comes back in its own blurred window, which takes longer.
     */
    fun menuClosing(close: () -> Unit) {
        ++menuStep
        menuCovers.value = false
        roll(true)
        if (!streamHidden.value || !container.isShown) {
            close()
            return
        }
        streamHidden.value = false
        view.visibility = View.VISIBLE
        if (content.compactState.value) afterFrames(COMPACT_CLOSE_HANDOVER_FRAMES, COMPACT_CLOSE_HANDOVER_MS, close)
        else afterFrames(CLOSE_HANDOVER_FRAMES, CLOSE_HANDOVER_MS, close)
    }

    /** The stream menu's window is gone. */
    fun menuClosed() {
        ++menuStep
        menuOpen.value = false
        menuCovers.value = false
        menuCopy = null
        streamHidden.value = false
        view.visibility = View.VISIBLE
        roll(true)
    }

    private fun roll(show: Boolean) {
        if (rollShown == show) return
        rollShown = show
        rollJob?.cancel()
        rollJob = rollScope.launch {
            // Back from the menu Full first leaves its own place, where the controls of DELOS Geranos show again: it unrolls in the next one
            if (show && controls.value.isNotEmpty() && !appearance.reducedMotion) delay(PLACE_CHANGE_MS)
            content.roll.to(show, appearance.reducedMotion)
        }
    }

    /** Runs [action] in the first frame that is at least [frames] frames and [millis] ms after the next one. */
    private fun afterFrames(frames: Int, millis: Long, action: () -> Unit) {
        val choreographer = Choreographer.getInstance()
        var first = -1L
        var count = 0
        choreographer.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (first < 0) first = frameTimeNanos
                if (count++ >= frames && frameTimeNanos - first >= millis * 1_000_000) action() else choreographer.postFrameCallback(this)
            }
        })
    }

    /** Called from the decoder's thread. */
    fun update(next: StreamStats) {
        view.post { content.stats.value = next }
    }

    /** Debug previews: sets the numbers without the post to the view. */
    internal fun show(next: StreamStats) {
        content.stats.value = next
    }

    /** Switches between the full panel and the compact line (the stream menu's Overlay); Compact makes its entrance. */
    fun setCompact(compact: Boolean) {
        val became = compact && !content.compactState.value
        content.setCompact(compact)
        askForRoom()
        applyGravity()
        if (became && content.presence.shown) present(true, replay = true)
    }

    private fun applyGravity() {
        (container.layoutParams as? android.widget.FrameLayout.LayoutParams)?.let {
            it.gravity = if (atTop) android.view.Gravity.TOP else android.view.Gravity.BOTTOM
            container.layoutParams = it
        }
    }

    @Composable
    internal fun Content() = content.Content()

    /** The panel in the stream's view or, [inMenu], in the stream menu's copy. */
    @Composable
    private fun Hosted(inMenu: Boolean) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val insets = WindowInsets.safeDrawing
        fun stage(pixels: Int) = StagePlanner.insetToStage(pixels, density.density, plan.dpPerPx)
        val own = StageInsets(stage(insets.getLeft(density, direction)), stage(insets.getTop(density)),
            stage(insets.getRight(density, direction)), stage(insets.getBottom(density))).atLeast(plan.frame)
        if (!inMenu) SideEffect { streamSafe = own }
        val safe = if (inMenu) streamSafe ?: own else own
        val stage = stageFor(safe)
        // The stage the rest of the new UI is laid out on (the stream menu's Stage plans it the same way), so the panel keeps its
        // size and place relative to the menu on every window shape; the menu's copy decides with the stream window's insets. The
        // panel draws on it zoomed by its size
        CompositionLocalProvider(
            LocalStage provides stage.zoomed(scale),
            LocalReducedMotion provides appearance.reducedMotion,
            com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma,
            LocalDelosColors provides colors,
        ) {
            val compact = content.compactState.value
            if (!inMenu) {
                val px = density.density * stage.dpPerPx * scale
                val taken = if (menuCovers.value && staysInMenu(safe)) emptyList() else controls.value
                val whole = LocalStage.current.copy(stageWidth = frame.value.width / px, stageHeight = frame.value.height / px)
                val target = rememberStatsPlace(content.stats.value, compact, position,
                    remember(taken, px) { taken.map { StageBox(it.left / px, it.top / px, it.right / px, it.bottom / px) } }, whole, scale)
                LaunchedEffect(target, compact) { place(target, compact) }
                val wantedRoom = rememberCompactRoom(whole, scale) * px
                SideEffect {
                    room = wantedRoom
                    askForRoom()
                }
            }
            // Composed while it shows and while it goes (StatsPresence)
            val visible by remember { derivedStateOf { content.presence.visible } }
            // Blurring what lies under a window makes the system draw the video itself instead of handing it to the display, and an HDR
            // picture changes its brightness then (owner on the AYN Thor, 2026-12-24): the plain plate over HDR
            val hdr by remember { derivedStateOf { content.stats.value?.hdr == true } }
            val staysInMenu = if (compact) compactStaysInMenu(safe) else fullStaysInMenu(safe)
            when {
                !visible -> Unit
                // Compact as its plain plate: the menu's window has blurred everything under it already
                inMenu -> if (staysInMenu) Content()
                streamHidden.value -> Unit
                (content.placing.place?.let { !it.full && !it.none } ?: compact) && !hdr && content.stats.value != null -> CompactStatsGlass(
                    { content.presence.pill.value }, content.placing.place, content.placing.shown::value, fallback = { Content() }) { content.Content(windowGlass = true) }
                else -> Content()
            }
        }
    }

    companion object {
        /** A change of place has the panel out of sight by then ([StatsPlacing.to]), the frames until it starts included. */
        private const val PLACE_CHANGE_MS = Motion.INFO_OUT + 100L

        /** The menu's window shows within a few frames of its first one; the stream's view stays until then (an overlap is not seen). */
        private const val OPEN_HANDOVER_FRAMES = 4
        private const val OPEN_HANDOVER_MS = 150L

        /** The stream's view is drawn and on the screen within two frames; only then does the menu's window go. */
        private const val CLOSE_HANDOVER_FRAMES = 3
        private const val CLOSE_HANDOVER_MS = 50L

        /** A Compact capsule's blurred window is added, drawn and shown by the window manager before the menu's window goes. */
        private const val COMPACT_CLOSE_HANDOVER_FRAMES = 8
        private const val COMPACT_CLOSE_HANDOVER_MS = 150L

        @JvmStatic
        fun attach(activity: Activity, container: ViewGroup, compact: Boolean, enabled: Boolean, size: Int): StreamStatsPanel {
            val view = ComposeView(activity)
            val settings = ProfileStore.currentSettings(activity)
            val appearance = AppearanceStore { settings }.appearance.value
            // The corner is a per-game setting: this game's launch values over the profile
            val colors = activity.intent.streamSide().statsColors(appearance, systemAccentHue(activity))
            val panel = StreamStatsPanel(view, container, StatsPosition.read(com.limelight.shell.settings.GameSettingsStore.overlay(activity, settings)),
                compact, colors, enabled, appearance, arrivedAtStart = false, size = size)
            panel.applyGravity()
            val metrics = activity.resources.displayMetrics
            panel.plan = StagePlanner.plan(metrics.widthPixels / metrics.density, metrics.heightPixels / metrics.density,
                com.limelight.shell.ui.StageSizing(com.limelight.shell.ui.panelMmPerDp(activity), appearance.stageSize))
            (container.parent as View).addOnLayoutChangeListener { frame, _, _, _, _, _, _, _, _ -> panel.frame.value = IntSize(frame.width, frame.height) }
            view.setContent { panel.Hosted(inMenu = false) }
            container.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return panel
        }
    }
}
