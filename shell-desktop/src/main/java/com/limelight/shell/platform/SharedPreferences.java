package com.limelight.shell.platform;

import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.Nullable;

/**
 * Android's SharedPreferences interface, as Java (like Android's), so shell code that implements or wraps it (for
 * example a per-game overlay) compiles unchanged on the desktop; {@code prefs.all} and {@code override fun getAll()}
 * both work. DELOS for Linux's files are {@link JsonSharedPreferences}.
 */
public interface SharedPreferences {
    Map<String, ?> getAll();
    @Nullable String getString(String key, @Nullable String defValue);
    @Nullable Set<String> getStringSet(String key, @Nullable Set<String> defValues);
    int getInt(String key, int defValue);
    long getLong(String key, long defValue);
    float getFloat(String key, float defValue);
    boolean getBoolean(String key, boolean defValue);
    boolean contains(String key);
    SharedPreferencesEditor edit();
    void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener);
    void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener);
}
