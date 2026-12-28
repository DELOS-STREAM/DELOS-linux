package com.limelight.xbox

/**
 * What the start screen's XBOX side has to show. The row holds the consoles (and "Add console") alone; the cloud, once the app offers it,
 * has a place of its own ([cloud]), which takes no room without it.
 */
internal class XboxStartContent(val phase: Phase, val consoles: List<XboxEntry>, val cloud: Boolean) {
    enum class Phase {
        /** No account: the way to the sign-in. */
        SETUP,

        /** Nothing to show yet: the kept sign-in is being read, or the first list is on its way. */
        LOADING,

        /** The consoles, which may be none. */
        READY,
    }

    companion object {
        fun of(state: XboxAccountState, kept: List<XboxKept>, cloud: Boolean): XboxStartContent {
            val phase = when {
                // A sign-in that Microsoft ended leaves the consoles where they are, until the player signs in again or out
                state.signedIn == false -> if (state.failure == XboxFailure.SIGNED_OUT && kept.isNotEmpty()) Phase.READY else Phase.SETUP
                // Consoles that are known are there at once, their states follow
                kept.isEmpty() && (state.signedIn == null || state.loading && state.listed == null) -> Phase.LOADING
                else -> Phase.READY
            }
            return XboxStartContent(phase, if (phase == Phase.READY) xboxEntries(kept, state.listed, state.unreachable) else emptyList(), cloud)
        }
    }
}
