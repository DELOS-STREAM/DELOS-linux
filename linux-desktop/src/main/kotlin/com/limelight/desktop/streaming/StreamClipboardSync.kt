// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.R
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.utils.ToastKind
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

/**
 * Clipboard sync between this computer and the PC during a stream (Android: StreamClipboardSync.java): sends the local clipboard
 * when the stream's window gains focus and takes the PC's when it loses it (smart sync), plus the stream menu's manual Send and Get.
 * Network calls run on their own threads. Android marks the clips DELOS put on (or already sent from) the clipboard so they are not
 * sent again; the desktop clipboard carries no such mark, so the sync remembers that text instead ([marked]).
 */
internal class StreamClipboardSync(
    private val prefConfig: PreferenceConfiguration,
    private val host: Host,
    private val clipboard: TextClipboard = SystemClipboard,
) {
    /** What the sync needs from the stream. */
    interface Host {
        /** The PC's clipboard commands, or null when they are not available (the stream is not connected). */
        fun httpConn(): ClipboardHttp?

        fun isConnected(): Boolean

        fun getString(id: Int): String

        /** Shows a short toast; called from worker threads. */
        fun showToast(text: String, kind: ToastKind)
    }

    /** The PC's side (NvHTTP's getClipboard and sendClipboard). */
    interface ClipboardHttp {
        fun getClipboard(): String

        /** False when the PC has no clipboard command. */
        fun sendClipboard(content: String): Boolean
    }

    /** This computer's clipboard, plain text. */
    interface TextClipboard {
        fun text(): String?
        fun setText(text: String, sensitive: Boolean)
    }

    /** The text DELOS last put on the clipboard or sent from it; it is not sent again unless forced. */
    @Volatile private var marked: String? = null
    @Volatile private var clipboardSyncRunning = false

    fun handleFocusChange(hasFocus: Boolean): Boolean {
        if (host.isConnected() && prefConfig.smartClipboardSync) {
            return if (hasFocus) sendClipboard(false) else getClipboard(0)
        }
        return false
    }

    /** The clipboard's text to send: null when there is none, or when it is the one DELOS already handled and [force] is off. */
    internal fun getClipboardContent(force: Boolean): String? {
        val text = clipboard.text() ?: return null
        if (!force && text == marked) return null
        marked = text
        return text
    }

    fun sendClipboard(force: Boolean): Boolean {
        val httpConn = host.httpConn() ?: return false
        val clipboardText = getClipboardContent(force) ?: return false
        Thread({
            try {
                if (!httpConn.sendClipboard(clipboardText)) {
                    if (prefConfig.smartClipboardSyncToast) host.showToast(host.getString(R.string.clipboard_sync_unsupported), ToastKind.WARNING)
                } else if (prefConfig.smartClipboardSyncToast) {
                    host.showToast(host.getString(R.string.send_clipboard_success), ToastKind.SUCCESS)
                }
            } catch (e: Exception) {
                // Clipboard exceptions can contain the transferred text; never log them.
                if (prefConfig.smartClipboardSyncToast) host.showToast(host.getString(R.string.send_clipboard_failed), ToastKind.ERROR)
            }
        }, "DELOS clipboard send").apply { isDaemon = true }.start()
        return true
    }

    /** Takes the PC's clipboard after [delay] ms (none when not positive). */
    fun getClipboard(delay: Int): Boolean {
        val httpConn = host.httpConn() ?: return false
        Thread({ fetch(httpConn, delay) }, "DELOS clipboard get").apply { isDaemon = true }.start()
        return true
    }

    /** Takes the PC's clipboard on this thread (the stream's end, before its connection closes). */
    fun getClipboardNow(httpConn: ClipboardHttp) = fetch(httpConn, 0)

    private fun fetch(httpConn: ClipboardHttp, delay: Int) {
        if (clipboardSyncRunning) return
        clipboardSyncRunning = true
        try {
            if (delay > 0) Thread.sleep(delay.toLong())
            val clipboardContent = httpConn.getClipboard()
            marked = clipboardContent
            clipboard.setText(clipboardContent, prefConfig.hideClipboardContent)
            if (prefConfig.smartClipboardSyncToast) host.showToast(host.getString(R.string.get_clipboard_success), ToastKind.SUCCESS)
        } catch (e: Exception) {
            // Clipboard exceptions can contain the transferred text; never log them.
            if (prefConfig.smartClipboardSyncToast) host.showToast(host.getString(R.string.get_clipboard_failed), ToastKind.ERROR)
        } finally {
            clipboardSyncRunning = false
        }
    }

    /** AWT's system clipboard (X11's, through XWayland on a Wayland desktop). */
    object SystemClipboard : TextClipboard {
        override fun text(): String? = runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) clipboard.getData(DataFlavor.stringFlavor) as? String else null
        }.getOrNull()

        override fun setText(text: String, sensitive: Boolean) {
            val selection = clipboardSelection(text, sensitive)
            Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, selection)
        }
    }
}
