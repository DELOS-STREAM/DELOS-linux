// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

/**
 * What a PC stream's request must keep to for this bridge (LinuxStreamRequest checks the same before the PC starts the game). Android
 * passes the player's settings to moonlight-common-c without a range check; only real limits stay: FfmpegVideoDecoder::open takes
 * pictures up to 8192 pixels a side. The frame rate has no upper limit: common-c only names it to the PC (SdpGenerator.c, maxFPS), and
 * Warp Drive and Warp 2 ask for two and four times the setting's (480 at 120 FPS). An odd height is common-c's to round.
 */
namespace DelosStreamLimits {
constexpr int kMinSize = 16;
constexpr int kMaxSize = 8192;

constexpr bool accepts(int width, int height, int fps, int bitrateKbps) {
    return width >= kMinSize && width <= kMaxSize && height >= kMinSize && height <= kMaxSize && fps > 0 && bitrateKbps > 0;
}
}
