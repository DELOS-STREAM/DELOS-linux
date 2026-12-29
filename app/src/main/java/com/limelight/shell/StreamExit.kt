package com.limelight.shell

import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import com.limelight.shell.ui.Backdrop
import com.limelight.shell.ui.EaseOut
import com.limelight.R
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.PortalOverlay
import com.limelight.shell.ui.Symbols

/**
 * Leaving a stream started from the new UI (Disconnect / Quit game in the stream menu), with the
 * prototype's portal back into home: the portal opens over the stream ("Closing <game>" or "Back to
 * Delos", the PC below) in a window of its own, so the system can blur the stream behind it (the stream's
 * picture is a surface no view can blur; without cross-window blur it is dimmed), and bursts after the same 2.1 s as the portal into a PC. Then the new UI comes to
 * the front with a fade the system honours between tasks (finishing the stream would slide it out),
 * the stream ends behind it, and the new UI finishes the burst with the focus still on the game.
 * The window that plays it is the platform's (`StreamExit.play`: StreamExitWindow.android.kt; DELOS for Linux's twin draws it
 * over the stream in its own window).
 */
object StreamExit {
    /** When (after the portal appears) it starts to fade into the flat background, and how long that takes; the new UI starts at 1500 ms. */
    private const val FADE_OUT_AT_MS = 1150L
    private const val FADE_OUT_MS = 330

    /** When the new UI comes back and the stream ends (after the portal appears), and with reduced motion. */
    internal const val HAND_OVER_MS = 1500L
    internal const val REDUCED_HAND_OVER_MS = 700L

    /** How long the portal stays after the hand-over: gone with the stream window anyway, closed once the new UI has faded in over it. */
    internal const val CLOSE_AFTER_MS = 600L

    /** How far the stream behind the portal zooms in, and in how long (fast at first, then easing out). */
    internal const val ZOOM = 1.12f
    internal const val ZOOM_MS = 2400L

    /** The blur behind the portal fades in with the portal's .45 s fade. */
    internal const val BLUR_IN_MS = 450L

    /** The burst the new UI finishes when it resumes; taken once. */
    class Arrival(val label: String, val sub: String)

    /** The stream whose Quit game is still running, null when none. */
    private val quitOwner = java.util.concurrent.atomic.AtomicReference<Any?>(null)

    /**
     * True from the moment Quit game ends the stream until the PC has really quit the game (or gave up): the new UI keeps
     * the portal on screen for that long, so the dashboard never shows up while the game is still running.
     */
    val quitting: Boolean get() = quitOwner.get() != null

    /** [stream]'s Quit game starts ([quitting] until [quitEnded] of the same stream). */
    fun quitStarted(stream: Any) = quitOwner.set(stream)

    /** [stream]'s Quit game is over; a later stream's Quit game, if one runs, keeps [quitting] (its own stop clears it). */
    fun quitEnded(stream: Any) {
        quitOwner.compareAndSet(stream, null)
    }

    private var pending: Arrival? = null

    /** The burst to finish, if the stream just ended through the portal. */
    fun take(): Arrival? = pending.also { pending = null }

    /** The portal hands over to the new UI: it finishes [arrival]'s burst when it resumes. */
    internal fun arrive(arrival: Arrival) {
        pending = arrival
    }

    /** The game and the host the portal names; a cloud game ([game] is all there is: `ConsoleConnection.leavingQuits`) has no host. */
    internal fun names(app: String?, host: String?, game: Boolean): Pair<String?, String> = if (game) host to "" else app to host.orEmpty()

    /** What the portal says: disconnecting, or quitting [title] (the game, when the stream knows its name). */
    internal fun label(res: ShellText, quit: Boolean, title: String?): String = when {
        !quit -> res.getString(R.string.stream_exit_disconnecting)
        title != null -> res.getString(R.string.stream_exit_quitting, title)
        else -> res.getString(R.string.stream_exit_quitting_game)
    }

    /** The portal of an exit: the power symbol for Quit game, home for Disconnect; it cannot be cancelled. */
    internal fun portal(quit: Boolean, label: String, pcName: String) =
        Portal((System.nanoTime() and 0x7fffffff).toInt(), if (quit) Symbols.POWER_SETTINGS_NEW else Symbols.HOME, label, pcName, cancellable = false)

    /**
     * The exit's scene over the stream: one continuous exit, the Delos background fades in over the blurred stream, and the new
     * UI goes on with this very scene (same background, same portal) instead of switching to another one.
     */
    @Composable
    internal fun Scene(appearance: Appearance, colors: DelosColors, shown: Portal?) {
        val cover = remember { Animatable(0f) }
        LaunchedEffect(Unit) { cover.animateTo(1f, tween(if (appearance.reducedMotion) 250 else 700, easing = EaseOut)) }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover.value }) { Backdrop(appearance, colors, hero = null) }
        PortalOverlay(shown, false, null, appearance.reducedMotion, dim = false)
        // The last moments fade the whole scene into the flat background color: the system puts up its own window
        // while the new UI comes back (it shows exactly this color), and the new UI lights the scene up from it again.
        // A designed dip instead of a flash.
        val flat = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            delay(if (appearance.reducedMotion) 350L else FADE_OUT_AT_MS)
            flat.animateTo(1f, tween(if (appearance.reducedMotion) 200 else FADE_OUT_MS, easing = EaseOut))
        }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = flat.value }.background(colors.bg))
    }
}
