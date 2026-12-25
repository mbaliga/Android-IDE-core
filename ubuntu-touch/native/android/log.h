/* SPDX-License-Identifier: GPL-3.0-or-later */
/* The two model files write their log the Android way. Here it goes to the error output, faults only. */
#pragma once
#include <cstdarg>
#include <cstdio>

enum { ANDROID_LOG_DEBUG = 3, ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR };

__attribute__((format(printf, 3, 4))) static inline int __android_log_print(int prio, const char *tag, const char *fmt, ...) {
    if (prio < ANDROID_LOG_WARN) return 0;
    va_list a;
    va_start(a, fmt);
    std::fprintf(stderr, "%s: ", tag);
    int n = std::vfprintf(stderr, fmt, a);
    std::fputc('\n', stderr);
    va_end(a);
    return n;
}
