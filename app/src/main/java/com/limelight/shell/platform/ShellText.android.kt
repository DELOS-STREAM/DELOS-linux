package com.limelight.shell.platform

/**
 * The text of the current language for shell code: on Android the activity's own [android.content.res.Resources]
 * (an alias, so nothing is wrapped or allocated and Java callers keep passing `getResources()`). DELOS for Linux has a
 * class of the same name with the same methods (`getString`, `getQuantityString`, `getStringArray`), generated from
 * the same string resources (shell-desktop/, DELOS-STREAM/DELOS-linux#3).
 */
typealias ShellText = android.content.res.Resources
