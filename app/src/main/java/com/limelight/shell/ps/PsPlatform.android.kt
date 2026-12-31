package com.limelight.shell.ps

import android.app.ActivityOptions
import android.content.ContextWrapper
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import com.limelight.DelosStreamActivity
import com.limelight.display.DualScreen
import com.limelight.ps.PsConnection
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Feedback

/** Whether the platform has PlayStation Remote Play: Android has the stream host and the sign-in (desktop: PsPlatform.kt). */
internal const val PLAYSTATION_SUPPORTED = true

/** What the sign-in step tells before Sony's page opens: inside DELOS ([PsSignInActivity]). */
internal val psSignInNote get() = com.limelight.R.string.ps_sign_in_note

/** Sony's sign-in; with [internet] (internet play on) it also keeps the PSN tokens for internet play. */
@Composable
internal fun rememberPsSignIn(internet: Boolean = false, result: (PsSignInOutcome?) -> Unit): () -> Unit {
    val launcher = rememberLauncherForActivityResult(PsSignInActivity.Contract) { outcome ->
        result(when (outcome) {
            is PsSignInActivity.Outcome.Account -> PsSignInOutcome.Account(outcome.id, outcome.internetKept)
            is PsSignInActivity.Outcome.Failed -> PsSignInOutcome.Failed(outcome.message)
            null -> null
        })
    }
    return { launcher.launch(internet) }
}

/**
 * Deletes what Sony's sign-in page keeps on this device (cookies and web storage). Its cookies are a sign-in to the PlayStation account of
 * their own, so they go before the page opens, when it closes, and at Sign out of PSN (older versions left them).
 */
internal fun forgetPsSignInPage() {
    // A device without a WebView has no page to forget, and says so with an exception
    runCatching {
        CookieManager.getInstance().apply { removeAllCookies(null); flush() }
        WebStorage.getInstance().deleteAllData()
    }
}

/** Whether a Kishi V3 Pro XL is plugged in: it plays a console's DualSense haptics as Sensa HD frames ([PsSettingsLogic.shows]). */
internal fun sensaPadConnected(context: Context): Boolean =
    com.limelight.binding.input.razer.RazerHapticsOutput.sensaConnected(context)

internal fun prefetchPsStream(context: Context, consoleId: String) {
    PsConnection.prefetch(context, consoleId)
}

internal fun launchPsStream(context: Context, consoleId: String, name: String, feedback: Feedback?, resumed: Boolean) {
    feedback?.play(Cue.STREAM_START)
    com.limelight.shell.ui.LaunchHandoff.startAlone(context)
    val intent = Intent(context, DelosStreamActivity::class.java)
        .putExtra(PsConnection.EXTRA_CONSOLE, consoleId)
        .putExtra(DelosStreamActivity.EXTRA_PC_NAME, name)
        .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "PlayStation") // l10n-ignore
        .putExtra(DelosStreamActivity.EXTRA_RESUMED, resumed)
    var base: Context? = context
    while (base is ContextWrapper && base !is Activity) base = base.baseContext
    val root = (base as? Activity)?.window?.decorView
    val options = root?.let {
        DualScreen.placeOnMain(it.context, ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height)).toBundle()
    }
    context.startActivity(intent, options)
}

@Composable
internal fun rememberPsMicrophone(enable: () -> Unit): () -> Unit {
    val context = com.limelight.shell.platform.LocalContext.current
    val permission = android.Manifest.permission.RECORD_AUDIO
    val launcher = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) enable() }
    return {
        if (context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED) enable()
        else launcher.launch(permission)
    }
}
