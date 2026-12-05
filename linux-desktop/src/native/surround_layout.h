// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <pulse/channelmap.h>

#include <algorithm>
#include <cmath>
#include <cstdint>

/**
 * The stream's channel layout on the sound server, as Android's AndroidAudioRenderer.setupAudioTrack gives AudioTrack: moonlight-common-c
 * hands the Opus decoder the host's mapping, so the decoded frames are in WAVE order (FL FR FC LFE, then rear before side in 7.1), the
 * order of AudioFormat.CHANNEL_OUT_5POINT1 and CHANNEL_OUT_7POINT1_SURROUND (0x18fc). PulseAudio's names for those speakers: RL/RR are
 * Android's BACK_LEFT/BACK_RIGHT and SL/SR its SIDE_LEFT/SIDE_RIGHT.
 */
namespace surround {

/** WAVE order, after Android's CHANNEL_OUT_* masks: the first [channels] of these are the stream's speakers. */
constexpr pa_channel_position_t kWaveOrder[] = {
    PA_CHANNEL_POSITION_FRONT_LEFT, PA_CHANNEL_POSITION_FRONT_RIGHT,
    PA_CHANNEL_POSITION_FRONT_CENTER, PA_CHANNEL_POSITION_LFE,
    PA_CHANNEL_POSITION_REAR_LEFT, PA_CHANNEL_POSITION_REAR_RIGHT,
    PA_CHANNEL_POSITION_SIDE_LEFT, PA_CHANNEL_POSITION_SIDE_RIGHT,
};

/** CHANNEL_OUT_QUAD: front pair, then back pair. */
constexpr pa_channel_position_t kQuadOrder[] = {
    PA_CHANNEL_POSITION_FRONT_LEFT, PA_CHANNEL_POSITION_FRONT_RIGHT,
    PA_CHANNEL_POSITION_REAR_LEFT, PA_CHANNEL_POSITION_REAR_RIGHT,
};

/**
 * The channel map for a stream of [channels] (Android's setupAudioTrack cases: 2, 4, 6 and 8). False for any other count, which
 * Android refuses too ("Decoder returned unhandled channel count").
 */
inline bool channelMap(int channels, pa_channel_map& map) {
    pa_channel_map_init(&map);
    const pa_channel_position_t* order = nullptr;
    switch (channels) {
        case 1: map.channels = 1; map.map[0] = PA_CHANNEL_POSITION_MONO; return true; // a PCM device; GameStream never sends it
        case 2: case 6: case 8: order = kWaveOrder; break;
        case 4: order = kQuadOrder; break;
        default: return false;
    }
    map.channels = static_cast<std::uint8_t>(channels);
    std::copy(order, order + channels, map.map);
    return true;
}

/** -3 dB, the weight AOSP's downmix effect gives the centre, LFE and surround speakers when it folds them into the front pair. */
constexpr float kMinus3Db = 0.70710678f;

/**
 * Folds [frames] interleaved frames of a [channels]-channel stream (the layout [channelMap] gives) into stereo, as AOSP's downmix
 * effect does on an Android device whose output has two channels: left = FL + (FC + LFE + RL + SL)·−3 dB, right likewise, clamped
 * to 16 bits as the AOSP effect clamps (no overall scaling, so ordinary game audio keeps its loudness).
 * [out] holds frames·2 samples; it may not alias [in] unless [channels] is 2.
 */
inline void downmixToStereo(const std::int16_t* in, int frames, int channels, std::int16_t* out) {
    if (channels == 2) {
        if (in != out) std::copy(in, in + frames * 2, out);
        return;
    }
    // Per channel: weight on the left, weight on the right
    float left[8]{}, right[8]{};
    pa_channel_map map;
    if (!channelMap(channels, map)) return;
    for (int c = 0; c < channels; ++c) {
        switch (map.map[c]) {
            case PA_CHANNEL_POSITION_FRONT_LEFT: left[c] = 1; break;
            case PA_CHANNEL_POSITION_FRONT_RIGHT: right[c] = 1; break;
            case PA_CHANNEL_POSITION_REAR_LEFT: case PA_CHANNEL_POSITION_SIDE_LEFT: left[c] = kMinus3Db; break;
            case PA_CHANNEL_POSITION_REAR_RIGHT: case PA_CHANNEL_POSITION_SIDE_RIGHT: right[c] = kMinus3Db; break;
            case PA_CHANNEL_POSITION_FRONT_CENTER: case PA_CHANNEL_POSITION_LFE: case PA_CHANNEL_POSITION_MONO:
                left[c] = right[c] = kMinus3Db; break;
            default: break;
        }
    }
    for (int f = 0; f < frames; ++f) {
        const std::int16_t* frame = in + f * channels;
        float l = 0, r = 0;
        for (int c = 0; c < channels; ++c) { l += frame[c] * left[c]; r += frame[c] * right[c]; }
        out[f * 2] = static_cast<std::int16_t>(std::lround(std::clamp(l, -32768.0f, 32767.0f)));
        out[f * 2 + 1] = static_cast<std::int16_t>(std::lround(std::clamp(r, -32768.0f, 32767.0f)));
    }
}

/**
 * Whether a [streamChannels] stream folds to stereo in DELOS before it reaches a sink of [sinkChannels]: a surround stream on a
 * stereo or mono output (headphones, a laptop's or the Steam Deck's speakers), where Android's audio framework downmixes too. A
 * sink with more channels gets the stream as is and the sound server matches the speakers by the channel map.
 */
inline bool foldsToStereo(int streamChannels, int sinkChannels) {
    return streamChannels > 2 && sinkChannels > 0 && sinkChannels <= 2;
}

} // namespace surround
