package com.limelight.shell.data

import com.limelight.shell.platform.Context
import java.io.File

/**
 * Deletes the preferences file [name] of the app (shared_prefs/<name>.json, see platform SharedPreferences); true when it is gone.
 * The callers clear the preferences first, so an instance still held in memory is empty, as on Android.
 */
internal fun deletePreferences(context: Context, name: String): Boolean {
    val file = File(context.dataDir, "shared_prefs/$name.json")
    return !file.exists() || file.delete()
}
