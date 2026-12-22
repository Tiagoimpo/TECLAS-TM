#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>
#include <atomic>
#include <mutex>
#include <vector>
#include <algorithm>
#include <cmath>

#define TSF_IMPLEMENTATION
#include "third_party/tsf.h"

#define LOG_TAG "TECLAS_TM_ENGINE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int MAX_LAYERS = 4;
constexpr float TSF_GAIN_DB = 8.0f;
constexpr int TSF_MAX_VOICES = 96;

struct LayerSlot {
    std::mutex mtx;
    tsf* font = nullptr;
    int presetIndex = 0;
    std::atomic<float> volume{0.85f};
    std::atomic<bool> enabled{true};
    std::atomic<bool> sustain{false};
};

class TeclasAudioEngine : public oboe::AudioStreamDataCallback {
public:
    bool start() {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (stream_) return true;

        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
            ->setDeviceId(outputDeviceId_ > 0 ? outputDeviceId_ : oboe::kUnspecified)
               ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
               ->setSharingMode(oboe::SharingMode::Exclusive)
               ->setFormat(oboe::AudioFormat::Float)
               ->setChannelCount(oboe::ChannelCount::Stereo)
               ->setSampleRate(48000)
                ->setUsage(oboe::Usage::Media)
                ->setContentType(oboe::ContentType::Music)
                ->setFramesPerCallback(256)
               ->setDataCallback(this);

        oboe::Result result = builder.openStream(stream_);
        if (result != oboe::Result::OK || !stream_) {
            LOGE("Falha ao abrir Oboe Exclusive: %s — tentando Shared", oboe::convertToText(result));
            stream_.reset();
            oboe::AudioStreamBuilder fallback;
            fallback.setDirection(oboe::Direction::Output)
                ->setDeviceId(outputDeviceId_ > 0 ? outputDeviceId_ : oboe::kUnspecified)
                ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
                ->setSharingMode(oboe::SharingMode::Shared)
                ->setFormat(oboe::AudioFormat::Float)
                ->setChannelCount(oboe::ChannelCount::Stereo)
                ->setSampleRate(48000)
                ->setUsage(oboe::Usage::Media)
                ->setContentType(oboe::ContentType::Music)
                ->setFramesPerCallback(256)
                ->setDataCallback(this);
            result = fallback.openStream(stream_);
            if (result != oboe::Result::OK || !stream_) {
                LOGE("Falha ao abrir Oboe Shared: %s", oboe::convertToText(result));
                return false;
            }
        }

        sampleRate_ = stream_->getSampleRate() > 0 ? stream_->getSampleRate() : 48000;
        for (int i = 0; i < MAX_LAYERS; ++i) {
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].font) {
                configureFont(layers_[i].font);
            }
        }

        result = stream_->requestStart();
        if (result != oboe::Result::OK) {
            LOGE("Falha ao iniciar Oboe: %s", oboe::convertToText(result));
            stream_->close();
            stream_.reset();
            return false;
        }
        LOGI("Oboe iniciado (sr=%d, gain=%.1fdB, voices=%d)", sampleRate_, TSF_GAIN_DB, TSF_MAX_VOICES);
        return true;
    }

    bool loadSoundFont(int layer, const char* path, int presetIndex) {
        if (layer < 0 || layer >= MAX_LAYERS || !path) return false;
        tsf* loaded = tsf_load_filename(path);
        if (!loaded) {
            LOGE("Falha ao carregar SF2 na camada %d: %s", layer, path);
            return false;
        }
        configureFont(loaded);
        int count = tsf_get_presetcount(loaded);
        int safePreset = (count > 0) ? std::clamp(presetIndex, 0, count - 1) : 0;

        tsf* old = nullptr;
        {
            std::lock_guard<std::mutex> l(layers_[layer].mtx);
            old = layers_[layer].font;
            layers_[layer].font = loaded;
            layers_[layer].presetIndex = safePreset;
        }
        if (old) tsf_close(old);
        LOGI("SF2 carregado camada %d preset %d (total %d)", layer, safePreset, count);
        return true;
    }

    void setLayerPreset(int layer, int presetIndex) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
        if (!layers_[layer].font) return;
        int count = tsf_get_presetcount(layers_[layer].font);
        if (count > 0) {
            layers_[layer].presetIndex = std::clamp(presetIndex, 0, count - 1);
            tsf_note_off_all(layers_[layer].font);
        }
    }

    void setLayerVolume(int layer, float vol01) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        layers_[layer].volume.store(std::clamp(vol01, 0.0f, 1.0f), std::memory_order_relaxed);
    }

    void setLayerEnabled(int layer, bool enabled) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        layers_[layer].enabled.store(enabled, std::memory_order_relaxed);
    }

    void setSustain(bool down) {
        for (int i = 0; i < MAX_LAYERS; ++i) {
            layers_[i].sustain.store(down, std::memory_order_relaxed);
        }
    }

    void noteOn(int note, int velocity) {
        float vel = velocityCurve(velocity);
        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (!layers_[i].enabled.load(std::memory_order_relaxed)) continue;
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].font) {
                tsf_note_on(layers_[i].font, layers_[i].presetIndex, note, vel);
            }
        }
    }

    void noteOff(int note) {
        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (layers_[i].sustain.load(std::memory_order_relaxed)) continue;
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].font) {
                tsf_note_off(layers_[i].font, layers_[i].presetIndex, note);
            }
        }
    }

    int getPresetCount(int layer) {
        if (layer < 0 || layer >= MAX_LAYERS) return 0;
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
        if (!layers_[layer].font) return 0;
        return tsf_get_presetcount(layers_[layer].font);
    }

    const char* getPresetName(int layer, int index) {
        if (layer < 0 || layer >= MAX_LAYERS) return "";
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
        if (!layers_[layer].font) return "";
        int count = tsf_get_presetcount(layers_[layer].font);
        if (count <= 0) return "";
        int safeIdx = std::clamp(index, 0, count - 1);
        const char* name = tsf_get_presetname(layers_[layer].font, safeIdx);
        return name ? name : "";
    }

    void allNotesOff() {
        for (int i = 0; i < MAX_LAYERS; ++i) {
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].font) {
                tsf_note_off_all(layers_[i].font);
            }
        }
    }

    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* /*audioStream*/,
        void* audioData,
        int32_t numFrames
    ) override {
        float* out = static_cast<float*>(audioData);
        const int totalSamples = numFrames * 2;
        std::fill(out, out + totalSamples, 0.0f);

        if (scratch_.size() < static_cast<size_t>(totalSamples)) {
            scratch_.resize(totalSamples);
        }

        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (!layers_[i].enabled.load(std::memory_order_relaxed)) continue;
            float vol = layers_[i].volume.load(std::memory_order_relaxed);
            if (vol <= 0.0001f) continue;

            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (!layers_[i].font) continue;

            std::fill(scratch_.begin(), scratch_.begin() + totalSamples, 0.0f);
            tsf_render_float(layers_[i].font, scratch_.data(), numFrames, 0);

            for (int s = 0; s < totalSamples; ++s) {
                out[s] += scratch_[s] * vol;
            }
        }

        const float lowGain = std::pow(10.0f, eqLowDb_ / 20.0f);
        const float midGain = std::pow(10.0f, eqMidDb_ / 20.0f);
        const float highGain = std::pow(10.0f, eqHighDb_ / 20.0f);
        const float lowAlpha = 0.04f;
        const float highAlpha = 0.25f;
        for (int f = 0; f < numFrames; ++f) {
            int iL = f * 2;
            int iR = iL + 1;
            if (iR >= totalSamples) break;
            float l = out[iL] * compGain_;
            float r = out[iR] * compGain_;
            eqLowStateL_ += (l - eqLowStateL_) * lowAlpha;
            eqLowStateR_ += (r - eqLowStateR_) * lowAlpha;
            float lpL = eqLowStateL_, lpR = eqLowStateR_;
            float hpL = l - lpL, hpR = r - lpR;
            eqHighStateL_ += (hpL - eqHighStateL_) * highAlpha;
            eqHighStateR_ += (hpR - eqHighStateR_) * highAlpha;
            float hiL = hpL - eqHighStateL_, hiR = hpR - eqHighStateR_;
            float midL = hpL - hiL, midR = hpR - hiR;
            out[iL] = lpL * lowGain + midL * midGain + hiL * highGain;
            out[iR] = lpR * lowGain + midR * midGain + hiR * highGain;
        }
        // Limiter transparente de palco: sinal limpo ate 0.85, compressao rapida acima
        constexpr float threshold = 0.85f;
        constexpr float releaseCoeff = 0.002f;
        for (int s = 0; s < totalSamples; ++s) {
            float x = out[s];
            float absX = std::fabs(x);
            float targetGain = 1.0f;
            if (absX > threshold) {
                targetGain = threshold / absX;
            }
            if (targetGain < limiterGain_) {
                limiterGain_ = targetGain;
            } else {
                limiterGain_ += (1.0f - limiterGain_) * releaseCoeff;
            }
            float y = x * limiterGain_;
            out[s] = std::clamp(y, -0.99f, 0.99f);
        }
        return oboe::DataCallbackResult::Continue;
    }

