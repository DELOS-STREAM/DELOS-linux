// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.protocol

import java.io.IOException

/**
 * The PC answered and the stream cannot start for a reason the player can act on: Android's NvConnection.startApp shows [text] (an
 * R.string id, with [args]) and gives up (NvConnection.java:237-411). Never asked again, unlike a PC that does not answer.
 */
class StreamRefusedException(val text: Int, vararg val args: Any, reason: String) : IOException(reason)
