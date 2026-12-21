package com.limelight.shell.ui

import androidx.compose.ui.graphics.ImageBitmap

/**
 * [this] bitmap, finished: its pixels never change again (DELOS for Linux keeps one GPU texture of it instead of copying and
 * uploading it at every draw, ImageFinished.kt). Android's bitmaps keep their texture already: nothing to do.
 */
internal fun ImageBitmap.finished(): ImageBitmap = this
