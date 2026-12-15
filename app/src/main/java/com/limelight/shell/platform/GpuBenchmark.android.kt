package com.limelight.shell.platform

import android.hardware.display.DisplayManager
import android.view.Display
import com.limelight.binding.video.GpuBenchmark
import com.limelight.binding.video.GpuFit
import com.limelight.shell.settings.GpuDisplay

/**
 * DELOS Pearl's and DELOS Tide's benchmark at [size] ([GpuBenchmark]); null when it could not run or [progress] stopped it. Blocks
 * for a few seconds.
 */
internal fun platformGpuBenchmark(context: Context, size: GpuFit.Size, progress: GpuFit.Progress?): GpuFit.Cost? =
    GpuBenchmark.run(context.applicationContext, size, progress)

/** The device benchmark of [sizes] in one go ([GpuBenchmark.runAll]); null when it could not run. Blocks for many seconds. */
internal fun platformDeviceBenchmark(context: Context, sizes: List<GpuFit.Size>, progress: GpuFit.Progress?): GpuFit.Result? =
    GpuBenchmark.runAll(context.applicationContext, sizes, progress)

/** The device's own display, where streams show: its landscape size and the highest refresh rate it offers at that size. */
internal fun platformGpuDisplay(context: Context): GpuDisplay? {
    val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY) ?: return null
    val mode = display.mode
    val hz = display.supportedModes.filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
        .maxOf { it.refreshRate }
    return GpuDisplay(maxOf(mode.physicalWidth, mode.physicalHeight), minOf(mode.physicalWidth, mode.physicalHeight), hz, display.isHdr)
}
