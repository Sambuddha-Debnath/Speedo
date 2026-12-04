// JNI bridge between Speedo (Kotlin) and whisper.cpp: load a model, turn 16 kHz mono audio into text.
#include <jni.h>
#include <string>
#include "whisper.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "SpeedoSTT", __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr))
#endif

namespace {
void quiet(enum ggml_log_level, const char *, void *) {}
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_speedo_stt_Whisper_nativeLoad(JNIEnv *env, jclass, jstring path) {
    whisper_log_set(quiet, nullptr);
    const char *p = env->GetStringUTFChars(path, nullptr);
    auto cp = whisper_context_default_params();
    cp.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(p, cp);
    if (!ctx) LOGI("load failed: %s", p);
    env->ReleaseStringUTFChars(path, p);
    return reinterpret_cast<jlong>(ctx);
}

JNIEXPORT void JNICALL
Java_com_speedo_stt_Whisper_nativeFree(JNIEnv *, jclass, jlong h) {
    auto *ctx = reinterpret_cast<whisper_context *>(h);
    if (ctx) whisper_free(ctx);
}

/** Text spoken in [pcm] (16 kHz mono floats, -1..1). [hint] nudges spelling (place names, "Speedo"). */
JNIEXPORT jbyteArray JNICALL
Java_com_speedo_stt_Whisper_nativeTranscribe(JNIEnv *env, jclass, jlong h, jfloatArray pcm, jint threads, jstring hint) {
    auto *ctx = reinterpret_cast<whisper_context *>(h);
    if (!ctx) return nullptr;
    auto wp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wp.n_threads = threads;
    wp.print_progress = false;
    wp.print_realtime = false;
    wp.print_special = false;
    wp.print_timestamps = false;
    wp.no_timestamps = true;
    wp.single_segment = false;
    wp.translate = false;
    wp.language = "en";
    wp.suppress_blank = true;
    wp.no_context = true;
    std::string prompt;
    if (hint) {
        const char *c = env->GetStringUTFChars(hint, nullptr);
        prompt = c ? c : "";
        env->ReleaseStringUTFChars(hint, c);
        if (!prompt.empty()) wp.initial_prompt = prompt.c_str();
    }
    jsize n = env->GetArrayLength(pcm);
    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    int rc = whisper_full(ctx, wp, data, n);
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
    if (rc != 0) { LOGI("whisper_full failed: %d", rc); return nullptr; }
    std::string out;
    int segs = whisper_full_n_segments(ctx);
    for (int i = 0; i < segs; i++) out += whisper_full_get_segment_text(ctx, i);
    jbyteArray a = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(a, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return a;
}

} // extern "C"
