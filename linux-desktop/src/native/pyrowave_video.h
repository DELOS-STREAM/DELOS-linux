// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

#include "pyrowaveframing.h"

/**
 * PyroWave on DELOS for Linux (Android: binding/video/PyroWaveRenderer.java and jni/pyrowave-renderer/pyrowave_renderer.cpp).
 * PyroWave is an intra-only wavelet codec decoded with Vulkan compute, so it cannot go through FFmpeg: this owns a Vulkan 1.3 device
 * (Android's feature probe and device set-up), lends it to the vendored PyroWave decoder, which writes three Y/Cb/Cr planes, and
 * converts them to RGB with Android's planar_csc shader into one of [kSlots] RGBA8 images whose memory is exported (OPAQUE_FD). The
 * DELOS window's GL reads those images as textures without a copy, through the same slots as the VA-API frames (video_gl_frames.h).
 * Where the window's GL cannot read them, PyroWave decodes into the CPU's 4:2:0 planes instead ([decodeToPlanes]).
 *
 * An HDR stream (the HDR stream window, hdr_presenter_api.h) takes its frames as CPU planes ([decodeToPlanes16] for HDR10's 10 bits,
 * [decodeToPlanes] for an 8-bit stream), which the presenter uploads to its own device; PyroWave's own device does not share its images
 * with the presenter's.
 */
namespace DelosPyroWave {
constexpr int kSlots = 4;

/** Whether a Vulkan 1.3 device here has the features PyroWave decodes with (Android: PyroWaveRenderer.isAvailable); probed once. */
bool available();

/**
 * A stream of [width]x[height] in 4:4:4 when [chroma444], 4:2:0 otherwise, its colour in Moonlight's [colorSpace] (COLORSPACE_*)
 * and [fullRange]. Replaces an open one. False when this computer cannot decode it.
 */
bool open(int width, int height, bool chroma444, int colorSpace, bool fullRange);
void close();
bool isOpen();
/** What the open decoder uses, for the stream's statistics ("PyroWave (Vulkan compute, GPU frames)"). */
std::string description();

/** The result of one frame. */
enum class Result { Decoded, Skipped, Failed };

/**
 * Decoder thread: one frame as moonlight-common-c delivers it ([segments] per RTP packet, see pyrowaveframing.h), parsed and pushed
 * into the decoder. Skipped when the frame cannot be decoded (records lost, coarse level missing); every frame is independent.
 */
Result push(const uint8_t* data, size_t size, const std::vector<PyroWaveFraming::Segment>& segments, size_t criticalPackets);

/**
 * Decoder thread, after [push] returned Decoded: decodes into GPU slot [preferredSlot] (the paced renderer's choice; -1 for the next
 * one) and converts it to RGB. [slot] and [generation] name it for [DelosGlFrames::importSlot]. False when the GPU frames cannot work
 * here (no exportable memory, a Vulkan failure).
 */
bool decodeToSlot(int preferredSlot, int& slot, uint64_t& generation);

/** Decoder thread, after [push]: decodes into 8-bit 4:2:0 planes (a 4:4:4 stream's chroma is averaged over 2x2). */
bool decodeToPlanes(uint8_t* luma, int lumaRowBytes, uint8_t* cb, uint8_t* cr, int chromaRowBytes);

/**
 * Decoder thread, after [push]: a 4:2:0 stream into 16-bit planes, native-endian UNORM (FFmpeg's yuv420p16): the 10 bits of an HDR10
 * stream kept (Android: the R16 planes of pyrowave_renderer.cpp). False for a 4:4:4 stream (HDR10 is offered in 4:2:0 only).
 */
bool decodeToPlanes16(uint16_t* luma, int lumaRowBytes, uint16_t* cb, uint16_t* cr, int chromaRowBytes);

/** The open decoder's ring of slots, 0 when none is open. */
uint64_t currentGeneration();
/** Whether [generation] is a ring of this decoder's slots. */
bool ownsGeneration(uint64_t generation);
/** Drawing thread: waits until the GPU finished [slot] of [generation]. */
void waitSlot(uint64_t generation, int slot);

/** A slot's exported memory for the window's GL: [fd] is a duplicate the caller owns. [slot] -1 is the import-check picture. */
struct SlotMemory {
    int fd = -1;
    uint64_t size = 0;
    int width = 0;
    int height = 0;
    uint8_t deviceUuid[16]{};
};
bool slotMemory(uint64_t generation, int slot, SlotMemory& memory);

/**
 * The native check: a synthetic picture encoded with the vendored PyroWave encoder, cut into packets as the host sends them (record
 * framing with padding), parsed, decoded on the GPU and converted to RGB, read back and compared; then the CPU planes path. Returns
 * "PASS ..." or "FAIL ...", "SKIP ..." without a capable Vulkan device.
 */
std::string smoke(int width, int height, bool chroma444);

/**
 * The smoke's frame: a synthetic picture ([source]'s three planes) encoded by the vendored encoder and cut into packets as the host
 * sends them ([frame] and its [segments]). Empty on success, else "FAIL …" or "SKIP …".
 */
std::string encodeSynthetic(int width, int height, bool chroma444, std::vector<uint8_t> (&source)[3], std::vector<uint8_t>& frame,
                            std::vector<PyroWaveFraming::Segment>& segments);
}
