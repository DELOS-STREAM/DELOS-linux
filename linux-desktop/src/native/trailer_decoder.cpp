// SPDX-License-Identifier: GPL-3.0-or-later
#include "trailer_decoder.h"

#include <algorithm>
#include <thread>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/channel_layout.h>
#include <libavutil/error.h>
#include <libavutil/log.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
#include <libswscale/swscale.h>
}

namespace {
/** A read that hears nothing this long fails (OverviewVideo.kt's LOAD_TIMEOUT_MS: a video without word for 15 s counts as failed). */
constexpr int64_t kReadTimeoutUs = 15'000'000;
/** Steam serves trailers over HTTPS only; no other protocol (no local files) is ever opened, even from a playlist. */
constexpr const char* kProtocols = "https,tls,tcp,crypto";
/** Decoder threads: enough for 1080p H.264 in software without taking every core from the shell. */
constexpr int kDecoderThreads = 4;
/** The sound plays as stereo at most (Java Sound's lines); FFmpeg downmixes more channels. */
constexpr int kMaxChannels = 2;

int interrupted(void* opaque) { return static_cast<std::atomic<bool>*>(opaque)->load() ? 1 : 0; }

struct Input {
    AVFormatContext* format = nullptr;
    int64_t lastUs = INT64_MIN;
    bool ended = false;
};

struct Decoder {
    int input = -1;
    int stream = -1;
    AVRational timeBase{1, 1};
    AVCodecContext* codec = nullptr;
    AVFrame* frame = nullptr;
    int64_t nextPts = AV_NOPTS_VALUE;
};
}  // namespace

struct TrailerDecoder::Impl {
    std::vector<Input> inputs;
    int64_t originUs = 0;
    Decoder video;
    Decoder audio;
    SwsContext* sws = nullptr;
    SwrContext* swr = nullptr;
    int swrFormat = -1;
    int swrRate = 0;
    AVChannelLayout swrLayout{};

    ~Impl() {
        sws_freeContext(sws);
        swr_free(&swr);
        av_channel_layout_uninit(&swrLayout);
        for (Decoder* d : {&video, &audio}) {
            av_frame_free(&d->frame);
            avcodec_free_context(&d->codec);
        }
        for (Input& in : inputs) avformat_close_input(&in.format);
    }

    bool openDecoder(Decoder& d, bool isVideo, std::string& error) {
        AVStream* stream = inputs[d.input].format->streams[d.stream];
        const AVCodec* codec = avcodec_find_decoder(stream->codecpar->codec_id);
        if (!codec) {
            error = std::string("no decoder for ") + avcodec_get_name(stream->codecpar->codec_id);
            return false;
        }
        d.codec = avcodec_alloc_context3(codec);
        d.frame = av_frame_alloc();
        if (!d.codec || !d.frame) {
            error = "out of memory";
            return false;
        }
        int result = avcodec_parameters_to_context(d.codec, stream->codecpar);
        if (result >= 0) {
            d.codec->pkt_timebase = stream->time_base;
            if (isVideo) {
                d.codec->thread_count = std::max(1, std::min<int>(kDecoderThreads, static_cast<int>(std::thread::hardware_concurrency())));
                d.codec->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
            }
            result = avcodec_open2(d.codec, codec, nullptr);
        }
        if (result < 0) {
            error = std::string(isVideo ? "video" : "audio") + " decoder: " + TrailerDecoder::describe(result);
            return false;
        }
        d.timeBase = stream->time_base;
        return true;
    }

    int64_t toUs(int64_t ts, AVRational timeBase) const { return av_rescale_q(ts, timeBase, AVRational{1, AV_TIME_BASE}) - originUs; }

