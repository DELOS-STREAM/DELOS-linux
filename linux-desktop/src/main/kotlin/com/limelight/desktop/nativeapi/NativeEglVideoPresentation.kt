// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/** SDL window lifecycle is UI-thread-owned; EGL/GLES frame presentation runs on a dedicated native thread. */
internal object NativeEglVideoPresentation {
    external fun nativeStart(width: Int, height: Int, fps: Int): Boolean
    external fun nativeStop()
}
