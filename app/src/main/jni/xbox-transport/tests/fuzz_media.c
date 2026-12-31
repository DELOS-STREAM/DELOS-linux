// libFuzzer: what a hostile or broken sender can do to the video and RTCP readers (xs_rtp.c, xs_h264.c, xs_rate.c). The input is a script: packets with
// headers that nearly fit, raw bytes, time that passes, and the owner's own calls. Every packet has a buffer of exactly its size. tools/xbox/fuzz-transport.sh
#include "../xs_h264.h"
#include "../xs_rate.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define MUST(condition) do { if (!(condition)) { fprintf(stderr, "broken: %s (line %d)\n", #condition, __LINE__); abort(); } } while (0)

typedef struct { const uint8_t *at; size_t left; } script;
static uint8_t byte(script *s) { if (s->left == 0) return 0; s->left--; return *s->at++; }
static uint16_t two(script *s) { const uint8_t high = byte(s); return (uint16_t)(high << 8 | byte(s)); }

static xs_video video;
static xs_h264 frame;
static uint8_t *payloads;
static uint32_t number;
static uint64_t whole;
static bool open;

static void on_payload(void *user, const uint8_t *payload, size_t size, bool first) {
    (void)user;
    MUST(first != open && size > 0 && size <= XS_VIDEO_PAYLOAD);
    open = true;
    if (first) xs_h264_begin(&frame);
    xs_h264_add(&frame, payload, size);
}

static void on_frame(void *user, bool complete, uint32_t n, uint32_t timestamp, int64_t first, int64_t last) {
    (void)user; (void)timestamp;
    MUST(open && (int32_t)(n - number) > 0 && first <= last);
    open = false;
    number = n;
    if (complete) whole++;
    if (!complete) MUST(video.wants_keyframe);
    if (!complete || !xs_h264_complete(&frame)) return;
    // What the decoder's thread reads
    MUST(frame.size <= frame.capacity && frame.size > 4 && !memcmp(frame.picture, "\0\0\0\1", 4));
    if (!frame.idr) return;
    xs_sps sps;
    if (xs_sps_parse(frame.sps.data + 4, frame.sps.size - 4, &sps)) MUST(sps.width > 0 && sps.width <= 16384 && sps.height > 0 && sps.height <= 32768);
}

int LLVMFuzzerTestOneInput(const uint8_t *data, size_t size) {
    script s = {data, size};
    if (!payloads) payloads = malloc((size_t)XS_VIDEO_WINDOW * XS_VIDEO_PAYLOAD);
    xs_video_init(&video);
    xs_h264_init(&frame);
    video.sink = (xs_video_sink){on_payload, on_frame, NULL, payloads};
    number = 0;
    whole = 0;
    open = false;
    xs_source source = {.ssrc = 42, .clock_rate = 90000};
    xs_round_trip trip = {0};
    xs_rate rate;
    xs_rate_init(&rate, 20000000, true, size & 1);
    video.keyframe_at_gap = size & 2;
    int64_t now = 1000, asked = INT64_MIN / 2;
    uint16_t sequence = two(&s);
    uint32_t timestamp = (uint32_t)two(&s) << 16 | two(&s);
    while (s.left > 0) {
        const uint8_t what = byte(&s);
        switch (what & 15) {
            case 12: now += two(&s); xs_video_tick(&video, now); break;
            case 13: {
                uint16_t missing[128];
                const size_t count = xs_video_nacks(&video, missing, 1 + (what >> 4) * 8, now);
                MUST(count <= 1u + (what >> 4) * 8u);
                uint8_t out[1100];
                MUST(xs_rtcp_nack(out, sizeof(out), 42, missing, count) <= sizeof(out));
                break;
            }
            case 14: if (what & 16) xs_video_restart(&video); else xs_video_round_trip(&video, two(&s), byte(&s)); break;
            case 15: { // RTCP of type 207, or the reports we write
                if (what & 16) {
                    uint8_t *report = malloc(200);
                    MUST(xs_rtcp_receiver_report(report, 200, &source, 1, now) <= 200);
                    free(report);
                    xs_source_sender_report(&source, two(&s), two(&s), now);
                    break;
                }
                size_t length = byte(&s);
                if (length > s.left) length = s.left;
                uint8_t *exact = malloc(length ? length : 1);
                memcpy(exact, s.at, length);
                s.at += length; s.left -= length;
                xs_round_trip_report(&trip, exact, length, now * 1000);
                MUST(xs_round_trip_ms(&trip, now * 1000) >= -1);
                free(exact);
                break;
            }
            default: { // a packet; mostly the next one of the stream
                size_t length = what & 8 ? 12 + (size_t)two(&s) % 1600 : 12 + (size_t)byte(&s);
                uint8_t *exact = malloc(length);
                memset(exact, (what & 8) ? 0x41 : 0, length);
                exact[0] = 0x80;
                exact[1] = (uint8_t)(what & 1 ? 0xFF : 0x7F);
                if (what & 2) { const int8_t jump = (int8_t)byte(&s); sequence = (uint16_t)(sequence + (jump < 0 ? jump * 97 : jump)); }
                if (what & 4) timestamp += (uint32_t)byte(&s) * 1500;
                if (what & 64) exact[0] = byte(&s);
                exact[2] = (uint8_t)(sequence >> 8); exact[3] = (uint8_t)sequence;
                for (int i = 0; i < 4; i++) exact[4 + i] = (uint8_t)(timestamp >> (24 - 8 * i));
                exact[11] = 42;
                size_t given = length - 12 < s.left ? length - 12 : s.left;
                if (what & 8 && given > 24) given = 24;
                memcpy(exact + 12, s.at, given);
                s.at += given; s.left -= given;
                xs_rtp_packet p;
                if (xs_rtp_parse(exact, length, &p)) {
                    MUST(p.payload >= exact + 12 && p.payload + p.payload_size <= exact + length);
                    xs_source_packet(&source, &p, now);
                    if (what & 32 && xs_rtx_unwrap(&p, 127)) xs_round_trip_repair(&trip, xs_video_repair_ms(&video, p.sequence, now), now * 1000);
                    xs_video_packet(&video, &p, length, now);
                }
                free(exact);
                sequence++;
                if (what & 128) now += 4;
            }
        }
        MUST((uint32_t)(video.highest + 1 - video.next) <= XS_VIDEO_WINDOW || !video.started);
        MUST(video.totals.frames == whole && video.totals.keyframes <= whole);
        if (xs_video_keyframe_due(&video, now)) { MUST(now - asked >= XS_VIDEO_KEYFRAME_AGAIN_MS); asked = now; }
        const uint32_t bits = xs_rate_second(&rate, (uint32_t)video.totals.packets, (uint32_t)video.totals.packets_lost, (uint32_t)video.totals.packets_recovered);
        MUST(bits >= XS_RATE_LEAST && bits <= 20000000);
    }
    xs_video_restart(&video);
    MUST(!open);
    xs_h264_free(&frame);
    return 0;
}