    int64_t receive(Decoder& d, int& error) {
        error = 0;
        if (!d.codec) return kEnd;
        const int result = avcodec_receive_frame(d.codec, d.frame);
        if (result == AVERROR(EAGAIN) || result == AVERROR_INVALIDDATA) return kNeedInput;
        if (result == AVERROR_EOF) return kEnd;
        if (result < 0) {
            error = result;
            return kEnd;
        }
        int64_t pts = d.frame->best_effort_timestamp;
        if (pts == AV_NOPTS_VALUE) pts = d.nextPts == AV_NOPTS_VALUE ? 0 : d.nextPts;
        d.nextPts = d.frame->duration > 0 ? pts + d.frame->duration : AV_NOPTS_VALUE;
        return toUs(pts, d.timeBase);
    }

    static int send(Decoder& d, AVPacket* packet) {
        const int result = d.codec ? avcodec_send_packet(d.codec, packet) : 0;
        TrailerDecoder::freePacket(packet);
        // A damaged packet costs a picture, not the trailer; a second end of input is no error
        if (result == AVERROR_INVALIDDATA || result == AVERROR_EOF) return 0;
        return result < 0 ? result : 0;
    }

    static void flush(Decoder& d) {
        if (d.codec) avcodec_flush_buffers(d.codec);
        d.nextPts = AV_NOPTS_VALUE;
    }
};

TrailerDecoder::TrailerDecoder() : impl_(std::make_unique<Impl>()) {}
TrailerDecoder::~TrailerDecoder() = default;

std::string TrailerDecoder::describe(int error) {
    char text[AV_ERROR_MAX_STRING_SIZE]{};
    av_strerror(error, text, sizeof(text));
    return text;
}

bool TrailerDecoder::open(const std::vector<std::string>& urls, std::string& error) {
    if (urls.empty() || urls.size() > 2) {
        error = "one or two inputs";
        return false;
    }
    // As the stream decoder does (ffmpeg_video_decoder.cpp): FFmpeg's notices about every segment it opens stay out of the log
    av_log_set_level(AV_LOG_ERROR);
    for (const std::string& url : urls) {
        if (url.rfind("https://", 0) != 0) {
            error = "only HTTPS trailers are played";
            return false;
        }
        AVFormatContext* format = avformat_alloc_context();
        if (!format) {
            error = "out of memory";
            return false;
        }
        format->interrupt_callback.callback = interrupted;
        format->interrupt_callback.opaque = &aborted_;
        AVDictionary* options = nullptr;
        av_dict_set(&options, "protocol_whitelist", kProtocols, 0);
        av_dict_set_int(&options, "rw_timeout", kReadTimeoutUs, 0);
        int result = avformat_open_input(&format, url.c_str(), nullptr, &options);
        av_dict_free(&options);
        if (result < 0) {
            error = "open: " + describe(result);
            return false;
        }
        impl_->inputs.push_back(Input{format});
        result = avformat_find_stream_info(format, nullptr);
        if (result < 0) {
            error = "stream info: " + describe(result);
            return false;
        }
    }
    int64_t origin = AV_NOPTS_VALUE;
    int64_t duration = 0;
    for (int i = 0; i < static_cast<int>(impl_->inputs.size()); ++i) {
        AVFormatContext* format = impl_->inputs[i].format;
        if (impl_->video.stream < 0) {
            const int stream = av_find_best_stream(format, AVMEDIA_TYPE_VIDEO, -1, -1, nullptr, 0);
            if (stream >= 0) impl_->video = Decoder{i, stream};
        }
        if (impl_->audio.stream < 0) {
            const int stream = av_find_best_stream(format, AVMEDIA_TYPE_AUDIO, -1, -1, nullptr, 0);
            if (stream >= 0) impl_->audio = Decoder{i, stream};
        }
        if (format->start_time != AV_NOPTS_VALUE) origin = origin == AV_NOPTS_VALUE ? format->start_time : std::min(origin, format->start_time);
        if (format->duration > 0) duration = std::max(duration, format->duration);
    }
    if (impl_->video.stream < 0) {
        error = "no video stream";
        return false;
    }
    for (int i = 0; i < static_cast<int>(impl_->inputs.size()); ++i) {
        AVFormatContext* format = impl_->inputs[i].format;
        for (unsigned s = 0; s < format->nb_streams; ++s) {
            const bool used = (impl_->video.input == i && impl_->video.stream == static_cast<int>(s)) ||
                              (impl_->audio.input == i && impl_->audio.stream == static_cast<int>(s));
            format->streams[s]->discard = used ? AVDISCARD_DEFAULT : AVDISCARD_ALL;
        }
    }
    impl_->originUs = origin == AV_NOPTS_VALUE ? 0 : origin;
    if (!impl_->openDecoder(impl_->video, true, error)) return false;
    // A trailer whose sound cannot be decoded still plays its picture
    if (impl_->audio.stream >= 0) {
        std::string audioError;
        if (!impl_->openDecoder(impl_->audio, false, audioError)) {
            avcodec_free_context(&impl_->audio.codec);
            av_frame_free(&impl_->audio.frame);
            impl_->inputs[impl_->audio.input].format->streams[impl_->audio.stream]->discard = AVDISCARD_ALL;
            impl_->audio = Decoder{};
        }
    }
    AVFormatContext* videoFormat = impl_->inputs[impl_->video.input].format;
    AVStream* videoStream = videoFormat->streams[impl_->video.stream];
    info_.width = impl_->video.codec->width;
    info_.height = impl_->video.codec->height;
    if (info_.width <= 0 || info_.height <= 0) {
        error = "video without a size";
        return false;
    }
    const AVRational sar = av_guess_sample_aspect_ratio(videoFormat, videoStream, nullptr);
    info_.pixelAspect = sar.num > 0 && sar.den > 0 ? av_q2d(sar) : 1.0;
    info_.durationUs = duration;
    if (impl_->audio.codec) {
        info_.audioRate = impl_->audio.codec->sample_rate;
        info_.audioChannels = std::min(kMaxChannels, std::max(1, impl_->audio.codec->ch_layout.nb_channels));
    }
    return true;
}

