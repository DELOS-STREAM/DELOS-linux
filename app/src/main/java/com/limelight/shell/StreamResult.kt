package com.limelight.shell

import com.limelight.shell.platform.ShellText
import com.limelight.R
import com.limelight.shell.platform.Intent
import androidx.compose.runtime.Immutable
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.side.PlatformSide

/** How a stream that was not ended by the player ended (see docs/GUI.md, "Stream exits"). */
enum class StreamResultKind {
    /** The stream never started (a connection stage failed, the device cannot decode it, the shortcut's PC was unusable). */
    FAILED_TO_START,

    /** The stream ran, then the connection broke or the PC ended it with an error. */
    CONNECTION_LOST,

    /** The PC ended the session normally (the game exited, the host closed the stream): no overlay, a toast. */
    HOST_CLOSED,
}

/**
 * What Delos shows once a stream has ended without the player asking for it: [title] and [sentence] in
 * the result overlay (the toast of [StreamResultKind.HOST_CLOSED] is the [title]), the technical
 * [details] behind its Details button, and what Try again needs to start the same game again.
 */
@Immutable
data class StreamResult(
    val kind: StreamResultKind,
    val title: String,
    val sentence: String,
    val details: String?,
    val pcUuid: String,
    val pcName: String,
    val appId: Int,
    val appName: String,
    /** The console of a console's stream ([side]); empty for a PC. */
    val consoleId: String = "",
    val side: PlatformSide = if (consoleId.isEmpty()) PlatformSide.PC else PlatformSide.PLAYSTATION,
    /** The page of the XBOX side that explains the result ([com.limelight.shell.xbox.XboxProblem]); null: the result overlay. */
    val problem: String? = null,
    /** The product of a cloud game's stream ([com.limelight.shell.xbox.XBOX_PRODUCT_EXTRA]): Try again counts its time too. */
    val product: String? = null,
    /** Tells one result from the next (the shell shows each once). */
    val id: Long = System.nanoTime(),
) {
    /** The extras that carry this result to the shell's activity, marked as written by this process. */
    fun putInto(intent: Intent): Intent = intent
        .putExtra(KIND, kind.name).putExtra(TITLE, title).putExtra(SENTENCE, sentence).putExtra(DETAILS, details)
        .putExtra(PC_UUID, pcUuid).putExtra(PC_NAME, pcName).putExtra(APP_ID, appId).putExtra(APP_NAME, appName)
        .putExtra(CONSOLE_ID, consoleId).putExtra(SIDE, side.name).putExtra(PROBLEM, problem).putExtra(PRODUCT, product).putExtra(ORIGIN, origin)

    companion object {
        private const val KIND = "DelosResultKind"
        private const val TITLE = "DelosResultTitle"
        private const val SENTENCE = "DelosResultSentence"
        private const val DETAILS = "DelosResultDetails"
        private const val PC_UUID = "DelosResultPcUuid"
        private const val PC_NAME = "DelosResultPcName"
        private const val APP_ID = "DelosResultAppId"
        private const val APP_NAME = "DelosResultAppName"
        private const val CONSOLE_ID = "DelosResultConsoleId"
        private const val SIDE = "DelosResultSide"
        private const val PROBLEM = "DelosResultProblem"
        private const val PRODUCT = "DelosResultProduct"
        private const val ORIGIN = "DelosResultOrigin"

        /**
         * The shell's activity is exported, so another app could send these extras to put its own text into
         * the result overlay. The stream and the shell run in one process: only a result that carries this
         * process's random mark is shown.
         */
        private val origin: String = java.util.UUID.randomUUID().toString()

        /** Whether [intent] carries a result of this process. */
        fun isIn(intent: Intent): Boolean = intent.getStringExtra(ORIGIN) == origin

        /**
         * The result [intent] carries, taken out of it: shown once, so a recreated or resumed activity
         * (which still holds the intent) never shows it again.
         */
        fun take(intent: Intent?): StreamResult? {
            intent ?: return null
            if (!isIn(intent)) return null
            val kind = intent.getStringExtra(KIND)?.let { name -> StreamResultKind.entries.firstOrNull { it.name == name } } ?: return null
            val result = StreamResult(
                kind,
                intent.getStringExtra(TITLE) ?: "",
                intent.getStringExtra(SENTENCE) ?: "",
                intent.getStringExtra(DETAILS),
                intent.getStringExtra(PC_UUID) ?: return null,
                intent.getStringExtra(PC_NAME) ?: "",
                intent.getIntExtra(APP_ID, -1),
                intent.getStringExtra(APP_NAME) ?: "",
                intent.getStringExtra(CONSOLE_ID) ?: "",
                PlatformSide.entries.firstOrNull { it.name == intent.getStringExtra(SIDE) } ?: PlatformSide.PC,
                intent.getStringExtra(PROBLEM),
                intent.getStringExtra(PRODUCT),
            )
            intent.removeExtra(KIND)
            intent.removeExtra(TITLE)
            intent.removeExtra(SENTENCE)
            intent.removeExtra(DETAILS)
            intent.removeExtra(PC_UUID)
            intent.removeExtra(PC_NAME)
            intent.removeExtra(APP_ID)
            intent.removeExtra(APP_NAME)
            intent.removeExtra(CONSOLE_ID)
            intent.removeExtra(SIDE)
            intent.removeExtra(PROBLEM)
            intent.removeExtra(PRODUCT)
            intent.removeExtra(ORIGIN)
            return result
        }
    }
}