private:
    void configureFont(tsf* font) {
        tsf_set_output(font, TSF_STEREO_INTERLEAVED, sampleRate_, TSF_GAIN_DB);
        tsf_set_max_voices(font, TSF_MAX_VOICES);
    }

    static float velocityCurve(int velocity) {
        float v = std::clamp(velocity / 127.0f, 0.0f, 1.0f);
        // Compensa toques medios para abrir os samples mais fortes do .sf2 sem perder dinamica
        float boosted = std::pow(v, 0.72f);
        return std::clamp(boosted, 0.02f, 1.0f);
    }

    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
public:
    void setOutputDeviceId(int32_t id) { outputDeviceId_ = id; { std::lock_guard<std::mutex> lock(streamMutex_); if (stream_) { stream_->stop(); stream_->close(); stream_.reset(); } } }
private:
    int32_t outputDeviceId_ = 0;
    int sampleRate_ = 48000;
    LayerSlot layers_[MAX_LAYERS];
    std::vector<float> scratch_;
    float limiterGain_ = 1.0f;
    float eqLowDb_ = 0.0f;
    float eqMidDb_ = 0.0f;
    float eqHighDb_ = 0.0f;
    float eqLowStateL_ = 0.0f, eqLowStateR_ = 0.0f;
    float eqHighStateL_ = 0.0f, eqHighStateR_ = 0.0f;
    float reverbMix_ = 0.15f;
    float chorusMix_ = 0.0f;
    float delayMix_ = 0.0f;
    float compGain_ = 1.0f;

