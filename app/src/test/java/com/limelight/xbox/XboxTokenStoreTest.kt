package com.limelight.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.online.TokenSeal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The kept sign-in: sealed only, forgotten when its key is gone, and never plain text. */
@RunWith(RobolectricTestRunner::class)
class XboxTokenStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private class FakeSeal(var broken: Boolean = false) : TokenSeal {
        private fun turn(bytes: ByteArray): ByteArray { check(!broken); return bytes.map { (it.toInt() xor 0x5A).toByte() }.toByteArray() }
        override fun seal(plain: ByteArray) = turn(plain)
        override fun open(sealed: ByteArray) = turn(sealed)
    }

    @Test fun theRefreshTokenIsKeptSealedAndForgottenWithItsKey() {
        val seal = FakeSeal()
        fun store() = XboxTokenStore(context, XboxLog { }, { seal })
        store().refreshToken = Secrets.REFRESH
        assertEquals(Secrets.REFRESH, store().refreshToken)
        val prefs = context.getSharedPreferences("xbox", Context.MODE_PRIVATE)
        assertFalse(prefs.all.values.any { Secrets.REFRESH in it.toString() })
        seal.broken = true
        assertNull(store().refreshToken)
        seal.broken = false
        assertNull("an unreadable record is gone for good", store().refreshToken)
        // A device that cannot seal keeps nothing
        seal.broken = true
        store().refreshToken = Secrets.REFRESH
        assertFalse(prefs.contains("sealed"))
        assertEquals(store().installId, store().installId)
    }
}
