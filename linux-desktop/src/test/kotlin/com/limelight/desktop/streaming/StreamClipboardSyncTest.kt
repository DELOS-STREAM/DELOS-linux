// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.R
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.utils.ToastKind
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.SystemFlavorMap
import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamClipboardSyncTest {
    private class Fixture(smartSync: Boolean = true, connected: Boolean = true, val accepts: Boolean = true) {
        val prefs = PreferenceConfiguration().apply { smartClipboardSync = smartSync; smartClipboardSyncToast = true }
        var local: String? = null
        var sensitive: Boolean? = null
        var remote = "from the PC"
        var failure: RuntimeException? = null
        val sent = LinkedBlockingQueue<String>()
        val toasts = LinkedBlockingQueue<Pair<String, ToastKind>>()
        val http = object : StreamClipboardSync.ClipboardHttp {
            override fun getClipboard(): String { failure?.let { throw it }; return remote }
            override fun sendClipboard(content: String): Boolean {
                failure?.let { throw it }
                sent += content
                return accepts
            }
        }
        val sync = StreamClipboardSync(prefs, object : StreamClipboardSync.Host {
            override fun httpConn() = http
            override fun isConnected() = connected
            override fun getString(id: Int) = "#$id"
            override fun showToast(text: String, kind: ToastKind) { toasts += text to kind }
        }, object : StreamClipboardSync.TextClipboard {
            override fun text() = local
            override fun setText(text: String, sensitive: Boolean) {
                local = text
                this@Fixture.sensitive = sensitive
            }
        })

        fun toast() = toasts.poll(5, TimeUnit.SECONDS)
    }

    @Test fun focusSendsThisComputersClipboardOnceAndForcedAgain() {
        val f = Fixture()
        f.local = "copied here"
        assertTrue(f.sync.handleFocusChange(true))
        assertEquals("copied here", f.sent.poll(5, TimeUnit.SECONDS))
        assertEquals("#${R.string.send_clipboard_success}" to ToastKind.SUCCESS, f.toast())
        // The same text again: already sent, nothing goes (Android's visited mark)
        assertFalse(f.sync.handleFocusChange(true))
        // The menu's Send forces it
        assertTrue(f.sync.sendClipboard(true))
        assertEquals("copied here", f.sent.poll(5, TimeUnit.SECONDS))
    }

    @Test fun losingTheFocusTakesThePcsClipboardWhichIsNotSentBack() {
        val f = Fixture()
        assertTrue(f.sync.handleFocusChange(false))
        assertEquals("#${R.string.get_clipboard_success}" to ToastKind.SUCCESS, f.toast())
        assertEquals("from the PC", f.local)
        assertFalse(f.sync.handleFocusChange(true), "the PC's own text does not go back to it")
        assertTrue(f.sent.isEmpty())
    }

    @Test fun clipboardFailuresDoNotExposeExceptionText() {
        val f = Fixture()
        val secret = "synthetic clipboard secret"
        f.failure = IllegalStateException(secret, IllegalArgumentException(secret))
        f.local = secret
        val captured = java.io.ByteArrayOutputStream()
        val previous = System.err
        try {
            System.setErr(java.io.PrintStream(captured))
            f.sync.getClipboardNow(f.http)
            assertEquals("#${R.string.get_clipboard_failed}" to ToastKind.ERROR, f.toast())
            assertTrue(f.sync.sendClipboard(true))
            assertEquals("#${R.string.send_clipboard_failed}" to ToastKind.ERROR, f.toast())
            assertEquals("", captured.toString())
        } finally {
            System.setErr(previous)
        }
    }

    @Test fun receivedClipboardFollowsSensitivePreference() {
        val f = Fixture()
        for (enabled in listOf(true, false)) {
            f.prefs.hideClipboardContent = enabled
            f.sync.getClipboardNow(f.http)
            assertEquals(f.remote, f.local)
            assertEquals(enabled, f.sensitive)
            assertFalse(f.sync.handleFocusChange(true))
        }
    }

    @Test fun sensitiveSelectionExposesNativeHintWithoutChangingText() {
        val map = SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap
        for (enabled in listOf(true, false)) {
            val selection = clipboardSelection("synthetic text", enabled)
            assertEquals("synthetic text", selection.getTransferData(DataFlavor.stringFlavor))
            val hints = selection.transferDataFlavors.filter {
                "x-kde-passwordManagerHint" in map.getNativesForFlavor(it)
            }
            assertEquals(if (enabled) 1 else 0, hints.size)
            if (enabled) {
                val bytes = (selection.getTransferData(hints.single()) as InputStream).use { it.readBytes() }
                assertEquals("secret", bytes.toString(Charsets.US_ASCII))
            }
        }
    }

    @Test fun aPcWithoutAClipboardCommandIsReportedAsUnsupported() {
        val f = Fixture(accepts = false)
        f.local = "text"
        assertTrue(f.sync.sendClipboard(true))
        assertEquals("#${R.string.clipboard_sync_unsupported}" to ToastKind.WARNING, f.toast())
    }

    @Test fun withoutSmartSyncOrAConnectionFocusDoesNothing() {
        for (f in listOf(Fixture(smartSync = false), Fixture(connected = false))) {
            f.local = "text"
            assertFalse(f.sync.handleFocusChange(true))
            assertFalse(f.sync.handleFocusChange(false))
            assertNull(f.toasts.poll(200, TimeUnit.MILLISECONDS))
            assertEquals("text", f.local)
        }
    }
}
