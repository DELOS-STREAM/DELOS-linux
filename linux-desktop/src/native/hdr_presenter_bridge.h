// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "hdr_presenter_api.h"

namespace DelosHdr {
/**
 * Hands a decoded frame to the HDR presenter, into [slot] (the stream's pacing chose it: HdrFramePacer); false without a running
 * presenter. [hostMetadata]: a PC stream, whose host sends its
 * HDR metadata over the control stream (LiGetHdrMetadata); a console's frames carry theirs in the HEVC stream itself (FFmpeg's side
 * data, which libplacebo reads), and the PC protocol's state is not theirs.
 */
bool submit(const AVFrame* frame, int slot, bool hostMetadata);

/** The stream's pacing has the frame [submit] handed over: the presenter's thread asks it what to draw. */
void framePublished();

/**
 * An HDR stream's frame that does not reach the HDR window ([reason]): counted and logged, never shown in the DELOS window instead
 * (an HDR stream's game shows only in its HDR window, DELOS-linux#7). The stream's watchdog ends the stream when only these come.
 */
void refuse(const char* reason);

/** The presenter's table once libdelos-hdr.so is attached (NativeHdrPresentation.attach), else null. */
const DelosHdrApi* api();
}
