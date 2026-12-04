package com.limelight.shell.platform

/*
 * Platform names for the Android types the shell passes around. On Android they are aliases (nothing wrapped, Java
 * callers unchanged); DELOS for Linux has desktop classes with the same names and the members the shell uses
 * (shell-desktop/src/main/kotlin/com/limelight/shell/platform). Shell files import these instead of android.*.
 */
typealias Context = android.content.Context
typealias SharedPreferences = android.content.SharedPreferences
typealias PreferenceManager = androidx.preference.PreferenceManager

/** The Compose local of the current [Context]. */
val LocalContext get() = androidx.compose.ui.platform.LocalContext
typealias SharedPreferencesEditor = android.content.SharedPreferences.Editor
typealias OnSharedPreferenceChangeListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener
typealias Log = android.util.Log
typealias SystemClock = android.os.SystemClock
typealias Handler = android.os.Handler
typealias Looper = android.os.Looper
typealias Configuration = android.content.res.Configuration
typealias LocaleList = android.os.LocaleList

/** The Compose local of the current [Configuration] (also a recomposition key when the language or the screen changes). */
val LocalConfiguration get() = androidx.compose.ui.platform.LocalConfiguration
typealias Intent = android.content.Intent
typealias KeyEvent = android.view.KeyEvent
typealias Activity = android.app.Activity
typealias Process = android.os.Process

/** The Compose local of the current [Activity] (null outside one). */
val LocalActivity get() = androidx.activity.compose.LocalActivity
typealias ViewConfiguration = android.view.ViewConfiguration
