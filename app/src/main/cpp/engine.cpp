#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>
#include <atomic>
#include <mutex>
#include <vector>
#include <algorithm>
#include <cmath>
#include <memory>
#include <string>

#if defined(USE_FLUIDSYNTH)
#include <fluidsynth.h>
#else
#define TSF_IMPLEMENTATION
#include "third_party/tsf.h"
#endif

#if defined(USE_FLUIDLITE)
#include "third_party/engine_v2/fluidlite_bridge.h"
#endif

#define LOG_TAG "TECLAS_TM_ENGINE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int MAX_LAYERS = 12;
constexpr float TSF_GAIN_DB = 3.0f;
constexpr int DEFAULT_MAX_VOICES = 256;
constexpr int MAX_VOICES_CAP = 512;

struct PresetInfo {
    int bank = 0;
    int program = 0;
    std::string name;
};

struct LayerSlot {
    std::mutex mtx;
#if defined(USE_FLUIDSYNTH)
    fluid_settings_t* settings = nullptr;
    fluid_synth_t* synth = nullptr;
    int sfontId = -1;
    std::vector<PresetInfo> presets;
#else
    tsf* font = nullptr;
#endif
    int presetIndex = 0;
    std::atomic<float> volume{0.85f};
    std::atomic<bool> enabled{true};
    std::atomic<bool> sustain{false};
};

class TeclasAudioEngine : public oboe::AudioStreamDataCallback, public oboe::AudioStreamErrorCallback {
public:
    ~TeclasAudioEngine() {
        for (int i = 0; i < MAX_LAYERS; ++i) {
            destroyLayerSynth(i);
        }
    }

    bool start() {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (stream_ && isStreamActiveLocked()) return true;
        return openAndStartLocked();
    }

    bool setOutputDeviceId(int32_t id) {
        std::lock_guard<std::mutex> lock(streamMutex_);
        outputDeviceId_ = id;
        closeStreamLocked();
        return openAndStartLocked();
    }

    void setSampleRate(int32_t sr) {
        if (sr != 44100 && sr != 48000) return;
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (requestedSampleRate_ == sr && stream_) return;
        requestedSampleRate_ = sr;
        if (stream_) {
            closeStreamLocked();
            openAndStartLocked();
        }
    }

    void setPolyphonyLimit(int limit) {
        int clamped = std::clamp(limit, 8, MAX_VOICES_CAP);
        maxVoices_.store(clamped, std::memory_order_relaxed);
        int activeLayers = 0;
        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (layers_[i].enabled.load(std::memory_order_relaxed)) activeLayers++;
        }
        int perLayer = std::clamp(clamped / std::max(1, activeLayers), 8, MAX_VOICES_CAP);
        for (int i = 0; i < MAX_LAYERS; ++i) {
            std::lock_guard<std::mutex> l(layers_[i].mtx);
#if defined(USE_FLUIDSYNTH)
            if (layers_[i].synth) {
                fluid_synth_set_polyphony(layers_[i].synth, perLayer);
            }
#else
            if (layers_[i].font) {
                tsf_set_max_voices(layers_[i].font, perLayer);
            }
#endif
        }
    }

    void setAudioProfile(int interp, int velCurve) {
        interpQuality_.store(std::clamp(interp, 0, 2), std::memory_order_relaxed);
        velCurveMode_.store(std::clamp(velCurve, 0, 2), std::memory_order_relaxed);
#if defined(USE_FLUIDSYNTH)
        int method = (interp <= 0) ? FLUID_INTERP_NONE : (interp == 1 ? FLUID_INTERP_LINEAR : FLUID_INTERP_4THORDER);
        for (int i = 0; i < MAX_LAYERS; ++i) {
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].synth) {
                fluid_synth_set_interp_method(layers_[i].synth, -1, method);
            }
        }
