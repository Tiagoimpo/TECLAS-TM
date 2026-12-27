#pragma once

namespace teclastm::v2 {

class FluidLiteBridge {
public:
    FluidLiteBridge() = default;
    ~FluidLiteBridge();

    bool init(double sampleRate, int polyphony);
    bool loadSoundFont(const char* path);
    void noteOn(int channel, int key, int velocity);
    void noteOff(int channel, int key);
    void allNotesOff(int channel = -1);
    void programChange(int channel, int program);
    void renderFloatStereo(float* outInterleaved, int frames);
    void shutdown();

private:
    void* settings_ = nullptr;
    void* synth_ = nullptr;
    int sfId_ = -1;
};

}  // namespace teclastm::v2
