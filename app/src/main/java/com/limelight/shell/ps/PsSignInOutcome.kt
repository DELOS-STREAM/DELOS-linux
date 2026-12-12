package com.limelight.shell.ps

internal sealed interface PsSignInOutcome {
    /** The account id; [internetKept] when the sign-in for internet play was kept (Android, internet play on). */
    data class Account(val id: String, val internetKept: Boolean = false) : PsSignInOutcome
    data class Failed(val message: String) : PsSignInOutcome
}
