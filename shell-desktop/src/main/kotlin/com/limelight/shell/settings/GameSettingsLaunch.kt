package com.limelight.shell.settings

import com.limelight.shell.platform.Context

/**
 * The launch snapshot [context] sees, as a lookup by key; null when it has none. DELOS for Linux has no stream Activity whose
 * intent carries a snapshot, so the profile's values apply.
 */
@Suppress("UNUSED_PARAMETER")
internal fun launchSnapshot(context: Context): ((String) -> Any?)? = null
