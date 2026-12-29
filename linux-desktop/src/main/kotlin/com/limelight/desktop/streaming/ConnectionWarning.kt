// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limelight.R
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.StreamSession

/**
 * The stream's connection warning (Android: activity_game.xml's notificationOverlay TextView, set by
 * DelosStreamActivity.connectionStatusUpdate): while the connection is poor, a line of large text on a 70 % black box at the top
 * right of the stream, 10 dp from its edges; it goes as soon as the connection is okay again. It belongs to the stream's own window,
 * under the stream menu, and takes no input.
 */
internal class ConnectionWarning {
    /** The warning's text resource, null while none shows. UI thread. */
    var shown by mutableStateOf<Int?>(null)
        private set

    /** A connection status from common-c or a [console], or a [cloud], where there is no console to speak of (DelosStreamActivity.connectionStatusUpdate). [warningsOff]: the "Disable warnings" setting. */
    fun statusChanged(status: Int, bitrateKbps: Int, warningsOff: Boolean, console: Boolean = false, cloud: Boolean = false) {
        if (warningsOff) return
        when (status) {
            MoonBridge.CONN_STATUS_POOR -> shown = if (bitrateKbps > 5000) (if (cloud) R.string.xbox_cloud_slow_connection else if (console) R.string.slow_connection_console_msg else R.string.slow_connection_msg)
                else (if (cloud) R.string.xbox_cloud_poor_connection else if (console) R.string.poor_connection_console_msg else R.string.poor_connection_msg)
            MoonBridge.CONN_STATUS_OKAY -> shown = null
        }
    }

    /** Shows the warning over [stream]'s video until the stream ends. */
    fun attach(stream: StreamSession) {
        stream.addOverlay(Z_WARNING) {
            val text = shown ?: return@addOverlay
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
                BasicText(
                    stream.getString(text),
                    Modifier.padding(top = 10.dp, end = 10.dp).background(BACKGROUND),
                    // textAppearanceLarge: 22 sp in the theme's primary text colour
                    style = TextStyle(color = Color.White, fontSize = 22.sp, textAlign = TextAlign.End),
                )
            }
        }
    }

    companion object {
        /** In the stream's own window, under the menu (a window of its own on Android) and every other overlay. */
        const val Z_WARNING = StreamSession.Z_MENU - 1

        /** activity_game.xml's #B3000000. */
        val BACKGROUND = Color(0xB3000000)
    }
}
