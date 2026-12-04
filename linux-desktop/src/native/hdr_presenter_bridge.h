// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "hdr_presenter_api.h"

namespace DelosHdr {
/** Hands a decoded frame to the HDR presenter with the host's current HDR metadata; false without a presenter (it was not attached). */
bool submit(const AVFrame* frame);
}
