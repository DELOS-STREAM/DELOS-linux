// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy

/** Real GError/GVariant allocation and JNA layout, with deterministic desktop replies. */
class LinuxIdleInhibitionTest {
    private interface Errors : Library {
        fun g_error_new_literal(domain: Int, code: Int, message: String): Pointer
    }

    private class Desktop {
        val real = Native.load("libgio-2.0.so.0", LinuxIdleInhibition.Gio::class.java)
        private val errors = Native.load("libglib-2.0.so.0", Errors::class.java)
        val warnings = mutableListOf<String>()
        val calls = mutableListOf<String>()
        val allocated = mutableSetOf<Pointer>()
        var freed = 0
        var addressesFreed = 0
        var connectionsFreed = 0
        var failAt: String? = null
        var screenSaverFailures = 0
        var portalResponse: Int? = 0
        private var receive: LinuxIdleInhibition.Response? = null
        private val connection = Pointer(123)
        private val request = "/org/freedesktop/portal/desktop/request/test"
        private var responseSent = false

        val gio = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(LinuxIdleInhibition.Gio::class.java)) { _, method, raw ->
            val args = raw ?: emptyArray()
            if (method.name == failAt || (method.name == "g_dbus_connection_call_sync" &&
                    args[3] == "org.freedesktop.ScreenSaver" && args[4] == "Inhibit" && screenSaverFailures-- > 0)) {
                (args.last() as PointerByReference).value = errors.g_error_new_literal(1, 42,
                    "GDBus.Error:org.freedesktop.DBus.Error.AccessDenied: desktop denied – test").also { allocated.add(it) }
                if (method.returnType == Int::class.javaPrimitiveType) 0 else null
            } else when (method.name) {
                "g_dbus_address_get_for_bus_sync" -> {
                    // Real GLib allocation, released through production address cleanup.
                    Native.load("libglib-2.0.so.0", Strings::class.java).g_strdup("test:address")
                }
                "g_dbus_connection_new_for_address_sync" -> connection
                "g_dbus_connection_set_exit_on_close" -> null
                "g_dbus_connection_close_sync" -> { calls.add("disconnect"); 1 }
                "g_object_unref" -> { assertEquals(connection, args[0]); connectionsFreed++; null }
                "g_free" -> { addressesFreed++; method.invoke(real, *args) }
                "g_error_free" -> {
                    assertTrue("GError must be released exactly once", allocated.remove(args[0]))
                    freed++
                    method.invoke(real, *args)
                }
                "g_dbus_connection_call_sync" -> {
                    val name = args[1] as String
                    val action = args[4] as String
                    calls.add("$name.$action")
                    when (action) {
                        "Inhibit" -> if (name == "org.freedesktop.ScreenSaver") variant("(uint32 7,)") else variant("(objectpath '$request',)")
                        else -> variant("()")
                    }
                }
                "g_dbus_connection_signal_subscribe" -> { receive = args[7] as LinuxIdleInhibition.Response; 1 }
                "g_dbus_connection_signal_unsubscribe" -> { calls.add("unsubscribe"); null }
                "g_main_context_iteration" -> {
                    if (!responseSent && portalResponse != null) {
                        responseSent = true
                        val value = variant("(uint32 $portalResponse,)")
                        try { receive!!.invoke(connection, null, request, "org.freedesktop.portal.Request", "Response", value, null) }
                        finally { real.g_variant_unref(value) }
                    }
                    0
                }
                else -> method.invoke(real, *args)
            }
        } as LinuxIdleInhibition.Gio

