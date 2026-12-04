package com.limelight.shell.settings

import com.limelight.DelosStreamActivity
import com.limelight.nvstream.StreamConfiguration
import com.limelight.shell.StreamSession
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.StreamActivity
import com.limelight.shell.platform.Intent
import com.limelight.utils.ExternalDisplayControlActivity

/*
 * The launch snapshot of a game's settings for DELOS for Linux: Android's Bundle is a HashMap here, carried in the stream
 * request (Intent) under GameSettingsStore.EXTRA for DELOS for Linux's stream.
 */

/** Capture the effective values for this launch, including inherited values. Never activate a profile. */
fun GameSettingsStore.snapshot(): HashMap<String, Any> = HashMap<String, Any>().apply {
    launchValues().forEach { (key, value) ->
        when (value) {
            is String, is Boolean, is Int, is Float -> put(key, value)
        }
    }
}

/** External-display launches wrap the actual stream request; attach the snapshot to that inner intent. */
fun GameSettingsStore.Companion.attach(intent: Intent, snapshot: HashMap<String, Any>) {
    val nested = intent.getIntentExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT)
    if (nested != null) {
        attach(nested, snapshot)
        intent.putExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT, nested)
    } else intent.putExtra(GameSettingsStore.EXTRA, HashMap(snapshot))
}

/**
 * The launch snapshot [context] sees, as a lookup by key; null when it has none. Only a stream sees its launch snapshot: on DELOS for
 * Linux the host's [StreamSession], whose request carries it (Android: the stream Activity); the shell's context sees the profile.
 */
internal fun launchSnapshot(context: Context): ((String) -> Any?)? {
    @Suppress("UNCHECKED_CAST")
    val snapshot = (context as? StreamSession)?.intent?.getSerializableExtra(GameSettingsStore.EXTRA) as? Map<String, Any> ?: return null
    return { key -> snapshot[key] }
}

/**
 * The store of the game this stream was launched for, from the identity its request carries (as Android's stream Activity). Null
 * when the request has no launch snapshot or no PC and app id.
 */
fun GameSettingsStore.Companion.forLaunch(game: StreamActivity): GameSettingsStore? {
    val intent = game.intent
    val pc = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)?.takeIf { it.isNotEmpty() } ?: return null
    val appId = intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID)
    if (appId == StreamConfiguration.INVALID_APP_ID || !intent.hasExtra(GameSettingsStore.EXTRA)) return null
    return GameSettingsStore(ProfileStore.currentSettings(game), pc, appId)
}
