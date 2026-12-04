package com.limelight.shell.data

import com.limelight.shell.platform.Context

/** Deletes the preferences file [name] of the app; true when it is gone. */
internal fun deletePreferences(context: Context, name: String): Boolean = context.deleteSharedPreferences(name)
