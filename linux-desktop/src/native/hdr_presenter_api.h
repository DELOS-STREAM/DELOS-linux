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
 * videoBlur) and the launch's arrival over it (the end of the tunnel: LaunchArrival's pose, the DELOS window's LaunchArrivalPass).
 * The identity (zoom 1, blurSigma 0, no arrival) draws the video directly.
 */
struct DelosHdrEffect {
    /** The video's zoom about the window's middle (the exit's zoom into the stream). */
    float zoom;
    /**
     * The blur behind the menu: the standard deviation of a Gaussian in window pixels, as Skia blurs the DELOS window's video layer
     * (Compose BlurEffect radius r: sigma 0.57735 r + 0.5); 0 none. Over the whole window, its bars included, before the zoom.
     */
    float blurSigma;
    /** 1 while the launch's arrival poses the picture, 0 otherwise. */
    float arrival;
    /** LaunchArrival's pose: the picture's scale (x, y), skew, warp, the blur's standard deviation in picture pixels, the RGB split. */
    float arrivalScale[2];
    float arrivalSkew;
    float arrivalWarp;
    float arrivalBlurSigma;
    float arrivalChromatic;
    /**
     * The Compact statistics capsule's backdrop (shell-desktop's CompactStatsGlass through LocalBackdropBlur): the video under the
     * rounded rectangle [pill] (x, y, width, height, window pixels from the top left, corner radii [pillRadius]) blurred by a Gaussian
     * of [pillSigma] window pixels and laid over the picture at [pillAlpha] under the interface, as the DELOS window's Skia backdrop
     * filter blurs the video under the capsule. [pillAlpha] 0: none.
     */
    float pill[4];
    float pillRadius[2];
    float pillSigma;
    float pillAlpha;
    /** Rises with every change: the window reports the last one it drew on a picture (DELOS_HDR_STAT_EFFECT_DRAWN). */
    uint64_t serial;
};

/** The presenter's Vulkan device, for the interface's GPU drawing (Skia's Vulkan backend on the same device and queue). */
struct DelosHdrVulkan {
    uint64_t instance;
    uint64_t physicalDevice;
    uint64_t device;
    /** The graphics queue the presenter draws with; the interface's renderer submits to it only while the presenter calls it. */
    uint64_t queue;
    uint32_t queueFamily;
    uint32_t apiVersion;
    /** vkGetInstanceProcAddr and vkGetDeviceProcAddr. */
    uint64_t getInstanceProcAddr;
    uint64_t getDeviceProcAddr;
};

/** An interface picture to draw into ([DelosHdrInterfaceRenderer]): a VkImage of the presenter's device, ready for drawing. */
struct DelosHdrOverlayTarget {
    uint64_t image;
    /** VkFormat, VkImageUsageFlags and the VkImageLayout it is in now. */
    int32_t format;
    int32_t usage;
    int32_t layout;
    int32_t width;
    int32_t height;
};

/**
 * The interface's renderer, called by the presenter's own thread only, which is the only thread that uses the device: with a
 * [target], it draws the interface's newest recorded picture into it and submits the drawing to the presenter's queue (locked for
 * it), and returns whether it drew; with null, the device goes: it frees everything it made on the device. [user] is its own.
 */
