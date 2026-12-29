// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.R
import com.limelight.nvstream.jni.MoonBridge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ConnectionWarningTest {
    @Test fun aPoorConnectionShowsTheWarningUntilItIsOkayAgain() {
        val warning = ConnectionWarning()
        assertNull(warning.shown)
        // Above 5 Mbps the warning blames the bitrate, at or below it the network (DelosStreamActivity.connectionStatusUpdate)
        warning.statusChanged(MoonBridge.CONN_STATUS_POOR, 20_000, warningsOff = false)
        assertEquals(R.string.slow_connection_msg, warning.shown)
        warning.statusChanged(MoonBridge.CONN_STATUS_POOR, 5_000, warningsOff = false)
        assertEquals(R.string.poor_connection_msg, warning.shown)
        warning.statusChanged(MoonBridge.CONN_STATUS_OKAY, 5_000, warningsOff = false)
        assertNull(warning.shown)
    }

    @Test fun aConsolesWarningDoesNotSpeakOfAPc() {
        val warning = ConnectionWarning()
        warning.statusChanged(MoonBridge.CONN_STATUS_POOR, 20_000, warningsOff = false, console = true)
        assertEquals(R.string.slow_connection_console_msg, warning.shown)
        warning.statusChanged(MoonBridge.CONN_STATUS_POOR, 20_000, warningsOff = false, console = true, cloud = true)
        assertEquals(R.string.xbox_cloud_slow_connection, warning.shown)
        warning.statusChanged(MoonBridge.CONN_STATUS_POOR, 5_000, warningsOff = false, console = true)
        assertEquals(R.string.poor_connection_console_msg, warning.shown)
    }

    @Test fun disabledWarningsShowNothing() {
        val warning = ConnectionWarning()
        warning.statusChanged(MoonBridge.CONN_STATUS_POOR, 20_000, warningsOff = true)
        assertNull(warning.shown)
    }
}
