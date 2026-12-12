package com.limelight.shell.ps

import android.annotation.SuppressLint
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import android.graphics.Color
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.limelight.ps.PsAccountId
import com.limelight.ps.PsOAuth
import com.limelight.ps.remote.PsnAuth
import com.limelight.ps.remote.PsnTokenStore
import kotlin.concurrent.thread

/**
 * Sony's PSN sign-in page on its own, full screen, with nothing of the shell over it (spec 3.1). The redirect with the code is
 * caught and never loaded; the code becomes the account id here and is returned as [EXTRA_ACCOUNT] (base64), or a message as
 * [EXTRA_ERROR]. Back goes back in the page, then cancels. Started through [Contract]. With internet play ([EXTRA_INTERNET], opt-in) the
 * same sign-in keeps the PSN tokens for it (ps/remote, PsnTokenStore), bound to a client duid made for it; without, it is the plain
 * sign-in of pairing (no duid, nothing kept but the account id). Pairing never fails for internet play: when PSN's answer cannot be
 * kept, the account id still comes back and [EXTRA_INTERNET_KEPT] says so.
 */
class PsSignInActivity : Activity() {
    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        CookieManager.getInstance().removeAllCookies(null)
        val internet = intent.getBooleanExtra(EXTRA_INTERNET, false)
        val duid = if (internet) PsnAuth.newDuid() else null
        val view = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val code = PsOAuth.codeFrom(request.url.toString()) ?: return false
                    thread {
                        val result = runCatching {
                            if (duid == null) return@runCatching PsAccountId.toBase64(PsOAuth.accountId(code)) to false
                            val (tokens, account) = PsnAuth.exchange(code, duid)
                            val store = PsnTokenStore.get(applicationContext)
                            if (tokens != null) store.tokens = tokens
                            PsAccountId.toBase64(account) to (tokens != null && store.tokens != null)
                        }
                        runOnUiThread {
                            result.onSuccess { (account, kept) ->
                                setResult(RESULT_OK, Intent().putExtra(EXTRA_ACCOUNT, account).putExtra(EXTRA_INTERNET_KEPT, kept))
                            }
                                .onFailure { setResult(RESULT_OK, Intent().putExtra(EXTRA_ERROR, it.message.orEmpty())) }
                            finish()
                        }
                    }
                    return true
                }
            }
            loadUrl(PsOAuth.authorizeUrl(duid))
        }
        web = view
        setContentView(view)
    }

    @Deprecated("Back in the page first") // l10n-ignore
    override fun onBackPressed() {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }

    /** The sign-in's outcome: the account id (base64), a failure message, or null when the user backed out. */
    sealed interface Outcome {
        /** The account id; [internetKept] when a sign-in for internet play was asked for and kept. */
        data class Account(val id: String, val internetKept: Boolean) : Outcome
        data class Failed(val message: String) : Outcome
    }

    /** Input: whether the sign-in is for internet play too (it keeps the PSN tokens). */
    object Contract : ActivityResultContract<Boolean, Outcome?>() {
        override fun createIntent(context: Context, input: Boolean) = Intent(context, PsSignInActivity::class.java).putExtra(EXTRA_INTERNET, input)
        override fun parseResult(resultCode: Int, intent: Intent?): Outcome? {
            if (resultCode != RESULT_OK || intent == null) return null
            intent.getStringExtra(EXTRA_ACCOUNT)?.let { return Outcome.Account(it, intent.getBooleanExtra(EXTRA_INTERNET_KEPT, false)) }
            return Outcome.Failed(intent.getStringExtra(EXTRA_ERROR).orEmpty())
        }
    }

    companion object {
        const val EXTRA_ACCOUNT = "account"
        const val EXTRA_ERROR = "error"
        const val EXTRA_INTERNET = "internet"
        const val EXTRA_INTERNET_KEPT = "internet_kept"
    }
}