typedef bool (*DelosHdrInterfaceRenderer)(void* user, const DelosHdrOverlayTarget* target);
/** Decoded frames the presenter holds at once, each in its own slot (the DELOS window's FfmpegVideoRenderer.FRAME_SLOTS). */
#define DELOS_HDR_FRAME_SLOTS 4
/** What the presenter's thread tells the stream's pacing ([DelosHdrPacing]). */
enum DelosHdrPace {
    /**
     * A draw begins: returns the picture to show as its presentation number << 8 | its slot, -1 for none yet, -2 for none but a
     * generated step of DELOS Tide is due (the last picture is drawn again through the DELOS output).
     */
    DELOS_HDR_PACE_BEGIN = 0,
    /**
     * The draw that began showed its picture: returns when to draw again for a queued picture or a generated step (CLOCK_MONOTONIC
     * ns), 0 for none.
     */
    DELOS_HDR_PACE_DRAWN = 1,
    /** The draw that began showed no new picture: returns as DELOS_HDR_PACE_DRAWN does. */
    DELOS_HDR_PACE_UNDRAWN = 2,
    /** The window shows its content from now on: frames queued while it was clear are dropped, the pacing starts again. Returns 0. */
    DELOS_HDR_PACE_REVEALED = 3,
};
/**
 * The stream's frame pacing (DELOS for Linux: HdrFramePacer, the shared StreamPacing the DELOS window's frames run through too),
 * called by the presenter's thread only, with a DelosHdrPace. It decides which decoded frame each draw shows and when the window
 * draws again; it may wait a little for a frame (as the DELOS window's pacing does). [user] is its own.
 */
typedef int64_t (*DelosHdrPacing)(void* user, int pace);

/**
 * A texture of the presenter's device lent to the DELOS output's GL (GL_EXT_memory_object_fd): RGBA16F, its memory a dedicated
 * allocation exported as OPAQUE_FD, its top row first. The presenter keeps [fd]; the GL side imports a duplicate once per [serial]
 * (a new texture). While the call runs the texture is the GL side's: the GPU's work on it before is done, and the GL side's work on
 * it must be done before the call returns.
 */
struct DelosHdrStageTexture {
    int fd;
    uint64_t size;
    uint64_t offset;
    uint64_t serial;
    int width;
    int height;
};

/** What the presenter asks of the DELOS output ([DelosHdrStage]). */
enum DelosHdrStageOp {
    /**
     * The picture [texture] (the decoded frame at its own size, in the stream's own coding: BT.2020 PQ code values for HDR video)
     * through the stage for a presentation of [presentationWidth] × [presentationHeight]: DELOS Pearl or Sharpen only, then DELOS
     * Tide. Answers the result's size and version, or false when the stage does not run (the picture is drawn directly).
     */
    DELOS_HDR_STAGE_RENDER = 0,
    /** Copies the last RENDER's result into [texture] (the answer's size). */
    DELOS_HDR_STAGE_DELIVER = 1,
    /** The device goes: the GL side frees everything it made (its context included). [texture] is unused. */
    DELOS_HDR_STAGE_RELEASE = 2,
    /**
     * Whether the stage has nothing to do (no upscaler, no frame generation): true then, and RENDER would answer false, so the
     * presenter neither copies the picture for it nor waits for the GPU. No GL; [texture] is unused.
     */
    DELOS_HDR_STAGE_IDLE = 3,
};

/** One call of the DELOS output. */
struct DelosHdrStageCall {
    int op;
    struct DelosHdrStageTexture texture;
    /** The presenter's GPU (VkPhysicalDeviceIDProperties): the GL side must run on the same one. */
    uint8_t deviceUuid[16];
    /** RENDER: HDR video (PQ or HLG code values), the presentation's size, the decoded frame's number and its time (ns). */
    int hdr;
    int presentationWidth;
    int presentationHeight;
    int64_t picture;
    int64_t timestampNs;
    /** RENDER's answer: the result's size and a number that changes whenever its content may have. */
    int outputWidth;
    int outputHeight;
    uint64_t outputVersion;
};

/**
 * The DELOS output (DELOS for Linux: LinuxDelosOutput with its GL passes, in a GL context of its own on the presenter's thread),
 * called by the presenter's thread only. False: the call did not work (RENDER: the picture is drawn directly). [user] is its own.
 */
typedef bool (*DelosHdrStage)(void* user, struct DelosHdrStageCall* call);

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
    /**
     * The bars, whole window pixels: [barCount] rectangles of x, y, width, height (up to four: Remove letterboxing's cut on the
     * other axis than the window's own bars, AmbientBars.rectangles).
     */
    float barCount;
    float bars[16];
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
    /**
     * Remove letterboxing (DELOS-android #289): the size of the readable copy of the whole picture the caller's letterbox detection
     * reads ([DelosHdrApi::letterboxCopy]), pixels; 0 for none. Made at Ambient mode's pace from a new frame, also while [enabled] is 0.
     */
    float profileSize[2];
};

