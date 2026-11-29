// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/** EGL/DMA-BUF calls are owned by the same AWT UI thread that creates the SDL window/context. */
internal object NativeEglVideoPresentation {
    external fun nativeStart(width: Int, height: Int, fps: Int): Boolean
    external fun nativeRender(): Boolean
    external fun nativeStop()
}
