// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

extern "C" {
#include <libavutil/hwcontext_drm.h>
#include <va/va.h>
}

/**
 * Exports a VA surface for another graphics API to read: vaExportSurfaceHandle as DRM PRIME with composed layers, after
 * vaSyncSurface. Lee's export from the EGL dma-buf renderer (egl_dma_buf_renderer.cpp, 6e0dc6de5), shared by that renderer and the
 * DELOS window's GL frames (video_gl_frames.cpp). On success [descriptor] owns the exported file descriptors.
 */
bool exportVaSurface(VADisplay display, VASurfaceID surface, AVDRMFrameDescriptor& descriptor);

/** Closes the file descriptors an export handed out. */
void closeVaExport(AVDRMFrameDescriptor& descriptor);