#define DELOS_HDR_AMBIENT_FLOATS 687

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
    /** text the window's input method typed (SDL text input, Steam's on-screen keyboard): up to six code points, 0 after the last */
    DELOS_HDR_INPUT_TEXT = 8,
};
#define DELOS_HDR_INPUT_FIELDS 7

/** The presenter's numbers, in [DelosHdrApi::stats]'s order: counters, then the current sizes and states. */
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
    /** Pictures the window drew with its content since it was shown (0 while it is still clear: it waits for the window manager's opening). */
    DELOS_HDR_STAT_REVEALED,
    /** The serial of the last effect drawn over a picture (DelosHdrEffect::serial). */
    DELOS_HDR_STAT_EFFECT_DRAWN,
    /** Interface pictures the window drew (its renderer's drawings). */
    DELOS_HDR_STAT_INTERFACE_PICTURES,
    /** The display's refresh rate in millihertz (0 unknown). */
    DELOS_HDR_STAT_REFRESH_MILLIHZ,
    /** Time the presenter's thread spent drawing interface pictures, in nanoseconds. */
    DELOS_HDR_STAT_INTERFACE_NANOS,
    /** The part of DELOS_HDR_STAT_RENDER_NANOS the DELOS output's turns took (its copies, GL passes and waits), in nanoseconds. */
    DELOS_HDR_STAT_STAGE_NANOS,
    DELOS_HDR_STAT_COUNT,
};

/** One presented frame, as [DelosHdrApi::drainSamples] hands them over: DELOS_HDR_SAMPLE_FIELDS int64 each. */
enum DelosHdrSample {
    /** CLOCK_MONOTONIC nanoseconds of the present (the JVM's System.nanoTime base). */
    DELOS_HDR_SAMPLE_PRESENTED_AT = 0,
    DELOS_HDR_SAMPLE_WAIT_NANOS,
    DELOS_HDR_SAMPLE_RENDER_NANOS,
    /** The frame's presentation number (the stream pacing's id, rising by one per decoded frame). */
    DELOS_HDR_SAMPLE_FRAME_ID,
};
#define DELOS_HDR_SAMPLE_FIELDS 4

