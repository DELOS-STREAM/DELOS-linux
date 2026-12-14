package com.limelight.shell.platform

import android.app.ActivityManager
import android.os.Build
import com.limelight.binding.video.GlStrings
import com.limelight.shell.settings.DeviceDetails
import java.io.File

/**
 * The Android device's [DeviceDetails]: Build's maker and model, the Android version, the chip (Build.SOC_* from Android 12, else a
 * known Build.HARDWARE id) with the kernel's CPU count, GL_RENDERER and GL_VERSION of a tiny EGL context ([GlStrings]), the default
 * display ([platformGpuDisplay]) and the total memory (ActivityManager). Blocks for the EGL context the first time; call it off the
 * main thread.
 */
internal fun platformDeviceDetails(context: Context): DeviceDetails {
    val memory = context.getSystemService(ActivityManager::class.java)?.let { manager ->
        ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }.totalMem
    }
    val gb = memory?.let { DeviceDetails.memoryGb(it) }
    // No GL where the platform has none to give (a test VM): the graphics rows are left out
    val gl = runCatching { GlStrings.read() }.getOrNull()
    val chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) DeviceDetails.chipName(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
        else DeviceDetails.knownChip(Build.HARDWARE)
    return DeviceDetails(
        device = DeviceDetails.deviceName(Build.MANUFACTURER, Build.MODEL, gb),
        platform = "Android ${Build.VERSION.RELEASE}", // l10n-ignore: the system's name
        processor = chip,
        cores = DeviceDetails.coreCount(runCatching { File("/sys/devices/system/cpu/possible").readText() }.getOrNull())
            ?: Runtime.getRuntime().availableProcessors(),
        graphicsChip = DeviceDetails.graphicsChip(gl?.first),
        graphicsDriver = DeviceDetails.graphicsDriver(gl?.second),
        display = runCatching { platformGpuDisplay(context) }.getOrNull(),
        memoryGb = gb,
    )
}