#endif
    }

    void setReverbParams(float roomSize, float damping, float wet) {
        reverbRoomSize_.store(std::clamp(roomSize, 0.0f, 1.0f), std::memory_order_relaxed);
        reverbDamping_.store(std::clamp(damping, 0.0f, 1.0f), std::memory_order_relaxed);
        reverbMix_.store(std::clamp(wet, 0.0f, 0.85f), std::memory_order_relaxed);
    }

    void setCrossfadeSamples(int samples) {
        crossfadeSamples_.store(std::clamp(samples, 32, 4096), std::memory_order_relaxed);
    }

    bool loadSoundFont(int layer, const char* path, int presetIndex) {
        if (layer < 0 || layer >= MAX_LAYERS || !path) return false;
#if defined(USE_FLUIDSYNTH)
        fluid_settings_t* settings = new_fluid_settings();
        if (!settings) return false;
        fluid_settings_setnum(settings, "synth.sample-rate", static_cast<double>(sampleRate_));
        fluid_settings_setint(settings, "synth.polyphony", maxVoices_.load(std::memory_order_relaxed));
        fluid_settings_setint(settings, "synth.audio-channels", 1);
        fluid_settings_setint(settings, "synth.audio-groups", 1);
        fluid_settings_setint(settings, "synth.effects-channels", 1);
        fluid_settings_setint(settings, "synth.reverb.active", 0);
        fluid_settings_setint(settings, "synth.chorus.active", 0);

        fluid_synth_t* synth = new_fluid_synth(settings);
        if (!synth) {
            delete_fluid_settings(settings);
            return false;
        }
        int sfontId = fluid_synth_sfload(synth, path, 1);
        if (sfontId == FLUID_FAILED) {
            LOGE("FluidSynth falha ao carregar SF2 na camada %d: %s", layer, path);
            delete_fluid_synth(synth);
            delete_fluid_settings(settings);
            return false;
        }

        std::vector<PresetInfo> presets;
        fluid_sfont_t* sfont = fluid_synth_get_sfont_by_id(synth, sfontId);
        if (sfont) {
            fluid_sfont_iteration_start(sfont);
            fluid_preset_t* preset = nullptr;
            while ((preset = fluid_sfont_iteration_next(sfont)) != nullptr) {
                PresetInfo info;
                info.bank = fluid_preset_get_banknum(preset);
                info.program = fluid_preset_get_num(preset);
                const char* pName = fluid_preset_get_name(preset);
                info.name = pName ? pName : "";
                presets.push_back(info);
            }
        }
        int safePreset = presets.empty() ? 0 : std::clamp(presetIndex, 0, static_cast<int>(presets.size()) - 1);
        if (!presets.empty()) {
            fluid_synth_program_select(synth, 0, sfontId, presets[safePreset].bank, presets[safePreset].program);
        }

        fluid_settings_t* oldSettings = nullptr;
        fluid_synth_t* oldSynth = nullptr;
        size_t presetCount = presets.size();
        {
            std::lock_guard<std::mutex> l(layers_[layer].mtx);
            oldSettings = layers_[layer].settings;
            oldSynth = layers_[layer].synth;
            layers_[layer].settings = settings;
            layers_[layer].synth = synth;
            layers_[layer].sfontId = sfontId;
            layers_[layer].presets = std::move(presets);
            layers_[layer].presetIndex = safePreset;
        }
        if (oldSynth) delete_fluid_synth(oldSynth);
        if (oldSettings) delete_fluid_settings(oldSettings);
        LOGI("FluidSynth SF2 carregado camada %d preset %d (total %d)",
             layer, safePreset, static_cast<int>(presetCount));
        return true;
#else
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
        LOGI("TSF SF2 carregado camada %d preset %d (total %d)", layer, safePreset, count);
        return true;
#endif
    }

    void setLayerPreset(int layer, int presetIndex) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
        if (!layers_[layer].synth || layers_[layer].presets.empty()) return;
        int safeIdx = std::clamp(presetIndex, 0, static_cast<int>(layers_[layer].presets.size()) - 1);
        layers_[layer].presetIndex = safeIdx;
        fluid_synth_all_notes_off(layers_[layer].synth, -1);
        const auto& p = layers_[layer].presets[safeIdx];
        fluid_synth_program_select(layers_[layer].synth, 0, layers_[layer].sfontId, p.bank, p.program);
#else
        if (!layers_[layer].font) return;
        int count = tsf_get_presetcount(layers_[layer].font);
        if (count > 0) {
            layers_[layer].presetIndex = std::clamp(presetIndex, 0, count - 1);
            tsf_note_off_all(layers_[layer].font);
        }
#endif
    }

    void setLayerVolume(int layer, float vol01) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        layers_[layer].volume.store(std::clamp(vol01, 0.0f, 1.0f), std::memory_order_relaxed);
    }

    void setLayerEnabled(int layer, bool enabled) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        layers_[layer].enabled.store(enabled, std::memory_order_relaxed);
        setPolyphonyLimit(maxVoices_.load(std::memory_order_relaxed));
    }

    void setSustain(bool down) {
        for (int i = 0; i < MAX_LAYERS; ++i) {
            layers_[i].sustain.store(down, std::memory_order_relaxed);
#if defined(USE_FLUIDSYNTH)
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].synth) {
                fluid_synth_cc(layers_[i].synth, 0, 64, down ? 127 : 0);
            }
