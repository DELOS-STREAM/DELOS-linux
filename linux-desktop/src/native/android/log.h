#pragma once

#include <stdio.h>

#define ANDROID_LOG_INFO 4
#define ANDROID_LOG_ERROR 6

// simplejni's informational STUN log contains the user's address.
static inline int __android_log_print(int priority, const char* tag, const char* format, ...) {
    (void)format;
    return priority >= ANDROID_LOG_ERROR ? fprintf(stderr, "[%s] native request failed\n", tag) : 0;
}
