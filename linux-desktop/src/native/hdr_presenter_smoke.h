// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "hdr_presenter_api.h"

/*
 * The presenter's smoke check (delos-hdr-smoke), not used by the app. The test picture is a P010 frame in BT.2020 PQ with two grey
 * patches, the left one at the PQ code of HDR reference white (203 nits) and the right one at 1000 nits.
 */
constexpr float kSmokeGreyPq = 0.58f;
constexpr float kSmokeBrightPq = 0.75f;

extern "C" {
/**
 * Maps [frame] the way the presenter does and renders it, without a window, into an HDR10 and an sRGB texture; writes what it read
 * back. 1: the PQ values came through the HDR10 target and the SDR target kept the bright patch brighter; -1: they did not; 0: no
 * Vulkan device here (nothing tested).
 */
__attribute__((visibility("default"))) int delos_hdr_offscreen_check(const AVFrame* frame, const DelosHdrMetadata* metadata,
                                                                     char* report, int capacity);
}
