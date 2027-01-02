package com.limelight.shell.ps

import android.content.Context
import android.util.AndroidRuntimeException
import android.webkit.CookieManager
import android.webkit.WebView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWebView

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

    /** As Android does on a device without a WebView, or with a disabled one. */
    @Implements(WebView::class)
    class NoWebView : ShadowWebView() {
        @Suppress("unused", "TestFunctionName")
        @Implementation fun __constructor__(context: Context): Unit = throw AndroidRuntimeException("No WebView installed")
    }

    @Test @Config(shadows = [NoWebView::class]) fun aDeviceWithoutAWebViewSaysSo() {
        val page = Robolectric.buildActivity(PsSignInActivity::class.java).create().get()
        assertTrue(page.isFinishing)
        val answer = PsSignInActivity.Contract.parseResult(shadowOf(page).resultCode, shadowOf(page).resultIntent)
        assertTrue("$answer", answer is PsSignInActivity.Outcome.Failed && answer.message.isNotEmpty())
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