        fun backend() = LinuxIdleInhibition.Backend(gio, warnings::add)
        fun variant(text: String): Pointer = real.g_variant_take_ref(real.g_variant_parse(null, text, null, null, PointerByReference())!!)
        fun unavailable() {
            try { backend().acquire(); fail("Expected unavailable backend") } catch (_: IllegalStateException) { }
            assertTrue(allocated.isEmpty())
        }
    }

    private interface Strings : Library { fun g_strdup(value: String): Pointer }

    @Test fun sessionAddressErrorIsLoggedAndFreed() {
        val desktop = Desktop().apply { failAt = "g_dbus_address_get_for_bus_sync" }
        desktop.unavailable()
        assertEquals(1, desktop.freed)
        assertTrue(desktop.warnings.single().contains("Resolve session bus failed: GDBus.Error"))
        assertTrue(desktop.warnings.single().contains("desktop denied – test (domain=1, code=42)"))
    }

    @Test fun connectionErrorAlsoReleasesAddress() {
        val desktop = Desktop().apply { failAt = "g_dbus_connection_new_for_address_sync" }
        desktop.unavailable()
        assertEquals(1, desktop.freed)
        assertEquals(1, desktop.addressesFreed)
        assertTrue(desktop.warnings.single().contains("Open session bus failed"))
    }

    @Test fun firstScreenSaverPathFailureKeepsSecondPathFallback() {
        val desktop = Desktop().apply { screenSaverFailures = 1 }
        desktop.backend().acquire().close()
        assertEquals(1, desktop.freed)
        assertEquals(1, desktop.connectionsFreed)
        assertTrue(desktop.calls.contains("org.freedesktop.ScreenSaver.UnInhibit"))
        assertFalse(desktop.calls.any { it.startsWith("org.freedesktop.portal.Desktop") })
    }

    @Test fun screenSaverErrorsKeepPortalFallbackAndRelease() {
        val desktop = Desktop().apply { screenSaverFailures = 2 }
        desktop.backend().acquire().close()
        assertEquals(2, desktop.freed)
        assertTrue(desktop.warnings.all { "AccessDenied" in it && "ScreenSaver" in it })
        assertTrue(desktop.calls.contains("org.freedesktop.portal.Desktop.Inhibit"))
        assertTrue(desktop.calls.contains("org.freedesktop.portal.Desktop.Close"))
        assertEquals(1, desktop.connectionsFreed)
    }

    @Test fun allDbusErrorsAreLoggedAndConnectionIsReleased() {
        val desktop = Desktop().apply { failAt = "g_dbus_connection_call_sync" }
        desktop.unavailable()
        assertEquals(3, desktop.freed)
        assertEquals(3, desktop.warnings.size)
        assertTrue(desktop.warnings.last().contains("org.freedesktop.portal.Inhibit.Inhibit failed"))
        assertEquals(1, desktop.connectionsFreed)
        assertTrue(desktop.calls.contains("unsubscribe"))
    }

    @Test fun portalRefusalLogsResponseAndClosesRequest() {
        val desktop = Desktop().apply { screenSaverFailures = 2; portalResponse = 2 }
        desktop.unavailable()
        assertTrue(desktop.warnings.last().contains("refused Inhibit (response=2)"))
        assertTrue(desktop.calls.contains("org.freedesktop.portal.Desktop.Close"))
        assertEquals(1, desktop.connectionsFreed)
    }

    @Test fun portalTimeoutLogsReasonAndClosesRequest() {
        val desktop = Desktop().apply { screenSaverFailures = 2; portalResponse = null }
        desktop.unavailable()
        assertTrue(desktop.warnings.last().contains("response timed out after 2000ms"))
        assertTrue(desktop.calls.contains("org.freedesktop.portal.Desktop.Close"))
    }

    @Test fun releaseAndDisconnectErrorsAreFreed() {
        val desktop = Desktop()
        val lease = desktop.backend().acquire()
        desktop.failAt = "g_dbus_connection_call_sync"
        lease.close()
        assertTrue(desktop.warnings.single().contains("UnInhibit failed"))
        val second = Desktop()
        val secondLease = second.backend().acquire()
        second.failAt = "g_dbus_connection_close_sync"
        secondLease.close()
        assertEquals(1, second.freed)
        assertEquals(1, second.connectionsFreed)
        assertTrue(second.warnings.single().contains("Close idle-inhibit session bus failed"))
        assertTrue(desktop.allocated.isEmpty() && second.allocated.isEmpty())
    }

    @Test fun errorIsFreedEvenIfLoggingThrows() {
        val desktop = Desktop().apply { failAt = "g_dbus_address_get_for_bus_sync" }
        try { LinuxIdleInhibition.Backend(desktop.gio) { error("logger failed") }.acquire(); fail() }
        catch (e: IllegalStateException) { assertEquals("logger failed", e.message) }
        assertEquals(1, desktop.freed)
        assertTrue(desktop.allocated.isEmpty())
    }
}