#endif
        }
    }

    void setLiveGroup(int group) {
        liveGroup_.store(group == 1 ? 1 : 0, std::memory_order_relaxed);
    }

    void setArrangerParts(int drumPart, int bassPart, bool active) {
        arrangerDrumPart_.store(std::clamp(drumPart, 4, 11), std::memory_order_relaxed);
        arrangerBassPart_.store(std::clamp(bassPart, 4, 11), std::memory_order_relaxed);
        arrangerActive_.store(active, std::memory_order_release);
    }

    void noteOn(int note, int velocity) {
        int velInt = std::clamp(velocity, 1, 127);
        float vel = velocityCurve(velInt, velCurveMode_.load(std::memory_order_relaxed));
        int curvedVel = std::clamp(static_cast<int>(vel * 127.0f), 1, 127);

#if defined(USE_FLUIDLITE)
        auto* v2Bridge = teclastm::v2::getActiveBridge();
#endif

        const int liveGroup = liveGroup_.load(std::memory_order_relaxed);
        const bool arrangerActive = arrangerActive_.load(std::memory_order_acquire);
        const int drumPart = arrangerDrumPart_.load(std::memory_order_relaxed);
        const int bassPart = arrangerBassPart_.load(std::memory_order_relaxed);
        for (int i = 0; i < MAX_LAYERS; ++i) {
            if ((liveGroup == 0 && i >= 4) || (liveGroup == 1 && i < 4)) continue;
            if (arrangerActive && (i == drumPart || i == bassPart)) continue;
            if (!layers_[i].enabled.load(std::memory_order_relaxed)) continue;
#if defined(USE_FLUIDLITE)
            if (i == 0 && v2Bridge != nullptr) {
                v2Bridge->noteOn(0, note, curvedVel);
                continue;
            }
#endif
            std::lock_guard<std::mutex> l(layers_[i].mtx);
#if defined(USE_FLUIDSYNTH)
            if (layers_[i].synth) {
                fluid_synth_noteon(layers_[i].synth, 0, note, curvedVel);
            }
#else
            if (layers_[i].font) {
                tsf_note_on(layers_[i].font, layers_[i].presetIndex, note, vel);
            }
#endif
        }
    }

    void noteOff(int note) {
#if defined(USE_FLUIDLITE)
        auto* v2Bridge = teclastm::v2::getActiveBridge();
#endif
        const int liveGroup = liveGroup_.load(std::memory_order_relaxed);
        const bool arrangerActive = arrangerActive_.load(std::memory_order_acquire);
        const int drumPart = arrangerDrumPart_.load(std::memory_order_relaxed);
        const int bassPart = arrangerBassPart_.load(std::memory_order_relaxed);
        for (int i = 0; i < MAX_LAYERS; ++i) {
            if ((liveGroup == 0 && i >= 4) || (liveGroup == 1 && i < 4)) continue;
            if (arrangerActive && (i == drumPart || i == bassPart)) continue;
            if (layers_[i].sustain.load(std::memory_order_relaxed)) continue;
#if defined(USE_FLUIDLITE)
            if (i == 0 && v2Bridge != nullptr) {
                v2Bridge->noteOff(0, note);
                continue;
            }
#endif
            std::lock_guard<std::mutex> l(layers_[i].mtx);
#if defined(USE_FLUIDSYNTH)
            if (layers_[i].synth) {
                fluid_synth_noteoff(layers_[i].synth, 0, note);
            }
#else
            if (layers_[i].font) {
                tsf_note_off(layers_[i].font, layers_[i].presetIndex, note);
            }
#endif
        }
    }

    // Aciona uma PART específica sem disparar as demais camadas do teclado.
    // Usado pelo arranjador para separar bateria, baixo e futuros instrumentos.
    void noteOnLayer(int layer, int note, int velocity) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        if (!layers_[layer].enabled.load(std::memory_order_relaxed)) return;
        const int safeNote = std::clamp(note, 0, 127);
        const int safeVelocity = std::clamp(velocity, 1, 127);
        const float curved = velocityCurve(safeVelocity, velCurveMode_.load(std::memory_order_relaxed));
        const int curvedVelocity = std::clamp(static_cast<int>(curved * 127.0f), 1, 127);
#if defined(USE_FLUIDLITE)
        auto* v2Bridge = teclastm::v2::getActiveBridge();
        if (layer == 0 && v2Bridge != nullptr) {
            v2Bridge->noteOn(0, safeNote, curvedVelocity);
            return;
        }
#endif
        std::lock_guard<std::mutex> lock(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
        if (layers_[layer].synth) fluid_synth_noteon(layers_[layer].synth, 0, safeNote, curvedVelocity);
#else
        if (layers_[layer].font) tsf_note_on(layers_[layer].font, layers_[layer].presetIndex, safeNote, curved);
#endif
    }

    void noteOffLayer(int layer, int note) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        // Sustain do teclado ao vivo não pode prolongar os gates do sequenciador.
        const int safeNote = std::clamp(note, 0, 127);
