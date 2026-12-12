package com.limelight.ps.remote

import com.limelight.R
import com.limelight.ps.PsException

/**
 * Why internet play stopped, in words a player understands (the failure screen); the technical detail stays in the log. The NAT
 * cases are told apart: a network that blocks the connection, one whose router the console cannot answer through, and one without
 * IPv4.
 */
enum class PsRemoteFailure(val text: Int) {
    /** PSN refused the kept sign-in: internet play is off until it is turned on again. */
    SIGN_IN(R.string.ps_remote_reason_sign_in),
    /** PSN did not answer, or not as expected. */
    PSN_UNREACHABLE(R.string.ps_remote_reason_psn),
    /** No console of the PSN account with Remote Play on matches the paired one. */
    NO_CONSOLE(R.string.ps_remote_reason_no_console),
    /** The console did not join PSN's session: switched off (not in rest mode), offline, or Remote Play turned off. */
    CONSOLE_SILENT(R.string.ps_remote_reason_console),
    /** No address of the console answered the checks: the two networks cannot reach each other directly. */
    NAT(R.string.ps_remote_reason_nat),
    /** No STUN server answered: this network blocks the UDP the connection needs. */
    UDP_BLOCKED(R.string.ps_remote_reason_udp),
    /** This network has no IPv4, which the console's connection needs. */
    NO_IPV4(R.string.ps_remote_reason_ipv4),
    /** The console refused the registration made for this connection. */
    REGISTRATION(R.string.ps_remote_reason_registration),
    /** Anything else: the connection broke off. */
    OTHER(R.string.ps_remote_reason_other);

    companion object {
        /** The reason [e] stands for. */
        fun of(e: Throwable): PsRemoteFailure = when (e) {
            is PsRemoteException -> e.failure
            is PsnSignInNeeded -> SIGN_IN
            // A wait for PSN (or the console through it) ran out
            is PsnTimeout -> PSN_UNREACHABLE
            // OkHttp's failures (no route, time-out, TLS) and PSN's HTTP errors
            is java.io.IOException -> PSN_UNREACHABLE
            is PsException -> if (e.httpStatus != null) PSN_UNREACHABLE else OTHER
            else -> OTHER
        }
    }
}

/** A step of internet play failed for [failure]; the message is the detail for the log. */
class PsRemoteException(val failure: PsRemoteFailure, message: String) : PsException(message)
