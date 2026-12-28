package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.settings.FirstUseHintStore
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.FirstUseHintLayer
import com.limelight.shell.ui.FirstUseHints
import com.limelight.shell.ui.HintContent
import com.limelight.shell.ui.HintKeyStep
import com.limelight.shell.ui.HintKind
import com.limelight.shell.ui.HintLayout
import com.limelight.shell.ui.HintPlace
import com.limelight.shell.ui.HintScrim
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.Stage
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.streamSide
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.systemAccentHue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The stream's first-use hints on DELOS for Linux (the twin of `StreamHints.android.kt`, owner 2026-12-16): a second after the first
 * picture, how the input in hand opens the stream menu (Select+Start on a controller, Ctrl+Shift+M on the keyboard; bottom centre, where
 * the menu opens) and, on a PlayStation stream, its PS, touchpad and Create buttons (centred). The texts are the shared ones
 * (`FirstUseHintTexts.kt · streamHint, playStationHint`). Each stays until its feature is used (the stream menu opened) or it is closed
 * (B, Esc: [onKey], which the game then never sees). The desktop cannot blur the video under a card of its own, so each hint is the
 * opaque plate Android shows without cross-window blur, in an overlay of the [game] under the stream menu's.
 */
internal class StreamHints(private val game: StreamSession, private val scope: CoroutineScope) {
    private val store = FirstUseHintStore(game)
    private val shown = mutableStateListOf<Pair<HintKind, HintContent>>()
    private var detach: (() -> Unit)? = null

    /**
     * Waits for the stream's first picture with the loader gone ([StreamSession.firstPictureShown]) and a second more, then shows the hints
     * that are due unless the stream menu is open by then ([menuOpen]). The host starts no hint itself: the stream menu, made for every
     * stream, starts this.
     */
    fun watch(menuOpen: () -> Boolean) {
        scope.launch {
            while (!game.firstPictureShown()) {
                if (game.isFinishing) return@launch
                delay(100)
            }
            delay(1000)
            game.runOnUiThread { if (!game.isFinishing && !menuOpen()) show() }
        }
    }

    private fun show() {
        val input = currentTutorialInput()
        val device = tutorialDevice(game, ProfileStore.currentSettings(game), ControllerGlyphs.family)
        val res = game.resources
        val due = buildList {
            // On a console Back is the console's own button, so the hint does not name it for the menu
            val side = game.intent.streamSide()
            val xbox = side == PlatformSide.XBOX
            val shown = if (side == PlatformSide.PC) device else device.copy(windowsBack = true, deviceBack = device.deviceBack && !xbox)
            if (store.shows(HintKind.STREAM)) add(HintKind.STREAM to streamHint(res, input, shown))
            if (game.playStation != null && store.shows(HintKind.PLAYSTATION)) playStationHint(res, input, device)?.let { add(HintKind.PLAYSTATION to it) }
            if (xbox && store.shows(HintKind.XBOX)) xboxHint(res, input, device)?.let { add(HintKind.XBOX to it) }
        }
        present(due)
    }

    /** Shows [due] (kinds with their texts), in the overlay that the first of them brings. */
    private fun present(due: List<Pair<HintKind, HintContent>>) {
        if (due.isEmpty()) return
        due.forEach { store.shown(it.first) }
        shown.addAll(due)
        if (detach != null) return
        val appearance = AppearanceStore { ProfileStore.currentSettings(game) }.appearance.value
        val colors = overVideoColors(appearance, systemAccentHue(game), game.intent.streamSide())
        // Under the stream menu's overlay, as Android's plates lie in the stream's window under the menu's
        detach = game.addOverlay(StreamSession.Z_MENU) {
            CompositionLocalProvider(LocalDelosColors provides colors, LocalReducedMotion provides appearance.reducedMotion) {
                Stage(appearance.stageSize) { StreamHintLayer(shown) { finish(it) } }
            }
        }
    }

    /** [kind] ended: its feature was used, or it was closed. The overlay goes once the last hint and the scrim have faded out (M1). */
    private fun finish(kind: HintKind) {
        if (shown.removeAll { it.first == kind }) store.finish(kind)
        val last = detach.takeIf { shown.isEmpty() } ?: return
        scope.launch {
            delay(Motion.EXIT.toLong())
            game.runOnUiThread {
                if (shown.isEmpty() && detach === last) {
                    last()
                    detach = null
                }
            }
        }
    }

