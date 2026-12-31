// libFuzzer: the input channel (xs_input.c): what the server sends, and the loop against a channel that takes and refuses packets at will.
// tools/xbox/fuzz-transport.sh
#include "../xs_input.h"

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define MUST(condition) do { if (!(condition)) { fprintf(stderr, "broken: %s (line %d)\n", #condition, __LINE__); abort(); } } while (0)

typedef struct { uint32_t next; uint32_t refuse; uint16_t held[XS_INPUT_PADS]; uint16_t pressed[XS_INPUT_PADS]; } peer;

static bool take(void *user, const uint8_t *data, size_t size) {
    peer *p = user;
    p->refuse = p->refuse >> 1 | p->refuse << 31;
    if (p->refuse & 1) return false;
    MUST(size >= 15 && size <= XS_INPUT_MAX_PACKET);
    MUST((data[2] | data[3] << 8 | data[4] << 16 | (uint32_t)data[5] << 24) == p->next);
    MUST(p->next > 0 || data[0] == 8);
    p->next++;
    if (data[0] != 2) return true;
    MUST(size == 15 + 23 * (size_t)data[14]);
    for (size_t at = 15; at < size; at += 23) {
        MUST(data[at] < XS_INPUT_PADS);
        p->held[data[at]] = (uint16_t)(data[at + 1] | data[at + 2] << 8);
        p->pressed[data[at]] &= (uint16_t)~p->held[data[at]];
    }
    return true;
}

int LLVMFuzzerTestOneInput(const uint8_t *data, size_t size) {
    uint8_t *exact = malloc(size ? size : 1);
    memcpy(exact, data, size);
    xs_input_feedback f;
    xs_input_read(exact, size, &f);
    free(exact);

    xs_input in;
    xs_input_init(&in);
    peer p = {0};
    xs_pad pads[XS_INPUT_PADS] = {0};
    bool present[XS_INPUT_PADS] = {0};
    int64_t now = 1000000;
    for (size_t at = 0; at + 1 < size; at += 2) {
        const uint8_t what = data[at], value = data[at + 1];
        const int index = what >> 6;
        switch (what & 7) {
            case 0:
                present[index] = value & 1;
                xs_input_present(&in, index, value & 1);
                if (!(value & 1)) { pads[index] = (xs_pad){0}; p.held[index] = p.pressed[index] = 0; }
                break;
            case 1: case 2:
                if (!present[index]) break;
                p.pressed[index] |= (uint16_t)(1u << (value & 15)) & (uint16_t)~pads[index].buttons;
                pads[index].buttons ^= (uint16_t)(1u << (value & 15));
                xs_input_set(&in, index, &pads[index]);
                break;
            case 3: pads[index].left_x = (int16_t)(value << 8); xs_input_set(&in, index, &pads[index]); break;
            case 4: p.refuse = value == 255 ? 0xFFFFFFFFu : value * 0x01010101u; break;
            case 5: xs_input_pair(&in, value & 1); break;
            case 6: { const xs_picture_times times = {value, value, value, value, value}; xs_input_shown(&in, &times); break; }
            default: now += (int64_t)value * value * 16 + 1; break;
        }
        const xs_input_step step = xs_input_run(&in, now, take, &p);
        MUST(step.next_us > now && step.next_us <= now + XS_INPUT_HEARTBEAT_US);
    }
    // Left alone on a channel that works, the console ends with what the player holds, and has seen every press
    p.refuse = 0;
    for (int i = 0; i < 40; i++) now = xs_input_run(&in, now, take, &p).next_us;
    for (int i = 0; i < XS_INPUT_PADS; i++) if (present[i]) MUST(p.held[i] == pads[i].buttons && p.pressed[i] == 0);
    return 0;
}
