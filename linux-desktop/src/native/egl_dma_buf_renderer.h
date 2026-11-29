// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <string>

struct AVFrame;

namespace DelosEglVideo {
// Capability probe creates and destroys a hidden SDL OpenGL ES window on the
// caller's platform thread and explicitly detaches it before destruction. It
// confirms EGL DMA-BUF NV12 import APIs only; a real VA-API frame must still
// pass the live import path.
std::string probe();
bool start(int width, int height, int frameRate);
// Thread-safe, reference-counted enqueue. The two-frame queue is latest-wins.
bool submit(const AVFrame* frame);
// EGL/GLES rendering runs on the dedicated presentation thread; stop() must be
// called on the SDL window owner thread and joins that worker before teardown.
void stop();
bool active();
}
