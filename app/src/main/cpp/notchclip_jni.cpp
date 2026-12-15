// JNI bridge between NotchClip (Kotlin) and whisper.cpp.
// Audio and transcript contents are never logged.
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <cstring>
#include <string>
#include <vector>

#include "whisper.h"
#include "ggml-backend.h"

#define TAG "NotchClipNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

struct Engine {
    whisper_context *ctx = nullptr;
    std::atomic<bool> abort{false};
    // Time limit for the current whisper_full call. Whisper can loop on music or noise
    // (repeated text, then up to five retries at higher temperature). Without a limit
    // that took minutes on a phone and left the app stuck on "Transcribing".
    std::chrono::steady_clock::time_point deadline{};
    std::atomic<bool> timed_out{false};
};

std::atomic<bool> g_backends_loaded{false};

void quiet_log(enum ggml_log_level level, const char *text, void *) {
    // Forward only warnings and errors. whisper.cpp never prints transcript text here
    // because print_realtime / print_progress are disabled.
    if (level >= GGML_LOG_LEVEL_WARN && text != nullptr) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "%s", text);
    }
}

bool abort_cb(void *user_data) {
    auto *engine = static_cast<Engine *>(user_data);
    if (engine->abort.load()) return true;
    if (std::chrono::steady_clock::now() > engine->deadline) {
        engine->timed_out.store(true);
        return true;
    }
    return false;
}

std::string jstring_to_std(JNIEnv *env, jstring s) {
    if (s == nullptr) return {};
    const char *chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

// whisper may emit partial UTF-8 sequences at token boundaries. NewStringUTF expects
// modified UTF-8, so invalid sequences are replaced to avoid aborting the VM.
jstring safe_new_string(JNIEnv *env, const std::string &in) {
    std::string out;
    out.reserve(in.size());
    size_t i = 0;
    const auto *s = reinterpret_cast<const unsigned char *>(in.data());
    while (i < in.size()) {
        unsigned char c = s[i];
        int len = 0;
        if (c < 0x80) len = 1;
        else if ((c >> 5) == 0x6) len = 2;
        else if ((c >> 4) == 0xE) len = 3;
        else if ((c >> 3) == 0x1E) len = 4;
        bool ok = len > 0 && i + len <= in.size();
        for (int k = 1; ok && k < len; ++k) ok = (s[i + k] >> 6) == 0x2;
        if (!ok || c == 0) { out += "\xEF\xBF\xBD"; i += 1; continue; }
        if (len == 4) {
            // Encode as surrogate pair in modified UTF-8 (CESU-8).
            uint32_t cp = ((c & 0x07) << 18) | ((s[i + 1] & 0x3F) << 12) | ((s[i + 2] & 0x3F) << 6) | (s[i + 3] & 0x3F);
            cp -= 0x10000;
            uint32_t hi = 0xD800 + (cp >> 10), lo = 0xDC00 + (cp & 0x3FF);
            for (uint32_t u : {hi, lo}) {
                out += static_cast<char>(0xE0 | (u >> 12));
                out += static_cast<char>(0x80 | ((u >> 6) & 0x3F));
                out += static_cast<char>(0x80 | (u & 0x3F));
            }
        } else {
            out.append(in, i, len);
        }
        i += len;
    }
    return env->NewStringUTF(out.c_str());
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_app_notchclip_transcribe_WhisperNative_initBackends(JNIEnv *env, jclass, jstring nativeLibDir) {
    if (g_backends_loaded.exchange(true)) return;
    whisper_log_set(quiet_log, nullptr);
    std::string dir = jstring_to_std(env, nativeLibDir);
    ggml_backend_load_all_from_path(dir.c_str());
    size_t n = ggml_backend_reg_count();
    for (size_t i = 0; i < n; ++i) {
        LOGI("backend: %s", ggml_backend_reg_name(ggml_backend_reg_get(i)));
    }
}

JNIEXPORT jstring JNICALL
Java_app_notchclip_transcribe_WhisperNative_systemInfo(JNIEnv *env, jclass) {
    return env->NewStringUTF(whisper_print_system_info());
}

JNIEXPORT jlong JNICALL
Java_app_notchclip_transcribe_WhisperNative_load(JNIEnv *env, jclass, jstring modelPath) {
    std::string path = jstring_to_std(env, modelPath);
    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = true;
    whisper_context *ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    if (ctx == nullptr) {
        LOGW("model load failed");
        return 0;
    }
    auto *engine = new Engine();
    engine->ctx = ctx;
    return reinterpret_cast<jlong>(engine);
}

JNIEXPORT void JNICALL
Java_app_notchclip_transcribe_WhisperNative_free(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr) return;
    if (engine->ctx) whisper_free(engine->ctx);
    delete engine;
}

JNIEXPORT void JNICALL
Java_app_notchclip_transcribe_WhisperNative_requestAbort(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine) engine->abort.store(true);
}

JNIEXPORT jboolean JNICALL
Java_app_notchclip_transcribe_WhisperNative_isMultilingual(JNIEnv *, jclass, jlong handle) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    return engine && engine->ctx && whisper_is_multilingual(engine->ctx) ? JNI_TRUE : JNI_FALSE;
}

/**
 * Transcribes 16 kHz mono float PCM. Returns an array of NativeSegment or null on failure.
 */
