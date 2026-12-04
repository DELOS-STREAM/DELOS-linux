// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include "Limelight.h"

extern "C" {
#include <libavutil/frame.h>
#include <libavutil/pixfmt.h>
}

/**
 * The colour of a decoded picture: Moonlight's COLORSPACE_* of its matrix and whether its samples use the full range. Read as
 * Lee's EGL renderer reads it for its import hints (egl_dma_buf_renderer.cpp, 6e0dc6de5): the bitstream's own matrix and range,
 * and where the bitstream leaves them out, the stream's matrix and the limited range the stream asks the host for.
 */
struct VideoColour {
    int colorSpace = COLORSPACE_REC_709;
    bool fullRange = false;
};

inline VideoColour frameColour(const AVFrame* frame, int streamColorSpace) {
    VideoColour colour;
    switch (frame->colorspace) {
        case AVCOL_SPC_BT470BG: case AVCOL_SPC_SMPTE170M: colour.colorSpace = COLORSPACE_REC_601; break;
        case AVCOL_SPC_BT2020_NCL: case AVCOL_SPC_BT2020_CL: colour.colorSpace = COLORSPACE_REC_2020; break;
        case AVCOL_SPC_UNSPECIFIED: colour.colorSpace = streamColorSpace; break;
        default: colour.colorSpace = COLORSPACE_REC_709; break;
    }
    colour.fullRange = frame->color_range == AVCOL_RANGE_JPEG || frame->format == AV_PIX_FMT_YUVJ420P;
    return colour;
}
