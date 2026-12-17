#include <android/asset_manager_jni.h>
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <string>
#include <vector>

#include "whisper.h"

namespace {

struct Speech {
    whisper_context *context;
    std::atomic<bool> cancelled{false};
};

whisper_context *load(AAsset *asset) {
    whisper_model_loader loader{};
    loader.context = asset;
    loader.read = [](void *ctx, void *output, size_t size) -> size_t {
        const int read = AAsset_read(static_cast<AAsset *>(ctx), output, size);
        return read > 0 ? static_cast<size_t>(read) : 0;
    };
    loader.eof = [](void *ctx) { return AAsset_getRemainingLength64(static_cast<AAsset *>(ctx)) <= 0; };
    loader.close = [](void *ctx) { AAsset_close(static_cast<AAsset *>(ctx)); };
    return whisper_init_with_params(&loader, whisper_context_default_params());
}

// How much of Whisper's 30-second window to process. Time spent depends on this, not on the speech.
// The margin keeps words at the very end from being cut off. 0 means the whole window.
int window_for(size_t samples) {
    constexpr int kFull = 1500;
    constexpr int kPerSecond = 50;
    // Measured: below about 10 seconds Indonesian gets worse, above it nothing improves.
    constexpr int kMinimum = 512;
    const int needed = static_cast<int>(samples * kPerSecond / WHISPER_SAMPLE_RATE) + 2 * kPerSecond;
    const int rounded = std::max(kMinimum, (needed + 63) / 64 * 64);
    return rounded >= kFull ? 0 : rounded;
}

// Chooses between English and Indonesian only. Indonesian is often mistaken for its close relatives,
// so those count towards it. English in an Indonesian accent also scores high as Indonesian, and Whisper
// then translates it badly. Real Indonesian almost always wins by far more than this, so ask for a big lead.
const char *detect(whisper_context *context, const std::vector<float> &audio, int threads) {
    // A run with nothing to read returns at once, but sets the window that detection uses.
    whisper_full_params window = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    window.language = "en";
    window.duration_ms = 10;
    window.audio_ctx = window_for(audio.size());
    whisper_full(context, window, nullptr, 0);

    std::vector<float> odds(whisper_lang_max_id() + 1, 0.0f);
    if (whisper_pcm_to_mel(context, audio.data(), static_cast<int>(audio.size()), threads) != 0 ||
        whisper_lang_auto_detect(context, 0, threads, odds.data()) < 0) {
        return "en";
    }
    float indonesian = 0;
    for (const char *code : {"id", "ms", "jw", "su"}) {
        const int id = whisper_lang_id(code);
        if (id >= 0) indonesian += odds[id];
    }
    constexpr float kLead = 55;
    return indonesian > kLead * odds[whisper_lang_id("en")] ? "id" : "en";
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_valence_speech_WhisperLib_open(JNIEnv *env, jobject, jobject assets, jstring name) {
    const char *path = env->GetStringUTFChars(name, nullptr);
    AAsset *asset = AAssetManager_open(AAssetManager_fromJava(env, assets), path, AASSET_MODE_STREAMING);
    env->ReleaseStringUTFChars(name, path);
    if (asset == nullptr) return 0;
    whisper_context *context = load(asset);
    return context == nullptr ? 0 : reinterpret_cast<jlong>(new Speech{context});
}

// Returns the two-letter language followed by the text, as UTF-8 bytes, because JNI strings cannot hold every character Whisper may produce.
// Returns null on failure or when cancelled.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_valence_speech_WhisperLib_transcribe(
    JNIEnv *env, jobject, jlong handle, jfloatArray samples, jstring language, jint threads) {
    auto *speech = reinterpret_cast<Speech *>(handle);
    std::vector<float> audio(env->GetArrayLength(samples));
    env->GetFloatArrayRegion(samples, 0, static_cast<jsize>(audio.size()), audio.data());

    const char *chars = env->GetStringUTFChars(language, nullptr);
    const std::string requested = chars;
    env->ReleaseStringUTFChars(language, chars);

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.no_timestamps = true;
    params.no_context = true;
    params.suppress_nst = true;
    params.n_threads = threads;
    params.audio_ctx = window_for(audio.size());
    params.language = requested == "auto" ? detect(speech->context, audio, threads) : requested.c_str();
    params.abort_callback = [](void *data) { return static_cast<Speech *>(data)->cancelled.load(); };
    params.abort_callback_user_data = speech;

    if (whisper_full(speech->context, params, audio.data(), static_cast<int>(audio.size())) != 0) return nullptr;

    std::string text = params.language;
    for (int i = 0; i < whisper_full_n_segments(speech->context); ++i) {
        text += whisper_full_get_segment_text(speech->context, i);
    }
    const auto length = static_cast<jsize>(text.size());
    jbyteArray result = env->NewByteArray(length);
    if (result != nullptr) {
        env->SetByteArrayRegion(result, 0, length, reinterpret_cast<const jbyte *>(text.data()));
    }
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_valence_speech_WhisperLib_setCancelled(JNIEnv *, jobject, jlong handle, jboolean cancelled) {
    reinterpret_cast<Speech *>(handle)->cancelled = cancelled;
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_valence_speech_WhisperLib_close(JNIEnv *, jobject, jlong handle) {
    auto *speech = reinterpret_cast<Speech *>(handle);
    whisper_free(speech->context);
    delete speech;
}