#if defined(USE_FLUIDLITE)
        auto* v2Bridge = teclastm::v2::getActiveBridge();
        if (layer == 0 && v2Bridge != nullptr) {
            v2Bridge->noteOff(0, safeNote);
            return;
        }
#endif
        std::lock_guard<std::mutex> lock(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
        if (layers_[layer].synth) fluid_synth_noteoff(layers_[layer].synth, 0, safeNote);
#else
        if (layers_[layer].font) tsf_note_off(layers_[layer].font, layers_[layer].presetIndex, safeNote);
#endif
    }

    int getPresetCount(int layer) {
        if (layer < 0 || layer >= MAX_LAYERS) return 0;
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
        return static_cast<int>(layers_[layer].presets.size());
#else
        if (!layers_[layer].font) return 0;
        return tsf_get_presetcount(layers_[layer].font);
#endif
    }

    std::string getPresetName(int layer, int index) {
        if (layer < 0 || layer >= MAX_LAYERS) return "";
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
        if (layers_[layer].presets.empty()) return "";
        int safeIdx = std::clamp(index, 0, static_cast<int>(layers_[layer].presets.size()) - 1);
        return layers_[layer].presets[safeIdx].name;
#else
        if (!layers_[layer].font) return "";
        int count = tsf_get_presetcount(layers_[layer].font);
        if (count <= 0) return "";
        int safeIdx = std::clamp(index, 0, count - 1);
        const char* name = tsf_get_presetname(layers_[layer].font, safeIdx);
        return name ? std::string(name) : "";
#endif
    }

    void allNotesOff() {
        for (int i = 0; i < MAX_LAYERS; ++i) {
            std::lock_guard<std::mutex> l(layers_[i].mtx);
#if defined(USE_FLUIDSYNTH)
            if (layers_[i].synth) {
                fluid_synth_all_notes_off(layers_[i].synth, -1);
            }
#else
            if (layers_[i].font) {
                tsf_note_off_all(layers_[i].font);
            }
#endif
        }
    }

    bool pushMidi(uint8_t status, uint8_t d1, uint8_t d2) {
        uint32_t h = midiHead_.load(std::memory_order_relaxed);
        uint32_t next = (h + 1) % MIDI_RING_SIZE;
        if (next == midiTail_.load(std::memory_order_acquire)) return false;
        midiRing_[h] = {status, d1, d2};
        midiHead_.store(next, std::memory_order_release);
        return true;
    }

    void setEq(float lowDb, float midDb, float highDb) {
        eqLowDb_.store(lowDb, std::memory_order_relaxed);
        eqMidDb_.store(midDb, std::memory_order_relaxed);
        eqHighDb_.store(highDb, std::memory_order_relaxed);
    }

    void setFxMix(float reverb, float chorus, float delay) {
        reverbMix_.store(std::clamp(reverb, 0.0f, 0.85f), std::memory_order_relaxed);
        chorusMix_.store(std::clamp(chorus, 0.0f, 0.8f), std::memory_order_relaxed);
        delayMix_.store(std::clamp(delay, 0.0f, 0.8f), std::memory_order_relaxed);
    }

    void setCompGain(float gain) {
        compGain_.store(std::clamp(gain, 0.25f, 1.35f), std::memory_order_relaxed);
    }

    void setPitchBend(float norm) {
        pitchBend_.store(std::clamp(norm, -1.0f, 1.0f), std::memory_order_relaxed);
#if defined(USE_FLUIDSYNTH)
        int bendVal = std::clamp(static_cast<int>((norm + 1.0f) * 8192.0f), 0, 16383);
        for (int i = 0; i < MAX_LAYERS; ++i) {
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].synth) {
                fluid_synth_pitch_bend(layers_[i].synth, 0, bendVal);
            }
        }
