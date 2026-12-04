package com.limelight.shell.screens

import com.limelight.shell.platform.Context
import java.io.File
import java.net.InetAddress

/** The computer's model from its firmware (/sys/class/dmi/id/product_name), else the operating system's name. */
internal fun deviceModel(): String =
    runCatching { File("/sys/class/dmi/id/product_name").readText().trim() }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: System.getProperty("os.name").orEmpty()

/** The computer's host name (what Linux calls the device), else its [deviceModel]. */
internal fun deviceName(@Suppress("UNUSED_PARAMETER") context: Context): String =
    runCatching { File("/etc/hostname").readText().trim() }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: runCatching { InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: deviceModel()

/** Whether the computer has a touchscreen: an input device that the kernel names a touchscreen (/proc/bus/input/devices). */
internal fun hasTouchscreen(@Suppress("UNUSED_PARAMETER") context: Context): Boolean =
    runCatching { File("/proc/bus/input/devices").readLines() }.getOrNull().orEmpty()
        .any { it.startsWith("N: Name=") && it.contains("touchscreen", ignoreCase = true) }