/** The words of a result overlay: [details] is the technical text (stage, error code, hints) behind Details. */
data class ResultText(val title: String, val sentence: String, val details: String)

/**
 * What the player reads when a stream failed: one calm [ResultText.sentence] and the technical
 * [ResultText.details] (the long hints of the former error dialogs).
 *
 * A [stage] is a connection stage that failed to start ("video stream"); null means the connection of a
 * running stream was terminated with [errorCode] (a MoonBridge `ML_ERROR_*`). [ports] are the ports to
 * check ([MoonBridge.stringifyPortFlags], null when none), [portsBlocked] says the connection test found
 * this network blocking Delos, and [decoderFailed] that the video decoder could not start.
 */
fun describeStreamFailure(res: ShellText, stage: String?, errorCode: Int, ports: String?, portsBlocked: Boolean, decoderFailed: Boolean = false): ResultText {
    val blockedHint = res.getString(R.string.stream_result_blocked_hint)
    val title: String
    val sentence: String
    var details: String
    if (stage != null) {
        title = res.getString(R.string.stream_result_start_title)
        details = res.getString(R.string.stream_result_failed_stage, stage, errorCode)
        when {
            // The host's HTTPS server refused this device's client certificate: it was unpaired or disabled on the host
            errorCode == 401 -> {
                sentence = res.getString(R.string.stream_result_unauthorized)
                details += "\n\n" + res.getString(R.string.stream_result_unauthorized_details)
            }
            errorCode == 403 -> {
                sentence = res.getString(R.string.stream_result_denied)
                details += "\n\n" + res.getString(R.string.stream_result_denied_details)
            }
            errorCode == -408 -> {
                sentence = res.getString(R.string.stream_result_timeout)
                details += "\n\n" + res.getString(R.string.stream_result_timeout_details)
            }
            portsBlocked -> sentence = res.getString(R.string.stream_result_blocked)
            decoderFailed -> {
                sentence = res.getString(R.string.stream_result_decoder)
                details += "\n\n" + res.getString(R.string.stream_result_decoder_details)
            }
            else -> sentence = res.getString(R.string.stream_result_connecting)
        }
    } else if (portsBlocked) {
        // A blocked network supersedes any other explanation
        title = res.getString(R.string.stream_result_lost_title)
        sentence = res.getString(R.string.stream_result_blocked)
        details = blockedHint
    } else {
        when (errorCode) {
            MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC -> {
                title = res.getString(R.string.stream_result_lost_title)
                sentence = res.getString(R.string.stream_result_no_video)
                details = res.getString(R.string.stream_result_no_video_details)
            }
            MoonBridge.ML_ERROR_NO_VIDEO_FRAME -> {
                title = res.getString(R.string.stream_result_lost_title)
                sentence = res.getString(R.string.stream_result_slow)
                details = res.getString(R.string.stream_result_slow_details)
            }
            MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION, MoonBridge.ML_ERROR_PROTECTED_CONTENT -> {
                title = res.getString(R.string.stream_result_closed_title)
                sentence = res.getString(R.string.stream_result_host_error)
                details = res.getString(R.string.stream_result_host_error_details)
            }
            MoonBridge.ML_ERROR_FRAME_CONVERSION -> {
                title = res.getString(R.string.stream_result_closed_title)
                sentence = res.getString(R.string.stream_result_encoding)
                details = res.getString(R.string.stream_result_encoding_details)
            }
            else -> {
                title = res.getString(R.string.stream_result_lost_title)
                sentence = res.getString(R.string.stream_result_ended)
                details = res.getString(R.string.stream_result_terminated_details, errorCodeText(errorCode))
            }
        }
    }
    if (stage != null && portsBlocked) details += "\n\n$blockedHint"
    if (!ports.isNullOrEmpty()) details += "\n\n" + res.getString(R.string.stream_result_ports_hint) + "\n" + ports
    return ResultText(title, sentence, details)
}

/**
 * [describeStreamFailure] for a console (PlayStation or XBOX): the same titles and technical details, nothing about a PC. A console has no
 * MoonBridge codes of its own: a start fails at a [stage], by the decoder or not, and a running stream ([stage] null) is lost.
 */
