#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>
#include <atomic>
#include <array>
#include <mutex>
#include <vector>
#include <algorithm>
#include <cstdint>
#include <fstream>
#include <iterator>
#include "third_party/engine_v2/fluidlite_bridge.h"
namespace teclastm::v2 { FluidLiteBridge* getActiveBridge(); }

#include <cmath>
#include <memory>
#include <string>

#if defined(USE_FLUIDSYNTH)
#include <fluidsynth.h>
#else
#define TSF_IMPLEMENTATION
#include "third_party/tsf.h"
#endif

#define LOG_TAG "TECLAS_TM_ENGINE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int MAX_LAYERS = 8;
constexpr float TSF_GAIN_DB = 3.0f;
constexpr int DEFAULT_MAX_VOICES = 256;
constexpr int MAX_VOICES_CAP = 512;

struct PresetInfo {
    int bank = 0;
    int program = 0;
    std::string name;
};

std::vector<PresetInfo> readSf2PresetHeaders(const char* path) {
    std::ifstream input(path, std::ios::binary);
    if (!input) return {};
    const std::vector<uint8_t> bytes(
        (std::istreambuf_iterator<char>(input)), std::istreambuf_iterator<char>()
    );
    auto tag = [&](size_t at, const char* value) {
        return at + 4 <= bytes.size() &&
            bytes[at] == value[0] && bytes[at + 1] == value[1] &&
            bytes[at + 2] == value[2] && bytes[at + 3] == value[3];
    };
    auto u16 = [&](size_t at) -> uint16_t {
        return static_cast<uint16_t>(bytes[at]) |
            (static_cast<uint16_t>(bytes[at + 1]) << 8);
    };
    auto u32 = [&](size_t at) -> uint32_t {
        return static_cast<uint32_t>(bytes[at]) |
            (static_cast<uint32_t>(bytes[at + 1]) << 8) |
            (static_cast<uint32_t>(bytes[at + 2]) << 16) |
            (static_cast<uint32_t>(bytes[at + 3]) << 24);
    };

    std::vector<PresetInfo> result;
    if (bytes.size() < 12 || !tag(0, "RIFF") || !tag(8, "sfbk")) return result;
    size_t chunk = 12;
    while (chunk + 8 <= bytes.size()) {
        const uint32_t chunkSize = u32(chunk + 4);
        const size_t data = chunk + 8;
        const size_t end = std::min(bytes.size(), data + static_cast<size_t>(chunkSize));
        if (tag(chunk, "LIST") && chunkSize >= 4 && tag(data, "pdta")) {
            size_t sub = data + 4;
            while (sub + 8 <= end) {
                const uint32_t subSize = u32(sub + 4);
                const size_t subData = sub + 8;
                const size_t subEnd = std::min(end, subData + static_cast<size_t>(subSize));
                if (tag(sub, "phdr")) {
                    constexpr size_t RECORD_SIZE = 38;
                    for (size_t record = subData; record + RECORD_SIZE <= subEnd; record += RECORD_SIZE) {
                        std::string name(reinterpret_cast<const char*>(bytes.data() + record), 20);
                        const size_t nul = name.find('\0');
                        if (nul != std::string::npos) name.resize(nul);
                        if (name == "EOP") break;
                        PresetInfo preset;
                        preset.program = static_cast<int>(u16(record + 20));
                        preset.bank = static_cast<int>(u16(record + 22));
                        preset.name = std::move(name);
                        result.push_back(std::move(preset));
                    }
                    return result;
                }
                sub = subEnd + (subSize & 1u);
            }
        }
        chunk = end + (chunkSize & 1u);
    }
    return result;
}