struct DelosHdrApi {
    uint32_t version;
    /** Owner thread. Looks at the window system and the GPUs (a hidden window); writes a one-line report, returns a DelosHdrProbe. */
    int (*probe)(char* report, int capacity);
    /**
     * Owner thread. Opens the stream window, hidden and full screen at the size of the display whose bounds are [display] (x, y,
     * width, height in the window system's coordinates; another display holding its middle, else the first), with its Vulkan
     * instance and surface. [width] × [height] (the stream's size) only stands in when the display's size is unknown.
     */
    bool (*openWindow)(int width, int height, const int32_t display[4], char* report, int capacity);
    /**
     * Owner thread. Shows or hides the window. A shown window stays clear (fully transparent where the swapchain has alpha) until
     * the start's [revealMs] has passed and an interface picture is in it: the window manager's opening animation (KWin's scale and
     * fade) runs on nothing visible, and the window appears at once with its content (DELOS_HDR_STAT_REVEALED).
     */
    void (*setVisible)(bool visible);
    /** Owner thread. Relative mouse (captured, no cursor) or absolute with the cursor shown or hidden. */
    void (*setPointer)(bool relative, bool cursorVisible);
    /** Owner thread. Closes the window (after [stop]). */
    void (*closeWindow)(void);
    /** Owner thread. Pumps SDL's events (for a program with no other pump: the smoke). */
    void (*pumpEvents)(void);
    /**
     * Starts the presenter's thread on the open window: device, swapchain, renderer. [scaleMode] is ScaleMode's ordinal plus bit 8 for top-center alignment; [revealMs]
     * how long a shown window stays clear (the window manager's opening animation; 0 none).
     */
    bool (*start)(int fps, int scaleMode, int revealMs);
    /** Stops the presenter's thread; the window stays until [closeWindow]. */
    void (*stop)(void);
    /**
     * A decoded frame (VA-API or software), referenced into [slot] (0 to DELOS_HDR_FRAME_SLOTS - 1, chosen by the stream's pacing:
     * no slot it may still show); [metadata] is the host's when it sends HDR, else null. [framePublished] follows once the pacing has it.
     */
    bool (*submit)(const AVFrame* frame, const DelosHdrMetadata* metadata, int slot);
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
    /** The presenter's Vulkan device, for the interface's renderer; false before [start] has made it. */
    bool (*vulkanDevice)(DelosHdrVulkan* device);
    /** The interface's renderer (null: none), set before [start] and unset after [stop]. */
    void (*setInterfaceRenderer)(DelosHdrInterfaceRenderer renderer, void* user);
    /**
     * Any thread: the interface has a new picture for its renderer. The presenter's thread draws it at once into a picture the window
     * does not show, then shows it over the video as the desktop shows an SDR window (premultiplied, gamma 2.2, true black, white at
     * 203 nits, BT.2408). No thread but the presenter's waits for the GPU or locks its queue.
     */
    void (*interfaceChanged)(void);
    /** No interface over the video any more. */
    void (*overlayClear)(void);
    /** Ambient mode as it is now (null: off); the window redraws when it changes. */
    void (*setAmbient)(const DelosHdrAmbient* ambient);
    /**
     * Glow's newest copy of the picture, when it is newer than the copy numbered [after]: its pixels as 0xAARRGGBB (rows from the
     * top, at most [capacity]) and its size. Returns its number, 0 when there is none newer.
     */
    uint64_t (*ambientCopy)(uint64_t after, uint32_t* pixels, int capacity, int* width, int* height);
    /**
     * Remove letterboxing's newest copy of the whole picture ([DelosHdrAmbient::profileSize]), when it is newer than the copy
     * numbered [after], as [ambientCopy] hands Glow's over. Returns its number, 0 when there is none newer.
     */
    uint64_t (*letterboxCopy)(uint64_t after, uint32_t* pixels, int capacity, int* width, int* height);
    /** The stream's pacing (null: none, no frame is shown), set before frames come and unset after [stop]. */
    void (*setPacing)(DelosHdrPacing pacing, void* user);
    /** Any thread: the stream's pacing has a new frame; the presenter's thread asks it what to draw. */
    void (*framePublished)(void);
    /**
     * Any thread: the stream ended. The window keeps the picture it shows and draws nothing new; [setVisible] false then makes its last
     * picture clear before it hides (where the swapchain has alpha), so the window manager's closing animation shows nothing and the
     * DELOS window under it, already showing what follows the stream, simply remains.
     */
    void (*hold)(void);
    /**
     * The DELOS output (null: none, the pictures are drawn directly), set before [start] and unset after [stop]; the presenter's
     * thread calls it with DELOS_HDR_STAGE_RELEASE as the device goes.
     */
    void (*setStage)(DelosHdrStage stage, void* user);
    /**
     * A check without a window (tests): [frame] goes through the presenter's plain path and through [stage] (the same calls as in a
     * stream, on this thread) into BT.2020 PQ targets of the presentation's size [width] × [height], read back as RGBA16 into
     * [plain] and [staged] (width × height × 4 each). 1 when both ran, 0 when this machine has no Vulkan device, -1 when a part
     * failed; [report] says what happened.
     */
    int (*stageCheck)(const AVFrame* frame, const DelosHdrMetadata* metadata, DelosHdrStage stage, void* user, int width, int height,
                      uint16_t* plain, uint16_t* staged, char* report, int capacity);
};

#define DELOS_HDR_API_VERSION 11

/** The presenter's table. */
__attribute__((visibility("default"))) const DelosHdrApi* delos_hdr_api(void);
typedef const DelosHdrApi* (*DelosHdrApiEntry)(void);
}