fun describeConsoleStreamFailure(res: ShellText, stage: String?, errorCode: Int, decoderFailed: Boolean = false): ResultText = when {
    stage == null -> ResultText(res.getString(R.string.stream_result_lost_title), res.getString(R.string.stream_result_ended_console),
        res.getString(R.string.stream_result_terminated_details, errorCodeText(errorCode)))
    decoderFailed -> ResultText(res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_decoder),
        res.getString(R.string.stream_result_failed_stage, stage, errorCode) + "\n\n" + res.getString(R.string.stream_result_decoder_details))
    else -> ResultText(res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_connecting_console),
        res.getString(R.string.stream_result_failed_stage, stage, errorCode))
}

/** Large codes are hex values. */
private fun errorCodeText(code: Int) = if (Math.abs(code) > 1000) Integer.toHexString(code) else code.toString()

/** Console refusal reasons are protocol codes, not MoonBridge errors; keep them in Details, not in the instructions. */
fun describePlayStationStreamFailure(res: ShellText, stage: String, errorCode: Int, consoleName: String, decoderFailed: Boolean = false): ResultText {
    val reason = com.limelight.ps.PsRegistError.of(errorCode.toLong() and 0xffffffffL)
    val sentenceId = when (reason) {
        com.limelight.ps.PsRegistError.IN_USE -> R.string.ps_error_in_use
        com.limelight.ps.PsRegistError.CRASHED -> R.string.ps_error_crashed
        com.limelight.ps.PsRegistError.RP_VERSION -> R.string.ps_error_rp_version
        else -> {
            val generic = describeConsoleStreamFailure(res, stage, errorCode, decoderFailed)
            return if (errorCode == -1) generic else generic.copy(
                details = generic.details + "\n" + res.getString(R.string.stream_result_rp_reason, Integer.toHexString(errorCode)),
            )
        }
    }
    val title = if (reason == com.limelight.ps.PsRegistError.IN_USE)
        res.getString(R.string.ps_error_in_use_title, consoleName)
    else res.getString(R.string.stream_result_start_title)
    val details = res.getString(R.string.stream_result_failed_stage, stage, errorCode) +
        "\n" + res.getString(R.string.stream_result_rp_reason, Integer.toHexString(errorCode))
    return ResultText(title, res.getString(sentenceId), details)
}

/** A device that cannot decode H.264 in hardware cannot stream at all. */
fun describeNoH264Decoder(res: ShellText): ResultText = ResultText(
    res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_no_h264),
    res.getString(R.string.stream_result_no_h264_details),
)

/**
 * How long after the connection started the first presented frame may take: the connection's own first-frame budget (common-c's
 * FIRST_FRAME_TIMEOUT_SEC), which already covers the network part. A connection that runs while the decoder never shows a frame
 * fails to start then ([describeNoVideoFrame]), as in DELOS for Linux (NativeStream.kt `watchFirstFrame`; Lee's (@waspsoton)
 * NO_VIDEO readiness rule).
 */
const val NO_FRAME_MS = 10_000L

/**
 * Whether a stream still without a shown frame [NO_FRAME_MS] after it started ends with that result. An input-only stream
 * ([com.limelight.nvstream.http.NvApp.isInputOnly]) never shows one and stays while it is connected; a lost connection still ends it on its own path.
 * [covered]: the loader still hides the stream; a surface lost before that stops the connection and nothing else would end the loader.
 */
fun noFrameEndsStream(inputOnly: Boolean, connected: Boolean, covered: Boolean, ended: Boolean, finishing: Boolean, frameShown: Boolean): Boolean =
    (if (connected) !inputOnly else covered) && !ended && !finishing && !frameShown

/** common-c's STAGE_VIDEO_STREAM_START: the stage a decoder that never shows a frame is reported under. */
const val STAGE_VIDEO_STREAM_START = 9

/** No frame was shown [NO_FRAME_MS] after the connection started: the result of a video decoder that could not start at [stage]. */
fun describeNoVideoFrame(res: ShellText, stage: String): ResultText =
    describeStreamFailure(res, stage, MoonBridge.ML_ERROR_NO_VIDEO_FRAME, null, false, decoderFailed = true)

/** Why a shortcut or link could not start its game although it named a known PC. */
enum class ShortcutFailure { OFFLINE, NOT_PAIRED }

fun describeShortcutFailure(res: ShellText, pcName: String, failure: ShortcutFailure): ResultText = when (failure) {
    ShortcutFailure.OFFLINE -> ResultText(res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_offline, pcName), res.getString(R.string.stream_result_offline_details))
    ShortcutFailure.NOT_PAIRED -> ResultText(res.getString(R.string.stream_result_start_title), res.getString(R.string.stream_result_unpaired, pcName), res.getString(R.string.stream_result_unpaired_details))
}

/** What a PC or console of [side] is called when its name is not known. */
@androidx.annotation.StringRes
internal fun defaultHostName(side: PlatformSide): Int = if (side == PlatformSide.PC) R.string.stream_result_default_pc else R.string.stream_result_default_console

/** The shown text of the PC or console named [hostName] (the name the user gave it in DELOS) ending the stream normally. */
fun hostClosedToast(res: ShellText, hostName: String): String = res.getString(R.string.stream_result_host_closed, hostName)
