#include "third_party/engine_v2/fluidlite_bridge.h"
#if __has_include("fluidlite.h")
#include "fluidlite.h"
#elif __has_include("../fluidlite/include/fluidlite.h")
#include "../fluidlite/include/fluidlite.h"
#else
#include "../../fluidlite/include/fluidlite.h"
#endif

namespace teclastm::v2 {

FluidLiteBridge::~FluidLiteBridge() {
    shutdown();
}

bool FluidLiteBridge::init(double sampleRate, int polyphony) {
    shutdown();

    auto* settings = new_fluid_settings();
    if (!settings) return false;

    fluid_settings_setnum(settings, "synth.sample-rate", sampleRate > 0.0 ? sampleRate : 48000.0);
    fluid_settings_setint(settings, "synth.polyphony", polyphony > 0 ? polyphony : 128);

    auto* synth = new_fluid_synth(settings);
    if (!synth) {
        delete_fluid_settings(settings);
        return false;
    }

    settings_ = settings;
    synth_ = synth;
    sfId_ = -1;
    return true;
}

bool FluidLiteBridge::loadSoundFont(const char* path) {
    if (!synth_ || !path || path[0] == '\0') return false;
    auto* synth = static_cast<fluid_synth_t*>(synth_);
    const int id = fluid_synth_sfload(synth, path, 1);
    if (id == FLUID_FAILED) return false;
    sfId_ = id;
    return true;
}

void FluidLiteBridge::noteOn(int channel, int key, int velocity) {
    if (!synth_) return;
    fluid_synth_noteon(static_cast<fluid_synth_t*>(synth_), channel, key, velocity);
}

void FluidLiteBridge::noteOff(int channel, int key) {
    if (!synth_) return;
    fluid_synth_noteoff(static_cast<fluid_synth_t*>(synth_), channel, key);
}

void FluidLiteBridge::renderFloatStereo(float* outInterleaved, int frames) {
    if (!synth_ || !outInterleaved || frames <= 0) return;
    fluid_synth_write_float(
        static_cast<fluid_synth_t*>(synth_),
        frames,
        outInterleaved, 0, 2,
        outInterleaved, 1, 2
    );
}

void FluidLiteBridge::shutdown() {
    if (synth_) {
        delete_fluid_synth(static_cast<fluid_synth_t*>(synth_));
        synth_ = nullptr;
    }
    if (settings_) {
        delete_fluid_settings(static_cast<fluid_settings_t*>(settings_));
        settings_ = nullptr;
    }
    sfId_ = -1;
}

} // namespace teclastm::v2
