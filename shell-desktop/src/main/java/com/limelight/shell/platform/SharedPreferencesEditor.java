package com.limelight.shell.platform;

import java.util.Set;
import org.jetbrains.annotations.Nullable;

/** Android's SharedPreferences.Editor. */
public interface SharedPreferencesEditor {
    SharedPreferencesEditor putString(String key, @Nullable String value);
    SharedPreferencesEditor putStringSet(String key, @Nullable Set<String> values);
    SharedPreferencesEditor putInt(String key, int value);
    SharedPreferencesEditor putLong(String key, long value);
    SharedPreferencesEditor putFloat(String key, float value);
    SharedPreferencesEditor putBoolean(String key, boolean value);
    SharedPreferencesEditor remove(String key);
    SharedPreferencesEditor clear();
    boolean commit();
    void apply();
}
