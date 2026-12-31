package com.limelight.shell

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.ShortcutTrampoline
import com.limelight.DelosStreamActivity
import com.limelight.utils.HostIds
import com.limelight.utils.LaunchAuth

/** The [ShellLink] an Android intent asks for: an art:// link or a PC shortcut, or null. */
internal fun parseShellLink(context: Context, intent: Intent?): ShellLink? {
    intent ?: return null
    val data = intent.data
    if (intent.action == Intent.ACTION_VIEW && data != null && data.scheme == "art") {
        if (data.port == -1 && data.host == "launch") {
            val launch = trampoline(context)
                .putExtra(ShortcutTrampoline.UUID_EXTRA, data.getQueryParameter("host_uuid"))
                .putExtra(ShortcutTrampoline.NAME_EXTRA, data.getQueryParameter("host_name"))
                .putExtra(DelosStreamActivity.EXTRA_APP_UUID, data.getQueryParameter("app_uuid"))
                .putExtra(DelosStreamActivity.EXTRA_APP_NAME, data.getQueryParameter("app_name"))
                .putExtra(DelosStreamActivity.EXTRA_APP_ID, data.getQueryParameter("app_id"))
            return ShellLink.Launch(LaunchAuth.sign(context, launch), data.getQueryParameter("app_name"), data.getQueryParameter("host_name"))
        }
        val address = data.authority?.takeIf { it.isNotEmpty() } ?: return null
        val pin = data.getQueryParameter("pin")
        val passphrase = data.getQueryParameter("passphrase")
        return ShellLink.Pair(address, data.getQueryParameter("name"), if (pin != null && passphrase != null) Otp(pin, passphrase) else null)
    }
    val uuid = intent.getStringExtra(ShortcutTrampoline.UUID_EXTRA)?.takeIf { HostIds.isValidUuid(it) } ?: return null
    if (LaunchAuth.isTrusted(context, intent)) return ShellLink.OpenPc(uuid)
    // The activity is exported and opening a PC can wake it: an intent Delos did not sign asks first
    val name = intent.getStringExtra(ShortcutTrampoline.NAME_EXTRA)
    val open = trampoline(context).putExtra(ShortcutTrampoline.UUID_EXTRA, uuid).putExtra(ShortcutTrampoline.NAME_EXTRA, name)
    return ShellLink.Launch(LaunchAuth.sign(context, open), null, name)
}

/**
 * Whether [intent] only opens DELOS (its icon, another app or a frontend starting it by name) and brings neither a link nor a stream's result.
 * Android compares such a start with the one the task began with, and starts another shell when an action or a category differs.
 */
internal fun bringsNothing(context: Context, intent: Intent): Boolean =
    (intent.action == null || intent.action == Intent.ACTION_MAIN) && intent.data == null && !StreamResult.isIn(intent) && parseShellLink(context, intent) == null

private fun trampoline(context: Context) = Intent(context, ShortcutTrampoline::class.java)
    .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
