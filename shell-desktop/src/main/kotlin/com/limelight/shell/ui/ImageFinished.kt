package com.limelight.shell.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap

/**
 * [this] bitmap, finished: its pixels never change again (Android: ImageFinished.android.kt). Skia copies a bitmap that may still change
 * into a new image at every draw and uploads that to the GPU again; an immutable one is drawn from one texture.
 */
internal fun ImageBitmap.finished(): ImageBitmap = apply { asSkiaBitmap().setImmutable() }
