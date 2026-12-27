// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.desktop.LinuxSystemTheme
import com.limelight.desktop.SettingsPortal
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference

/** The settings portal over a private connection to the session bus at [address], closed with [close]. Its signals arrive in [signals] only. */
internal class GioSettingsPortal(private val address: String, private val gio: Gio = Gio.system) : SettingsPortal {
    private val cancellable = gio.g_cancellable_new()
    private val context = gio.g_main_context_new()
    private var connection: Pointer? = null
    private val received = ArrayList<SettingsPortal.Signal>()
    @Volatile private var cancelled = false

    /** Held here: GIO calls it as long as the connection lives. */
    private val receive = GBusSignal { _, _, _, _, signal, parameters, _ -> received += SettingsPortal.Signal(signal, text(parameters)) }

    init {
        // Signals are delivered in the context that is the thread's default when they are subscribed
        gio.g_main_context_push_thread_default(context)
    }

    override fun connect(): String? {
        val error = PointerByReference()
        // G_DBUS_CONNECTION_FLAGS_AUTHENTICATION_CLIENT | MESSAGE_BUS_CONNECTION
        val opened = gio.g_dbus_connection_new_for_address_sync(address, 9, null, cancellable, error) ?: return take(error)
        connection = opened
        gio.g_dbus_connection_set_exit_on_close(opened, 0)
        gio.g_dbus_connection_signal_subscribe(opened, LinuxSystemTheme.PORTAL, INTERFACE, LinuxSystemTheme.SETTING_CHANGED, PATH,
            LinuxSystemTheme.NAMESPACE, 0, receive, null, null)
        gio.g_dbus_connection_signal_subscribe(opened, BUS, BUS, LinuxSystemTheme.NAME_OWNER_CHANGED, "/org/freedesktop/DBus",
            LinuxSystemTheme.PORTAL, 0, receive, null, null)
        return null
    }

    override fun read(): SettingsPortal.Reply {
        val error = PointerByReference()
        val arguments = gio.g_variant_take_ref(
            gio.g_variant_parse(null, "('${LinuxSystemTheme.NAMESPACE}', '${LinuxSystemTheme.KEY}')", null, null, error) ?: error(take(error)))
        try {
            // Read, not its successor ReadOne, which portals before 1.17.1 (Debian 12, Ubuntu 22.04) do not have
            val reply = gio.g_dbus_connection_call_sync(connection!!, LinuxSystemTheme.PORTAL, PATH, INTERFACE, "Read", arguments, null, 0,
                CALL_TIMEOUT_MS, cancellable, error) ?: return SettingsPortal.Reply(null, take(error))
            return try { SettingsPortal.Reply(text(reply), null) } finally { gio.g_variant_unref(reply) }
        } finally {
            gio.g_variant_unref(arguments)
        }
    }

    override fun signals(): List<SettingsPortal.Signal> {
        while (received.isEmpty() && !cancelled) gio.g_main_context_iteration(context, 1)
        while (gio.g_main_context_iteration(context, 0) != 0) { }
        return received.toList().also { received.clear() }
    }

    override fun cancel() {
        cancelled = true
        gio.g_cancellable_cancel(cancellable)
        gio.g_main_context_wakeup(context)
    }

    /** On the thread that made it. */
    override fun close() {
        connection?.let {
            val error = PointerByReference()
            if (gio.g_dbus_connection_close_sync(it, null, error) == 0) take(error)
            gio.g_object_unref(it)
        }
        gio.g_main_context_pop_thread_default(context)
        gio.g_main_context_unref(context)
        gio.g_object_unref(cancellable)
    }

    private fun text(variant: Pointer): String {
        val printed = gio.g_variant_print(variant, 0)
        return try { printed.getString(0, "UTF-8") } finally { gio.g_free(printed) }
    }

    /** The error's text; frees it. */
    private fun take(error: PointerByReference): String {
        val pointer = error.value ?: return "unknown GIO error"
        return try { GError(pointer).message?.getString(0, "UTF-8") ?: "unknown GIO error" } finally { gio.g_error_free(pointer) }
    }

    private companion object {
        const val PATH = "/org/freedesktop/portal/desktop"
        const val INTERFACE = "org.freedesktop.portal.Settings"
        const val BUS = "org.freedesktop.DBus"
        const val CALL_TIMEOUT_MS = 5_000
    }
}
