// SPDX-License-Identifier: GPL-3.0-or-later
// As much of Java's native interface as llama_jni.cpp uses, over plain C++, so the iPhone runs the same bridge.
#pragma once
#include <cstdarg>
#include <cstdint>
#include <cstring>
#include <functional>
#include <memory>
#include <string>
#include <vector>

typedef int32_t jint; typedef int64_t jlong; typedef float jfloat; typedef int8_t jbyte; typedef int32_t jsize; typedef uint8_t jboolean;

struct _jobject {
    virtual ~_jobject() = default;
    std::string bytes; std::vector<float> floats; std::vector<_jobject *> items;
    std::function<void(const char *, int32_t, float, float)> token; std::function<void(const std::string &)> error;
};
typedef _jobject *jobject; typedef jobject jclass; typedef jobject jstring; typedef jobject jbyteArray; typedef jobject jfloatArray; typedef jobject jobjectArray;
typedef const char *jmethodID;

struct JNIEnv {
    std::vector<std::unique_ptr<_jobject>> made;
    jobject make(std::string b = "") { made.push_back(std::make_unique<_jobject>()); made.back()->bytes = std::move(b); return made.back().get(); }

    const char *GetStringUTFChars(jstring s, jboolean *) { return s->bytes.c_str(); }
    void ReleaseStringUTFChars(jstring, const char *) {}
    jstring NewStringUTF(const char *s) { return make(s); }
    jsize GetArrayLength(jobject a) { return static_cast<jsize>(a->items.empty() ? (a->floats.empty() ? a->bytes.size() : a->floats.size()) : a->items.size()); }
    void GetByteArrayRegion(jbyteArray a, jsize at, jsize n, jbyte *to) { std::memcpy(to, a->bytes.data() + at, static_cast<size_t>(n)); }
    jbyteArray NewByteArray(jsize n) { return make(std::string(static_cast<size_t>(n), '\0')); }
    void SetByteArrayRegion(jbyteArray a, jsize at, jsize n, const jbyte *from) { std::memcpy(&a->bytes[static_cast<size_t>(at)], from, static_cast<size_t>(n)); }
    jfloat *GetFloatArrayElements(jfloatArray a, jboolean *) { return a->floats.data(); }
    void ReleaseFloatArrayElements(jfloatArray, jfloat *, jint) {}
    jobject GetObjectArrayElement(jobjectArray a, jsize i) { return a->items[static_cast<size_t>(i)]; }
    jclass GetObjectClass(jobject o) { return o; }
    jmethodID GetMethodID(jclass, const char *name, const char *) { return name; }
    /// What a piece was held in is let go at once, so a long answer doesn't grow; the caller's own objects aren't in [made].
    void DeleteLocalRef(jobject o) { while (!made.empty() && made.back().get() == o) { made.pop_back(); return; } }
    jboolean ExceptionCheck() { return 0; }
    void ExceptionClear() {}
    void CallVoidMethod(jobject sink, jmethodID m, ...) {
        va_list a; va_start(a, m);
        if (!std::strcmp(m, "onToken")) {
            auto *b = va_arg(a, jobject); float p = static_cast<float>(va_arg(a, double)), e = static_cast<float>(va_arg(a, double));
            sink->token(b->bytes.data(), static_cast<int32_t>(b->bytes.size()), p, e);
        } else if (!std::strcmp(m, "onError")) sink->error(va_arg(a, jobject)->bytes);
        va_end(a);
    }
};
#define JNIEXPORT
#define JNICALL