#endif
    }

    void setMidiChannel(int ch) {
        midiChannel_.store((ch >= 0 && ch <= 15) ? ch : -1, std::memory_order_relaxed);
    }

    int32_t getXRuns() {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (!stream_) return 0;
        auto res = stream_->getXRunCount();
        return res ? res.value() : 0;
    }

    void onErrorAfterClose(oboe::AudioStream* /*stream*/, oboe::Result error) override {
        LOGE("Oboe erro apos fechar: %s — reagendando reabertura", oboe::convertToText(error));
        std::lock_guard<std::mutex> lock(streamMutex_);
        closeStreamLocked();
        openAndStartLocked();
    }

    oboe::DataCallbackResult onAudioReady(
        oboe::AudioStream* /*audioStream*/,
        void* audioData,
        int32_t numFrames
    ) override {
        float* out = static_cast<float*>(audioData);
        const int totalSamples = numFrames * 2;
        std::fill(out, out + totalSamples, 0.0f);

        drainMidiQueue();

        if (scratch_.size() < static_cast<size_t>(totalSamples)) {
            scratch_.resize(totalSamples);
        }

#if defined(USE_FLUIDLITE)
        auto* v2Bridge = teclastm::v2::getActiveBridge();
#endif

        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (!layers_[i].enabled.load(std::memory_order_relaxed)) continue;
            float vol = layers_[i].volume.load(std::memory_order_relaxed);
            if (vol <= 0.0001f) continue;

            std::fill(scratch_.begin(), scratch_.begin() + totalSamples, 0.0f);

#if defined(USE_FLUIDLITE)
            if (i == 0 && v2Bridge != nullptr) {
                v2Bridge->renderFloatStereo(scratch_.data(), numFrames);
                for (int s = 0; s < totalSamples; ++s) {
                    out[s] += scratch_[s] * vol;
                }
                continue;
            }
#endif

            std::unique_lock<std::mutex> l(layers_[i].mtx, std::try_to_lock);
            if (!l.owns_lock()) continue;

#if defined(USE_FLUIDSYNTH)
            if (!layers_[i].synth) continue;
            fluid_synth_write_float(layers_[i].synth, numFrames, scratch_.data(), 0, 2, scratch_.data(), 1, 2);
#else
            if (!layers_[i].font) continue;
            tsf_render_float(layers_[i].font, scratch_.data(), numFrames, 0);
#endif

            for (int s = 0; s < totalSamples; ++s) {
                out[s] += scratch_[s] * vol;
            }
        }

        const float expr = std::clamp(exprGain_.load(std::memory_order_relaxed), 0.0f, 1.0f);
        if (expr < 0.999f) {
            for (int i = 0; i < totalSamples; ++i) out[i] *= expr;
        }

        const float compTarget = compGain_.load(std::memory_order_relaxed);
        const float lowGain = std::pow(10.0f, eqLowDb_.load(std::memory_order_relaxed) / 20.0f);
        const float midGain = std::pow(10.0f, eqMidDb_.load(std::memory_order_relaxed) / 20.0f);
        const float highGain = std::pow(10.0f, eqHighDb_.load(std::memory_order_relaxed) / 20.0f);
        constexpr float lowAlpha = 0.04f;
        constexpr float highAlpha = 0.25f;

        for (int f = 0; f < numFrames; ++f) {
            int iL = f * 2;
            int iR = iL + 1;
            if (iR >= totalSamples) break;

            float peak = std::max(std::fabs(out[iL]), std::fabs(out[iR]));
            float coeff = peak > compEnv_ ? 0.08f : 0.0015f;
            compEnv_ += (peak - compEnv_) * coeff;
            float gr = compEnv_ > 0.45f ? (0.45f / compEnv_) : 1.0f;
            float g = compTarget * std::clamp(gr, 0.4f, 1.0f);

            float l = out[iL] * g;
            float r = out[iR] * g;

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

        const float choWet = chorusMix_.load(std::memory_order_relaxed);
        const float dlyWet = delayMix_.load(std::memory_order_relaxed);
        if (choWet > 0.001f || dlyWet > 0.001f) {
            constexpr int kDlyMask = 32767;
            constexpr int kDlyTapL = 14400, kDlyTapR = 16800;
            const float phaseInc = (2.0f * 3.14159265f * 0.65f) / static_cast<float>(std::max(sampleRate_, 8000));
            for (int f = 0; f < numFrames; ++f) {
                int iL = f * 2, iR = iL + 1;
                if (iR >= totalSamples) break;
                int dIdx = delayIdx_ & kDlyMask;
                if (choWet > 0.001f) {
                    float lfoL = std::sin(chorusPhase_);
                    float lfoR = std::sin(chorusPhase_ + 1.5707963f);
                    int tapL = static_cast<int>(560.0f + lfoL * 220.0f);
                    int tapR = static_cast<int>(620.0f + lfoR * 220.0f);
                    float cL = delayBufL_[(dIdx - tapL) & kDlyMask];
                    float cR = delayBufR_[(dIdx - tapR) & kDlyMask];
                    out[iL] += cL * choWet * 0.6f;
                    out[iR] += cR * choWet * 0.6f;
                    chorusPhase_ += phaseInc;
                    if (chorusPhase_ > 6.2831853f) chorusPhase_ -= 6.2831853f;
                }
                float dL = delayBufL_[(dIdx - kDlyTapL) & kDlyMask];
                float dR = delayBufR_[(dIdx - kDlyTapR) & kDlyMask];
                delayBufL_[dIdx] = out[iL] + dL * 0.35f;
                delayBufR_[dIdx] = out[iR] + dR * 0.35f;
                if (dlyWet > 0.001f) {
                    out[iL] += dL * dlyWet * 0.55f;
                    out[iR] += dR * dlyWet * 0.55f;
                }
                delayIdx_ = (dIdx + 1) & kDlyMask;
            }
        }

        const float revWet = reverbMix_.load(std::memory_order_relaxed);
        if (revWet > 0.001f) {
            constexpr int kRevMask = 16383;
            const float fb = std::clamp(0.42f + reverbRoomSize_.load(std::memory_order_relaxed) * 0.25f - reverbDamping_.load(std::memory_order_relaxed) * 0.12f, 0.25f, 0.72f);
            constexpr int kTap1 = 3119, kTap2 = 5413, kTap3 = 8237;
            for (int f = 0; f < numFrames; ++f) {
                int iL = f * 2, iR = iL + 1;
                if (iR >= totalSamples) break;
                int idx = reverbIdx_ & kRevMask;
                float wetL = 0.5f * (reverbBufL_[(idx - kTap1) & kRevMask] + reverbBufR_[(idx - kTap2) & kRevMask]);
                float wetR = 0.5f * (reverbBufR_[(idx - kTap1) & kRevMask] + reverbBufL_[(idx - kTap3) & kRevMask]);
                reverbBufL_[idx] = out[iL] + wetL * fb;
                reverbBufR_[idx] = out[iR] + wetR * fb;
                out[iL] += wetL * revWet;
                out[iR] += wetR * revWet;
                reverbIdx_ = (idx + 1) & kRevMask;
            }
        }

        constexpr float threshold = 0.85f;
        constexpr float releaseCoeff = 0.002f;
        for (int f = 0; f < numFrames; ++f) {
            int iL = f * 2;
            int iR = iL + 1;
            if (iR >= totalSamples) break;
            float peak = std::max(std::fabs(out[iL]), std::fabs(out[iR]));
            float targetGain = peak > threshold ? (threshold / peak) : 1.0f;
            if (targetGain < limiterGain_) {
                limiterGain_ = targetGain;
            } else {
                limiterGain_ += (1.0f - limiterGain_) * releaseCoeff;
            }
            out[iL] = std::clamp(out[iL] * limiterGain_, -0.99f, 0.99f);
            out[iR] = std::clamp(out[iR] * limiterGain_, -0.99f, 0.99f);
        }

        for (int i = 0; i < totalSamples; ++i) {
            float s = out[i];
            if (s != s) s = 0.0f;
            if (s > 0.95f) s = 0.95f;
            if (s < -0.95f) s = -0.95f;
            out[i] = s;
        }
        return oboe::DataCallbackResult::Continue;
    }

