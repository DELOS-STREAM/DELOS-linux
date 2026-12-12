package com.limelight.shell.ps

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.ViewGroup
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.limelight.R
import com.limelight.ps.PsOAuth
import com.limelight.shell.Screen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Every PSN sign-in opens the same way: the internet play switch goes to pairing's sign-in screen, both launch the same sign-in
 * activity, and that activity fades in and out as DELOS screens do instead of the system's slide from the side.
 */
@RunWith(RobolectricTestRunner::class)
class PsSignInEntryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun theInternetPlaySwitchOpensPairingsSignInScreenAndComesBackToTheSwitch() {
        for (ps5 in listOf(true, false)) {
            val screen = internetSignInScreen(ps5)
            assertEquals(PsPairStep.InternetSignIn, screen.step)
            assertEquals(Screen.PsSettings(ps5, PsSettingsTab.NETWORK.name, "ps_internet_play"), screen.back)
        }
    }

    @Test fun pairingAndInternetPlayLaunchTheSameSignInWithTheSameOptions() {
        val pairing = PsSignInActivity.Contract.createIntent(context, false)
        val internet = PsSignInActivity.Contract.createIntent(context, true)
        assertEquals(ComponentName(context, PsSignInActivity::class.java), pairing.component)
        assertEquals(pairing.component, internet.component)
        assertEquals(pairing.flags, internet.flags)
        assertEquals(pairing.action, internet.action)
        // Only what the sign-in keeps differs: the PSN tokens for internet play
        assertFalse(pairing.getBooleanExtra(PsSignInActivity.EXTRA_INTERNET, true))
        assertTrue(internet.getBooleanExtra(PsSignInActivity.EXTRA_INTERNET, false))
        assertEquals(pairing.extras!!.keySet(), internet.extras!!.keySet())
    }

    @Test fun theSignInFadesInAndOutInsteadOfTheSystemSlide() {
        val themeId = context.packageManager.getActivityInfo(ComponentName(context, PsSignInActivity::class.java), 0).themeResource
        assertEquals(R.style.Theme_Delos_PsSignIn, themeId)
        val theme = context.resources.newTheme().apply { applyStyle(themeId, true) }
        val animations = theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowAnimationStyle)).run { getResourceId(0, 0).also { recycle() } }
        fun animation(attr: Int) = context.obtainStyledAttributes(animations, intArrayOf(attr)).run { getResourceId(0, 0).also { recycle() } }
        assertEquals(R.anim.delos_fade_in, animation(android.R.attr.activityOpenEnterAnimation))
        assertEquals(R.anim.delos_hold, animation(android.R.attr.activityOpenExitAnimation))
        assertEquals(R.anim.delos_hold, animation(android.R.attr.activityCloseEnterAnimation))
        assertEquals(R.anim.delos_fade_out, animation(android.R.attr.activityCloseExitAnimation))
    }

    private fun signIn(internet: Boolean) =
        Robolectric.buildActivity(PsSignInActivity::class.java, PsSignInActivity.Contract.createIntent(context, internet)).setup()

    private fun PsSignInActivity.page() = (findViewById<ViewGroup>(android.R.id.content)).getChildAt(0) as WebView

    @Test fun pairingSendsNoDuidAndInternetPlaySendsAFreshOne() {
        val pairing = shadowOf(signIn(false).get().page()).lastLoadedUrl
        assertEquals(PsOAuth.authorizeUrl(), pairing)
        val internet = shadowOf(signIn(true).get().page()).lastLoadedUrl
        assertTrue(internet.startsWith(PsOAuth.authorizeUrl() + "&duid="))
        assertFalse(internet == shadowOf(signIn(true).get().page()).lastLoadedUrl)
    }

    @Test fun onlySonysRedirectIsCaughtAndBackGoesBackInThePageFirst() {
        val activity = signIn(false).get()
        val page = activity.page()
        val client = shadowOf(page).webViewClient
        assertFalse(client.shouldOverrideUrlLoading(page, request("https://my.account.sony.com/sonyacct/signin/")))
        shadowOf(page).setCanGoBack(true)
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertEquals(1, shadowOf(page).goBackInvocations)
        assertFalse(activity.isFinishing)
        shadowOf(page).setCanGoBack(false)
        @Suppress("DEPRECATION") activity.onBackPressed()
        assertTrue(activity.isFinishing)
        assertNull(PsSignInActivity.Contract.parseResult(shadowOf(activity).resultCode, shadowOf(activity).resultIntent))
    }

    @Test fun theResultIsTheAccountWhetherInternetPlayWasKeptOrTheFailure() {
        fun account(kept: Boolean?) = Intent().putExtra(PsSignInActivity.EXTRA_ACCOUNT, "AQIDBAUGBwg=")
            .also { if (kept != null) it.putExtra(PsSignInActivity.EXTRA_INTERNET_KEPT, kept) }
        assertEquals(PsSignInActivity.Outcome.Account("AQIDBAUGBwg=", true), PsSignInActivity.Contract.parseResult(Activity.RESULT_OK, account(true)))
        assertEquals(PsSignInActivity.Outcome.Account("AQIDBAUGBwg=", false), PsSignInActivity.Contract.parseResult(Activity.RESULT_OK, account(null)))
        assertEquals(PsSignInActivity.Outcome.Failed("PSN token: HTTP 400"), PsSignInActivity.Contract.parseResult(Activity.RESULT_OK,
            Intent().putExtra(PsSignInActivity.EXTRA_ERROR, "PSN token: HTTP 400")))
        assertEquals(PsSignInActivity.Outcome.Failed(""), PsSignInActivity.Contract.parseResult(Activity.RESULT_OK, Intent()))
        assertNull(PsSignInActivity.Contract.parseResult(Activity.RESULT_CANCELED, account(true)))
        assertNull(PsSignInActivity.Contract.parseResult(Activity.RESULT_OK, null))
    }

    private fun request(url: String) = object : android.webkit.WebResourceRequest {
        override fun getUrl() = android.net.Uri.parse(url)
        override fun isForMainFrame() = true
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }
}
