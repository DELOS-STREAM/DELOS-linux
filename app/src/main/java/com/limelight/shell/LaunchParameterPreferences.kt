package com.limelight.shell

import com.limelight.shell.platform.SharedPreferences

/**
 * Configuration readers also perform migrations/normalization. A launch label must never persist
 * those writes, either into the profile or through GameEditor's deliberately strict key boundary.
 * An empty override map reads the profile directly rather than the per-game view.
 */
internal fun launchParameterPreferences(
    profile: SharedPreferences,
    game: SharedPreferences,
    overrides: Map<String, *>,
): SharedPreferences {
    val source = if (overrides.isEmpty()) profile else game
    return object : SharedPreferences by source {
        override fun edit(): com.limelight.shell.platform.SharedPreferencesEditor = NoopLaunchEditor
    }
}

private object NoopLaunchEditor : com.limelight.shell.platform.SharedPreferencesEditor {
    override fun putString(key: String?, value: String?): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun putStringSet(key: String?, values: MutableSet<String>?): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun putInt(key: String?, value: Int): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun putLong(key: String?, value: Long): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun putFloat(key: String?, value: Float): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun putBoolean(key: String?, value: Boolean): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun remove(key: String?): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun clear(): com.limelight.shell.platform.SharedPreferencesEditor = this
    override fun commit(): Boolean = true
    override fun apply() = Unit
}