    /** The stream menu opened: the first stream's hint has done its job; the Guide hint waits until the menu closes again. */
    fun menuOpened() {
        finish(HintKind.STREAM)
        if (shown.removeAll { it.first == HintKind.GUIDE } && shown.isEmpty()) detach?.let { it(); detach = null }
    }

    /**
     * The stream menu closed ([menuOpen] says whether it is open again): once its tour is done (owner, 2026-12-22), the game gets the
     * Guide hint, how the input in hand sends Guide to the PC ([guideHint]), a moment later unless the stream is ending (Disconnect, Quit)
     * or the menu is open again. A console stream's own buttons hint names its button instead (StreamHints.android.kt's twin).
     */
    fun menuClosed(menuOpen: () -> Boolean) {
        if (game.console != null || !store.done(HintKind.STREAM_MENU) || !store.shows(HintKind.GUIDE)) return
        scope.launch {
            delay(GUIDE_DELAY_MS)
            game.runOnUiThread {
                if (game.isFinishing || menuOpen() || shown.any { it.first == HintKind.GUIDE }) return@runOnUiThread
                val content = guideHint(game.resources, guideInput(), tutorialDevice(game, ProfileStore.currentSettings(game), ControllerGlyphs.family))
                    ?: return@runOnUiThread
                present(listOf(HintKind.GUIDE to content))
            }
        }
    }

    /** Guide reached the PC (a pad's Guide, the Steam Deck's L4): the Guide hint has done its job. */
    fun guideSent() {
        if (shown.any { it.first == HintKind.GUIDE }) finish(HintKind.GUIDE)
    }

    /** A key of the stream: B and Esc close the newest hint and go no further. */
    fun onKey(event: KeyEvent): Boolean {
        val (kind, content) = shown.lastOrNull() ?: return false
        // Guide itself goes to the PC and ends the Guide hint
        if (kind == HintKind.GUIDE && event.keyCode == ShellKeys.KEYCODE_BUTTON_MODE) {
            if (event.action == KeyEvent.ACTION_UP) finish(kind)
            return false
        }
        return when (FirstUseHints.key(event.keyCode, event.flags, content.backIsAction)) {
            HintKeyStep.CLOSE -> {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) finish(kind)
                true
            }
            HintKeyStep.ACT -> {
                if (kind == HintKind.GUIDE && event.action == KeyEvent.ACTION_UP) finish(kind)
                false
            }
            HintKeyStep.PASS -> false
        }
    }

    private companion object {
        /** How long the game is back before the Guide hint shows: a closing Disconnect or Quit has begun ending the stream by then. */
        const val GUIDE_DELAY_MS = 700L
    }
}

/** Where a stream's hint of [kind] stands: the stream menu's at the bottom, the PlayStation buttons' centred ([HintPlace.Center]). */
private fun streamPlace(kind: HintKind): HintPlace = if (kind == HintKind.PLAYSTATION) HintPlace.Center() else HintPlace.Bottom

/**
 * The stream's hints [shown] over the picture, under one scrim, as Android's `StreamHintLayer` draws them without cross-window blur. A
 * centred hint shown with the bottom one stands in the room above it ([HintLayout.stackBelow]), taken once, so it does not jump when the
 * bottom one goes. [onClose]: a hint's Close chip was pressed.
 */
@Composable
internal fun StreamHintLayer(shown: List<Pair<HintKind, HintContent>>, onClose: (HintKind) -> Unit) {
    HintScrim(shown.isNotEmpty())
    var bottomHeight by remember { mutableStateOf<Float?>(null) }
    val below = remember { arrayOfNulls<Float>(1) }
    if (below[0] == null) below[0] = HintLayout.stackBelow(shown.any { streamPlace(it.first) == HintPlace.Bottom }, bottomHeight)
    for ((kind, content) in shown) key(kind) {
        val place = streamPlace(kind).let { if (it is HintPlace.Center) below[0]?.let(HintPlace::Center) else it }
        // A centred hint waits for the bottom one's height (a frame), so it appears where it stays
        if (place != null) Box(Modifier.fillMaxSize()) {
            FirstUseHintLayer(kind, content, place, null, ScreenHeader.EDGE, ScreenFooter.EDGE, dim = 0f,
                onPlaced = { if (place == HintPlace.Bottom) bottomHeight = it.height }) { onClose(kind) }
        }
    }
}
