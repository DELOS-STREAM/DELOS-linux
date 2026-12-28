package com.limelight.xbox

/** Why a step failed, as far as the player (or the next step) needs to know (2.3, 5.5). */
internal enum class XboxFailure(val sentence: String) {
    NO_NETWORK("The service could not be reached. Check the internet connection and try again."),
    SERVICE_DOWN("The service answers with an error on its side. Try again later."),
    SIGNED_OUT("The sign-in is no longer valid. Sign in again."),
    CODE_EXPIRED("The code expired before it was used. Ask for a new one."),
    DECLINED("The sign-in was refused on the sign-in page."),
    REFUSED("The service refused this step."),
    UNREADABLE("The service gave an answer DELOS does not understand."),
    CANNOT_START("The console cannot be started for this account."),
    CONSOLE_BUSY("The console did not accept the request. It may still be waking up."),
    CONSOLE_OFFLINE("The console is not connected to the XBOX service."),
    REMOTE_FEATURES_OFF("Remote features are turned off in the console's settings."),
    CONSOLE_SERVICE_FAILED("The console's streaming service failed. Restart the console."),
    SESSION_GONE("The session ended on the service's side."),
    TIMED_OUT("The console took too long to answer."),
    NO_PATH("No network path to the console was found."),
    NOT_SECURED("The console was found, but the secured connection was not finished."),
    CONNECTION_LOST("The connection to the console broke."),
    ENDED_BY_SERVICE("The service ended the stream."),
    DECODER("This device's video decoder could not be started."),
    TRANSPORT("The connection part of DELOS could not be started on this device."),
    CANCELLED("Stopped."),
}

/** The step [step] failed: with the HTTP [status] and the service's error [code] when it gave them. The message holds nothing else. */
internal class XboxException(val failure: XboxFailure, val step: String, val status: Int? = null, val code: String? = null) :
    Exception(listOfNotNull(step, failure.name, status?.let { "HTTP $it" }, code).joinToString(" · ")) {
    /** The player quit the game in XBOX's own menu (seen 2026-12-28): the stream's normal end, not a failure. */
    val quitByPlayer: Boolean get() = failure == XboxFailure.ENDED_BY_SERVICE && code == "KickForStopCommand"
}
