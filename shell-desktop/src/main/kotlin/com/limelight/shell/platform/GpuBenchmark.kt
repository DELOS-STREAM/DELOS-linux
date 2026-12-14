package com.limelight.shell.platform

import com.limelight.binding.video.GpuFit
import com.limelight.shell.settings.GpuDisplay

/**
 * The desktop's GPU benchmark (Android: GpuBenchmark.android.kt): the host installs its passes' benchmark and its display at start;
 * without them Settings greys nothing out for the GPU.
 */
object DesktopGpuBenchmark {
    @Volatile var run: ((GpuFit.Size) -> GpuFit.Cost?)? = null
    /** The device benchmark of several sizes in one go with its warm-up and heat check (Android `GpuBenchmark.runAll`). */
    @Volatile var runAll: ((List<GpuFit.Size>, GpuFit.Progress?) -> GpuFit.Result?)? = null
    @Volatile var display: (() -> GpuDisplay?)? = null
}

internal fun platformGpuBenchmark(context: Context, size: GpuFit.Size): GpuFit.Cost? = DesktopGpuBenchmark.run?.invoke(size)

internal fun platformDeviceBenchmark(context: Context, sizes: List<GpuFit.Size>, progress: GpuFit.Progress?): GpuFit.Result? =
    DesktopGpuBenchmark.runAll?.invoke(sizes, progress)

internal fun platformGpuDisplay(context: Context): GpuDisplay? = DesktopGpuBenchmark.display?.invoke()
