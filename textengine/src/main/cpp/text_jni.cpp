// The words in a picture, read by Tesseract from pixels the app hands over. No files, no network.
#include <jni.h>

#include <memory>
#include <string>
#include <vector>

#include <tesseract/baseapi.h>
#include <tesseract/ocrclass.h>
#include <allheaders.h>

namespace {
std::string words(const char *data, int size, const char *language, const uint32_t *argb, int w, int h, int millis) {
    // Both libraries talk to stderr about image formats this build leaves out on purpose.
    setMsgSeverity(L_SEVERITY_NONE);
    tesseract::TessBaseAPI api;
    api.SetVariable("debug_file", "/dev/null");
    // The language comes from memory, so nothing has to be unpacked to disk first.
    if (api.Init(data, size, language, tesseract::OEM_LSTM_ONLY, nullptr, 0, nullptr, nullptr, false, nullptr) != 0) {
        return "\x01";
    }
    std::vector<uint8_t> grey(static_cast<size_t>(w) * h);
    for (size_t i = 0; i < grey.size(); i++) {
        const uint32_t p = argb[i], a = p >> 24, r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
        // Over white, because a see-through background is what a cut-out screenshot has.
        grey[i] = static_cast<uint8_t>(((r * 77 + g * 151 + b * 28) / 256 * a + 255 * (255 - a)) / 255);
    }
    api.SetPageSegMode(tesseract::PSM_AUTO);
    api.SetImage(grey.data(), w, h, 1, w);
    tesseract::ETEXT_DESC watch;
    watch.set_deadline_msecs(millis);
    if (api.Recognize(&watch) != 0) return "\x02";
    std::unique_ptr<char[]> text(api.GetUTF8Text());
    return text ? std::string(text.get()) : std::string();
}
}  // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_dev_fonebrew_textengine_TextEngine_read(JNIEnv *env, jclass, jbyteArray data, jstring language,
                                             jintArray pixels, jint w, jint h, jint millis) {
    if (w <= 0 || h <= 0 || env->GetArrayLength(pixels) < static_cast<jlong>(w) * h) return nullptr;
    const char *lang = env->GetStringUTFChars(language, nullptr);
    jbyte *d = env->GetByteArrayElements(data, nullptr);
    jint *p = env->GetIntArrayElements(pixels, nullptr);
    std::string out = "\x01";
    if (lang && d && p) {
        out = words(reinterpret_cast<const char *>(d), env->GetArrayLength(data), lang,
                    reinterpret_cast<const uint32_t *>(p), w, h, millis);
    }
    if (p) env->ReleaseIntArrayElements(pixels, p, JNI_ABORT);
    if (d) env->ReleaseByteArrayElements(data, d, JNI_ABORT);
    if (lang) env->ReleaseStringUTFChars(language, lang);
    // Bytes, not a jstring: NewStringUTF takes Java's modified UTF-8, and a stray character would abort.
    jbyteArray r = env->NewByteArray(static_cast<jsize>(out.size()));
    if (r) env->SetByteArrayRegion(r, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte *>(out.data()));
    return r;
}
