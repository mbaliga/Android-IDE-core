// SPDX-License-Identifier: GPL-3.0-or-later
#include "include/fb_llama.h"
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdlib>
#include <mutex>
#include <thread>
#ifdef __APPLE__
#include <sys/sysctl.h>
#endif
#include "llama.h"

namespace fb {
std::atomic<bool> gpu{false}, held{false}, stopped{false};

llama_model *load(const char *path, llama_model_params p) {
    p.n_gpu_layers = gpu.load() ? 999 : 0;
    return llama_model_load_from_file(path, p);
}
int quick_cores() {
#ifdef __APPLE__
    int n = 0; size_t s = sizeof n;
    if (sysctlbyname("hw.perflevel0.physicalcpu", &n, &s, nullptr, 0) == 0 && n > 0) return std::clamp(n, 2, 6);
#endif
    return 4;
}
llama_context *context(llama_model *m, llama_context_params p) {
    p.n_threads = p.n_threads_batch = quick_cores();
    p.offload_kqv = gpu.load();
    return llama_init_from_model(m, p);
}
int32_t decode(llama_context *c, llama_batch b) {
    // iOS ends an app that asks the graphics chip for work while it isn't in front, so the answer waits here.
    while (gpu.load() && held.load() && !stopped.load()) std::this_thread::sleep_for(std::chrono::milliseconds(50));
    return llama_decode(c, b);
}
}

#define llama_model_load_from_file fb::load
#define llama_init_from_model fb::context
#define llama_decode fb::decode
#include "../../core-engine/src/main/cpp/llama_jni.cpp"
#undef llama_model_load_from_file
#undef llama_init_from_model
#undef llama_decode

static _jobject text(const char *s, size_t n) { _jobject o; o.bytes.assign(s, n); return o; }

extern "C" int64_t fb_load(const char *path, int32_t context, bool gpu) {
    fb::gpu = gpu; JNIEnv env; auto p = text(path, strlen(path));
    return Java_dev_fonebrew_inference_LlamaCppEngine_nativeLoadModel(&env, nullptr, &p, context);
}
extern "C" void fb_free(int64_t h) { Java_dev_fonebrew_inference_LlamaCppEngine_nativeFree(nullptr, nullptr, h); }
extern "C" void fb_stop(int64_t h) { fb::stopped = true; Java_dev_fonebrew_inference_LlamaCppEngine_nativeRequestStop(nullptr, nullptr, h); }
extern "C" void fb_hold(bool on) { fb::held = on; }
extern "C" void fb_release(char *s) { free(s); }
extern "C" int32_t fb_count(int64_t h, const char *s, int32_t n) {
    JNIEnv env; auto t = text(s, static_cast<size_t>(n));
    return Java_dev_fonebrew_inference_LlamaCppEngine_nativeCountTokens(&env, nullptr, h, &t);
}
extern "C" char *fb_generate(int64_t h, const char *const *roles, const char *const *contents, int32_t count, fb_ask ask, void *who, fb_piece piece) {
    fb::stopped = false;
    JNIEnv env; std::vector<_jobject> r, c; _jobject rs, cs, args, sink;
    for (int32_t i = 0; i < count; ++i) { r.push_back(text(roles[i], strlen(roles[i]))); c.push_back(text(contents[i], strlen(contents[i]))); }
    for (auto &x : r) rs.items.push_back(&x);
    for (auto &x : c) cs.items.push_back(&x);
    args.floats = {ask.temperature, ask.top_p, static_cast<float>(ask.top_k), ask.min_p, ask.repeat_penalty, static_cast<float>(ask.max_tokens)};
    std::string wrong; bool failed = false;
    sink.token = [&](const char *t, int32_t n, float p, float e) { piece(who, t, n, p, e); };
    sink.error = [&](const std::string &m) { failed = true; wrong = m; };
    auto maybe = [&](const char *s) -> jstring { return s ? env.make(s) : nullptr; };
    jstring load = maybe(ask.load_path), save = maybe(ask.save_path), grammar = maybe(ask.grammar);
    Java_dev_fonebrew_inference_LlamaCppEngine_nativeGenerate(&env, nullptr, h, &rs, &cs, &args, &sink, load, save, grammar);
    return failed ? strdup(wrong.c_str()) : nullptr;
}