private:
    void destroyLayerSynth(int layer) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
        if (layers_[layer].synth) {
            delete_fluid_synth(layers_[layer].synth);
            layers_[layer].synth = nullptr;
        }
        if (layers_[layer].settings) {
            delete_fluid_settings(layers_[layer].settings);
            layers_[layer].settings = nullptr;
        }
        layers_[layer].presets.clear();
        layers_[layer].sfontId = -1;
#else
        if (layers_[layer].font) {
            tsf_close(layers_[layer].font);
            layers_[layer].font = nullptr;
        }
#endif
    }

    bool isStreamActiveLocked() const {
        if (!stream_) return false;
        auto state = stream_->getState();
        return state == oboe::StreamState::Started || state == oboe::StreamState::Open;
    }

    void closeStreamLocked() {
        if (!stream_) return;
        stream_->requestStop();
        stream_->close();
        stream_.reset();
    }

    bool openAndStartLocked() {
        const int32_t devId = outputDeviceId_ > 0 ? outputDeviceId_ : oboe::kUnspecified;
        const int32_t sr = requestedSampleRate_;

        auto tryOpen = [&](oboe::SharingMode sharing, int32_t targetDeviceId) -> bool {
            oboe::AudioStreamBuilder builder;
            builder.setDirection(oboe::Direction::Output)
                ->setDeviceId(targetDeviceId)
                ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
                ->setSharingMode(sharing)
                ->setFormat(oboe::AudioFormat::Float)
                ->setChannelCount(oboe::ChannelCount::Stereo)
                ->setSampleRate(sr)
                ->setUsage(oboe::Usage::Media)
                ->setContentType(oboe::ContentType::Music)
                ->setFramesPerCallback(256)
                ->setDataCallback(this)
                ->setErrorCallback(this);

            oboe::Result result = builder.openStream(stream_);
            if (result != oboe::Result::OK || !stream_) {
                stream_.reset();
                return false;
            }
            result = stream_->requestStart();
            if (result != oboe::Result::OK) {
                stream_->close();
                stream_.reset();
                return false;
            }
            return true;
        };

        bool ok = tryOpen(oboe::SharingMode::Exclusive, devId);
        if (!ok) ok = tryOpen(oboe::SharingMode::Shared, devId);
        if (!ok && targetDeviceIdIsSpecific(devId)) {
            LOGE("Placa devId=%d falhou — fallback para dispositivo padrao", devId);
            ok = tryOpen(oboe::SharingMode::Shared, oboe::kUnspecified);
        }
        if (!ok) {
            LOGE("Falha definitiva ao iniciar Oboe (devId=%d, sr=%d)", devId, sr);
            return false;
        }

        sampleRate_ = stream_->getSampleRate() > 0 ? stream_->getSampleRate() : sr;
        setPolyphonyLimit(maxVoices_.load(std::memory_order_relaxed));
#if !defined(USE_FLUIDSYNTH)
        for (int i = 0; i < MAX_LAYERS; ++i) {
            std::lock_guard<std::mutex> l(layers_[i].mtx);
            if (layers_[i].font) {
                configureFont(layers_[i].font);
            }
        }
#endif
#if defined(USE_FLUIDSYNTH)
        LOGI("Oboe ativo com backend FLUIDSYNTH (devId=%d, sr=%d, voices=%d)",
             stream_->getDeviceId(), sampleRate_, maxVoices_.load(std::memory_order_relaxed));
#else
        LOGI("Oboe ativo com backend TSF fallback (devId=%d, sr=%d, voices=%d)",
             stream_->getDeviceId(), sampleRate_, maxVoices_.load(std::memory_order_relaxed));
#endif
        return true;
    }

    static bool targetDeviceIdIsSpecific(int32_t devId) {
        return devId != oboe::kUnspecified && devId != 0;
    }

