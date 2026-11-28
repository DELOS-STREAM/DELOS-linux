// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.protocol

import com.limelight.nvstream.http.PairingManager
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal fun pairingStateMessage(hostName: String, state: PairingManager.PairState): String = when (state) {
    PairingManager.PairState.PAIRED -> "Paired with $hostName. Loading its game library…"
    PairingManager.PairState.PIN_WRONG -> "The host rejected this PIN. Generate a new PIN and try again."
    PairingManager.PairState.ALREADY_IN_PROGRESS -> "The host already has a pairing request in progress. Cancel it on the host, then retry."
    PairingManager.PairState.NOT_PAIRED, PairingManager.PairState.FAILED -> "The host did not complete certificate pairing. Generate a new PIN and retry."
}

internal fun pairingFailureMessage(hostName: String, failure: Throwable): String = when (failure) {
    is SocketTimeoutException -> "Pairing with $hostName timed out. Generate a new PIN and retry."
    is UnknownHostException -> "Could not find $hostName. Check that it is online, then retry."
    is ConnectException -> "Could not connect to $hostName. Check its network connection, then retry."
    else -> "Pairing with $hostName failed: ${failure.message ?: failure.javaClass.simpleName}. Generate a new PIN and retry."
}
