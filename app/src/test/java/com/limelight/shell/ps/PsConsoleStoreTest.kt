package com.limelight.shell.ps

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.ps.PsRegisteredConsole
import com.limelight.ps.PsTarget
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Base64

/** The paired consoles: one entry per console (by MAC), names, a new address, and everything back after a restart. */
@RunWith(RobolectricTestRunner::class)
class PsConsoleStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before fun clean() {
        context.getSharedPreferences("ps_consoles", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("ps_debug", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun console(mac: Int, nickname: String? = "PS5-113") =
        PsRegisteredConsole(PsTarget.PS5_1, "0a0b0c0d".toByteArray(), ByteArray(16) { it.toByte() }, ByteArray(6) { (mac + it).toByte() }, nickname, 2)

    @Test fun addingTheSameConsoleReplacesItAndEverythingSurvivesARestart() {
        val store = PsConsoleStore(context)
        assertTrue(store.consoles.value.isEmpty())
        store.add("Living room", "192.168.0.34", console(0xA0))
        store.add("Bedroom", "192.168.0.35", console(0x10))
        store.add("Living room PS5", "192.168.0.36", console(0xA0))
        assertEquals(listOf("Bedroom", "Living room PS5"), store.consoles.value.map { it.name })
        val again = PsConsoleStore(context).consoles.value
        assertEquals(store.consoles.value.map { it.id to it.address }, again.map { it.id to it.address })
        assertArrayEquals(console(0xA0).morning, again.last().console.morning)
        assertEquals("a0a1a2a3a4a5", again.last().id)
    }

    @Test fun renameMoveAndRemove() {
        val store = PsConsoleStore(context)
        store.add("Living room", "192.168.0.34", console(0xA0))
        val id = store.consoles.value.single().id
        store.rename(id, "  Den  ")
        assertEquals("Den", store.consoles.value.single().name)
        store.rename(id, "   ")
        assertEquals("a blank name goes back to the console's own", "PS5-113", store.consoles.value.single().name)
        store.moved(id, "10.0.0.5")
        assertEquals("10.0.0.5", PsConsoleStore(context).consoles.value.single().address)
        store.moved("unknown", "10.0.0.6")
        store.remove(id)
        assertTrue(PsConsoleStore(context).consoles.value.isEmpty())
    }

    @Test fun theAccountIdIsRememberedAndADebugBenchPairingIsPickedUp() {
        val store = PsConsoleStore(context)
        assertNull(store.accountId)
        store.accountId = "AAECAwQFBgc="
        assertEquals("AAECAwQFBgc=", PsConsoleStore(context).accountId)
        val enc = Base64.getEncoder()
        context.getSharedPreferences("ps_consoles", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("ps_debug", Context.MODE_PRIVATE).edit().putString("address", "192.168.0.9").putString("target", "PS5_1")
            .putString("regist", enc.encodeToString(byteArrayOf(1))).putString("morning", enc.encodeToString(ByteArray(16)))
            .putString("mac", enc.encodeToString(ByteArray(6))).putString("account", "bench").commit()
        val bench = PsConsoleStore(context)
        assertEquals("192.168.0.9", bench.consoles.value.single().address)
        assertEquals("PlayStation", bench.consoles.value.single().name)
        assertEquals("bench", bench.accountId)
        // A broken stored list reads as no consoles, never as a crash
        context.getSharedPreferences("ps_consoles", Context.MODE_PRIVATE).edit().putString("list", "{not json").commit()
        assertTrue(PsConsoleStore(context).consoles.value.isEmpty())
    }
}
