// SPDX-License-Identifier: GPL-3.0-or-later
// The app's llama.cpp bridge (core-engine/src/main/cpp/llama_jni.cpp) as plain C, for Swift.
#ifndef FB_LLAMA_H
#define FB_LLAMA_H
#include <stdbool.h>
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

typedef struct {
    float temperature, top_p, min_p, repeat_penalty;
    int32_t top_k, max_tokens;
    const char *load_path, *save_path, *grammar;   // each may be NULL
} fb_ask;

/// A piece of the answer, always whole UTF-8 characters, not ended by a zero.
typedef void (*fb_piece)(void *who, const char *text, int32_t length, float logprob, float entropy);

/// Loads a model file. 0 when it can't. [gpu] puts it on the graphics chip, where iOS lets only the app in front work.
int64_t fb_load(const char *path, int32_t context, bool gpu);
void fb_free(int64_t handle);
void fb_stop(int64_t handle);
int32_t fb_count(int64_t handle, const char *text, int32_t length);
/// Blocks until the answer is over. Returns what went wrong, to be freed with fb_release, or NULL.
char *fb_generate(int64_t handle, const char *const *roles, const char *const *contents, int32_t count, fb_ask ask, void *who, fb_piece piece);
void fb_release(char *text);
/// While the app isn't in front, an answer on the graphics chip waits where it is.
void fb_hold(bool on);

#ifdef __cplusplus
}
#endif
#endif
