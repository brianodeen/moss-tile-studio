#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <deque>
#include <mutex>
#include <string>
#include <vector>

#include "stable-diffusion.h"

#define LOG_TAG "MossTileJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

JavaVM* g_jvm = nullptr;
std::mutex g_log_mutex;
std::string g_last_error;
std::deque<std::string> g_recent_logs;
constexpr size_t MAX_RECENT_LOGS = 40;

std::atomic<int64_t> g_compute_ops{0};
std::atomic<int64_t> g_ask_counter{0};
std::atomic<bool> g_cancel_requested{false};

struct ProgressBridge {
    JNIEnv* env = nullptr;
    jobject listener = nullptr;
    jmethodID on_progress_method = nullptr;
};

struct MossHandle {
    sd_ctx_t* ctx = nullptr;
    std::mutex mutex;
};

std::string jstring_to_std(JNIEnv* env, jstring jstr) {
    if (!jstr) return {};
    const char* chars = env->GetStringUTFChars(jstr, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

std::string sanitize_log_line(const char* raw) {
    if (!raw) return {};
    std::string out;
    out.reserve(128);
    bool inEscape = false;
    for (const char* p = raw; *p; ++p) {
        const unsigned char c = static_cast<unsigned char>(*p);
        if (inEscape) {
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                inEscape = false;
            }
            continue;
        }
        if (c == 0x1B) {
            inEscape = true;
            continue;
        }
        if (c == '\r' || c == '\n') {
            if (!out.empty() && out.back() != ' ') out.push_back(' ');
            continue;
        }
        if (c >= 32 && c < 127) {
            out.push_back(static_cast<char>(c));
        }
    }
    while (!out.empty() && out.front() == ' ') out.erase(out.begin());
    while (!out.empty() && out.back() == ' ') out.pop_back();
    return out;
}

void push_recent_log(const std::string& line) {
    if (line.empty()) return;
    std::lock_guard<std::mutex> lock(g_log_mutex);
    if (!g_recent_logs.empty() && g_recent_logs.back() == line) return;
    g_recent_logs.push_back(line);
    while (g_recent_logs.size() > MAX_RECENT_LOGS) {
        g_recent_logs.pop_front();
    }
}

void set_last_error(const std::string& msg) {
    {
        std::lock_guard<std::mutex> lock(g_log_mutex);
        g_last_error = msg;
    }
    push_recent_log("[ERROR] " + msg);
    LOGE("%s", msg.c_str());
}

void sd_android_log_cb(enum sd_log_level_t level, const char* text, void*) {
    if (!text) return;
    int prio = ANDROID_LOG_INFO;
    switch (level) {
        case SD_LOG_DEBUG:   prio = ANDROID_LOG_DEBUG; break;
        case SD_LOG_VERBOSE: prio = ANDROID_LOG_VERBOSE; break;
        case SD_LOG_INFO:    prio = ANDROID_LOG_INFO; break;
        case SD_LOG_WARN:    prio = ANDROID_LOG_WARN; break;
        case SD_LOG_ERROR:   prio = ANDROID_LOG_ERROR; break;
    }
    __android_log_print(prio, "MOSS-SDCPP", "%s", text);

    if (level >= SD_LOG_INFO) {
        std::string clean = sanitize_log_line(text);
        if (!clean.empty()) {
            push_recent_log(clean);
        }
    }
}

// Low-overhead compute heartbeat + cooperative mid-step cancel hook.
// Samples every 64th ggml graph node so CPU execution stays batched while
// streaming real-time ops/sec activity during Qwen3.5 encoding, DiT sampling, and VAE decode.
bool sd_heartbeat_eval_cb(struct ggml_tensor* t, bool ask, void*) {
    if (!t) return false;
    if (ask) {
        const int64_t n = g_ask_counter.fetch_add(1, std::memory_order_relaxed);
        return (n & 63) == 0;
    }
    g_compute_ops.fetch_add(64, std::memory_order_relaxed);
    return !g_cancel_requested.load(std::memory_order_relaxed);
}

void sd_jni_progress_cb(const sd_generation_progress_t* progress, void* userdata) {
    if (!progress || !userdata) return;
    auto* bridge = static_cast<ProgressBridge*>(userdata);
    if (!bridge->env || !bridge->listener || !bridge->on_progress_method) return;

    JNIEnv* env = bridge->env;
    const char* stage = progress->stage ? progress->stage : "";
    std::string detailStr = progress->detail ? progress->detail : "";
    float metric = 0.0f;

    if (std::strcmp(stage, "sampling") == 0 && progress->stage_data) {
        const auto* sp = static_cast<const sd_sampling_progress_t*>(progress->stage_data);
        metric = sp->step_seconds;
    } else if (std::strcmp(stage, "loading") == 0 && progress->stage_data) {
        const auto* lp = static_cast<const sd_loading_progress_t*>(progress->stage_data);
        metric = lp->elapsed_seconds;
        if (lp->bytes_processed > 0) {
            const double gb = static_cast<double>(lp->bytes_processed) / (1024.0 * 1024.0 * 1024.0);
            char buf[64];
            if (gb >= 0.1) {
                std::snprintf(buf, sizeof(buf), "%.2f GB", gb);
            } else {
                const double mb = static_cast<double>(lp->bytes_processed) / (1024.0 * 1024.0);
                std::snprintf(buf, sizeof(buf), "%.0f MB", mb);
            }
            if (detailStr.empty()) {
                detailStr = buf;
            } else {
                detailStr += " · ";
                detailStr += buf;
            }
        }
    }

    jstring jStage = env->NewStringUTF(stage);
    jstring jDetail = env->NewStringUTF(detailStr.c_str());

    env->CallVoidMethod(
        bridge->listener,
        bridge->on_progress_method,
        jStage,
        jDetail,
        static_cast<jlong>(progress->completed),
        static_cast<jlong>(progress->total),
        static_cast<jfloat>(metric)
    );

    if (env->ExceptionCheck()) {
        env->ExceptionClear();
    }
    env->DeleteLocalRef(jStage);
    env->DeleteLocalRef(jDetail);
}

std::vector<uint8_t> argb_to_rgb(const jint* argb, int width, int height) {
    const size_t pixelCount = static_cast<size_t>(width) * static_cast<size_t>(height);
    std::vector<uint8_t> rgb(pixelCount * 3);
    for (size_t i = 0; i < pixelCount; ++i) {
        const uint32_t px = static_cast<uint32_t>(argb[i]);
        rgb[i * 3 + 0] = static_cast<uint8_t>((px >> 16) & 0xFF);
        rgb[i * 3 + 1] = static_cast<uint8_t>((px >> 8) & 0xFF);
        rgb[i * 3 + 2] = static_cast<uint8_t>(px & 0xFF);
    }
    return rgb;
}

jintArray tensor_to_argb_array(JNIEnv* env, const sd_tensor_t* tensor) {
    if (!tensor || sd_tensor_rank(tensor) < 3) return nullptr;
    const int64_t channels = sd_tensor_dim(tensor, 0);
    const int64_t width = sd_tensor_dim(tensor, 1);
    const int64_t height = sd_tensor_dim(tensor, 2);
    if (channels < 3 || width <= 0 || height <= 0) return nullptr;

    const size_t pixelCount = static_cast<size_t>(width) * static_cast<size_t>(height);
    const auto* src = static_cast<const uint8_t*>(sd_tensor_data(tensor));
    if (!src) return nullptr;

    std::vector<jint> argb(pixelCount);
    for (size_t i = 0; i < pixelCount; ++i) {
        const uint32_t r = src[i * channels + 0];
        const uint32_t g = src[i * channels + 1];
        const uint32_t b = src[i * channels + 2];
        const uint32_t a = channels >= 4 ? src[i * channels + 3] : 0xFFu;
        argb[i] = static_cast<jint>((a << 24) | (r << 16) | (g << 8) | b);
    }

    jintArray out = env->NewIntArray(static_cast<jsize>(pixelCount));
    if (!out) return nullptr;
    env->SetIntArrayRegion(out, 0, static_cast<jsize>(pixelCount), argb.data());
    return out;
}

bool set_opt_str_checked(sd_opt_t* opt, const char* key, const std::string& val) {
    if (val.empty()) return true;
    const sd_status_t st = sd_opt_set_string(opt, key, val.c_str());
    if (st != SD_STATUS_OK) {
        set_last_error(std::string("Failed setting option '") + key + "': " +
                       (sd_get_last_error() ? sd_get_last_error() : "unknown"));
        return false;
    }
    return true;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    g_jvm = vm;
    sd_set_log_callback(sd_android_log_cb, nullptr, false);
    LOGI("MossTileJNI loaded — stable-diffusion.cpp %s (%s)",
         sd_version() ? sd_version() : "unknown",
         sd_commit() ? sd_commit() : "unknown");
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeGetSystemInfo(JNIEnv* env, jobject) {
    const char* info = sd_get_system_info();
    return env->NewStringUTF(info ? info : "");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeListDevices(JNIEnv* env, jobject) {
    const size_t required = sd_list_devices(nullptr, 0);
    if (required == 0) {
        return env->NewStringUTF("CPU\tARM64 NEON CPU");
    }
    std::vector<char> buf(required + 1, 0);
    sd_list_devices(buf.data(), buf.size());
    return env->NewStringUTF(buf.data());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeGetPhysicalCores(JNIEnv*, jobject) {
    return static_cast<jint>(sd_get_num_physical_cores());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeGetComputeOpCount(JNIEnv*, jobject) {
    return static_cast<jlong>(g_compute_ops.load(std::memory_order_relaxed));
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeGetRecentLogs(JNIEnv* env, jobject) {
    std::vector<std::string> copy;
    {
        std::lock_guard<std::mutex> lock(g_log_mutex);
        copy.assign(g_recent_logs.begin(), g_recent_logs.end());
    }
    jclass strClass = env->FindClass("java/lang/String");
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(copy.size()), strClass, nullptr);
    for (size_t i = 0; i < copy.size(); ++i) {
        jstring s = env->NewStringUTF(copy[i].c_str());
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    env->DeleteLocalRef(strClass);
    return arr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeClearLogs(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    g_recent_logs.clear();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeGetLastError(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    if (!g_last_error.empty()) {
        return env->NewStringUTF(g_last_error.c_str());
    }
    const char* err = sd_get_last_error();
    return env->NewStringUTF(err ? err : "");
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeGetProcessRssMb(JNIEnv*, jobject) {
    FILE* f = std::fopen("/proc/self/status", "r");
    if (!f) return -1;
    char line[256];
    jlong rssKb = -1;
    while (std::fgets(line, sizeof(line), f)) {
        if (std::strncmp(line, "VmRSS:", 6) == 0) {
            long long val = 0;
            if (std::sscanf(line + 6, "%lld", &val) == 1) {
                rssKb = static_cast<jlong>(val);
            }
            break;
        }
    }
    std::fclose(f);
    return rssKb >= 0 ? (rssKb / 1024) : -1;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeCreateContext(
    JNIEnv* env,
    jobject,
    jstring jDiffusionPath,
    jstring jLlmPath,
    jstring jVaePath,
    jstring jTokenizerPath,
    jint nThreads,
    jstring jMaxRam,
    jstring jBackend,
    jboolean enableMmap,
    jboolean flashAttn,
    jboolean lowRamMode,
    jint conditioningCacheSize
) {
    const std::string diffusionPath = jstring_to_std(env, jDiffusionPath);
    const std::string llmPath = jstring_to_std(env, jLlmPath);
    const std::string vaePath = jstring_to_std(env, jVaePath);
    const std::string tokenizerPath = jstring_to_std(env, jTokenizerPath);
    const std::string maxRam = jstring_to_std(env, jMaxRam);
    const std::string backend = jstring_to_std(env, jBackend);

    sd_ctx_opt_t* opt = sd_ctx_opt_create();
    if (!opt) {
        set_last_error("sd_ctx_opt_create() returned null");
        return 0;
    }

    bool ok = true;
    ok = ok && set_opt_str_checked(opt, "diffusion_model_path", diffusionPath);
    ok = ok && set_opt_str_checked(opt, "llm_path", llmPath);
    ok = ok && set_opt_str_checked(opt, "vae_path", vaePath);
    ok = ok && set_opt_str_checked(opt, "tokenizer", tokenizerPath);
    ok = ok && set_opt_str_checked(opt, "max_ram", maxRam);
    if (!backend.empty() && backend != "auto") {
        ok = ok && set_opt_str_checked(opt, "backend", backend);
    }

    if (ok && nThreads > 0) {
        sd_opt_set_int(opt, "n_threads", static_cast<int64_t>(nThreads));
    }
    if (ok) {
        const bool isLowRam = (lowRamMode == JNI_TRUE);
        sd_opt_set_bool(opt, "enable_mmap", enableMmap == JNI_TRUE);
        sd_opt_set_bool(opt, "auto_fit", !isLowRam);
        sd_opt_set_bool(opt, "diffusion_flash_attn", flashAttn == JNI_TRUE);
        sd_opt_set_string(opt, "segmented_compute", "auto");
        // Low-RAM mode uses params_backend="disk" + disable_prefetch + unbatched CFG so
        // Qwen3.5-9B is released right after encoding before MOSS 5B DiT loads (cutting peak RAM in half).
        sd_opt_set_string(opt, "params_backend", isLowRam ? "disk" : "cpu");
        sd_opt_set_bool(opt, "disable_prefetch", isLowRam);
        sd_opt_set_bool(opt, "batched_cfg", !isLowRam);
        sd_opt_set_int(opt, "conditioning_cache_size",
                       static_cast<int64_t>(conditioningCacheSize > 0 ? conditioningCacheSize : 4));
    }

    if (!ok) {
        sd_opt_free(opt);
        return 0;
    }

    sd_ctx_t* ctx = nullptr;
    const sd_status_t st = sd_ctx_create(opt, &ctx);
    sd_opt_free(opt);

    if (st != SD_STATUS_OK || !ctx) {
        set_last_error(std::string("sd_ctx_create failed (status=") + std::to_string(st) + "): " +
                       (sd_get_last_error() ? sd_get_last_error() : "unknown"));
        return 0;
    }

    auto* handle = new MossHandle();
    handle->ctx = ctx;
    push_recent_log("Initialized MOSS context (threads=" + std::to_string(nThreads) +
                    ", max_ram=" + maxRam + " GiB, low_ram=" + (lowRamMode ? "disk" : "cpu") +
                    ", mmap=" + (enableMmap ? "on" : "off") + ")");
    return reinterpret_cast<jlong>(handle);
}

extern "C" JNIEXPORT void JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeUnloadModels(
    JNIEnv*,
    jobject,
    jlong handlePtr
) {
    if (handlePtr == 0) return;
    auto* handle = reinterpret_cast<MossHandle*>(handlePtr);
    std::lock_guard<std::mutex> lock(handle->mutex);
    if (!handle->ctx) return;
    sd_dgl_ctx_t* dgl = sd_ctx_get_dgl_ctx(handle->ctx);
    if (dgl) {
        sd_dgl_ctx_unload_models(dgl);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeDestroyContext(
    JNIEnv*,
    jobject,
    jlong handlePtr
) {
    if (handlePtr == 0) return;
    auto* handle = reinterpret_cast<MossHandle*>(handlePtr);
    {
        std::lock_guard<std::mutex> lock(handle->mutex);
        if (handle->ctx) {
            sd_ctx_free(handle->ctx);
            handle->ctx = nullptr;
        }
    }
    delete handle;
}

extern "C" JNIEXPORT void JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeCancel(
    JNIEnv*,
    jobject,
    jlong handlePtr
) {
    g_cancel_requested.store(true, std::memory_order_relaxed);
    if (handlePtr == 0) return;
    auto* handle = reinterpret_cast<MossHandle*>(handlePtr);
    if (handle->ctx) {
        sd_cancel_generation(handle->ctx, SD_CANCEL_ALL);
    }
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_mosstile_studio_engine_MossNativeBridge_nativeGenerateImage(
    JNIEnv* env,
    jobject,
    jlong handlePtr,
    jstring jPrompt,
    jstring jNegativePrompt,
    jint width,
    jint height,
    jint steps,
    jfloat cfgScale,
    jfloat flowShift,
    jlong seed,
    jstring jSampleMethod,
    jstring jScheduler,
    jintArray jInitArgb,
    jint initWidth,
    jint initHeight,
    jfloat strength,
    jboolean vaeTiling,
    jstring jLoraPath,
    jfloat loraMultiplier,
    jobject jProgressListener
) {
    if (handlePtr == 0) {
        set_last_error("Invalid native context handle");
        return nullptr;
    }

    auto* handle = reinterpret_cast<MossHandle*>(handlePtr);
    std::lock_guard<std::mutex> lock(handle->mutex);
    if (!handle->ctx) {
        set_last_error("MOSS context has been destroyed");
        return nullptr;
    }

    g_cancel_requested.store(false, std::memory_order_relaxed);
    g_compute_ops.store(0, std::memory_order_relaxed);
    g_ask_counter.store(0, std::memory_order_relaxed);
    sd_cancel_generation(handle->ctx, SD_CANCEL_RESET);
    sd_set_backend_eval_callback(sd_heartbeat_eval_cb, nullptr);

    ProgressBridge bridge;
    if (jProgressListener) {
        jclass cls = env->GetObjectClass(jProgressListener);
        bridge.env = env;
        bridge.listener = jProgressListener;
        bridge.on_progress_method = env->GetMethodID(
            cls, "onNativeProgress", "(Ljava/lang/String;Ljava/lang/String;JJF)V");
        env->DeleteLocalRef(cls);

        sd_progress_options_t progressOpts{};
        progressOpts.console_progress = false;
        progressOpts.preview.mode = "none";
        progressOpts.preview.interval = 0;
        progressOpts.preview.denoised = false;
        progressOpts.preview.noisy = false;
        sd_ctx_set_progress_callback(handle->ctx, sd_jni_progress_cb, &bridge, &progressOpts);
    } else {
        sd_ctx_set_progress_callback(handle->ctx, nullptr, nullptr, nullptr);
    }

    sd_img_gen_opt_t* opt = sd_img_gen_opt_create();
    if (!opt) {
        sd_set_backend_eval_callback(nullptr, nullptr);
        set_last_error("sd_img_gen_opt_create() failed");
        return nullptr;
    }

    const std::string prompt = jstring_to_std(env, jPrompt);
    const std::string negPrompt = jstring_to_std(env, jNegativePrompt);
    const std::string method = jstring_to_std(env, jSampleMethod);
    const std::string scheduler = jstring_to_std(env, jScheduler);
    const std::string loraPath = jstring_to_std(env, jLoraPath);

    sd_opt_set_string(opt, "prompt", prompt.c_str());
    sd_opt_set_string(opt, "negative_prompt", negPrompt.c_str());
    sd_opt_set_int(opt, "width", static_cast<int64_t>(width));
    sd_opt_set_int(opt, "height", static_cast<int64_t>(height));
    sd_opt_set_int(opt, "seed", static_cast<int64_t>(seed));
    sd_opt_set_int(opt, "sample.steps", static_cast<int64_t>(steps));
    sd_opt_set_float(opt, "sample.guidance.txt_cfg", static_cast<double>(cfgScale));
    if (flowShift > 0.0f) {
        sd_opt_set_float(opt, "sample.flow_shift", static_cast<double>(flowShift));
    }
    if (!method.empty()) {
        sd_opt_set_string(opt, "sample.method", method.c_str());
    }
    if (!scheduler.empty()) {
        sd_opt_set_string(opt, "sample.scheduler", scheduler.c_str());
    }

    if (vaeTiling == JNI_TRUE) {
        sd_opt_set_bool(opt, "vae_tiling.enabled", true);
        sd_opt_set_int(opt, "vae_tiling.tile_size_w", 256);
        sd_opt_set_int(opt, "vae_tiling.tile_size_h", 256);
        sd_opt_set_float(opt, "vae_tiling.target_overlap", 0.25);
    }

    if (!loraPath.empty() && loraMultiplier != 0.0f) {
        sd_lora_t lora{};
        lora.is_high_noise = false;
        lora.multiplier = loraMultiplier;
        lora.path = loraPath.c_str();
        sd_opt_set_loras(opt, "loras", &lora, 1);
    }

    sd_tensor_t* initTensor = nullptr;
    if (jInitArgb && initWidth > 0 && initHeight > 0) {
        jint* pixels = env->GetIntArrayElements(jInitArgb, nullptr);
        if (pixels) {
            std::vector<uint8_t> rgb = argb_to_rgb(pixels, initWidth, initHeight);
            env->ReleaseIntArrayElements(jInitArgb, pixels, JNI_ABORT);

            const int64_t shape[3] = {3, initWidth, initHeight};
            initTensor = sd_tensor_create(SD_TENSOR_U8, 3, shape, rgb.data(), rgb.size());
            if (!initTensor) {
                sd_opt_free(opt);
                sd_set_backend_eval_callback(nullptr, nullptr);
                set_last_error("Failed creating init_image tensor");
                return nullptr;
            }
            sd_opt_set_tensor(opt, "init_image", initTensor);
            sd_opt_set_float(opt, "strength", static_cast<double>(strength));
        }
    }

    sd_result_t* result = nullptr;
    const sd_status_t st = sd_generate_image(handle->ctx, opt, &result);

    if (initTensor) {
        sd_tensor_free(initTensor);
    }
    sd_opt_free(opt);
    sd_ctx_set_progress_callback(handle->ctx, nullptr, nullptr, nullptr);
    sd_set_backend_eval_callback(nullptr, nullptr);

    if (st != SD_STATUS_OK || !result) {
        const char* err = sd_get_last_error();
        if (st == SD_STATUS_CANCELLED || g_cancel_requested.load(std::memory_order_relaxed)) {
            set_last_error("Generation cancelled");
        } else {
            set_last_error(std::string("sd_generate_image failed (status=") +
                           std::to_string(st) + "): " + (err ? err : "unknown"));
        }
        return nullptr;
    }

    jintArray argbOut = nullptr;
    if (sd_result_get_image_count(result) > 0) {
        const sd_tensor_t* imgTensor = sd_result_get_image(result, 0);
        argbOut = tensor_to_argb_array(env, imgTensor);
    } else {
        set_last_error("MOSS generation returned zero images");
    }

    sd_result_free(result);
    return argbOut;
}
