// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <string>

struct AVFrame;

namespace DelosEglVideo {
// Capability probe creates and destroys a hidden SDL OpenGL ES window on the
// caller's platform thread. It confirms EGL DMA-BUF NV12 import APIs only; a
// real VA-API frame must still pass the live import path.
std::string probe();
bool start(int width, int height, int frameRate);
// Thread-safe, reference-counted enqueue. The two-frame queue is latest-wins.
bool submit(const AVFrame* frame);
// Window, EGL and GLES work must run on the SDL window owner thread.
bool renderNewest();
void stop();
bool active();
}
