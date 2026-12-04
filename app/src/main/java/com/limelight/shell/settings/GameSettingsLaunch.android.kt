package com.limelight.shell.settings

import android.app.Activity
import android.content.ContextWrapper
import android.os.Bundle
import com.limelight.DelosStreamActivity
import com.limelight.nvstream.StreamConfiguration
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.StreamActivity
import com.limelight.utils.ExternalDisplayControlActivity

/*
 * The launch snapshot of a game's settings travels in the stream Activity's intent as a Bundle; DELOS for Linux has a twin
 * (shell-desktop/.../settings/GameSettingsLaunch.kt).
 */

/**
 * The store of the game this stream Activity was launched for, from the identity its launch intent
 * carries. Null when the intent has no launch snapshot or no PC and app id (an old or foreign intent).
 */
fun GameSettingsStore.Companion.forLaunch(game: StreamActivity): GameSettingsStore? {
    val intent = game.intent ?: return null
    val pc = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)?.takeIf { it.isNotEmpty() } ?: return null
    val appId = intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID)
    if (appId == StreamConfiguration.INVALID_APP_ID || !intent.hasExtra(GameSettingsStore.EXTRA)) return null
    return GameSettingsStore(ProfileStore.currentSettings(game), pc, appId)
}

/** Capture the effective values for this launch, including inherited values. Never activate a profile. */
fun GameSettingsStore.snapshot(): Bundle = Bundle().apply {
    launchValues().forEach { (key, value) ->
        when (value) {
            is String -> putString(key, value)
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is Float -> putFloat(key, value)
        }
    }
}

/** External-display launches wrap the actual DelosStreamActivity intent; attach the snapshot to that inner intent. */
fun GameSettingsStore.Companion.attach(intent: Intent, snapshot: Bundle) {
    @Suppress("DEPRECATION")
    val nested = intent.getParcelableExtra<Intent>(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT)
    if (nested != null) {
        attach(nested, snapshot)
        intent.putExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT, nested)
    } else intent.putExtra(GameSettingsStore.EXTRA, Bundle(snapshot))
}

/**
 * The launch snapshot [context] sees, as a lookup by key; null when it has none. Only the stream Activity sees its launch
 * snapshot, including through wrapped contexts, and so does the control screen of an external-display launch (its nested
 * stream intent carries the snapshot).
 */
internal fun launchSnapshot(context: Context): ((String) -> Any?)? {
    var current = context
    while (current is ContextWrapper && current !is Activity) {
        val next = current.baseContext
        if (next === current) break
        current = next
    }
    @Suppress("DEPRECATION")
    val intent = when (current) {
        is DelosStreamActivity -> current.intent
        is ExternalDisplayControlActivity -> current.intent?.getParcelableExtra<Intent>(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT)
        else -> null
    }
    val snapshot = intent?.getBundleExtra(GameSettingsStore.EXTRA) ?: return null
    @Suppress("DEPRECATION")
    return { key -> snapshot.get(key) }
}
