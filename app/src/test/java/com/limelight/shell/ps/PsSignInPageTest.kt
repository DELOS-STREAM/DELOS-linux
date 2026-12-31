package com.limelight.shell.ps

import android.webkit.CookieManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/** Sony's sign-in page leaves no sign-in of its own on the device. */
@RunWith(RobolectricTestRunner::class)
class PsSignInPageTest {
    private val cookies = CookieManager.getInstance()
    private fun signedIn() = cookies.setCookie("https://my.account.sony.com", "npsso=secret")

    @Test fun theClosedPageKeepsNoCookies() {
        signedIn()
        val page = Robolectric.buildActivity(PsSignInActivity::class.java).create()
        assertFalse("an older sign-in", cookies.hasCookies())
        signedIn()
        page.destroy()
        assertFalse(cookies.hasCookies())
    }

    @Test fun aPageDestroyedLateLeavesTheNextOneAlone() {
        val first = Robolectric.buildActivity(PsSignInActivity::class.java).create()
        val second = Robolectric.buildActivity(PsSignInActivity::class.java).create()
        signedIn()
        first.destroy()
        assertTrue(cookies.hasCookies())
        second.destroy()
        assertFalse(cookies.hasCookies())
    }
}
