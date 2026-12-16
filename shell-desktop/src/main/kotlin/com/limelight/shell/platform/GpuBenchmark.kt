package com.limelight.shell.platform

import com.limelight.binding.video.GpuFit
import com.limelight.shell.settings.GpuDisplay

/**
 * The desktop's GPU benchmark (Android: GpuBenchmark.android.kt): the host installs its passes' benchmark and its display at start;
 * without them Settings greys nothing out for the GPU.
 */
object DesktopGpuBenchmark {
    /** The benchmark of one or several sizes in one go with its warm-up and sustained check (Android `GpuBenchmark.runAll`). */
    @Volatile var runAll: ((List<GpuFit.Size>, GpuFit.Progress?) -> GpuFit.Result?)? = null
    @Volatile var display: (() -> GpuDisplay?)? = null
}

/** One size on its own (Android `GpuBenchmark.run`: the same run with a single size); null when it could not run or [progress] stopped it. */
internal fun platformGpuBenchmark(context: Context, size: GpuFit.Size, progress: GpuFit.Progress?): GpuFit.Cost? =
    DesktopGpuBenchmark.runAll?.invoke(listOf(size), progress)?.costs?.get(size.key())

internal fun platformDeviceBenchmark(context: Context, sizes: List<GpuFit.Size>, progress: GpuFit.Progress?): GpuFit.Result? =
    DesktopGpuBenchmark.runAll?.invoke(sizes, progress)

internal fun platformGpuDisplay(context: Context): GpuDisplay? = DesktopGpuBenchmark.display?.invoke()
