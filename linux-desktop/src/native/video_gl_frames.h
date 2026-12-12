// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstdint>

struct AVFrame;

/**
 * VA-API frames for the DELOS window without a CPU copy: the GPU's video engine converts each decoded surface into one of
 * [kSlots] RGBX surfaces (VA video processing, the picture's own matrix and range), and the window's GL context reads those as
 * textures (the surfaces exported as dma-buf with Lee's export, imported with GL_EXT_memory_object_fd), which Skia draws like any
 * image, under the stream's overlays and inside their blur.
 */
namespace DelosGlFrames {
constexpr int kSlots = 4;

/** Allows the GPU path for the next sessions ([enable] at a session's start): on unless DELOS_VIDEO_GPU_FRAMES=0. */
void setAllowed(bool allowed);
/** A session starts: the GPU path is on when allowed. */
void enable();
/** The GPU path turns off for the rest of the session (the frames go through the CPU instead); [reason] goes to the log. */
void disable(const char* reason);
bool enabled();

/**
 * Decoder thread: converts the VA-API [frame] into the next slot. Returns the slot and its ring's [generation], or -1 when the
 * frame is not a VA-API frame or the conversion failed (which turns the GPU path off). [streamColorSpace] is Moonlight's COLORSPACE_*
 * the stream asked for.
 */
int convert(const AVFrame* frame, int streamColorSpace, uint64_t& generation, int preferredSlot = -1);

/** A new ring's generation, unique among every producer of slots (the VA-API ring, PyroWave's, pyrowave_video.h). */
uint64_t newGeneration();

/**
 * The known picture of the import check: 8x8 blocks of limited-range grey levels that change from block to block along both axes, so a
 * wrong tiling reads wrong values. Every producer writes it through its own conversion into its probe slot.
 */
uint8_t probeLuma(int x, int y);

/** Frees the slots (the decoder closes). */
void reset();

/**
 * Drawing thread: waits until the video engine (or PyroWave's Vulkan device) has finished writing [slot] of the ring [generation]
 * (usually long done).
 */
void waitSlot(uint64_t generation, int slot);

/**
 * Drawing thread, with the window's GL context current: the GL texture of [slot] of the ring [generation], imported now. Before
 * the first import into a context, a known picture goes through the same path and is read back. Returns the texture name, 0 when
 * the ring has been replaced since (skip the frame), -1 when the import does not work here (turn the GPU path off).
 */
int importSlot(uint64_t generation, int slot);

/**
 * Whether the GL context current on this thread can take Vulkan images of the GPU [deviceUuid] as they are (GL_EXT_memory_object_fd
 * on the same GPU): null when it can, else why not.
 */
const char* sharesWith(const uint8_t (&deviceUuid)[16]);

/**
 * A GL texture (of the current context) over a Vulkan image's dedicated memory [fd] (OPAQUE_FD, [size] bytes, the image at [offset]) of
 * [width] × [height] in [internalFormat]: the memory itself, no copy. GL keeps a duplicate of [fd]; 0 when GL refuses it.
 */
unsigned importShared(int fd, uint64_t size, uint64_t offset, int width, int height, unsigned internalFormat);
}
