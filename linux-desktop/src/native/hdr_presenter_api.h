// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <stdint.h>

struct AVFrame;

/*
 * The HDR presenter (DELOS-STREAM/DELOS-linux#7): its own stream window with a Vulkan swapchain drawn by libplacebo, after
 * Moonlight Qt's Vulkan renderer (plvk.cpp, GPL-3.0). It lives in libdelos-hdr.so, a library of its own, so a computer without
 * libplacebo or a Vulkan loader loses HDR and nothing else: the stream bridge opens it at run time and reaches it only through this
 * table. Every call is thread-safe.
 */
extern "C" {

/** The host's HDR10 metadata (moonlight-common-c's SS_HDR_METADATA, field by field, so this header needs no Limelight.h). */
struct DelosHdrMetadata {
    uint16_t primaries[3][2];          // red, green, blue: x and y normalized to 50000
    uint16_t whitePoint[2];            // x and y normalized to 50000
    uint16_t maxDisplayLuminance;      // nits
    uint16_t minDisplayLuminance;      // 1/10000 nit
    uint16_t maxContentLightLevel;     // nits
    uint16_t maxFrameAverageLightLevel; // nits
};

/** What [DelosHdrApi::probe] found. */
enum DelosHdrProbe {
    /** No presenter here: no Vulkan device can present to a window, or the window system is missing. */
    DELOS_HDR_PROBE_UNAVAILABLE = 0,
    /** The presenter runs, but the window's surface lists no HDR10 (ST.2084 PQ) colour space: the display or compositor is SDR. */
    DELOS_HDR_PROBE_SDR = 1,
    /** The window's surface lists HDR10 and the device imports VA-API frames (dma-buf). */
    DELOS_HDR_PROBE_HDR10 = 2,
};

/** The window's input, as [DelosHdrApi::waitInput] hands it over: DELOS_HDR_INPUT_FIELDS ints per event, the type first. */
enum DelosHdrInput {
    /** scancode, SDL keycode, down (0/1), repeat (0/1), SDL key modifiers */
    DELOS_HDR_INPUT_KEY = 1,
    /** x, y (window points), relative x, relative y, window width, window height */
    DELOS_HDR_INPUT_MOTION = 2,
    /** SDL button (1 left, 2 middle, 3 right, 4 X1, 5 X2), down (0/1) */
    DELOS_HDR_INPUT_BUTTON = 3,
    /** vertical and horizontal wheel in 120ths of a notch, positive up and right */
    DELOS_HDR_INPUT_WHEEL = 4,
    /** focused (0/1) */
    DELOS_HDR_INPUT_FOCUS = 5,
    /** the window manager asked the window to close (no values) */
    DELOS_HDR_INPUT_CLOSE = 6,
};
#define DELOS_HDR_INPUT_FIELDS 7

/** The presenter's counters, in [DelosHdrApi::stats]'s order. */
enum DelosHdrStat {
    DELOS_HDR_STAT_PRESENTED = 0,
    DELOS_HDR_STAT_DROPPED,
    /** Decoded frame handed over until the presenter began drawing it, summed. */
    DELOS_HDR_STAT_WAIT_NANOS,
    /** Drawing and submitting the frame, summed. */
    DELOS_HDR_STAT_RENDER_NANOS,
    /** Presented frames in PQ (HDR10) colour. */
    DELOS_HDR_STAT_HDR_FRAMES,
    /** Frames handed over, shown or not. */
    DELOS_HDR_STAT_RECEIVED,
    DELOS_HDR_STAT_COUNT,
};

struct DelosHdrApi {
    uint32_t version;
    /** Looks at the window system and the GPUs (a hidden window); writes a one-line report and returns a DelosHdrProbe. */
    int (*probe)(char* report, int capacity);
    /**
     * Opens the stream window (hidden until [setVisible]) and its Vulkan swapchain on the presenter's own thread. [scaleMode] is
     * PreferenceConfiguration.ScaleMode's ordinal (FIT, FILL, STRETCH). Blocks until the window is ready or failed.
     */
    bool (*start)(int width, int height, int fps, int scaleMode);
    /** A decoded frame (VA-API or software), referenced, newest wins; [metadata] is the host's when it sends HDR, else null. */
    bool (*submit)(const AVFrame* frame, const DelosHdrMetadata* metadata);
    void (*setVisible)(bool visible);
    /** Relative mouse (captured, no cursor) or absolute with the cursor shown or hidden. */
    void (*setPointer)(bool relative, bool cursorVisible);
    /** Waits up to [timeoutMs] for input; copies whole events into [events] and returns how many; -1 when no window runs. */
    int (*waitInput)(int32_t* events, int capacity, int timeoutMs);
    /** Copies up to [count] counters (DelosHdrStat). */
    void (*stats)(uint64_t* values, int count);
    void (*stop)(void);
};

#define DELOS_HDR_API_VERSION 1

/** The presenter's table. */
__attribute__((visibility("default"))) const DelosHdrApi* delos_hdr_api(void);
typedef const DelosHdrApi* (*DelosHdrApiEntry)(void);
}
