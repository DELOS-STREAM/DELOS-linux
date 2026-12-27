// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.PointerByReference

/** A D-Bus signal as GIO delivers it, on the thread that iterates the main context it was subscribed in. */
internal fun interface GBusSignal : Callback {
    fun invoke(connection: Pointer, sender: String?, path: String, iface: String, signal: String, parameters: Pointer, data: Pointer?)
}

/** GLib's GError. It owns [message]: copy that before g_error_free. */
@Structure.FieldOrder("domain", "code", "message")
internal class GError(pointer: Pointer) : Structure(pointer) {
    @JvmField var domain: Int = 0
    @JvmField var code: Int = 0
    @JvmField var message: Pointer? = null
    init { read() }
}

/** The part of GIO (and GLib, which it links) that DELOS talks to the session bus with. */
internal interface Gio : Library {
    fun g_dbus_address_get_for_bus_sync(type: Int, cancellable: Pointer?, error: PointerByReference): Pointer?
    fun g_dbus_connection_new_for_address_sync(address: Pointer, flags: Int, observer: Pointer?, cancellable: Pointer?, error: PointerByReference): Pointer?
    fun g_dbus_connection_new_for_address_sync(address: String, flags: Int, observer: Pointer?, cancellable: Pointer?, error: PointerByReference): Pointer?
    fun g_dbus_connection_call_sync(connection: Pointer, name: String, path: String, iface: String, method: String,
                                    parameters: Pointer?, replyType: Pointer?, flags: Int, timeout: Int, cancellable: Pointer?, error: PointerByReference): Pointer?
    fun g_dbus_connection_set_exit_on_close(connection: Pointer, enabled: Int)
    fun g_dbus_connection_close_sync(connection: Pointer, cancellable: Pointer?, error: PointerByReference): Int
    fun g_dbus_connection_signal_subscribe(connection: Pointer, sender: String, iface: String, member: String,
                                           path: String?, arg0: String?, flags: Int, callback: GBusSignal, data: Pointer?, free: Pointer?): Int
    fun g_dbus_connection_signal_unsubscribe(connection: Pointer, subscription: Int)
    fun g_cancellable_new(): Pointer
    fun g_cancellable_cancel(cancellable: Pointer)
    fun g_error_free(error: Pointer)
    fun g_free(memory: Pointer)
    fun g_object_unref(obj: Pointer)
    fun g_variant_parse(type: Pointer?, text: String, limit: Pointer?, end: Pointer?, error: PointerByReference): Pointer?
    fun g_variant_print(value: Pointer, typeAnnotate: Int): Pointer
    fun g_variant_get_child_value(value: Pointer, index: Long): Pointer
    fun g_variant_get_uint32(value: Pointer): Int
    fun g_variant_get_string(value: Pointer, length: Pointer?): String
    fun g_variant_take_ref(value: Pointer): Pointer
    fun g_variant_type_new(signature: String): Pointer
    fun g_variant_type_free(type: Pointer)
    fun g_variant_unref(value: Pointer)
    fun g_main_context_new(): Pointer
    fun g_main_context_push_thread_default(context: Pointer)
    fun g_main_context_pop_thread_default(context: Pointer)
    fun g_main_context_iteration(context: Pointer, mayBlock: Int): Int
    fun g_main_context_wakeup(context: Pointer)
    fun g_main_context_unref(context: Pointer)

    companion object {
        /** Throws an UnsatisfiedLinkError where the system has no GIO. */
        val system: Gio by lazy { Native.load("libgio-2.0.so.0", Gio::class.java) }
    }
}