int TrailerDecoder::read(AVPacket** packet, bool& video, int64_t& ptsUs) {
    while (true) {
        Input* next = nullptr;
        int index = -1;
        for (int i = 0; i < static_cast<int>(impl_->inputs.size()); ++i) {
            Input& in = impl_->inputs[i];
            if (!in.ended && (!next || in.lastUs < next->lastUs)) {
                next = &in;
                index = i;
            }
        }
        if (!next) return 0;
        AVPacket* read = av_packet_alloc();
        if (!read) return AVERROR(ENOMEM);
        const int result = av_read_frame(next->format, read);
        if (result == AVERROR_EOF) {
            av_packet_free(&read);
            next->ended = true;
            continue;
        }
        if (result < 0) {
            av_packet_free(&read);
            if (result == AVERROR(EAGAIN)) continue;
            return result;
        }
        const bool isVideo = impl_->video.input == index && impl_->video.stream == read->stream_index;
        const bool isAudio = impl_->audio.input == index && impl_->audio.stream == read->stream_index;
        if (!isVideo && !isAudio) {
            av_packet_free(&read);
            continue;
        }
        const AVRational timeBase = next->format->streams[read->stream_index]->time_base;
        const int64_t order = read->dts != AV_NOPTS_VALUE ? read->dts : read->pts;
        if (order != AV_NOPTS_VALUE) next->lastUs = impl_->toUs(order, timeBase);
        const int64_t pts = read->pts != AV_NOPTS_VALUE ? read->pts : read->dts;
        ptsUs = pts != AV_NOPTS_VALUE ? impl_->toUs(pts, timeBase) : std::max<int64_t>(0, next->lastUs);
        video = isVideo;
        *packet = read;
        return 1;
    }
}

bool TrailerDecoder::seek(int64_t us) {
    bool ok = true;
    const int64_t target = us + impl_->originUs;
    for (Input& in : impl_->inputs) {
        int result = avformat_seek_file(in.format, -1, INT64_MIN, target, target, 0);
        if (result < 0) result = av_seek_frame(in.format, -1, target, AVSEEK_FLAG_BACKWARD);
        ok = ok && result >= 0;
        in.ended = false;
        in.lastUs = INT64_MIN;
    }
    return ok;
}

