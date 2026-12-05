// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "hdr_presenter_api.h"

/*
 * The presenter's smoke check (delos-hdr-smoke), not used by the app. The test picture is a P010 frame in BT.2020 PQ with two grey
 * patches, the left one at the PQ code of HDR reference white (203 nits) and the right one at 1000 nits.
 */
constexpr float kSmokeGreyPq = 0.58f;
constexpr float kSmokeBrightPq = 0.75f;
/** SDR reference white (203 nits, ITU-R BT.2408) as a PQ code value: where the interface's white lands in an HDR picture. */
constexpr float kSmokeSdrWhitePq = 0.5806f;

extern "C" {
/**
 * Maps [frame] the way the presenter does and composes it as the stream window would, without a window: into an HDR10 and an
 * sRGB texture, with the menu's blur, with the launch's arrival in a window with bars, under an opaque interface (white, black and a
 * dark grey), and as the screenshot's PQ copy; writes what it read back. 1: the PQ values came through, the blur kept a flat patch,
 * the arrival is the picture in its place and in HDR, the interface is shown as the desktop shows an SDR window (white at 203 nits,
 * true black, gamma 2.2), and the copy matches; -1: something did not; 0: no Vulkan device here (nothing tested).
 */
__attribute__((visibility("default"))) int delos_hdr_offscreen_check(const AVFrame* frame, const DelosHdrMetadata* metadata,
                                                                     char* report, int capacity);

/**
 * The smoke's interface picture: [pixels] (premultiplied RGBA8, the window's drawable size) published into the running presenter's
 * window as the GPU interface's drawing would be. False when the presenter has no device.
 */
__attribute__((visibility("default"))) bool delos_hdr_smoke_interface(const uint8_t* pixels, int width, int height);
}