#if !defined(USE_FLUIDSYNTH)
    void configureFont(tsf* font) {
        tsf_set_output(font, TSF_STEREO_INTERLEAVED, sampleRate_, TSF_GAIN_DB);
        tsf_set_max_voices(font, maxVoices_.load(std::memory_order_relaxed));
    }
#endif

    static float velocityCurve(int velocity, int mode) {
        float v = std::clamp(velocity / 127.0f, 0.0f, 1.0f);
        float expVal = (mode == 0) ? 0.65f : (mode == 2 ? 1.25f : 0.72f);
        return std::clamp(std::pow(v, expVal), 0.02f, 1.0f);
    }

    void drainMidiQueue() {
        uint32_t t = midiTail_.load(std::memory_order_relaxed);
        uint32_t h = midiHead_.load(std::memory_order_acquire);
        const int chFilter = midiChannel_.load(std::memory_order_relaxed);
        while (t != h) {
            MidiEvent ev = midiRing_[t];
            uint8_t cmd = ev.status & 0xF0;
            uint8_t ch = ev.status & 0x0F;
            if (chFilter >= 0 && cmd != 0xF0 && ch != static_cast<uint8_t>(chFilter)) {
                t = (t + 1) % MIDI_RING_SIZE;
                continue;
            }
            if (cmd == 0x90 && ev.d2 > 0) {
                noteOn(ev.d1, ev.d2);
            } else if (cmd == 0x80 || (cmd == 0x90 && ev.d2 == 0)) {
                noteOff(ev.d1);
            } else if (cmd == 0xB0) {
                if (ev.d1 == 64) setSustain(ev.d2 >= 64);
                else if (ev.d1 == 11) exprGain_.store(std::clamp(ev.d2 / 127.0f, 0.0f, 1.0f), std::memory_order_relaxed);
                else if (ev.d1 == 1) modDepth_.store(std::clamp(ev.d2 / 127.0f, 0.0f, 1.0f), std::memory_order_relaxed);
                else if (ev.d1 == 120 || ev.d1 == 123) {
                    setSustain(false);
                    allNotesOff();
                }
            } else if (cmd == 0xE0) {
                int bend = (static_cast<int>(ev.d2) << 7) | static_cast<int>(ev.d1);
                float norm = (bend - 8192) / 8192.0f;
                setPitchBend(norm);
            }
            t = (t + 1) % MIDI_RING_SIZE;
        }
        midiTail_.store(t, std::memory_order_release);
    }

    struct MidiEvent { uint8_t status; uint8_t d1; uint8_t d2; };
    static constexpr int MIDI_RING_SIZE = 256;

    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    int32_t outputDeviceId_ = 0;
    int32_t requestedSampleRate_ = 48000;
    int32_t sampleRate_ = 48000;

    std::atomic<int> maxVoices_{DEFAULT_MAX_VOICES};
    std::atomic<int> interpQuality_{1};
    std::atomic<int> velCurveMode_{1};
    std::atomic<int> crossfadeSamples_{256};

    LayerSlot layers_[MAX_LAYERS];
    std::vector<float> scratch_;

    float limiterGain_ = 1.0f;
    std::atomic<float> eqLowDb_{0.0f};
    std::atomic<float> eqMidDb_{0.0f};
    std::atomic<float> eqHighDb_{0.0f};
    float eqLowStateL_ = 0.0f, eqLowStateR_ = 0.0f;
    float eqHighStateL_ = 0.0f, eqHighStateR_ = 0.0f;

    std::atomic<float> reverbRoomSize_{0.65f};
    std::atomic<float> reverbDamping_{0.45f};
    std::atomic<float> reverbMix_{0.15f};
    float reverbBufL_[16384]{};
    float reverbBufR_[16384]{};
    int reverbIdx_ = 0;

    std::atomic<float> chorusMix_{0.0f};
    std::atomic<float> delayMix_{0.0f};
    float delayBufL_[32768]{};
    float delayBufR_[32768]{};
    int delayIdx_ = 0;
    float chorusPhase_ = 0.0f;

    std::atomic<float> compGain_{1.0f};
    float compEnv_ = 0.0f;

    MidiEvent midiRing_[MIDI_RING_SIZE]{};
    std::atomic<uint32_t> midiHead_{0};
    std::atomic<uint32_t> midiTail_{0};

    std::atomic<float> exprGain_{1.0f};
    std::atomic<float> modDepth_{0.0f};
    std::atomic<int> midiChannel_{-1};
    std::atomic<float> pitchBend_{0.0f};
    std::atomic<int> liveGroup_{0}; // 0 = teclado principal; 1 = módulo/parts
    std::atomic<int> arrangerDrumPart_{10};
    std::atomic<int> arrangerBassPart_{11};
    std::atomic<bool> arrangerActive_{false};
};

