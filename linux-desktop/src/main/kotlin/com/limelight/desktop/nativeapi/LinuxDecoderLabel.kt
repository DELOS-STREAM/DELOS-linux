// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

private val activeDecoder = Regex("(?:^| )active=([^ ]+)")

/** The shared overlay abbreviates decoder strings: put the actual selected backend in its short field, never the request. */
internal fun linuxDecoderLabel(details: String): String {
    val active = activeDecoder.find(details)?.groupValues?.get(1) ?: return details
    return when (active) {
        "software" -> "FFmpeg/CPU"
        "hardware-initialized" -> "FFmpeg/init"
        else -> "FFmpeg/" + active.uppercase(java.util.Locale.ROOT)
    }
}