JNIEXPORT jobjectArray JNICALL
Java_app_notchclip_transcribe_WhisperNative_transcribe(
        JNIEnv *env, jclass, jlong handle, jfloatArray samples, jint nThreads, jint beamSize,
        jstring initialPrompt, jstring vadModelPath, jfloat vadThreshold, jboolean noFallback) {
    auto *engine = reinterpret_cast<Engine *>(handle);
    if (engine == nullptr || engine->ctx == nullptr) return nullptr;
    engine->abort.store(false);
    engine->timed_out.store(false);

    const jsize n = env->GetArrayLength(samples);
    {
        // Normal decoding takes a fraction of real time. 8 s plus 1.5x the audio length
        // leaves room for slow phones and still ends a runaway loop.
#ifndef NC_BUDGET_BASE_MS
#define NC_BUDGET_BASE_MS 8000
#define NC_BUDGET_PER_SAMPLE (1.5 / 16.0)
#endif
        const auto budget_ms = static_cast<long long>(NC_BUDGET_BASE_MS + NC_BUDGET_PER_SAMPLE * static_cast<double>(n));
        engine->deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(budget_ms);
    }
    std::vector<float> pcm(static_cast<size_t>(n));
    env->GetFloatArrayRegion(samples, 0, n, pcm.data());

    std::string prompt = jstring_to_std(env, initialPrompt);
    std::string vadPath = jstring_to_std(env, vadModelPath);

    const bool beam = beamSize > 1;
    whisper_full_params p = whisper_full_default_params(beam ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    p.n_threads = nThreads > 0 ? nThreads : 4;
    p.language = "en";
    p.detect_language = false;
    p.translate = false;
    p.no_context = true;          // context is passed explicitly through initial_prompt
    p.no_timestamps = false;
    p.single_segment = false;
    p.print_special = false;
    p.print_progress = false;
    p.print_realtime = false;
    p.print_timestamps = false;
    p.suppress_blank = true;
    p.suppress_nst = true;        // suppress non-speech tokens such as [Music]
    p.temperature = 0.0f;
    // Retry at higher temperature when decoding looks repetitive or unsure. Recovery passes
    // skip it: they mostly see music, where the retries cost seconds and produce nothing usable.
    p.temperature_inc = noFallback ? 0.0f : 0.2f;
    p.entropy_thold = 2.4f;
    p.logprob_thold = -1.0f;
    p.no_speech_thold = 0.6f;
    if (beam) {
        p.beam_search.beam_size = beamSize;
    } else {
        p.greedy.best_of = 5;
    }
    if (!prompt.empty()) p.initial_prompt = prompt.c_str();
    // Whisper always encodes a 30 s window (1500 frames, 50 per second). Sizing the window
    // to the audio actually passed in cuts encoder time roughly in proportion for short
    // clips. A 3 s margin covers padding the voice detector adds; the floor keeps very
    // short clips on a window size Whisper handles reliably.
#ifndef NC_FULL_AUDIO_CTX
    {
        const double seconds = static_cast<double>(n) / 16000.0;
        int ctx = static_cast<int>(seconds * 50.0) + 150;
        ctx = ((ctx + 63) / 64) * 64;
        if (ctx < 384) ctx = 384;
        if (ctx < 1500) p.audio_ctx = ctx;
    }
#endif
    if (!vadPath.empty()) {
        p.vad = true;
        p.vad_model_path = vadPath.c_str();
        p.vad_params = whisper_vad_default_params();
        p.vad_params.threshold = vadThreshold > 0.0f && vadThreshold < 1.0f ? vadThreshold : 0.45f;
        p.vad_params.min_speech_duration_ms = 200;
        p.vad_params.min_silence_duration_ms = 400;
        p.vad_params.speech_pad_ms = 200;
        p.vad_params.samples_overlap = 0.1f;
    }
    p.abort_callback = abort_cb;
    p.abort_callback_user_data = engine;

    int rc = whisper_full(engine->ctx, p, pcm.data(), static_cast<int>(pcm.size()));
    if (rc != 0) {
        // On a time-out, keep the segments finished before the limit; the rest is dropped.
        // A user cancel or a real failure returns null.
        const bool timed_out = engine->timed_out.load() && !engine->abort.load();
        LOGW("whisper_full stopped: %d (timed_out=%d)", rc, timed_out ? 1 : 0);
        if (!timed_out) return nullptr;
    }

    jclass segClass = env->FindClass("app/notchclip/transcribe/NativeSegment");
    if (segClass == nullptr) return nullptr;
    jmethodID ctor = env->GetMethodID(segClass, "<init>", "(JJLjava/lang/String;FF)V");
    const int count = whisper_full_n_segments(engine->ctx);
    jobjectArray result = env->NewObjectArray(count, segClass, nullptr);
    for (int i = 0; i < count; ++i) {
        const char *text = whisper_full_get_segment_text(engine->ctx, i);
        const int64_t t0 = whisper_full_get_segment_t0(engine->ctx, i) * 10;  // centiseconds -> ms
        const int64_t t1 = whisper_full_get_segment_t1(engine->ctx, i) * 10;
        const float nsp = whisper_full_get_segment_no_speech_prob(engine->ctx, i);
        // Mean probability of the text tokens (special and timestamp tokens excluded).
        float psum = 0.0f;
        int pn = 0;
        const whisper_token eot = whisper_token_eot(engine->ctx);
        const int nt = whisper_full_n_tokens(engine->ctx, i);
        for (int k = 0; k < nt; ++k) {
            if (whisper_full_get_token_id(engine->ctx, i, k) >= eot) continue;
            psum += whisper_full_get_token_p(engine->ctx, i, k);
            ++pn;
        }
        const float avgp = pn > 0 ? psum / static_cast<float>(pn) : 0.0f;
        jstring jtext = safe_new_string(env, text ? std::string(text) : std::string());
        jobject seg = env->NewObject(segClass, ctor, (jlong) t0, (jlong) t1, jtext, (jfloat) nsp, (jfloat) avgp);
        env->SetObjectArrayElement(result, i, seg);
        env->DeleteLocalRef(jtext);
        env->DeleteLocalRef(seg);
    }
    return result;
}

} // extern "C"
