# Avaliacao FluidSynth - TECLAS-TM

- **Objetivo:** Comparar CPU, RAM, latencia e fidelidade de envelope/filtro SF2 frente ao TinySoundFont (`tsf.h`).
- **Base atual (`main`):** Oboe + TinySoundFont (`tsf.h`), DSP estatico, fila MIDI lock-free, `44.1/48 kHz`.
- **Criterio de adocao:** Zero xruns em acordes densos com sustain (`CC64`) e carregamento rapido de SF2 grandes na placa USB/OTG.
