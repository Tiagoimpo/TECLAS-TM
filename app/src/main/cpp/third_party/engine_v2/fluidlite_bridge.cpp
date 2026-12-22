#include "fluidlite_bridge.h"

#ifdef USE_FLUIDLITE
#include <fluidlite.h>
#endif

namespace teclastm::v2 {

FluidLiteBridge::~FluidLiteBridge() {
    shutdown();
}

bool FluidLiteBridge::init(double sampleRate, int polyphony) {
#ifdef USE_FLUIDLITE
    shutdown();
    auto* settings = new_fluid_settings();
    if (!settings) return false;

    fluid_settings_setnum(settings, "synth.sample-rate", sampleRate);
    fluid_settings_setint(settings, "synth.polyphony", polyphony);

    auto* synth = new_fluid_synth(settings);
    if (!synth) {
        delete_fluid_settings(settings);
        return false;
    }

    settings_ = settings;
    synth_ = synth;
    sfId_ = -1;
    return true;
#else
    (void)sampleRate;
    (void)polyphony;
    return false;
#endif
}

bool FluidLiteBridge::loadSoundFont(const char* path) {
#ifdef USE_FLUIDLITE
    if (!synth_ || !path || path[0] == '\0') return false;
    auto* synth = static_cast<fluid_synth_t*>(synth_);
    if (sfId_ >= 0) {
        fluid_synth_sfunload(synth, sfId_, 1);
        sfId_ = -1;
    }
    int id = fluid_synth_sfload(synth, path, 1);
    if (id < 0) return false;
    sfId_ = id;
    return true;
#else
    (void)path;
    return false;
#endif
}

void FluidLiteBridge::noteOn(int channel, int key, int velocity) {
#ifdef USE_FLUIDLITE
    if (!synth_) return;
    fluid_synth_noteon(static_cast<fluid_synth_t*>(synth_), channel, key, velocity);
#else
    (void)channel;
    (void)key;
    (void)velocity;
#endif
}

void FluidLiteBridge::noteOff(int channel, int key) {
#ifdef USE_FLUIDLITE
    if (!synth_) return;
    fluid_synth_noteoff(static_cast<fluid_synth_t*>(synth_), channel, key);
#else
    (void)channel;
    (void)key;
#endif
}

void FluidLiteBridge::renderFloatStereo(float* outInterleaved, int frames) {
#ifdef USE_FLUIDLITE
    if (!outInterleaved || frames <= 0) return;
    if (!synth_) {
        for (int i = 0; i < frames * 2; ++i) outInterleaved[i] = 0.0f;
        return;
    }
    auto* synth = static_cast<fluid_synth_t*>(synth_);
    fluid_synth_write_float(synth, frames, outInterleaved, 0, 2, outInterleaved, 1, 2);
#else
    if (!outInterleaved || frames <= 0) return;
    for (int i = 0; i < frames * 2; ++i) outInterleaved[i] = 0.0f;
#endif
}

void FluidLiteBridge::shutdown() {
#ifdef USE_FLUIDLITE
    if (synth_) {
        auto* synth = static_cast<fluid_synth_t*>(synth_);
        if (sfId_ >= 0) {
            fluid_synth_sfunload(synth, sfId_, 1);
            sfId_ = -1;
        }
        delete_fluid_synth(synth);
        synth_ = nullptr;
    }
    if (settings_) {
        delete_fluid_settings(static_cast<fluid_settings_t*>(settings_));
        settings_ = nullptr;
    }
#endif
}

} // namespace teclastm::v2