struct LayerSlot {
    std::mutex mtx;
#if defined(USE_FLUIDSYNTH)
    fluid_settings_t* settings = nullptr;
    fluid_synth_t* synth = nullptr;
    int sfontId = -1;
#else
    tsf* font = nullptr;
#endif
    std::vector<PresetInfo> presets;
    int presetIndex = 0;
    std::string sf2Path;
    std::atomic<float> volume{0.85f};
    std::atomic<float> pan{0.5f};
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
            LOGE("slot=L%d arquivo=%s sucesso=false erro=sfload", layer + 1, path);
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
        if (presets.empty()) {
            LOGE("slot=L%d arquivo=%s sucesso=false erro=sem_presets", layer + 1, path);
            delete_fluid_synth(synth);
            delete_fluid_settings(settings);
            return false;
        }
        const int safePreset = std::clamp(presetIndex, 0, static_cast<int>(presets.size()) - 1);
        const auto& selectedPreset = presets[static_cast<size_t>(safePreset)];
        const int programResult = fluid_synth_program_select(
            synth, 0, sfontId, selectedPreset.bank, selectedPreset.program
        );
        if (programResult != FLUID_OK) {
            LOGE("slot=L%d arquivo=%s bank=%d program=%d sucesso=false erro=program_select",
                 layer + 1, path, selectedPreset.bank, selectedPreset.program);
            delete_fluid_synth(synth);
            delete_fluid_settings(settings);
            return false;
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
            layers_[layer].sf2Path = path;
        }
        if (oldSynth) delete_fluid_synth(oldSynth);
        if (oldSettings) delete_fluid_settings(oldSettings);
        const auto& activePreset = layers_[layer].presets[static_cast<size_t>(safePreset)];
        LOGI("slot=L%d arquivo=%s bank=%d program=%d preset=%s sucesso=true total=%d",
             layer + 1, path, activePreset.bank, activePreset.program, activePreset.name.c_str(),
             static_cast<int>(presetCount));
        return true;
#else
        tsf* loaded = tsf_load_filename(path);
        if (!loaded) {
            LOGE("Falha ao carregar SF2 na camada %d: %s", layer, path);
            return false;
        }
        configureFont(loaded);
        const int count = tsf_get_presetcount(loaded);
        if (count <= 0) {
            LOGE("slot=L%d arquivo=%s sucesso=false erro=sem_presets", layer + 1, path);
            tsf_close(loaded);
            return false;
        }
        const int safePreset = std::clamp(presetIndex, 0, count - 1);
        auto presetHeaders = readSf2PresetHeaders(path);
        if (presetHeaders.size() < static_cast<size_t>(count)) {
            presetHeaders.resize(static_cast<size_t>(count));
            for (int i = 0; i < count; ++i) {
                if (presetHeaders[static_cast<size_t>(i)].name.empty()) {
                    presetHeaders[static_cast<size_t>(i)].bank = 0;
                    presetHeaders[static_cast<size_t>(i)].program = i;
                    const char* presetName = tsf_get_presetname(loaded, i);
                    presetHeaders[static_cast<size_t>(i)].name = presetName ? presetName : "";
                }
            }
        } else if (presetHeaders.size() > static_cast<size_t>(count)) {
            presetHeaders.resize(static_cast<size_t>(count));
        }

