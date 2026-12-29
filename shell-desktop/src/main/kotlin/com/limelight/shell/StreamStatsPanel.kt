package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StagePlan
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.delosColors
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.zoomed

/** Frees the top edge for the compact statistics: [make] takes pixels of the stream's window ([StatsRoom]), 0 for none any more. */
fun interface StatsRoomMaker { fun make(top: Float, least: Float, glide: Boolean) }

/**
 * The desktop's statistics panel ([StreamStatsContent]) over the stream, as an overlay of its [StreamSession] (Android:
 * StreamStatsPanel.android.kt, in the stream's performance overlay container): the same panel, corner and Compact capsule, on the
 * stage the stream menu plans for the window, with Android's rules for when it shows ([wanted]) and how it rolls up while the menu
 * is open. The stream menu is an overlay of the same window under this one ([StreamSession.Z_MENU] < [StreamSession.Z_STATS]) and
 * blurs only the video, so the panel stays sharp in front of the menu's blur without Android's second view and hand-over: nothing
 * can blink. The animations run on this overlay's frame clock (Android: the stream view's), one [StatsPresence] and [StatsRoll].
 */
class StreamStatsPanel internal constructor(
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
    private val size = mutableIntStateOf(StatsSize.clamp(size))

    /** The overlay's zoom ([StatsSize.scale]): its stage is zoomed by it, the menu's boxes for it grow by it (StreamStatsPanel.android.kt). */
    private val scale: Float get() = StatsSize.scale(size.intValue)
    private val main = Handler(Looper.getMainLooper())
    private val enabled = mutableStateOf(initiallyEnabled)
    private val menuOpen = mutableStateOf(false)
    private val arrived = mutableStateOf(arrivedAtStart)

    /** The stage of the window the panel was last composed on ([onStage]); null before its first composition. */
    private var plan by mutableStateOf<StagePlan?>(null)

    /** The window's stage as the panel is laid out on it (its composition, and the tests). */
    internal fun onStage(plan: StagePlan) {
        this.plan = plan
    }

    /** Whether Full's body is wanted (the menu is closed): [Hosted] rolls it there (StreamStatsPanel.android.kt roll). */
    private var rollShown by mutableStateOf(true)

    /** The visible controls of DELOS Geranos, pixels of the window: the full statistics keep clear of them (StreamStatsPanel.android.kt:137). */
    private val controls = mutableStateOf(emptyList<Rect>())

    /** Who makes room for the compact form at the top edge, what that takes (pixels of the window) and what was asked for last. */
    private var roomMaker: StatsRoomMaker? = null
    private var room = StatsRoom.None
    private var askedRoom = StatsRoom.None
    private var placedCompact = compact

    fun setControls(places: List<Rect>) {
        controls.value = places
    }

    /** [maker] makes room for the compact form at the top edge from now on (DELOS Geranos; design system, L19). */
    fun setRoomMaker(maker: StatsRoomMaker) {
        roomMaker = maker
        askedRoom = StatsRoom.None
        askForRoom()
    }

    /** Asks for the compact form's room while it shows or is about to: also under the open menu, so nothing moves behind it. */
    private fun askForRoom() {
        val wanted = if (content.compactState.value && (enabled.value || content.presence.visible)) room else StatsRoom.None
        if (wanted == askedRoom) return
        askedRoom = wanted
        roomMaker?.make(wanted.want, wanted.least, glide = !appearance.reducedMotion)
    }

    /** Counts Compact's entrances to replay (Full became Compact while shown); [Hosted] plays each once. */
    private var replays by mutableIntStateOf(0)
    private var playedReplays = 0

    /**
     * The panel shows once the stream has arrived, while the overlay is on and, with the menu open, where it stays over the menu
     * (owner, 2026-12-05); it appears and goes with its animation (StatsPresence). StreamStatsPanel.android.kt:96.
     */
    private fun wanted(): Boolean = enabled.value && arrived.value && (!menuOpen.value || staysInMenu())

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
    private fun fullStaysInMenu(): Boolean {
        val plan = plan ?: return false
        if (!(position.top && position.start)) return false
        return fullStatsClearOfMenu(StageInsets(), plan.stageWidth, plan.stageHeight, DockGeometry.forStage(stageFor(plan)), scale)
    }

    private fun stageFor(plan: StagePlan) = plan.metrics()

    /** The Compact notch stays over the open menu where it touches no part of it ([compactStatsClearOfMenu]). */
    private fun compactStaysInMenu(): Boolean {
        val plan = plan ?: return false
        return compactStatsClearOfMenu(0f, plan.stageHeight, DockGeometry.forStage(stageFor(plan)), scale)
    }

    /** Whether the panel as it is now (Full or Compact) stays over the open menu. */
    private fun staysInMenu(): Boolean = if (content.compactState.value) compactStaysInMenu() else fullStaysInMenu()

    /**
     * Where the statistics that stay over the open menu lie, stage pixels; null while none do. The menu's Screenshot button keeps clear
     * of them. Reads the overlay's state: call it while composing.
     */
    internal fun menuBox(): StageBox? {
        if (!enabled.value || content.stats.value == null) return null
        val plan = plan ?: return null
        return if (staysInMenu()) statsMenuBox(content.compactState.value, StageInsets(), plan.stageWidth, scale) else null
    }

    /** The overlay's size in percent ([StatsSize]), from the stream menu's Overlay page: it redraws at once. */
    fun setSize(percent: Int) {
        size.intValue = StatsSize.clamp(percent)
    }

    /**
     * The stream menu opens: what stays over it (Full in the top-left corner, Compact at the top edge where it touches no part of the
     * menu) stays, Full rolling up to its header once the menu's first frame is drawn; everything else goes (owner, 2026-12-05).
     */
    fun menuOpening() {
        menuOpen.value = true
        rollShown = false
    }

    /** The stream menu is gone: the panel unrolls and what went comes back. */
    fun menuClosed() {
        menuOpen.value = false
        rollShown = true
    }

    /** Called from the decoder's thread. */
    fun update(next: StreamStats) {
        main.post { content.stats.value = next }
    }

    /** Debug previews: sets the numbers at once. */
    internal fun show(next: StreamStats) {
        content.stats.value = next
    }

    /** Switches between the full panel and the compact line (the stream menu's Overlay); Compact makes its entrance. */
    fun setCompact(compact: Boolean) {
        val became = compact && !content.compactState.value
        content.setCompact(compact)
        askForRoom()
        if (became && content.presence.shown) replays++
    }

    /** The panel over the stream, on the window's stage. */
    @Composable
    internal fun Hosted() {
        // The stage the rest of the new UI is laid out on (the stream menu's Stage plans it the same way), so the panel keeps its
        // size and place relative to the menu on every window shape
        val window = LocalWindowInfo.current.containerSize
        val density = LocalDensity.current.density
        val current = StagePlanner.plan(window.width / density, window.height / density,
            com.limelight.shell.ui.StageSizing(com.limelight.shell.ui.rememberPanelMmPerDp(), appearance.stageSize))
        SideEffect { onStage(current) }
        // The panel draws on it zoomed by its size
        CompositionLocalProvider(
            LocalStage provides stageFor(current).zoomed(scale),
            LocalReducedMotion provides appearance.reducedMotion,
            com.limelight.shell.ui.LocalEdgeBlur provides appearance.edgeBlur.sigma,
            LocalDelosColors provides colors,
        ) {
            val show = wanted()
            val replay = replays
            LaunchedEffect(show, replay) {
                val again = replay != playedReplays
                playedReplays = replay
                content.presence.to(show, appearance.reducedMotion, again && show)
            }
            val unroll = rollShown
            LaunchedEffect(unroll) {
                // The menu's first frame (its whole composition) is done on the next one: the roll-up starts there
                if (!unroll) withFrameNanos { }
                // Back from the menu Full first leaves its own place, where the controls of DELOS Geranos show again: it unrolls in the next one
                else if (content.roll.box.value < 1f && controls.value.isNotEmpty() && !appearance.reducedMotion) kotlinx.coroutines.delay(PLACE_CHANGE_MS)
                content.roll.to(unroll, appearance.reducedMotion)
            }
            // Beside the controls of DELOS Geranos; under the open menu they are covered, and what stays has its own place there
            val compact = content.compactState.value
            val px = density * current.dpPerPx * scale
            val taken = if (menuOpen.value && staysInMenu()) emptyList() else controls.value
            val whole = LocalStage.current.copy(stageWidth = window.width / px, stageHeight = window.height / px)
            val target = rememberStatsPlace(content.stats.value, compact, position,
                remember(taken, px) { taken.map { StageBox(it.left / px, it.top / px, it.right / px, it.bottom / px) } }, whole, scale)
            LaunchedEffect(target, compact) {
                val switched = compact != placedCompact
                placedCompact = compact
                content.placing.to(target, atOnce = appearance.reducedMotion || switched || !content.presence.visible)
            }
            val wantedRoom = rememberCompactRoom(whole, scale) * px
            SideEffect {
                room = wantedRoom
                askForRoom()
            }
            // The controls go back once the compact form has gone, not under it
            LaunchedEffect(Unit) { snapshotFlow { content.presence.visible }.collect { askForRoom() } }
            // Composed while it shows and while it goes (StatsPresence)
            val visible by remember { derivedStateOf { content.presence.visible } }
            if (!visible) return@CompositionLocalProvider
            Box(Modifier.fillMaxSize(), contentAlignment = if (position.top || content.compactState.value) Alignment.TopStart else Alignment.BottomStart) {
                // Beside the controls the compact form is its plain plate
                if (compact && content.placing.place == null && content.stats.value != null) {
                    CompactStatsGlass({ content.presence.pill.value }) { content.Content() }
                } else {
                    content.Content()
                }
            }
        }
    }

    companion object {
        private const val PLACE_CHANGE_MS = com.limelight.shell.ui.Motion.INFO_OUT + 100L

        /** The panel over [activity]'s stream, until the stream ends; it appears once the stream has arrived ([onStreamArrived]). */
        @JvmStatic
        fun attach(activity: StreamSession, compact: Boolean, enabled: Boolean): StreamStatsPanel {
            val settings = ProfileStore.currentSettings(activity)
            val appearance = AppearanceStore { settings }.appearance.value
            // The corner is a per-game setting: this game's launch values over the profile
            val colors = activity.intent.streamSide().statsColors(appearance, com.limelight.shell.ui.systemAccentHue(activity))
            // The size as the stream read it: this game's value over the profile, on a console the PlayStation settings
            val panel = StreamStatsPanel(StatsPosition.read(com.limelight.shell.settings.GameSettingsStore.overlay(activity, settings)),
                compact, colors, enabled, appearance, arrivedAtStart = false, size = activity.prefConfig.statsSize)
            activity.addOverlay(StreamSession.Z_STATS) { panel.Hosted() }
            return panel
        }
    }
}
