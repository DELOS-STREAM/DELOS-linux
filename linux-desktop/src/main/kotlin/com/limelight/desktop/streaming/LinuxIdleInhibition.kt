// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.GBusSignal
import com.limelight.desktop.nativeapi.GError
import com.limelight.desktop.nativeapi.Gio
import com.limelight.diag.DiagLog
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.util.concurrent.TimeUnit

/** Session idle only. A private bus connection makes the desktop drop the lease even on process exit. */
internal object LinuxIdleInhibition {
    private const val SCREEN_SAVER = "org.freedesktop.ScreenSaver"
    private const val PORTAL = "org.freedesktop.portal.Desktop"
    private const val PORTAL_PATH = "/org/freedesktop/portal/desktop"
    private const val REQUEST = "org.freedesktop.portal.Request"
    private const val CALL_TIMEOUT_MS = 2000

    fun acquire(): AutoCloseable = Backend(Gio.system).acquire()

    internal class Backend(
        private val gio: Gio,
        private val warn: (String) -> Unit = { DiagLog.w("Stream", it) },
    ) {
        fun acquire(): AutoCloseable {
            val address = checked("Resolve session bus") { gio.g_dbus_address_get_for_bus_sync(2, null, it) } ?: error("No session bus")
            val connection = try {
                // G_DBUS_CONNECTION_FLAGS_AUTHENTICATION_CLIENT | MESSAGE_BUS_CONNECTION.
                checked("Open session bus") { gio.g_dbus_connection_new_for_address_sync(address, 9, null, null, it) } ?: error("Cannot open session bus")
            } finally {
                gio.g_free(address)
            }
            try {
                gio.g_dbus_connection_set_exit_on_close(connection, 0)
                val lease = screenSaver(connection) ?: portal(connection) ?: error("Desktop declined or does not provide idle inhibition")
                DiagLog.i("Stream", "Stream idle inhibition acquired via ${lease.first}")
                return AutoCloseable {
                    try {
                        lease.second.close()
                    } finally {
                        disconnect(connection)
                    }
                    DiagLog.i("Stream", "Stream idle inhibition released")
                }
            } catch (failure: Throwable) {
                disconnect(connection)
                throw failure
            }
        }

        private fun screenSaver(connection: Pointer): Pair<String, AutoCloseable>? {
            for (path in listOf("/org/freedesktop/ScreenSaver", "/ScreenSaver")) {
                val reply = call(connection, SCREEN_SAVER, path, SCREEN_SAVER, "Inhibit", "(u)", "('DELOS', 'Active game stream')") ?: continue
                val cookie = reply.useVariant { uintChild(it) }
                return SCREEN_SAVER to AutoCloseable {
                    call(connection, SCREEN_SAVER, path, SCREEN_SAVER, "UnInhibit", "()", "(uint32 ${cookie.toUInt()},)")?.let(gio::g_variant_unref)
                }
            }
            return null
        }

        private fun portal(connection: Pointer): Pair<String, AutoCloseable>? {
            val context = gio.g_main_context_new()
            gio.g_main_context_push_thread_default(context)
            try {
                // Subscribe before Inhibit: the portal may respond before the method reply is delivered.
                val responses = mutableMapOf<String, Int>()
                val receive = GBusSignal { _, _, path, _, _, parameters, _ -> responses[path] = uintChild(parameters) }
                val subscription = gio.g_dbus_connection_signal_subscribe(connection, PORTAL, REQUEST, "Response", null, null, 0, receive, null, null)
                try {
                    // Portal flag 8 inhibits idle. The empty window identifier is supported for an unparented request.
                    val reply = call(connection, PORTAL, PORTAL_PATH, "org.freedesktop.portal.Inhibit", "Inhibit", "(o)",
                        "('', uint32 8, {'reason': <'Active game stream'>, 'handle_token': <'delos_stream'>})") ?: return null
                    val request = reply.useVariant { value ->
                        gio.g_variant_get_child_value(value, 0).useVariant { gio.g_variant_get_string(it, null) }
                    }
                    val closeRequest = AutoCloseable {
                        call(connection, PORTAL, request, REQUEST, "Close", "()")?.let(gio::g_variant_unref)
                    }
                    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(CALL_TIMEOUT_MS.toLong())
                    while (request !in responses && System.nanoTime() < deadline) {
                        if (gio.g_main_context_iteration(context, 0) == 0) Thread.sleep(10)
                    }
                    if (responses[request] == 0) return "XDG Desktop Portal" to closeRequest
                    warn("Stream idle inhibition: XDG Desktop Portal " +
                        (responses[request]?.let { "refused Inhibit (response=$it)" } ?: "Inhibit response timed out after ${CALL_TIMEOUT_MS}ms"))
                    closeRequest.close()
                    return null
                } finally {
                    gio.g_dbus_connection_signal_unsubscribe(connection, subscription)
                    java.lang.ref.Reference.reachabilityFence(receive)
                }
            } finally {
                gio.g_main_context_pop_thread_default(context)
                gio.g_main_context_unref(context)
            }
        }

        private fun call(connection: Pointer, name: String, path: String, iface: String, method: String,
                         replySignature: String, args: String? = null): Pointer? {
            val parameters = args?.let {
                gio.g_variant_take_ref(checked("Parse idle-inhibit request") { error -> gio.g_variant_parse(null, it, null, null, error) } ?: error("Invalid idle-inhibit request"))
            }
            val replyType = gio.g_variant_type_new(replySignature)
            return try {
                checked("$name $path $iface.$method") { error ->
                    gio.g_dbus_connection_call_sync(connection, name, path, iface, method, parameters, replyType, 0, CALL_TIMEOUT_MS, null, error)
                }
            } finally {
                gio.g_variant_type_free(replyType)
                parameters?.let(gio::g_variant_unref)
            }
        }

        private fun disconnect(connection: Pointer) {
            try {
                checked("Close idle-inhibit session bus") { gio.g_dbus_connection_close_sync(connection, null, it) }
            } finally {
                gio.g_object_unref(connection)
            }
        }

        private fun uintChild(variant: Pointer): Int =
            gio.g_variant_get_child_value(variant, 0).useVariant(gio::g_variant_get_uint32)

        private inline fun <T> Pointer.useVariant(block: (Pointer) -> T): T =
            try { block(this) } finally { gio.g_variant_unref(this) }

        /** GError owns message; copy it before freeing the whole error, including on logging failure. */
        private inline fun <T> checked(operation: String, block: (PointerByReference) -> T): T {
            val error = PointerByReference()
            try {
                return block(error)
            } finally {
                error.value?.let { pointer ->
                    try {
                        val detail = GError(pointer)
                        warn("Stream idle inhibition: $operation failed: ${detail.message?.getString(0, "UTF-8") ?: "Unknown GIO error"} " +
                            "(domain=${detail.domain}, code=${detail.code})")
                    } finally {
                        gio.g_error_free(pointer)
                    }
                }
            }
        }
    }
}
