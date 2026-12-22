#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <memory>
#include <mutex>
#include "third_party/engine_v2/fluidlite_bridge.h"

#define LOG_TAG "TECLAS_V2"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_v2_mutex;
std::unique_ptr<teclastm::v2::FluidLiteBridge> g_bridge;
std::atomic<teclastm::v2::FluidLiteBridge*> g_active_bridge{nullptr};
} // namespace

namespace teclastm::v2 {
FluidLiteBridge* getActiveBridge() {
    return g_active_bridge.load(std::memory_order_acquire);
}
} // namespace teclastm::v2

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tiagomaia_teclastm_MainActivity_v2Init(
        JNIEnv*, jobject, jdouble sampleRate, jint polyphony) {
    std::lock_guard<std::mutex> lock(g_v2_mutex);
    if (!g_bridge) {
        g_bridge = std::make_unique<teclastm::v2::FluidLiteBridge>();
    }
    const bool ok = g_bridge->init(sampleRate, polyphony > 0 ? polyphony : 128);
    g_active_bridge.store(ok ? g_bridge.get() : nullptr, std::memory_order_release);
    LOGI("v2Init(sr=%.1f, poly=%d) -> %s", sampleRate, polyphony, ok ? "true" : "false");
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tiagomaia_teclastm_MainActivity_v2LoadSf2(
        JNIEnv* env, jobject, jstring sf2Path) {
    if (!sf2Path) return JNI_FALSE;
    const char* path = env->GetStringUTFChars(sf2Path, nullptr);
    if (!path) return JNI_FALSE;

    bool ok = false;
    {
        std::lock_guard<std::mutex> lock(g_v2_mutex);
        if (g_bridge) {
            ok = g_bridge->loadSoundFont(path);
        }
    }

    LOGI("v2LoadSf2(%s) -> %s", path, ok ? "true" : "false");
    env->ReleaseStringUTFChars(sf2Path, path);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_v2Release(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_v2_mutex);
    g_active_bridge.store(nullptr, std::memory_order_release);
    if (g_bridge) {
        g_bridge->shutdown();
        g_bridge.reset();
    }
    LOGI("v2Release() concluido");
}