        tsf* old = nullptr;
        {
            std::lock_guard<std::mutex> l(layers_[layer].mtx);
            old = layers_[layer].font;
            layers_[layer].font = loaded;
            layers_[layer].presets = std::move(presetHeaders);
            layers_[layer].presetIndex = safePreset;
            layers_[layer].sf2Path = path;
        }
        if (old) tsf_close(old);
        const auto& activePreset = layers_[layer].presets[static_cast<size_t>(safePreset)];
        LOGI("slot=L%d arquivo=%s bank=%d program=%d preset=%s presetIndex=%d sucesso=true total=%d",
             layer + 1, path, activePreset.bank, activePreset.program, activePreset.name.c_str(), safePreset, count);
        return true;
#endif
    }

    bool setLayerPreset(int layer, int presetIndex) {
        if (layer < 0 || layer >= MAX_LAYERS) return false;
        std::lock_guard<std::mutex> l(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
        if (!layers_[layer].synth || layers_[layer].presets.empty()) return false;
        const int safeIdx = std::clamp(presetIndex, 0, static_cast<int>(layers_[layer].presets.size()) - 1);
        const auto& preset = layers_[layer].presets[safeIdx];
        fluid_synth_all_notes_off(layers_[layer].synth, -1);
        const int result = fluid_synth_program_select(
            layers_[layer].synth, 0, layers_[layer].sfontId, preset.bank, preset.program
        );
        if (result != FLUID_OK) {
            LOGE("slot=L%d arquivo=%s bank=%d program=%d sucesso=false",
                 layer + 1, layers_[layer].sf2Path.c_str(), preset.bank, preset.program);
            return false;
        }
        layers_[layer].presetIndex = safeIdx;
        LOGI("slot=L%d arquivo=%s bank=%d program=%d preset=%s sucesso=true",
             layer + 1, layers_[layer].sf2Path.c_str(), preset.bank, preset.program, preset.name.c_str());
        return true;
#else
        if (!layers_[layer].font) return false;
        const int count = tsf_get_presetcount(layers_[layer].font);
        if (count <= 0) return false;
        const int safeIdx = std::clamp(presetIndex, 0, count - 1);
        tsf_note_off_all(layers_[layer].font);
        layers_[layer].presetIndex = safeIdx;
        const PresetInfo preset = safeIdx < static_cast<int>(layers_[layer].presets.size())
            ? layers_[layer].presets[static_cast<size_t>(safeIdx)]
            : PresetInfo{0, safeIdx, ""};
        LOGI("slot=L%d arquivo=%s bank=%d program=%d preset=%s presetIndex=%d sucesso=true",
             layer + 1, layers_[layer].sf2Path.c_str(), preset.bank, preset.program,
             preset.name.c_str(), safeIdx);
        return true;
#endif
    }

    void setLayerVolume(int layer, float vol01) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        layers_[layer].volume.store(std::clamp(vol01, 0.0f, 1.0f), std::memory_order_relaxed);
    }

    void setLayerPan(int layer, float pan) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        layers_[layer].pan.store(std::clamp(pan, 0.0f, 1.0f), std::memory_order_relaxed);
    }

    void setLayerEnabled(int layer, bool enabled) {
        if (layer < 0 || layer >= MAX_LAYERS) return;
        layers_[layer].enabled.store(enabled, std::memory_order_relaxed);
        if (!enabled) {
            // Release voices before the layer becomes silent so re-enabling it
            // cannot expose notes that were left sounding while disabled.
            std::lock_guard<std::mutex> lock(layers_[layer].mtx);
#if defined(USE_FLUIDSYNTH)
            if (layers_[layer].synth) {
                fluid_synth_all_sounds_off(layers_[layer].synth, -1);
                fluid_synth_cc(layers_[layer].synth, 0, 64, 0);
            }
#else
            if (layers_[layer].font) {
                tsf_note_off_all(layers_[layer].font);
            }
#endif
            layers_[layer].sustain.store(false, std::memory_order_relaxed);
        }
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

    void noteOn(int note, int velocity) {
        int velInt = std::clamp(velocity, 1, 127);
        float vel = velocityCurve(velInt, velCurveMode_.load(std::memory_order_relaxed));
        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (!layers_[i].enabled.load(std::memory_order_relaxed)) continue;
            std::lock_guard<std::mutex> l(layers_[i].mtx);
#if defined(USE_FLUIDSYNTH)
            if (layers_[i].synth) {
                int curvedVel = std::clamp(static_cast<int>(vel * 127.0f), 1, 127);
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
        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (layers_[i].sustain.load(std::memory_order_relaxed)) continue;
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
        arrangerPlaying_.store(false, std::memory_order_release);
        arrangerStopPending_.store(true, std::memory_order_release);
#if !defined(USE_FLUIDSYNTH)
        if (auto* bridge = teclastm::v2::getActiveBridge()) bridge->allNotesOff();
#endif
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

    void configureArranger(bool playing, int bpm, int style, int section, int density, int loopBars, bool bassLock) {
        arrangerBpm_.store(std::clamp(bpm, 45, 180), std::memory_order_relaxed);
        arrangerStyle_.store(std::clamp(style, 0, 4), std::memory_order_relaxed);
        arrangerSection_.store(std::clamp(section, 0, 7), std::memory_order_relaxed);
        arrangerDensity_.store(std::clamp(density, 0, 100), std::memory_order_relaxed);
        arrangerLoopBars_.store(std::clamp(loopBars, 1, 8), std::memory_order_relaxed);
        arrangerBassLock_.store(bassLock, std::memory_order_relaxed);
        if (!playing) {
            arrangerPlaying_.store(false, std::memory_order_release);
            arrangerStopPending_.store(true, std::memory_order_release);
            return;
        }
        arrangerResetPending_.store(true, std::memory_order_release);
        arrangerPlaying_.store(true, std::memory_order_release);
    }

    int getArrangerPosition() const {
        return arrangerBar_.load(std::memory_order_relaxed);
    }

    int getArrangerStep() const {
        return arrangerStepIndex_.load(std::memory_order_relaxed);
    }

    void setArrangerChord(int rootMidi, int bassMidi, int quality) {
        arrangerRootMidi_.store(std::clamp(rootMidi, 0, 127), std::memory_order_relaxed);
        arrangerBassMidi_.store(std::clamp(bassMidi, 0, 127), std::memory_order_relaxed);
        arrangerChordQuality_.store(std::clamp(quality, 0, 13), std::memory_order_relaxed);
    }

    void processArranger(int frames) {
#if !defined(USE_FLUIDSYNTH)
        auto* bridge = teclastm::v2::getActiveBridge();
        if (arrangerResetPending_.exchange(false, std::memory_order_acq_rel)) {
            arrangerFramesToTick_ = 0.0f;
            arrangerStepIndex_.store(0, std::memory_order_relaxed);
            arrangerBar_.store(0, std::memory_order_relaxed);
        }
        if (arrangerStopPending_.exchange(false, std::memory_order_acq_rel)) {
            if (bridge) {
                bridge->allNotesOff(1);
                bridge->allNotesOff(2);
                bridge->allNotesOff(9);
            }
            arrangerActiveBass_ = -1;
            arrangerActiveChordCount_ = 0;
            arrangerActiveDrumCount_ = 0;
        }
        if (!arrangerPlaying_.load(std::memory_order_acquire) || !bridge) return;
        const int bpm = arrangerBpm_.load(std::memory_order_relaxed);
        const int style = arrangerStyle_.load(std::memory_order_relaxed);
        const int section = arrangerSection_.load(std::memory_order_relaxed);
        const int density = arrangerDensity_.load(std::memory_order_relaxed);
        const int stepsPerBar = style == 1 ? 6 : 8;
        const float framesPerStep = static_cast<float>(sampleRate_) * 30.0f / static_cast<float>(bpm);
        arrangerFramesToTick_ -= static_cast<float>(frames);
        while (arrangerFramesToTick_ <= 0.0f && arrangerPlaying_.load(std::memory_order_relaxed)) {
            arrangerFramesToTick_ += std::max(1.0f, framesPerStep);
            arrangerStep();
            arrangerStepIndex_++;
            if (arrangerStepIndex_ >= stepsPerBar) {
                arrangerStepIndex_ = 0;
                arrangerBar_.fetch_add(1, std::memory_order_relaxed);
                const int loopBars = arrangerLoopBars_.load(std::memory_order_relaxed);
                if (arrangerBar_.load(std::memory_order_relaxed) >= loopBars) arrangerBar_.store(0, std::memory_order_relaxed);
            }
        }
#else
        (void)frames;
#endif
    }

    void arrangerStep() {
#if !defined(USE_FLUIDSYNTH)
        auto* bridge = teclastm::v2::getActiveBridge();
        if (!bridge) return;
        if (arrangerActiveBass_ >= 0) bridge->noteOff(1, arrangerActiveBass_);
        for (int i = 0; i < arrangerActiveChordCount_; ++i) bridge->noteOff(2, arrangerActiveChord_[i]);
        for (int i = 0; i < arrangerActiveDrumCount_; ++i) bridge->noteOff(9, arrangerActiveDrum_[i]);
        arrangerActiveBass_ = -1;
        arrangerActiveChordCount_ = 0;
        arrangerActiveDrumCount_ = 0;

        const int step = arrangerStepIndex_;
        const int style = arrangerStyle_.load(std::memory_order_relaxed);
        const int section = arrangerSection_.load(std::memory_order_relaxed);
        const int density = arrangerDensity_.load(std::memory_order_relaxed);
        const int rootMidi = arrangerRootMidi_.load(std::memory_order_relaxed);
        const int bassMidi = arrangerBassLock_.load(std::memory_order_relaxed)
            ? arrangerBassMidi_.load(std::memory_order_relaxed)
            : rootMidi - 12;
        const int vel = std::clamp(48 + density * 65 / 100, 1, 120);
        const bool sixEight = style == 1;
        const int stepsPerBar = sixEight ? 6 : 8;
        const bool fill = section == 4 || section == 5;
        const bool breakPart = section == 6;
        const bool intro = section == 0;
        const bool chorus = section == 2;
        const bool bridgePart = section == 3;
        const bool ending = section == 7;
        if (breakPart) return;

        bool kick = step == 0 || (!sixEight && step == 4);
        bool snare = sixEight ? step == 3 : (step == 2 || step == 6);
        if (style == 2) {
            kick = kick || (!sixEight && step == 3);
        } else if (style == 3) {
            kick = kick || step == 3 || step == (sixEight ? 4 : 7);
            snare = snare || (!sixEight && step == 5);
        } else if (style == 4) {
            kick = kick || step == (sixEight ? 3 : 7);
        }
        if (intro) snare = false;
        if (bridgePart && step % 2 != 0) { kick = false; snare = false; }
        if (ending) { kick = step == 0; snare = false; }
        if (fill) {
            kick = kick || step == 3 || step == (sixEight ? 5 : 7);
            snare = snare || step == (sixEight ? 4 : 6);
        }
        const bool hat = density > 8 && (step % (density > 65 || chorus || fill ? 1 : 2) == 0);
        if (kick) {
            bridge->noteOn(9, 36, vel);
            arrangerActiveDrum_[arrangerActiveDrumCount_++] = 36;
        }
        if (snare && arrangerActiveDrumCount_ < 4) {
            const int snareNote = style == 3 ? 39 : 38;
            bridge->noteOn(9, snareNote, std::min(127, vel + 5));
            arrangerActiveDrum_[arrangerActiveDrumCount_++] = snareNote;
        }
        if (hat && arrangerActiveDrumCount_ < 4) {
            bridge->noteOn(9, 42, std::max(1, vel - 18));
            arrangerActiveDrum_[arrangerActiveDrumCount_++] = 42;
        }

        const int bassStride = (style == 1) ? 3 : (style == 3 || style == 4 ? 1 : 2);
        if ((step % bassStride == 0 || fill) && (!intro || step == 0) && (!ending || step == 0)) {
            const int note = std::clamp(bassMidi, 28, 60);
            bridge->noteOn(1, note, vel);
            arrangerActiveBass_ = note;
        }
        const bool chordHit = (step == 0) || (chorus && step == stepsPerBar / 2) ||
            (style == 3 && step == stepsPerBar / 2) || (fill && step % 2 == 0);
        if (chordHit && density > 12) {
            const int quality = arrangerChordQuality_.load(std::memory_order_relaxed);
            const bool minor = quality == 1 || quality == 8 || quality == 9 || quality == 10 || quality == 11 || quality == 13;
            const int third = (quality == 2) ? 2 : ((quality == 3) ? 5 : (minor ? 3 : 4));
            const int fifth = (quality == 4 || quality == 10 || quality == 11) ? 6 : (quality == 5 ? 8 : 7);
            const int base = std::clamp(rootMidi + 12, 48, 76);
            int notes[4] = {base, std::min(127, base + third), std::min(127, base + fifth), -1};
            if (quality == 6 || quality == 8 || quality == 10) notes[3] = std::min(127, base + 10);
            else if (quality == 7 || quality == 9) notes[3] = std::min(127, base + 11);
            else if (quality == 11) notes[3] = std::min(127, base + 9);
            else if (quality == 12 || quality == 13) notes[3] = std::min(127, base + 9);
            for (int i = 0; i < 4 && notes[i] >= 0; ++i) {
                bridge->noteOn(2, notes[i], std::max(1, vel - 12));
                arrangerActiveChord_[arrangerActiveChordCount_++] = notes[i];
            }
        }
#endif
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
        processArranger(numFrames);

        // The real-time callback must never grow a container or allocate memory.
        // 8192 interleaved samples cover up to 4096 stereo frames; oversized
        // callbacks are rendered as silence rather than risking a heap allocation.
        if (totalSamples < 0 || static_cast<size_t>(totalSamples) > scratch_.size()) {
            return oboe::DataCallbackResult::Continue;
        }

        for (int i = 0; i < MAX_LAYERS; ++i) {
            if (!layers_[i].enabled.load(std::memory_order_relaxed)) continue;
            float vol = layers_[i].volume.load(std::memory_order_relaxed);
            if (vol <= 0.0001f) continue;
            const float pan = layers_[i].pan.load(std::memory_order_relaxed);
            const float panL = pan < 0.5f ? 1.0f : 2.0f * (1.0f - pan);
            const float panR = pan > 0.5f ? 1.0f : 2.0f * pan;

            std::unique_lock<std::mutex> l(layers_[i].mtx, std::try_to_lock);
            if (!l.owns_lock()) continue;

            std::fill(scratch_.begin(), scratch_.begin() + totalSamples, 0.0f);
#if defined(USE_FLUIDSYNTH)
            if (!layers_[i].synth) continue;
            fluid_synth_write_float(layers_[i].synth, numFrames, scratch_.data(), 0, 2, scratch_.data(), 1, 2);
#else
            if (!layers_[i].font) continue;
            tsf_render_float(layers_[i].font, scratch_.data(), numFrames, 0);
#endif

            for (int s = 0; s < totalSamples; s += 2) {
                out[s] += scratch_[s] * vol * panL;
                out[s + 1] += scratch_[s + 1] * vol * panR;
            }
        }

#if !defined(USE_FLUIDSYNTH)
        // The shared FluidLite bridge is reserved for arranger parts only;
        // it is never used as the L1 keyboard instrument.
        if (auto* arrangerSynth = teclastm::v2::getActiveBridge()) {
            std::fill(scratch_.begin(), scratch_.begin() + totalSamples, 0.0f);
            arrangerSynth->renderFloatStereo(scratch_.data(), numFrames);
            for (int s = 0; s < totalSamples; ++s) out[s] += scratch_[s] * 0.70f;
        }
#endif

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
            if (!std::isfinite(peak)) peak = 0.0f;
            if (!std::isfinite(compEnv_)) compEnv_ = 0.0f;
            float coeff = peak > compEnv_ ? 0.12f : 0.015f;
            compEnv_ += (peak - compEnv_) * coeff;
            float gr = compEnv_ > 0.45f ? (0.45f / compEnv_) : 1.0f;
            float g = compTarget * std::clamp(gr, 0.4f, 1.0f);
            if (!std::isfinite(g)) g = 1.0f;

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
            // Etapa 3 (ajuste): sem dupla saturação em série; garante faixa segura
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
    std::array<float, 8192> scratch_{};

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

    std::atomic<bool> arrangerPlaying_{false};
    std::atomic<bool> arrangerStopPending_{false};
    std::atomic<bool> arrangerResetPending_{false};
    std::atomic<int> arrangerBpm_{72};
    std::atomic<int> arrangerStyle_{0};
    std::atomic<int> arrangerSection_{0};
    std::atomic<int> arrangerDensity_{55};
    std::atomic<int> arrangerLoopBars_{4};
    std::atomic<bool> arrangerBassLock_{true};
    std::atomic<int> arrangerRootMidi_{60};
    std::atomic<int> arrangerBassMidi_{48};
    std::atomic<int> arrangerChordQuality_{0};
    float arrangerFramesToTick_ = 0.0f;
    std::atomic<int> arrangerStepIndex_{0};
    std::atomic<int> arrangerBar_{0};
    int arrangerActiveBass_ = -1;
    int arrangerActiveChord_[4]{};
    int arrangerActiveChordCount_ = 0;
    int arrangerActiveDrum_[4]{};
    int arrangerActiveDrumCount_ = 0;

    MidiEvent midiRing_[MIDI_RING_SIZE]{};
    std::atomic<uint32_t> midiHead_{0};
    std::atomic<uint32_t> midiTail_{0};

    std::atomic<float> exprGain_{1.0f};
    std::atomic<float> modDepth_{0.0f};
    std::atomic<int> midiChannel_{-1};
    std::atomic<float> pitchBend_{0.0f};
};

TeclasAudioEngine gEngine;

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeConfigureArranger(
    JNIEnv*, jobject, jboolean playing, jint bpm, jint style, jint section,
    jint density, jint loopBars, jboolean bassLock
) {
    gEngine.configureArranger(playing == JNI_TRUE, bpm, style, section, density, loopBars, bassLock == JNI_TRUE);
}

JNIEXPORT jint JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeGetArrangerPosition(JNIEnv*, jobject) {
    return gEngine.getArrangerPosition();
}

JNIEXPORT jint JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeGetArrangerStep(JNIEnv*, jobject) {
    return gEngine.getArrangerStep();
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetArrangerChord(
    JNIEnv*, jobject, jint rootMidi, jint bassMidi, jint quality
) {
    gEngine.setArrangerChord(rootMidi, bassMidi, quality);
}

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

JNIEXPORT jboolean JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetLayerPreset(
    JNIEnv*, jobject, jint layer, jint presetIndex
) {
    return gEngine.setLayerPreset(layer, presetIndex) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_tiagomaia_teclastm_MainActivity_nativeSetLayerPan(
    JNIEnv*, jobject, jint layer, jfloat pan
) {
    gEngine.setLayerPan(layer, pan);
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
