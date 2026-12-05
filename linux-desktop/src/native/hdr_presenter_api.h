// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <stdint.h>

struct AVFrame;

/*
 * The HDR presenter (DELOS-STREAM/DELOS-linux#7): its own stream window with a Vulkan swapchain drawn by libplacebo, after
 * Moonlight Qt's Vulkan renderer (plvk.cpp, GPL-3.0). It lives in libdelos-hdr.so, a library of its own, so a computer without
 * libplacebo or a Vulkan loader loses HDR and nothing else: the stream bridge opens it at run time and reaches it only through this
 * table.
 *
 * Threads. Every SDL call happens on one thread, SDL's owner: the thread that pumps SDL's events (DELOS for Linux: the controllers'
 * thread, LinuxInput, through SdlThread). The calls marked "owner thread" must be made there; they are the only ones that call SDL.
 * The window's events reach the presenter from inside that thread's pump (an SDL event watch). The presenter's own thread only
 * uses Vulkan and libplacebo. The rest of the table may be called from any thread.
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

/**
 * What the stream's interface does to the video (the DELOS window's video layer in an SDR stream: StreamSession.videoScale and
 * videoBlur). The identity (zoom 1, blurSigma 0) draws the video directly.
 */
struct DelosHdrEffect {
    /** The video's zoom about the window's middle (the exit's zoom into the stream). */
    float zoom;
    /**
     * The blur behind the menu: the standard deviation of a Gaussian in window pixels, as Skia blurs the DELOS window's video layer
     * (Compose BlurEffect radius r: sigma 0.57735 r + 0.5); 0 none. Over the whole window, its bars included, before the zoom.
     */
    float blurSigma;
};

/**
 * Ambient mode in the bars of a fitted picture (DELOS-STREAM/DELOS-android#174; Android's AmbientRenderer, the DELOS window's
 * AmbientPass), as the caller worked it out with the shared maths (HdrAmbient). The presenter copies the picture tone-mapped to SDR
 * sRGB at [copySize], at most every DELOS_HDR_AMBIENT_INTERVAL_MS and only a new frame; Blur blurs that copy, Glow draws its light
 * field at [fieldSize] from [slices] and blurs it; the layer gets the colour lift and the opacity and is drawn into [bars] as SDR
 * (white at 203 nits), under the interface. All floats, so the JVM hands it over as one array of DELOS_HDR_AMBIENT_FLOATS.
 */
struct DelosHdrAmbient {
    /** 1 to draw, 0 for nothing. */
    float enabled;
    /** 0 Blur, 1 Glow. */
    float style;
    /** The copy of the whole picture, pixels. */
    float copySize[2];
    /** Glow's light field (1/4 of the window), pixels. */
    float fieldSize[2];
    /** The Gaussian over the layer (Blur: the copy, Glow: the field): its standard deviation and radius in texels (AmbientGeometry.blurKernel). */
    float sigma;
    float radius;
    /** The part of the layer that lies under the whole window (x, y, width, height, 0–1). */
    float crop[4];
    /** Blur's colour lift (CSS saturate()), 1 for Glow; the opacity, 0–1. */
    float saturation;
    float opacity;
    /** The bars, whole window pixels: [barCount] rectangles of x, y, width, height. */
    float barCount;
    float bars[8];
    /** Glow's shader (Android's): the window's size, the picture's rectangle, bars above and below (1) or beside it (0), slices per edge. */
    float size[2];
    float viewport[4];
    float topAndBottom;
    float count;
    /** Glow's own time, seconds; how far the light reaches past a bar; the bars' thickness; the edges' noise seeds. */
    float time;
    float margin;
    float barSizes[2];
    float seeds[2];
    /** AmbientGeometry.sliceData: colour and strength per slice of both edges, then the flares, four to an entry (64 slices at most). */
    float slices[640];
};

#define DELOS_HDR_AMBIENT_FLOATS 677

/** Glow's and Blur's copies are at least this far apart (Android's AmbientRenderer.SAMPLE_INTERVAL_MS). */
#define DELOS_HDR_AMBIENT_INTERVAL_MS 33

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
    /** x, y (window points), relative x, relative y, window width, window height (points) */
    DELOS_HDR_INPUT_MOTION = 2,
    /** SDL button (1 left, 2 middle, 3 right, 4 X1, 5 X2), down (0/1), x, y (window points), window width, window height */
    DELOS_HDR_INPUT_BUTTON = 3,
    /** vertical and horizontal wheel in 120ths of a notch, positive up and right */
    DELOS_HDR_INPUT_WHEEL = 4,
    /** focused (0/1) */
    DELOS_HDR_INPUT_FOCUS = 5,
    /** the window manager asked the window to close (no values) */
    DELOS_HDR_INPUT_CLOSE = 6,
    /** a finger: action (0 down, 1 move, 2 up), finger id, x and y in millionths of the window's width and height */
    DELOS_HDR_INPUT_TOUCH = 7,
};
#define DELOS_HDR_INPUT_FIELDS 7

/** The presenter's numbers, in [DelosHdrApi::stats]'s order: counters, then the current sizes. */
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
    /** The window's drawable size in pixels (0 before it is known). */
    DELOS_HDR_STAT_DRAWABLE_WIDTH,
    DELOS_HDR_STAT_DRAWABLE_HEIGHT,
    /** The last frame's size. */
    DELOS_HDR_STAT_FRAME_WIDTH,
    DELOS_HDR_STAT_FRAME_HEIGHT,
    DELOS_HDR_STAT_COUNT,
};

