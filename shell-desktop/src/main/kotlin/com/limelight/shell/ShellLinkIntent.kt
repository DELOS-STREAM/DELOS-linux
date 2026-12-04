package com.limelight.shell

import com.limelight.DelosStreamActivity
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent

/**
 * The [ShellLink] a link given to DELOS for Linux asks for (Android: ShellLinkIntent.android.kt, the same parsing): an art:// pairing
 * link, or an art://launch link for a game. A launch link becomes the request [LaunchLink.CLASS_NAME] with Android's
 * ShortcutTrampoline extras, which the host starts once the user agreed in the shell's dialog. Anything else is null.
 */
internal fun parseShellLink(context: Context, intent: Intent?): ShellLink? {
    intent ?: return null
    val data = intent.data ?: return null
    if (intent.action != Intent.ACTION_VIEW || data.scheme != "art") return null
    if (data.port == -1 && data.host == "launch") {
        val launch = Intent().setClassName(context, LaunchLink.CLASS_NAME)
            .putExtra(LaunchLink.UUID_EXTRA, data.getQueryParameter("host_uuid"))
            .putExtra(LaunchLink.NAME_EXTRA, data.getQueryParameter("host_name"))
            .putExtra(DelosStreamActivity.EXTRA_APP_UUID, data.getQueryParameter("app_uuid"))
            .putExtra(DelosStreamActivity.EXTRA_APP_NAME, data.getQueryParameter("app_name"))
            .putExtra(DelosStreamActivity.EXTRA_APP_ID, data.getQueryParameter("app_id"))
        return ShellLink.Launch(launch, data.getQueryParameter("app_name"), data.getQueryParameter("host_name"))
    }
    val address = data.authority?.takeIf { it.isNotEmpty() } ?: return null
    val pin = data.getQueryParameter("pin")
    val passphrase = data.getQueryParameter("passphrase")
    return ShellLink.Pair(address, data.getQueryParameter("name"), if (pin != null && passphrase != null) Otp(pin, passphrase) else null)
}

/** The request an art://launch link starts after the user agreed: Android's ShortcutTrampoline, with its extra names. */
object LaunchLink {
    const val CLASS_NAME = "com.limelight.ShortcutTrampoline"
    const val UUID_EXTRA = "UUID"
    const val NAME_EXTRA = "Name"
}
