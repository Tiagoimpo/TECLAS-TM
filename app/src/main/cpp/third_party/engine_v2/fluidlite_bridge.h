#pragma once

#include <cstdint>

namespace teclastm::v2 {

class FluidLiteBridge {
public:
    FluidLiteBridge() = default;
    ~FluidLiteBridge();

    bool init(double sampleRate, int polyphony = 128);
    bool loadSoundFont(const char* path);
    void noteOn(int channel, int key, int velocity);
    void noteOff(int channel, int key);
    void renderFloatStereo(float* outInterleaved, int frames);
    void shutdown();

private:
    void* synth_ = nullptr;
    void* settings_ = nullptr;
    int sfId_ = -1;
};

FluidLiteBridge* getActiveBridge();

} // namespace teclastm::v2