int TrailerDecoder::sendVideo(AVPacket* packet) { return Impl::send(impl_->video, packet); }
int64_t TrailerDecoder::receiveVideo(int& error) { return impl_->receive(impl_->video, error); }
void TrailerDecoder::flushVideo() { Impl::flush(impl_->video); }
int TrailerDecoder::sendAudio(AVPacket* packet) { return Impl::send(impl_->audio, packet); }
int64_t TrailerDecoder::receiveAudio(int& error) { return impl_->receive(impl_->audio, error); }

void TrailerDecoder::flushAudio() {
    Impl::flush(impl_->audio);
    swr_free(&impl_->swr);
}

bool TrailerDecoder::copyVideo(uint8_t* destination, int rowBytes) {
    const AVFrame* frame = impl_->video.frame;
    if (!frame || frame->width <= 0 || !destination || rowBytes < info_.width * 4) return false;
    impl_->sws = sws_getCachedContext(impl_->sws, frame->width, frame->height, static_cast<AVPixelFormat>(frame->format),
                                      info_.width, info_.height, AV_PIX_FMT_BGRA, SWS_BILINEAR, nullptr, nullptr, nullptr);
    if (!impl_->sws) return false;
    // HD trailers that do not say are BT.709, as players assume; swscale would take BT.601
    int colorspace = frame->height >= 720 ? SWS_CS_ITU709 : SWS_CS_ITU601;
    if (frame->colorspace == AVCOL_SPC_BT709) colorspace = SWS_CS_ITU709;
    else if (frame->colorspace == AVCOL_SPC_BT470BG || frame->colorspace == AVCOL_SPC_SMPTE170M) colorspace = SWS_CS_ITU601;
    sws_setColorspaceDetails(impl_->sws, sws_getCoefficients(colorspace), frame->color_range == AVCOL_RANGE_JPEG ? 1 : 0,
                             sws_getCoefficients(SWS_CS_DEFAULT), 1, 0, 1 << 16, 1 << 16);
    uint8_t* planes[4] = {destination, nullptr, nullptr, nullptr};
    int strides[4] = {rowBytes, 0, 0, 0};
    return sws_scale(impl_->sws, frame->data, frame->linesize, 0, frame->height, planes, strides) > 0;
}

int TrailerDecoder::copyAudio(uint8_t* destination, int capacity) {
    const AVFrame* frame = impl_->audio.frame;
    if (!frame || frame->nb_samples <= 0 || info_.audioChannels <= 0) return 0;
    if (!impl_->swr || impl_->swrFormat != frame->format || impl_->swrRate != frame->sample_rate ||
        av_channel_layout_compare(&impl_->swrLayout, &frame->ch_layout) != 0) {
        swr_free(&impl_->swr);
        AVChannelLayout out{};
        av_channel_layout_default(&out, info_.audioChannels);
        const int result = swr_alloc_set_opts2(&impl_->swr, &out, AV_SAMPLE_FMT_S16, info_.audioRate, &frame->ch_layout,
                                               static_cast<AVSampleFormat>(frame->format), frame->sample_rate, 0, nullptr);
        av_channel_layout_uninit(&out);
        if (result < 0 || swr_init(impl_->swr) < 0) {
            swr_free(&impl_->swr);
            return 0;
        }
        impl_->swrFormat = frame->format;
        impl_->swrRate = frame->sample_rate;
        av_channel_layout_uninit(&impl_->swrLayout);
        av_channel_layout_copy(&impl_->swrLayout, &frame->ch_layout);
    }
    const int frameBytes = 2 * info_.audioChannels;
    uint8_t* planes[1] = {destination};
    const int samples = swr_convert(impl_->swr, planes, capacity / frameBytes,
                                    const_cast<const uint8_t**>(frame->extended_data), frame->nb_samples);
    return samples > 0 ? samples * frameBytes : 0;
}

void TrailerDecoder::freePacket(AVPacket* packet) {
    if (packet) av_packet_free(&packet);
}
