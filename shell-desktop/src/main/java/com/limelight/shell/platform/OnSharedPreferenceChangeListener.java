package com.limelight.shell.platform;

import org.jetbrains.annotations.Nullable;

/** Android's SharedPreferences.OnSharedPreferenceChangeListener. */
public interface OnSharedPreferenceChangeListener {
    void onSharedPreferenceChanged(SharedPreferences sharedPreferences, @Nullable String key);
}
