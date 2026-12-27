#include "fluidlite_bridge.h"
#include "fluidlite.h"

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
    if (id < 0) return false;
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

void FluidLiteBridge::allNotesOff(int channel) {
    if (!synth_) return;
    auto* synth = static_cast<fluid_synth_t*>(synth_);
    if (channel < 0) {
        for (int ch = 0; ch < 16; ++ch) { fluid_synth_cc(synth, ch, 120, 0); fluid_synth_cc(synth, ch, 123, 0); }
    } else {
        fluid_synth_cc(synth, channel, 120, 0);
        fluid_synth_cc(synth, channel, 123, 0);
    }
}

void FluidLiteBridge::programChange(int channel, int program) {
    if (!synth_) return;
    fluid_synth_program_change(static_cast<fluid_synth_t*>(synth_), channel, program);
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
