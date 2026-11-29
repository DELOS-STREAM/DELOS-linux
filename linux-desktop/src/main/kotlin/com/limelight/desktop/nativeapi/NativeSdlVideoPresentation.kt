// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/** SDL video calls are driven by the desktop UI event thread; decode callbacks only enqueue owned bytes. */
internal object NativeSdlVideoPresentation {
    external fun nativeStart(width: Int, height: Int, fps: Int, rendererName: String): Boolean
    external fun nativeRender(): Boolean
    external fun nativeStop()
}