TeclasAudioEngine gEngine;

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeInitEngine(JNIEnv*, jobject) {
    return gEngine.start() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetOutputDevice(JNIEnv*, jobject, jint deviceId) {
    gEngine.setOutputDeviceId(deviceId);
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
Java_com_tiagomaia_teclastm_MainActivity_nativeSetLiveGroup(
    JNIEnv*, jobject, jint group
) {
    gEngine.setLiveGroup(group);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetArrangerParts(
    JNIEnv*, jobject, jint drumPart, jint bassPart, jboolean active
) {
    gEngine.setArrangerParts(drumPart, bassPart, active == JNI_TRUE);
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
Java_com_tiagomaia_teclastm_MainActivity_nativeNoteOnLayer(
    JNIEnv*, jobject, jint layer, jint note, jint velocity
) {
    gEngine.noteOnLayer(layer, note, velocity);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeNoteOffLayer(
    JNIEnv*, jobject, jint layer, jint note
) {
    gEngine.noteOffLayer(layer, note);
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
    std::string name = gEngine.getPresetName(layer, index);
    return env->NewStringUTF(name.c_str());
}

JNIEXPORT jint JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeGetXRuns(JNIEnv*, jobject) {
    return gEngine.getXRuns();
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetEq(
    JNIEnv*, jobject, jfloat lowDb, jfloat midDb, jfloat highDb
) {
    gEngine.setEq(lowDb, midDb, highDb);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetFxMix(
    JNIEnv*, jobject, jfloat rev, jfloat cho, jfloat dly
) {
    gEngine.setFxMix(rev, cho, dly);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetCompGain(
    JNIEnv*, jobject, jfloat gain
) {
    gEngine.setCompGain(gain);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetSampleRate(
    JNIEnv*, jobject, jint sr
) {
    gEngine.setSampleRate(sr);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativePushMidi(
    JNIEnv*, jobject, jint status, jint d1, jint d2
) {
    gEngine.pushMidi(static_cast<uint8_t>(status), static_cast<uint8_t>(d1), static_cast<uint8_t>(d2));
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetMidiChannel(
    JNIEnv*, jobject, jint ch
) {
    gEngine.setMidiChannel(ch);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetPolyphonyLimit(
    JNIEnv*, jobject, jint limit
) {
    gEngine.setPolyphonyLimit(limit);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetAudioProfile(
    JNIEnv*, jobject, jint interp, jint velCurve
) {
    gEngine.setAudioProfile(interp, velCurve);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetLayerMix(
    JNIEnv*, jobject, jint layer, jfloat vol, jfloat rev, jfloat cho, jfloat dly
) {
    if (layer < 0 || layer >= MAX_LAYERS) return;
    gEngine.setLayerVolume(layer, vol);
    gEngine.setFxMix(rev, cho, dly);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetReverbParams(
    JNIEnv*, jobject, jfloat roomSize, jfloat damping, jfloat wet
) {
    gEngine.setReverbParams(roomSize, damping, wet);
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetCrossfadeSamples(
    JNIEnv*, jobject, jint samples
) {
    gEngine.setCrossfadeSamples(samples);
}

} // extern "C"
