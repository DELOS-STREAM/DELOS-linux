package com.limelight.shell.platform

/*
 * The input events and devices the shell reads (which kind of input was used, which controller and remote): Android's own types.
 * DELOS for Linux has classes with the same names, members and constant values (shell-desktop platform/UiInput.kt).
 */
typealias MotionEvent = android.view.MotionEvent
typealias InputDevice = android.view.InputDevice

/** Android 10 first exposed whether a physical input device is external. */
internal fun controllerBuiltIn(device: InputDevice): Boolean? =
    builtInFromExternal(android.os.Build.VERSION.SDK_INT) { device.isExternal }

/** Whether a device is built in, or null where Android cannot say (before Android 10). */
internal fun builtInFromExternal(sdk: Int, external: () -> Boolean): Boolean? = if (sdk >= 29) !external() else null

/** Whether the maker or brand Android reports is AYN (every AYN handheld: Odin, Thor and later models). */
internal fun isAynMaker(manufacturer: String?, brand: String?): Boolean =
    manufacturer.equals("AYN", ignoreCase = true) || brand.equals("AYN", ignoreCase = true) // l10n-ignore: hardware maker

private val aynDevice = isAynMaker(android.os.Build.MANUFACTURER, android.os.Build.BRAND)

internal fun aynHandheld(): Boolean = aynDevice
