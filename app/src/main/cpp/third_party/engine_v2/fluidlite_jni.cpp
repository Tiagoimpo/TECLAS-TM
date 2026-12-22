#include <jni.h>
#include <android/log.h>
#include <mutex>
#include <memory>
#include "third_party/engine_v2/fluidlite_bridge.h"

#define LOG_TAG "TECLAS_V2"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_v2_mutex;
std::unique_ptr<teclastm::v2::FluidLiteBridge> g_bridge;
} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_tiagomaia_teclastm_MainActivity_v2Init(
        JNIEnv*, jobject, jdouble sampleRate, jint polyphony) {
    std::lock_guard<std::mutex> lock(g_v2_mutex);
    if (!g_bridge) {
        g_bridge = std::make_unique<teclastm::v2::FluidLiteBridge>();
    }
    const bool ok = g_bridge->init(sampleRate, polyphony > 0 ? polyphony : 128);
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
    if (g_bridge) {
        g_bridge->shutdown();
        g_bridge.reset();
    }
    LOGI("v2Release() concluido");
}
