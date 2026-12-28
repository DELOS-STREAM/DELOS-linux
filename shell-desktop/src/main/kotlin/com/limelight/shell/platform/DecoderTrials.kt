package com.limelight.shell.platform

import com.limelight.shell.settings.VideoDecoder
import com.limelight.shell.settings.VideoMode

/**
 * The desktop has no list of decoders with limits to try (Android: DecoderTrials.android.kt): FFmpeg decodes in software what the
 * graphics chip does not. Settings hides no mode for the decoder and a stream starts as asked.
 */
internal fun platformVideoDecoders(context: Context): List<VideoDecoder> = emptyList()

internal fun platformDecoderBuild(): String = ""

internal fun platformShowsHdr(context: Context): Boolean = false

internal fun platformDecoderTrial(mode: VideoMode): Boolean = false
