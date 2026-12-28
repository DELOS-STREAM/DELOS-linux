// The secured transport of an Xbox stream (WebRTC: ICE, DTLS, SRTP, SCTP data channels), behind one header, so that the library under it
// (libdatachannel, xs_transport_ldc.cpp, the only file that includes it) can be replaced. This build only counts what arrives: there is
// no decoder, no audio output and no controller input.
//
// Order of use: create, offer, answer, remote candidates, then the events tell the rest. The functions may be called from any thread;
// events come from the transport's threads, one at a time, and must not call xs_destroy. Nothing here logs: descriptions, candidates
// and channel texts hold credentials and addresses.
#ifndef XS_TRANSPORT_H
#define XS_TRANSPORT_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "xs_rtp.h"

#ifdef __cplusplus
extern "C" {
#endif

typedef struct xs_transport xs_transport;

typedef enum {
    XS_CHECKING = 1,       // ICE looks for a path
    XS_PATH_FOUND = 2,     // ICE connected, the DTLS handshake runs
    XS_SECURED = 3,        // DTLS finished: media can flow
    XS_CONNECTED = 4,      // the data channels' association is up as well
    XS_DISCONNECTED = 5,
    XS_FAILED = 6,
    XS_CLOSED = 7
} xs_state;

// What arrived in the last second and since the start. Sent once a second from XS_SECURED on.
typedef struct {
    uint32_t second;         // 1, 2, 3 …
    uint32_t duration_ms;    // the real length of this second
    uint32_t frames;         // complete video frames in it
    uint32_t video_bytes;    // video RTP bytes in it
    uint32_t packets_lost;   // video packets given up in it
    uint32_t audio_packets;
    uint64_t audio_packets_total;
    uint64_t unknown_packets_total; // RTP of a payload type the answer did not name
    uint32_t keyframe_requests_total;
    uint32_t nacks_total;    // packets asked for again
    xs_video_totals video;
} xs_second;

typedef struct {
    void (*state)(void *user, xs_state state);
    // [candidate] is the text after "a="; NULL when all local candidates are known.
    void (*local_candidate)(void *user, const char *candidate, const char *mid);
    void (*channel_open)(void *user, const char *label);
    void (*channel_text)(void *user, const char *label, const char *text, size_t size);
    void (*second)(void *user, const xs_second *second);
} xs_events;

typedef struct {
    // Media sections of the offer (from "m=" on, with a=mid, without transport attributes): audio, then video
    const char *audio_section;
    const char *video_section;
    uint32_t bits_per_second; // asked for with REMB every second
    const char *bind_address; // NULL: every interface; the loop test binds to 127.0.0.1
} xs_config;

// Creates the peer and its four data channels: message, control, input and chat, in that order. NULL when that fails.
xs_transport *xs_create(const xs_config *config, const xs_events *events, void *user);

// Makes the offer and starts looking for local candidates. The text's size, or -1; only that much of [out] is written.
int xs_offer(xs_transport *transport, char *out, size_t capacity);

bool xs_set_answer(xs_transport *transport, const char *sdp);
bool xs_add_remote_candidate(xs_transport *transport, const char *candidate, const char *mid);

// Sends on an open data channel; false when it is not open or the send failed.
bool xs_send(xs_transport *transport, const char *label, const void *data, size_t size, bool text);

// The candidates of the path in use, as candidate texts; false before there is one.
bool xs_selected_path(xs_transport *transport, char *local, size_t local_size, char *remote, size_t remote_size);

// Closes the connection and frees everything; no event comes after it returned.
void xs_destroy(xs_transport *transport);

#ifdef __cplusplus
}
#endif

#endif
