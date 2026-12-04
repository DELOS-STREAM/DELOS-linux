package com.limelight.shell.ps

internal sealed interface PsSignInOutcome {
    data class Account(val id: String) : PsSignInOutcome
    data class Failed(val message: String) : PsSignInOutcome
}