/** One presented frame, as [DelosHdrApi::drainSamples] hands them over: DELOS_HDR_SAMPLE_FIELDS int64 each. */
enum DelosHdrSample {
    /** CLOCK_MONOTONIC nanoseconds of the present (the JVM's System.nanoTime base). */
    DELOS_HDR_SAMPLE_PRESENTED_AT = 0,
    DELOS_HDR_SAMPLE_WAIT_NANOS,
    DELOS_HDR_SAMPLE_RENDER_NANOS,
};
#define DELOS_HDR_SAMPLE_FIELDS 3

struct DelosHdrApi {
    uint32_t version;
    /** Owner thread. Looks at the window system and the GPUs (a hidden window); writes a one-line report, returns a DelosHdrProbe. */
    int (*probe)(char* report, int capacity);
    /**
     * Owner thread. Opens the stream window, hidden and full screen on the display whose bounds are [display] (x, y, width, height
     * in the window system's coordinates; another display holding its middle, else the first), with its Vulkan instance and surface.
     */
    bool (*openWindow)(int width, int height, const int32_t display[4], char* report, int capacity);
    /** Owner thread. Shows or hides the window. */
    void (*setVisible)(bool visible);
    /** Owner thread. Relative mouse (captured, no cursor) or absolute with the cursor shown or hidden. */
    void (*setPointer)(bool relative, bool cursorVisible);
    /** Owner thread. Closes the window (after [stop]). */
    void (*closeWindow)(void);
    /** Owner thread. Pumps SDL's events (for a program with no other pump: the smoke). */
    void (*pumpEvents)(void);
    /** Starts the presenter's thread on the open window: device, swapchain, renderer. [scaleMode] is ScaleMode's ordinal. */
    bool (*start)(int fps, int scaleMode);
    /** Stops the presenter's thread; the window stays until [closeWindow]. */
    void (*stop)(void);
    /** A decoded frame (VA-API or software), referenced, newest wins; [metadata] is the host's when it sends HDR, else null. */
    bool (*submit)(const AVFrame* frame, const DelosHdrMetadata* metadata);
    /**
     * The stream's interface over the video: premultiplied 8-bit SDR colour, [rgba] true for RGBA, false for BGRA (Skia's N32 on a
     * little-endian machine), shown as the desktop shows an SDR window: gamma 2.2, true black, white at 203 nits (BT.2408) in an
     * HDR picture. Copied; null clears it. The window redraws with it at once. False when it is the same as the last one
     * (nothing is uploaded or drawn again).
     */
    bool (*setOverlay)(const void* pixels, int width, int height, int rowBytes, bool rgba);
    /** What the interface does to the video now; the window redraws when it changes. */
    void (*setEffect)(const DelosHdrEffect* effect);
    /** Waits up to [timeoutMs] for input; copies whole events into [events] and returns how many; -1 when no window runs. */
    int (*waitInput)(int32_t* events, int capacity, int timeoutMs);
    /** Copies up to [count] numbers (DelosHdrStat). */
    void (*stats)(uint64_t* values, int count);
    /** Moves the frames presented since the last call into [samples] (DELOS_HDR_SAMPLE_FIELDS each); returns how many. */
    int (*drainSamples)(int64_t* samples, int capacity);
    /**
     * The current picture at its own size in BT.2020 PQ code values (RGBA, 16 bits each, the alpha unused), for a screenshot that
     * is tone-mapped like Android's. Blocks up to a second; false without a picture. [freeCapture] frees [pixels].
     */
    bool (*capture)(uint16_t** pixels, int* width, int* height);
    void (*freeCapture)(uint16_t* pixels);
    /**
     * While the window is hidden, each new frame is also drawn as an SDR picture (BT.709, gamma 2.2, the HDR highlights tone-mapped,
     * at its own shape within [maxWidth] x [maxHeight]) for the DELOS window, which shows the stream until the window takes over (the
     * launch tunnel's end). 0 stops it.
     */
    void (*setPreview)(int maxWidth, int maxHeight);
    /**
     * Waits up to [timeoutMs] for an SDR picture newer than [after]; copies it (RGBA8, opaque) into [pixels], rows [rowBytes] apart,
     * when it fits [capacityWidth] x [capacityHeight] (null [pixels] only looks), and returns its number (rising), 0 when there is
     * none.
     */
    uint64_t (*waitPreview)(uint64_t after, void* pixels, int rowBytes, int capacityWidth, int capacityHeight, int* width, int* height,
                            int timeoutMs);
    /** Ambient mode as it is now (null: off); the window redraws when it changes. */
    void (*setAmbient)(const DelosHdrAmbient* ambient);
    /**
     * Glow's newest copy of the picture, when it is newer than the copy numbered [after]: its pixels as 0xAARRGGBB (rows from the
     * top, at most [capacity]) and its size. Returns its number, 0 when there is none newer.
     */
    uint64_t (*ambientCopy)(uint64_t after, uint32_t* pixels, int capacity, int* width, int* height);
};

#define DELOS_HDR_API_VERSION 5

/** The presenter's table. */
__attribute__((visibility("default"))) const DelosHdrApi* delos_hdr_api(void);
typedef const DelosHdrApi* (*DelosHdrApiEntry)(void);
}
