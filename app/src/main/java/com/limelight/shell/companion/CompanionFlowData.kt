package com.limelight.shell.companion

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.shell.StreamResultKind
import com.limelight.shell.side.PlatformSide
import java.lang.ref.WeakReference

/*
 * The data and the pure choices of the launch / connect flow pages (docs/DUAL_SCREEN.md, "Launch and connect"): the loader of a game that is
 * starting, the result of a stream that ended and the problem of a connection that failed. Nothing here draws, nothing here reaches the shell: the
 * pages (CompanionFlowPages.kt) take what these functions choose, and the tests (CompanionFlowPagesTest) run them at the lowest canvas.
 */

/**
 * How far a stream start has got, as far as the app really knows (never a percentage). The stream activity learns it from the connection's own
 * callbacks: the HTTP launch request (the first stage `NvConnection` reports, under the name of the game) is accepted, then the native stages run
 * until the connection starts, then the loader waits for the first frame.
 */
internal enum class StartStage {
    /** The launch request is being sent (the shell's launch scene and the first seconds of the stream activity). */
    LAUNCHING,

    /** The host accepted the launch: the streams are being set up and the first video is awaited. */
    CONNECTING,

    /** The connection runs: only the first presented frame is awaited. */
    CONNECTED;

    /** The first stage of the connection finished: that is the launch request (every later one is a native stage). */
    fun launchAccepted(): StartStage = if (this == LAUNCHING) CONNECTING else this

    /** The native connection reported that the stream runs. */
    fun connectionStarted(): StartStage = CONNECTED
}

/** What the stream's companion knows of a start that is still going: the stage and the stream settings that were asked for (null when unknown). */
@Immutable
internal data class StartProgress(val stage: StartStage, val requested: String?)

/** The named steps of the loader (the prototype's four): each one is an event the app really observes. */
internal enum class StepKind { HOST_FOUND, LAUNCH_ACCEPTED, WAITING_VIDEO, STREAM_READY }

internal enum class StepMark { DONE, CURRENT, PENDING }

internal object FlowSteps {
    /**
     * The four steps with their marks: the host was found whenever a start runs at all; exactly one step is current, the ones before it are done, the ones
     * after it are pending.
     */
    fun steps(stage: StartStage): List<Pair<StepKind, StepMark>> {
        val current = when (stage) {
            StartStage.LAUNCHING -> StepKind.LAUNCH_ACCEPTED
            StartStage.CONNECTING -> StepKind.WAITING_VIDEO
            StartStage.CONNECTED -> StepKind.STREAM_READY
        }
        return StepKind.entries.map { kind ->
            kind to when {
                kind == current -> StepMark.CURRENT
                kind.ordinal < current.ordinal -> StepMark.DONE
                else -> StepMark.PENDING
            }
        }
    }
}

/** Whether the loader offers Cancel: only while there is a real path that stops the start. */
internal object FlowCancel {
    /**
     * The shell's launch scene cancels with B until the stream window has been opened for it ([diving]); from then on the stream activity owns the
     * start.
     */
    fun launch(launchShown: Boolean, diving: Boolean): Boolean = launchShown && !diving

    /** The stream's loader: Cancel is the stream menu's own Disconnect, so it exists once the menu is bound to the companion. */
    fun streamStart(menuBound: Boolean): Boolean = menuBound
}

/** The things the loader needs to say about the game it starts. */
@Immutable
internal data class FlowLoader(
    /** The game, null when the name is not known. */
    val game: String?,
    val pc: String,
    val pcId: String,
    /** The requested stream settings as the loader of the main display tells them ("1920 × 1080 · HEVC · 120 FPS"), null while unknown. */
    val requested: String?,
    val stage: StartStage,
    /** The game's logo; the stream activity knows none and takes the one the shell showed ([LoaderArt]). */
    val art: LoaderArt? = null,
) {
    /** A console's stream is started without a PC, under the name of the platform (`launchPsStream`, `launchXboxStream`). */
    val side: PlatformSide get() = if (pcId.isNotEmpty()) PlatformSide.PC else when (game) {
        CONSOLE_APP -> PlatformSide.PLAYSTATION
        XBOX_APP -> PlatformSide.XBOX
        else -> PlatformSide.PC
    }
    val console: Boolean get() = side != PlatformSide.PC

    /** What starts, as its title: the game, else (a console's stream has none) the device. */
    val title: String? get() = (if (console) pc else game)?.takeIf { it.isNotBlank() }

    companion object {
        const val CONSOLE_APP = "PlayStation"
        const val XBOX_APP = "XBOX"
    }
}

/** The logo over a loader's steps. The shell keeps the last one here, so the loader the stream activity shows after it goes on with the same. */
@Immutable
internal class LoaderArt(val pcId: String, val game: String, logo: ImageBitmap?) {
    private val picture = WeakReference(logo)
    val logo: ImageBitmap? get() = picture.get()

    companion object {
        @Volatile var last: LoaderArt? = null

        /** The logo of [loader]: its own, else the shell's last one when it is of the same game on the same PC. */
        fun of(loader: FlowLoader): LoaderArt? = loader.art ?: last?.takeIf { it.pcId == loader.pcId && it.game == loader.game }
    }
}

/** What a result of a stream that ended is made of. */
@Immutable
internal data class FlowResult(
    val kind: StreamResultKind,
    val title: String,
    val sentence: String,
    /** The technical text behind Details on the main display, null when there is none. */
    val details: String?,
    /** The side of the stream: its pages wear that look, and a console's say console. */
    val side: PlatformSide = PlatformSide.PC,
    /** A game of XBOX's cloud: no console to look after. */
    val cloud: Boolean = false,
) {
    val console: Boolean get() = side != PlatformSide.PC
}

internal object FlowText {
    /** What a wide chip of technical text may hold: longer, it stays on the main display. */
    const val CODE_LENGTH = 56

    private val NUMBER = Regex("-?\\d{2,}|0x[0-9A-Fa-f]+")

    /**
     * What identifies a failure for whoever helps with it: the first short line of its technical text with an error code, else the first short line; null when
     * there is none or it only repeats the [sentence].
     */
    fun code(details: String?, sentence: String): String? {
        val lines = details.orEmpty().lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it.length <= CODE_LENGTH && it != sentence.trim() }.toList()
        return lines.firstOrNull { NUMBER.containsMatchIn(it) } ?: lines.firstOrNull()
    }

    /** What a portal says under its title without its last part, the way out with a controller ("... · B cancels"): the page has a button for it. */
    fun portalNote(sub: String, cancellable: Boolean): String = if (cancellable) sub.substringBeforeLast(SEPARATOR, "") else sub

    /** The parts of the requested settings from the long to the short form: everything, resolution and the last part (codec left out), the resolution. */
    fun requestedForms(requested: String?): List<String> {
        val parts = requested.orEmpty().split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return emptyList()
        return listOfNotNull(parts.joinToString(SEPARATOR), if (parts.size >= 3) "${parts.first()}$SEPARATOR${parts.last()}" else null, parts.first()).distinct()
    }

    /**
     * The loader's line under its title: the PC and the settings in the longest form that fits one line, the settings alone when the PC's name is too long for
     * all of them, else null.
     */
    fun requestedLine(pc: String, requested: String?, width: Float, metrics: TextMetrics): String? {
        val forms = requestedForms(requested)
        val named = if (pc.isBlank()) emptyList() else forms.map { "$pc$SEPARATOR$it" }
        return (named + forms + pc).firstOrNull { it.isNotBlank() && metrics.lines(it, width) <= 1 }
    }

    const val SEPARATOR = " \u00b7 "
}