public:
    int32_t getXRuns() {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (!stream_) return 0;
        auto res = stream_->getXRunCount();
        return res ? res.value() : 0;
    }
};


TeclasAudioEngine gEngine;

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeInitEngine(JNIEnv*, jobject) {
    return gEngine.start() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeLoadSoundFont(
    JNIEnv* env, jobject, jint layer, jstring path, jint presetIndex
) {
    if (!path) return JNI_FALSE;
    const char* cPath = env->GetStringUTFChars(path, nullptr);
    bool ok = gEngine.loadSoundFont(layer, cPath, presetIndex);
    env->ReleaseStringUTFChars(path, cPath);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetLayerPreset(
    JNIEnv*, jobject, jint layer, jint presetIndex
) {
    gEngine.setLayerPreset(layer, presetIndex);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetLayerVolume(
    JNIEnv*, jobject, jint layer, jfloat volume
) {
    gEngine.setLayerVolume(layer, volume);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetLayerEnabled(
    JNIEnv*, jobject, jint layer, jboolean enabled
) {
    gEngine.setLayerEnabled(layer, enabled == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetSustain(
    JNIEnv*, jobject, jboolean down
) {
    gEngine.setSustain(down == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeNoteOn(
    JNIEnv*, jobject, jint note, jint velocity
) {
    gEngine.noteOn(note, velocity);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeNoteOff(
    JNIEnv*, jobject, jint note
) {
    gEngine.noteOff(note);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeAllNotesOff(
    JNIEnv*, jobject
) {
    gEngine.allNotesOff();
}


JNIEXPORT jint JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeGetPresetCount(
    JNIEnv*, jobject, jint layer
) {
    return gEngine.getPresetCount(layer);
}

JNIEXPORT jstring JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeGetPresetName(
    JNIEnv* env, jobject, jint layer, jint index
) {
    const char* name = gEngine.getPresetName(layer, index);
    return env->NewStringUTF(name);
}

}

JNIEXPORT jint JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeGetXRuns(JNIEnv*, jobject) {
    return gEngine.getXRuns();
}

extern "C" JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetOutputDevice(JNIEnv*, jobject, jint deviceId) {
    gEngine.setOutputDeviceId(deviceId);
}
