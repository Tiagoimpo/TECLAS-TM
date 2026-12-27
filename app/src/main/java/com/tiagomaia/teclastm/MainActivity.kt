package com.tiagomaia.teclastm

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*

data class LayerUiState(
    val index: Int,
    val enabled: Boolean = true,
    val volume: Float = 0.85f,
    val pan: Float = 0.5f,
    val cutoff: Float = 0.85f,
    val resonance: Float = 0.15f,
    val reverb: Float = 0.25f,
    val chorus: Float = 0.15f,
    val presetIndex: Int = 0,
    val presetCount: Int = 0,
    val presetName: String = "Sem SF2",
    val sf2Path: String? = null
)

enum class VisorStyle(val label: String) {
    OLED_PRO("OLED Pro"),
    VU_ANALOG("VU Analógico"),
    NEON_BAR("Barra Neon"),
    MINIMAL_LCD("Minimal LCD")
}

enum class KeyboardPreset(val label: String, val startNote: Int, val whiteKeys: Int) {
    COMPACT_22("22 Teclas", 48, 22),
    STAGE_36("36 Teclas", 36, 36),
    PRO_49("49 Teclas", 36, 49),
    LOW_BASS("Bass C2", 24, 22)
}

enum class VelocityCurve(val label: String) {
    SOFT("Suave"),
    NORMAL("Normal"),
    HARD("Firme")
}

enum class LatencyMode(val label: String) {
    LOW_LATENCY("Baixa Latência"),
    EXCLUSIVE("Exclusivo"),
    BALANCED("Balanceado")
}

data class AudioMidiConfig(
    val sampleRate: Int = 48000,
    val bufferFrames: Int = 256,
    val latencyMode: LatencyMode = LatencyMode.LOW_LATENCY,
    val midiChannelFilter: Int = 0,
    val transposeSemitones: Int = 0,
    val velocityCurve: VelocityCurve = VelocityCurve.NORMAL,
    val xrunsCount: Int = 0,
    val outputDeviceId: Int = 0,
    val outputDeviceName: String = "Padrão do sistema"
)

class MainActivity : ComponentActivity() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var midiManager: MidiManager? = null
    private var masterMidiCcLearned: Int = 7
    private var midiLearnMasterActive: Boolean = false
    private var masterVolModeCurrent: String = "TOUCH"
    private var onMasterVolumeFromMidi: ((Float) -> Unit)? = null
    private val layerMidiCc = IntArray(12) { i -> 7 + i }
    private var masterVolumeCache: Float = 0.9f
    private val layerCcState = mutableStateListOf(7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18)
    private var midiLearnLayerIndex: Int? = null
    private val openDevices = mutableListOf<MidiDevice>()
    private val openPorts = mutableListOf<MidiOutputPort>()
    private var engineReady = false
    private var pendingPickLayer = 0
    private var activeDownloadReceiver: BroadcastReceiver? = null
    private val layersState = mutableStateListOf<LayerUiState>()
    private val moduleLayersState = mutableStateListOf<LayerUiState>()
    private val selectedLayerState = mutableIntStateOf(4)
    private val midiStatusState = mutableStateOf("MIDI: aguardando USB/OTG")
    private val audioStatusState = mutableStateOf("Audio: iniciando")
    private val themeIdState = mutableStateOf(StageThemeId.NEON)
    private val audioMidiConfigState = mutableStateOf(AudioMidiConfig())
    private val arrangerPlayingState = mutableStateOf(false)
    private val arrangerChordLabelState = mutableStateOf("C")
    private val arrangerHeldNotes = mutableSetOf<Int>()
    private var arrangerDrumPartCache = 10
    private var arrangerBassPartCache = 11
    private lateinit var autoArranger: AutoArranger
    private val prefs by lazy {
        getSharedPreferences("teclas_tm_prefs", Context.MODE_PRIVATE)
    }

    private fun updateArrangerChord(note: Int, down: Boolean) {
        val snapshot = synchronized(arrangerHeldNotes) {
            if (down) arrangerHeldNotes.add(note) else arrangerHeldNotes.remove(note)
            arrangerHeldNotes.toSet()
        }
        mainHandler.post {
            if (::autoArranger.isInitialized) {
                autoArranger.updateChord(snapshot)
                arrangerChordLabelState.value = autoArranger.currentChordLabel()
            }
        }
    }

    private fun applyVelocityCurve(rawVel: Int, curve: VelocityCurve): Int {
        val v = (rawVel.coerceIn(1, 127) / 127.0)
        val curved = when (curve) {
            VelocityCurve.SOFT -> Math.pow(v, 0.72)
            VelocityCurve.NORMAL -> v
            VelocityCurve.HARD -> Math.pow(v, 1.38)
        }
        return (curved * 127.0).toInt().coerceIn(1, 127)
    }

    private fun curveToNativeMode(curve: VelocityCurve): Int = when (curve) {
        VelocityCurve.SOFT -> 0
        VelocityCurve.NORMAL -> 1
        VelocityCurve.HARD -> 2
    }

    private val midiReceiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            if (count <= 0) return
            val status = msg[offset].toInt() and 0xFF
            val cmd = status and 0xF0
            val channel = (status and 0x0F) + 1
            val cfg = audioMidiConfigState.value
            if (cfg.midiChannelFilter in 1..16 && channel != cfg.midiChannelFilter) return

            val d1 = if (offset + 1 < offset + count) (msg[offset + 1].toInt() and 0x7F) else 0
            val d2 = if (offset + 2 < offset + count) (msg[offset + 2].toInt() and 0x7F) else 0
            when (cmd) {
                0x90 -> {
                    val note = (d1 + cfg.transposeSemitones).coerceIn(0, 127)
                    val vel = if (d2 == 0) 0 else applyVelocityCurve(d2, cfg.velocityCurve)
                    runCatching { nativePushMidi(status, note, vel) }
                    if (vel == 0) {
                        nativeNoteOff(note)
                        updateArrangerChord(note, false)
                    } else {
                        nativeNoteOn(note, vel)
                        updateArrangerChord(note, true)
                    }
                }
                0x80 -> {
                    val note = (d1 + cfg.transposeSemitones).coerceIn(0, 127)
                    runCatching { nativePushMidi(status, note, 0) }
                    nativeNoteOff(note)
                    updateArrangerChord(note, false)
                }
                0xE0 -> {
                    runCatching { nativePushMidi(status, d1, d2) }
                }
                0xB0 -> {
                    when (d1) {
                        64 -> {
                            runCatching { nativePushMidi(status, d1, d2) }
                            nativeSetSustain(d2 >= 64)
                        }
                        120, 123 -> {
                            runCatching { nativePushMidi(status, d1, 0) }
                            nativeSetSustain(false)
                            nativeAllNotesOff()
                        }
                        else -> {
                            runCatching { nativePushMidi(status, d1, d2) }
                            val vol = (d2 / 127f).coerceIn(0f, 1f)
                            val learnIdx = midiLearnLayerIndex
                            if (learnIdx != null && learnIdx in 0..11) {
                                layerMidiCc[learnIdx] = d1
                                midiLearnLayerIndex = null
                                prefs.edit().putInt(layerPrefsPrefix(learnIdx) + "_cc", d1).apply()
                                val master = masterVolumeCache
                                nativeSetLayerVolume(learnIdx, vol * if (learnIdx >= 4) prefs.getFloat("module_master_vol", 0.9f) else master)
                                mainHandler.post {
                                    if (learnIdx in layerCcState.indices) layerCcState[learnIdx] = d1
                                    updateLayer(learnIdx) { it.copy(volume = vol) }
                                }
                            } else {
                                var matched = false
                                for (i in 0..11) {
                                    if (d1 == layerMidiCc[i]) {
                                        matched = true
                                        val master = masterVolumeCache
                                        nativeSetLayerVolume(i, vol * if (i >= 4) prefs.getFloat("module_master_vol", 0.9f) else master)
                                        mainHandler.post { updateLayer(i) { it.copy(volume = vol) } }
                                    }
                                }
                                if (!matched && d1 == 7) {
                                    val layer = selectedLayerState.intValue
                                    val master = masterVolumeCache
                                    nativeSetLayerVolume(layer, vol * if (layer >= 4) prefs.getFloat("module_master_vol", 0.9f) else master)
                                    mainHandler.post { updateLayer(layer) { it.copy(volume = vol) } }
                                } else if (!matched && (midiLearnMasterActive || d1 == masterMidiCcLearned)) {
                                    if (midiLearnMasterActive) {
                                        masterMidiCcLearned = d1
                                        midiLearnMasterActive = false
                                        prefs.edit().putInt("master_midi_cc", d1).apply()
                                    }
                                    if (masterVolModeCurrent == "MIDI") {
                                        mainHandler.post { onMasterVolumeFromMidi?.invoke(vol) }
                                    }
                                }
                            }
                        }
                    }
                }
                0xC0 -> {
                    val layer = selectedLayerState.intValue
                    mainHandler.post { applyPresetToLayer(layer, d1) }
                }
            }
        }
    }

    private val deviceCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            openMidiDevice(device)
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            refreshMidiDevices()
        }
    }

    private val pickSf2Launcher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val layer = pendingPickLayer
        updateLayer(layer) { it.copy(presetName = "Importando SF2...") }
        ioScope.launch {
            val libraryEntry = runCatching {
                SoundFontLibrary(this@MainActivity).importFromUri(uri)
            }.getOrNull()
            val copiedPath = libraryEntry?.filePath ?: runCatching {
                Sf2Storage.copyUriToLayerSf2(this@MainActivity, uri, layer)
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (copiedPath != null && File(copiedPath).exists() && File(copiedPath).length() > 0L) {
                    loadSf2IntoLayer(layer, copiedPath, 0)
                } else {
                    updateLayer(layer) { it.copy(presetName = "Falha ao abrir SF2", presetCount = 0) }
                }
            }
        }
    }

    private fun applyEngineConfig(cfg: AudioMidiConfig, reinitIfNeeded: Boolean = false) {
        if (!engineReady && reinitIfNeeded) {
            engineReady = runCatching { nativeInitEngine() }.getOrDefault(false)
        }
        runCatching {
            nativeSetSampleRate(cfg.sampleRate)
            nativeSetMidiChannel(if (cfg.midiChannelFilter in 1..16) cfg.midiChannelFilter - 1 else -1)
            nativeSetAudioProfile(1, curveToNativeMode(cfg.velocityCurve))
            if (engineReady) {
                nativeSetOutputDevice(cfg.outputDeviceId)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        masterMidiCcLearned = prefs.getInt("master_midi_cc", 7)
        for (i in 0..11) {
            val cc = prefs.getInt(layerPrefsPrefix(i) + "_cc", 7 + i)
            layerMidiCc[i] = cc
            layerCcState[i] = cc
        }
        masterVolumeCache = prefs.getFloat("master_vol", 0.9f).coerceIn(0f, 1f)
        masterVolModeCurrent = prefs.getString("master_vol_mode", "TOUCH") ?: "TOUCH"

        audioMidiConfigState.value = AudioMidiConfig(
            sampleRate = prefs.getInt("cfg_sr", 48000),
            bufferFrames = prefs.getInt("cfg_buf", 256),
            latencyMode = runCatching {
                LatencyMode.valueOf(prefs.getString("cfg_lat", LatencyMode.LOW_LATENCY.name) ?: "")
            }.getOrDefault(LatencyMode.LOW_LATENCY),
            midiChannelFilter = prefs.getInt("cfg_midi_ch", 0),
            transposeSemitones = prefs.getInt("cfg_transpose", 0),
            velocityCurve = runCatching {
                VelocityCurve.valueOf(prefs.getString("cfg_vel", VelocityCurve.NORMAL.name) ?: "")
            }.getOrDefault(VelocityCurve.NORMAL),
            xrunsCount = prefs.getInt("cfg_xruns", 0),
            outputDeviceId = prefs.getInt("audio_output_device_id", 0),
            outputDeviceName = prefs.getString("audio_output_device_name", "Padrão do sistema") ?: "Padrão do sistema"
        )

        repeat(4) { idx ->
            val enabled = prefs.getBoolean("l${idx}_enabled", idx < 2)
            val vol = prefs.getFloat("l${idx}_vol", 0.85f)
            val pan = prefs.getFloat("l${idx}_pan", 0.5f)
            val cutoff = prefs.getFloat("l${idx}_cutoff", 0.85f)
            val resonance = prefs.getFloat("l${idx}_res", 0.15f)
            val reverb = prefs.getFloat("l${idx}_reverb", 0.25f)
            val chorus = prefs.getFloat("l${idx}_chorus", 0.15f)
            val preset = prefs.getInt("l${idx}_preset", 0)
            val savedPath = prefs.getString("l${idx}_path", null)?.takeIf { File(it).exists() }
            layersState.add(
                LayerUiState(
                    index = idx,
                    enabled = enabled,
                    volume = vol,
                    pan = pan,
                    cutoff = cutoff,
                    resonance = resonance,
                    reverb = reverb,
                    chorus = chorus,
                    presetIndex = preset,
                    sf2Path = savedPath,
                    presetName = if (savedPath != null) "Carregando..." else "Sem SF2"
                )
            )
        }
        repeat(8) { part ->
            val index = part + 4
            val enabled = prefs.getBoolean("module_${part}_enabled", part == 0)
            val savedPath = prefs.getString("module_${part}_path", null)?.takeIf { File(it).exists() }
            moduleLayersState.add(LayerUiState(
                index = index, enabled = enabled,
                volume = prefs.getFloat("module_${part}_vol", 0.85f),
                pan = prefs.getFloat("module_${part}_pan", 0.5f),
                cutoff = prefs.getFloat("module_${part}_cutoff", 0.85f),
                resonance = prefs.getFloat("module_${part}_res", 0.15f),
                reverb = prefs.getFloat("module_${part}_reverb", 0.25f),
                chorus = prefs.getFloat("module_${part}_chorus", 0.15f),
                presetIndex = prefs.getInt("module_${part}_preset", 0),
                sf2Path = savedPath,
                presetName = if (savedPath != null) "Carregando..." else "Sem SF2"
            ))
        }
        val savedTheme = prefs.getString("theme_id", StageThemeId.NEON.name)
        themeIdState.value = runCatching { StageThemeId.valueOf(savedTheme ?: "") }.getOrDefault(StageThemeId.NEON)

        val cfg = audioMidiConfigState.value
        engineReady = runCatching { nativeInitEngine() }.getOrDefault(false)
        autoArranger = AutoArranger(
            onNoteOn = { part, note, velocity -> runCatching { nativeNoteOnLayer(part, note, velocity) } },
            onNoteOff = { part, note -> runCatching { nativeNoteOffLayer(part, note) } },
            onPlaybackChanged = { playing ->
                arrangerPlayingState.value = playing
                nativeSetArrangerParts(arrangerDrumPartCache, arrangerBassPartCache, playing)
            }
        )
        nativeSetLiveGroup(1)
        runCatching { restoreAudioSettings(velCurve = curveToNativeMode(cfg.velocityCurve)) }
        applyEngineConfig(cfg, reinitIfNeeded = false)

        audioStatusState.value = if (engineReady) "Audio: ${cfg.sampleRate / 1000}k/${cfg.bufferFrames}" else "Audio: ERRO"
        layersState.forEach { state ->
            runCatching {
                nativeSetLayerEnabled(state.index, false)
                nativeSetLayerVolume(state.index, state.volume * masterVolumeCache)
                nativeSetLayerMix(state.index, state.volume * masterVolumeCache, state.reverb, state.chorus, 0.15f)
            }
            if (state.sf2Path != null && engineReady) {
                loadSf2IntoLayer(state.index, state.sf2Path, state.presetIndex, persist = false)
            }
        }
        moduleLayersState.forEach { state ->
            val moduleMaster = prefs.getFloat("module_master_vol", 0.9f)
            runCatching {
                nativeSetLayerEnabled(state.index, state.enabled)
                nativeSetLayerVolume(state.index, state.volume * moduleMaster)
                nativeSetLayerMix(state.index, state.volume * moduleMaster, state.reverb, state.chorus, 0.15f)
            }
            if (state.sf2Path != null && engineReady) loadSf2IntoLayer(state.index, state.sf2Path, state.presetIndex, persist = false)
        }
        setupMidi()

        setContent {
            val palette = StageThemes.byId(themeIdState.value)
            val sfLibrary = remember { SoundFontLibrary(this@MainActivity) }
            val scope = rememberCoroutineScope()
            var libraryItems by remember { mutableStateOf<List<SoundFontEntry>>(emptyList()) }
            var selectedLibraryId by remember { mutableStateOf<String?>(null) }
            var showLibrarySheet by remember { mutableStateOf(false) }
            var showAudioMidiSheet by remember { mutableStateOf(false) }
            var moduleMasterVolume by remember { mutableStateOf(prefs.getFloat("module_master_vol", 0.9f).coerceIn(0f, 1f)) }
            var activeMainTab by remember { mutableIntStateOf(0) }
            var arrangerState by remember {
                val savedStyle = runCatching {
                    ArrangerStyle.valueOf(prefs.getString("arranger_style", ArrangerStyle.POP.name) ?: ArrangerStyle.POP.name)
                }.getOrDefault(ArrangerStyle.POP)
                val savedDrumPart = prefs.getInt("arranger_drum_part", 10).coerceIn(4, 11)
                val savedBassPart = prefs.getInt("arranger_bass_part", 11).coerceIn(4, 11).let {
                    if (it == savedDrumPart) if (it == 11) 10 else it + 1 else it
                }
                arrangerDrumPartCache = savedDrumPart
                arrangerBassPartCache = savedBassPart
                mutableStateOf(
                    ArrangerUiState(
                        style = savedStyle,
                        bpm = prefs.getInt("arranger_bpm", 110).coerceIn(40, 240),
                        meterNumerator = prefs.getInt("arranger_beats_per_bar", 4).coerceIn(3, 4),
                        customPatternEnabled = prefs.getBoolean("arranger_custom_pattern", false),
                        kickMask = prefs.getInt("arranger_kick_mask", 0) and 0xFFFF,
                        snareMask = prefs.getInt("arranger_snare_mask", 0) and 0xFFFF,
                        hatMask = prefs.getInt("arranger_hat_mask", 0) and 0xFFFF,
                        playing = arrangerPlayingState.value,
                        drumPart = savedDrumPart,
                        bassPart = savedBassPart,
                        drumLevel = prefs.getFloat("arranger_drum_level", 1f).coerceIn(0f, 1f),
                        bassLevel = prefs.getFloat("arranger_bass_level", 0.85f).coerceIn(0f, 1f),
                        chordLabel = arrangerChordLabelState.value
                    )
                )
            }
            var masterVolume by remember {
                val v = prefs.getFloat("master_vol", 0.9f).coerceIn(0f, 1f)
                masterVolumeCache = v
                mutableStateOf(v)
            }
            var keyboardPreset by remember {
                val savedKey = prefs.getString("kb_preset", KeyboardPreset.COMPACT_22.name)
                mutableStateOf(runCatching { KeyboardPreset.valueOf(savedKey ?: "") }.getOrDefault(KeyboardPreset.COMPACT_22))
            }
            var splitMode by remember { mutableStateOf(prefs.getBoolean("split_mode", false)) }
            var secondKeyboardVisible by remember { mutableStateOf(prefs.getBoolean("second_keyboard_visible", false)) }
            var moduleOctave by remember { mutableIntStateOf(prefs.getInt("module_octave", 0).coerceIn(-2, 2)) }
            var showKnobsRack by remember { mutableStateOf(true) }
            var visorStyle by remember {
                val savedVisor = prefs.getString("visor_style", VisorStyle.OLED_PRO.name)
                mutableStateOf(runCatching { VisorStyle.valueOf(savedVisor ?: "") }.getOrDefault(VisorStyle.OLED_PRO))
            }

            LaunchedEffect(
                arrangerState.style, arrangerState.bpm, arrangerState.meterNumerator, arrangerState.drumPart, arrangerState.bassPart,
                arrangerState.drumLevel, arrangerState.bassLevel,
                arrangerState.customPatternEnabled, arrangerState.kickMask, arrangerState.snareMask, arrangerState.hatMask
            ) {
                arrangerDrumPartCache = arrangerState.drumPart
                arrangerBassPartCache = arrangerState.bassPart
                autoArranger.configure(
                    tempo = arrangerState.bpm,
                    rhythm = arrangerState.style,
                    drums = arrangerState.drumPart,
                    bass = arrangerState.bassPart,
                    drumsLevel = arrangerState.drumLevel,
                    bassLevelValue = arrangerState.bassLevel,
                    meterNumerator = arrangerState.meterNumerator,
                    customPatternEnabled = arrangerState.customPatternEnabled,
                    kickMask = arrangerState.kickMask,
                    snareMask = arrangerState.snareMask,
                    hatMask = arrangerState.hatMask
                )
                prefs.edit()
                    .putString("arranger_style", arrangerState.style.name)
                     .putInt("arranger_bpm", arrangerState.bpm)
                     .putInt("arranger_beats_per_bar", arrangerState.meterNumerator)
                    .putBoolean("arranger_custom_pattern", arrangerState.customPatternEnabled)
                    .putInt("arranger_kick_mask", arrangerState.kickMask)
                    .putInt("arranger_snare_mask", arrangerState.snareMask)
                    .putInt("arranger_hat_mask", arrangerState.hatMask)
                    .putInt("arranger_drum_part", arrangerState.drumPart)
                    .putInt("arranger_bass_part", arrangerState.bassPart)
                    .putFloat("arranger_drum_level", arrangerState.drumLevel)
                    .putFloat("arranger_bass_level", arrangerState.bassLevel)
                    .apply()
            }

            LaunchedEffect(arrangerPlayingState.value, arrangerChordLabelState.value) {
                arrangerState = arrangerState.copy(
                    playing = arrangerPlayingState.value,
                    chordLabel = arrangerChordLabelState.value
                )
            }

            LaunchedEffect(Unit) {
                for (i in 0..11) {
                    val cc = prefs.getInt("l${i}_cc", 7 + i)
                    layerMidiCc[i] = cc
                    layerCcState[i] = cc
                }
                onMasterVolumeFromMidi = { vol ->
                    masterVolume = vol
                    masterVolumeCache = vol
                    prefs.edit().putFloat("master_vol", vol).apply()
                    layersState.forEach { l ->
                        if (l.enabled) nativeSetLayerVolume(l.index, l.volume * vol)
                    }
                }
            }

            fun refreshLibrary() {
                scope.launch {
                    libraryItems = runCatching { sfLibrary.listAll() }.getOrDefault(emptyList())
                }
            }

            LaunchedEffect(Unit) {
                runCatching { sfLibrary.scanDownloadsSf2() }
                refreshLibrary()
            }

            TeclasTmTheme(palette = palette) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = palette.bg
                ) {
                    val ctx = LocalContext.current
                    var libraryLayer by remember { mutableStateOf<Int?>(null) }
                    var pendingUpdate by remember { mutableStateOf<RemoteUpdateInfo?>(null) }

                    LaunchedEffect(Unit) {
                        val currentCode = getCurrentVersionCode(ctx)
                        val remote = fetchRemoteUpdate(
                            "https://raw.githubusercontent.com/Tiagoimpo/TECLAS-TM/main/version.json"
                        )
                        if (remote != null && remote.versionCode > currentCode && remote.apkUrl.isNotBlank()) {
                            pendingUpdate = remote
                        }
                    }

                    pendingUpdate?.let { info ->
                        AlertDialog(
                            onDismissRequest = { pendingUpdate = null },
                            title = { Text("Atualização disponível (${info.versionName})") },
                            text = { Text(info.notes.ifBlank { "Deseja baixar e instalar a versão mais recente?" }) },
                            confirmButton = {
                                TextButton(onClick = {
                                    pendingUpdate = null
                                    startApkDownload(ctx, info.apkUrl, "TECLAS-TM-${info.versionName}.apk")
                                }) { Text("Atualizar") }
                            },
                            dismissButton = {
                                TextButton(onClick = { pendingUpdate = null }) { Text("Depois") }
                            }
                        )
                    }

                    if (showAudioMidiSheet) {
                        Box(modifier = Modifier.fillMaxSize().zIndex(25f).clickable(enabled = true, onClick = {})) {
                            AudioMidiConfigSheet(
                                config = audioMidiConfigState.value,
                                midiStatus = midiStatusState.value,
                                palette = palette,
                                onSave = { updated ->
                                    val xruns = runCatching { nativeGetXRuns() }.getOrDefault(updated.xrunsCount)
                                    val savedCfg = updated.copy(xrunsCount = xruns)
                                    audioMidiConfigState.value = savedCfg
                                    prefs.edit()
                                        .putInt("cfg_sr", savedCfg.sampleRate)
                                        .putInt("cfg_buf", savedCfg.bufferFrames)
                                        .putString("cfg_lat", savedCfg.latencyMode.name)
                                        .putInt("cfg_midi_ch", savedCfg.midiChannelFilter)
                                        .putInt("cfg_transpose", savedCfg.transposeSemitones)
                                        .putString("cfg_vel", savedCfg.velocityCurve.name)
                                        .putInt("cfg_xruns", xruns)
                                        .putInt("audio_output_device_id", savedCfg.outputDeviceId)
                                        .putString("audio_output_device_name", savedCfg.outputDeviceName)
                                        .apply()
                                    applyEngineConfig(savedCfg, reinitIfNeeded = true)
                                    (layersState + moduleLayersState).forEach { state ->
                                        if (state.sf2Path != null && engineReady) {
                                            loadSf2IntoLayer(state.index, state.sf2Path, state.presetIndex, persist = false)
                                        }
                                    }
                                    audioStatusState.value = if (engineReady) {
                                        "Audio: ${savedCfg.sampleRate / 1000}k/${savedCfg.bufferFrames}"
                                    } else {
                                        "Audio: ERRO"
                                    }
                                },
                                onRescanMidi = { refreshMidiDevices() },
                                onPanicMidi = { nativeSetSustain(false); nativeAllNotesOff() },
                                onClose = { showAudioMidiSheet = false }
                            )
                        }
                    }

                    if (showLibrarySheet) {
                        Box(modifier = Modifier.fillMaxSize().zIndex(20f)) {
                            SoundFontLibrarySheet(
                                items = libraryItems,
                                selectedId = selectedLibraryId,
                                onScanDownloads = {
                                    scope.launch {
                                        runCatching { sfLibrary.scanDownloadsSf2() }
                                        refreshLibrary()
                                    }
                                },
                                onPickFile = {
                                    showLibrarySheet = false
                                    pickSf2Launcher.launch(arrayOf("*/*"))
                                },
                                onToggleFavorite = { entry ->
                                    scope.launch {
                                        runCatching { sfLibrary.toggleFavorite(entry.id) }
                                        refreshLibrary()
                                    }
                                },
                                onSelect = { entry ->
                                    selectedLibraryId = entry.id
                                },
                                onLoadAndReturn = { entry ->
                                    selectedLibraryId = entry.id
                                    val targetLayer = selectedLayerState.intValue
                                    showLibrarySheet = false
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { sfLibrary.markUsed(entry.id) }
                                        withContext(Dispatchers.Main) {
                                            loadSf2IntoLayer(targetLayer, entry.filePath, 0)
                                        }
                                        refreshLibrary()
                                    }
                                },
                                onClose = { showLibrarySheet = false }
                            )
                        }
                    }

                    libraryLayer?.let { idx ->
                        val targetLayer = getLayer(idx)
                        if (targetLayer != null) {
                            Sf2LibraryDialog(
                                layerIndex = idx,
                                layer = targetLayer,
                                palette = palette,
                                onDismiss = { libraryLayer = null },
                                onPickNewSf2 = {
                                    libraryLayer = null
                                    pickSf2Launcher.launch(arrayOf("*/*"))
                                },
                                onOpenLibrarySheet = {
                                    libraryLayer = null
                                    refreshLibrary()
                                    showLibrarySheet = true
                                },
                                onPreviewPreset = { presetIdx ->
                                    runCatching { nativeSetLayerPreset(idx, presetIdx) }
                                },
                                onApplyPreset = { presetIdx ->
                                    applyPresetToLayer(idx, presetIdx)
                                }
                            )
                        }
                    }

                    StageScreen(
                        palette = palette,
                        visorStyle = visorStyle,
                        onSelectVisor = { style ->
                            visorStyle = style
                            prefs.edit().putString("visor_style", style.name).apply()
                        },
                        onSelectTheme = { id ->
                            themeIdState.value = id
                            prefs.edit().putString("theme_id", id.name).apply()
                        },
                        audioStatus = audioStatusState.value,
                        midiStatus = midiStatusState.value,
                        selectedLayer = selectedLayerState.intValue,
                        layers = layersState,
                        moduleLayers = moduleLayersState,
                        activeMainTab = activeMainTab,
                        onSelectMainTab = { tab ->
                            activeMainTab = tab
                            val useModule = tab != 1
                            selectedLayerState.intValue = when (tab) {
                                0 -> 4
                                1 -> 0
                                else -> arrangerState.drumPart
                            }
                            nativeSetLiveGroup(if (useModule) 1 else 0)
                            if (tab == 1 && arrangerPlayingState.value) {
                                layersState.forEach { nativeSetLayerEnabled(it.index, it.enabled) }
                                moduleLayersState.forEach { layer ->
                                    val keepForArranger = layer.index == arrangerState.drumPart || layer.index == arrangerState.bassPart
                                    nativeSetLayerEnabled(layer.index, keepForArranger)
                                }
                            } else {
                                val activeGroup = if (useModule) moduleLayersState else layersState
                                val inactiveGroup = if (useModule) layersState else moduleLayersState
                                inactiveGroup.forEach { nativeSetLayerEnabled(it.index, false) }
                                activeGroup.forEach { nativeSetLayerEnabled(it.index, it.enabled) }
                            }
                        },
                        moduleMasterVolume = moduleMasterVolume,
                        onModuleMasterVolumeChange = { vol ->
                            moduleMasterVolume = vol
                            prefs.edit().putFloat("module_master_vol", vol).apply()
                            moduleLayersState.forEach { layer -> nativeSetLayerVolume(layer.index, layer.volume * vol) }
                        },
                        layerCcs = layerCcState,
                        masterVolume = masterVolume,
                        onMasterVolumeChange = { vol ->
                            masterVolume = vol
                            masterVolumeCache = vol
                            prefs.edit().putFloat("master_vol", vol).apply()
                            layersState.forEach { l ->
                                if (l.enabled) nativeSetLayerVolume(l.index, l.volume * vol)
                            }
                        },
                        keyboardPreset = keyboardPreset,
                        onSelectKeyboardPreset = { preset ->
                            keyboardPreset = preset
                            prefs.edit().putString("kb_preset", preset.name).apply()
                        },
                        splitMode = splitMode,
                        secondKeyboardVisible = secondKeyboardVisible,
                        onToggleSecondKeyboard = {
                            secondKeyboardVisible = !secondKeyboardVisible
                            prefs.edit().putBoolean("second_keyboard_visible", secondKeyboardVisible).apply()
                        },
                        moduleOctave = moduleOctave,
                        onChangeModuleOctave = { delta ->
                            moduleOctave = (moduleOctave + delta).coerceIn(-2, 2)
                            prefs.edit().putInt("module_octave", moduleOctave).apply()
                        },
                        onToggleSplitMode = {
                            splitMode = !splitMode
                            prefs.edit().putBoolean("split_mode", splitMode).apply()
                        },
                        showKnobsRack = showKnobsRack,
                        onToggleKnobsRack = { showKnobsRack = !showKnobsRack },
                        onOpenLibrary = {
                            refreshLibrary()
                            showLibrarySheet = true
                        },
                        onOpenAudioMidi = { showAudioMidiSheet = true },
                        onSelectLayer = { selectedLayerState.intValue = it },
                        onToggleLayer = { idx, enabled ->
                            nativeSetLayerEnabled(idx, enabled)
                            prefs.edit().putBoolean(layerPrefsPrefix(idx) + "_enabled", enabled).apply()
                            updateLayer(idx) { it.copy(enabled = enabled) }
                        },
                        onVolumeChange = { idx, vol ->
                            nativeSetLayerVolume(idx, vol * if (idx >= 4) prefs.getFloat("module_master_vol", 0.9f) else masterVolumeCache)
                            prefs.edit().putFloat(layerPrefsPrefix(idx) + "_vol", vol).apply()
                            updateLayer(idx) { it.copy(volume = vol) }
                        },
                        onUpdateKnob = { idx, kind, value ->
                            updateLayer(idx) { layer ->
                                val next = when (kind) {
                                    "pan" -> {
                                        prefs.edit().putFloat(layerPrefsPrefix(idx) + "_pan", value).apply()
                                        layer.copy(pan = value)
                                    }
                                    "cutoff" -> {
                                        prefs.edit().putFloat(layerPrefsPrefix(idx) + "_cutoff", value).apply()
                                        layer.copy(cutoff = value)
                                    }
                                    "res" -> {
                                        prefs.edit().putFloat(layerPrefsPrefix(idx) + "_res", value).apply()
                                        layer.copy(resonance = value)
                                    }
                                    "reverb" -> {
                                        prefs.edit().putFloat(layerPrefsPrefix(idx) + "_reverb", value).apply()
                                        layer.copy(reverb = value)
                                    }
                                    else -> {
                                        prefs.edit().putFloat(layerPrefsPrefix(idx) + "_chorus", value).apply()
                                        layer.copy(chorus = value)
                                    }
                                }
                                runCatching {
                                    nativeSetLayerMix(
                                        idx,
                                        next.volume * if (idx >= 4) prefs.getFloat("module_master_vol", 0.9f) else masterVolumeCache,
                                        next.reverb,
                                        next.chorus,
                                        0.15f
                                    )
                                }
                                next
                            }
                        },
                        onPickSf2 = { idx ->
                            selectedLayerState.intValue = idx
                            pendingPickLayer = idx
                            libraryLayer = idx
                        },
                        onStepPreset = { idx, delta ->
                            val current = getLayer(idx) ?: return@StageScreen
                            if (current.presetCount > 0) {
                                val next = (current.presetIndex + delta + current.presetCount) % current.presetCount
                                applyPresetToLayer(idx, next)
                            }
                        },
                        onLearnLayerCc = { idx ->
                            midiLearnLayerIndex = if (midiLearnLayerIndex == idx) null else idx
                        },
                        onPanic = { nativeAllNotesOff() },
                        onTestNote = { note, down ->
                            val cfg = audioMidiConfigState.value
                            val transposed = (note + cfg.transposeSemitones).coerceIn(0, 127)
                            if (down) {
                                nativeNoteOn(transposed, applyVelocityCurve(100, cfg.velocityCurve))
                                updateArrangerChord(transposed, true)
                            } else {
                                nativeNoteOff(transposed)
                                updateArrangerChord(transposed, false)
                            }
                        },
                        arrangerState = arrangerState,
                        onArrangerStyleChange = { style -> arrangerState = arrangerState.copy(style = style) },
                        onArrangerTempoChange = { bpm -> arrangerState = arrangerState.copy(bpm = bpm.coerceIn(40, 240)) },
                        onArrangerMeterChange = { beats -> arrangerState = arrangerState.copy(meterNumerator = beats.coerceIn(3, 4)) },
                        onArrangerDrumPatternChange = { enabled, kick, snare, hat ->
                            arrangerState = arrangerState.copy(customPatternEnabled = enabled, kickMask = kick and 0xFFFF, snareMask = snare and 0xFFFF, hatMask = hat and 0xFFFF)
                        },
                        onArrangerStart = { withIntro ->
                            nativeSetLayerEnabled(arrangerState.drumPart, true)
                            nativeSetLayerEnabled(arrangerState.bassPart, true)
                            autoArranger.configure(
                                tempo = arrangerState.bpm, rhythm = arrangerState.style,
                                drums = arrangerState.drumPart, bass = arrangerState.bassPart,
                                drumsLevel = arrangerState.drumLevel, bassLevelValue = arrangerState.bassLevel,
                                meterNumerator = arrangerState.meterNumerator,
                                customPatternEnabled = arrangerState.customPatternEnabled,
                                kickMask = arrangerState.kickMask,
                                snareMask = arrangerState.snareMask,
                                hatMask = arrangerState.hatMask
                            )
                            nativeSetArrangerParts(arrangerState.drumPart, arrangerState.bassPart, true)
                            autoArranger.start(withIntro)
                        },
                        onArrangerStop = { autoArranger.stop() },
                        onArrangerFill = { autoArranger.requestFill() },
                        onArrangerVariation = { autoArranger.toggleVariation() },
                        onArrangerEnding = { autoArranger.requestEnding() },
                        onArrangerDrumPartChange = { part ->
                            val bass = if (part == arrangerState.bassPart) if (part == 11) 10 else part + 1 else arrangerState.bassPart
                            arrangerState = arrangerState.copy(drumPart = part, bassPart = bass)
                            nativeSetLayerEnabled(part, true)
                            nativeSetLayerEnabled(bass, true)
                        },
                        onArrangerBassPartChange = { part ->
                            val drums = if (part == arrangerState.drumPart) if (part == 11) 10 else part + 1 else arrangerState.drumPart
                            arrangerState = arrangerState.copy(bassPart = part, drumPart = drums)
                            nativeSetLayerEnabled(part, true)
                            nativeSetLayerEnabled(drums, true)
                        },
                        onArrangerDrumLevelChange = { level -> arrangerState = arrangerState.copy(drumLevel = level.coerceIn(0f, 1f)) },
                        onArrangerBassLevelChange = { level -> arrangerState = arrangerState.copy(bassLevel = level.coerceIn(0f, 1f)) },
                        onPickArrangerDrumSound = {
                            selectedLayerState.intValue = arrangerState.drumPart
                            pendingPickLayer = arrangerState.drumPart
                            libraryLayer = arrangerState.drumPart
                        },
                        onPickArrangerBassSound = {
                            selectedLayerState.intValue = arrangerState.bassPart
                            pendingPickLayer = arrangerState.bassPart
                            libraryLayer = arrangerState.bassPart
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun AudioMidiConfigSheet(
        config: AudioMidiConfig,
        midiStatus: String,
        palette: StagePalette,
        onSave: (AudioMidiConfig) -> Unit,
        onRescanMidi: () -> Unit,
        onPanicMidi: () -> Unit,
        onClose: () -> Unit
    ) {
        var draft by remember(config) { mutableStateOf(config) }
        val contextAudio = LocalContext.current
        val audioMgr = remember { contextAudio.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
        val outputDevices = remember(audioMgr) {
            val list = mutableListOf(Pair(0, "Padrão do sistema"))
            val devs = audioMgr?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
            val seenLabels = mutableSetOf("Padrão do sistema")
            devs.forEach { d ->
                val baseName = d.productName?.toString()?.takeIf { it.isNotBlank() }
                val label = when (d.type) {
                    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET ->
                        "${baseName ?: "Interface USB"} (USB)"
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET ->
                        "${baseName ?: "Áudio BT"} (BT)"
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET ->
                        "${baseName ?: "Fone P2"} (P2)"
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Alto-falante"
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Cápsula interna"
                    else -> baseName ?: "Placa #${d.id}"
                }
                if (list.none { it.first == d.id } && seenLabels.add(label)) {
                    list.add(Pair(d.id, label))
                }
            }
            list
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.bg.copy(alpha = 0.98f))
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "CONFIGURAÇÃO ÁUDIO & MIDI PRO",
                        color = palette.accent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                    TextButton(onClick = onClose) {
                        Text("FECHAR", color = palette.textPrimary, fontWeight = FontWeight.Bold)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("MOTOR DE ÁUDIO (OBOE / DSP)", color = palette.accentSecondary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(44100, 48000).forEach { sr ->
                            MiniBtn(
                                text = if (draft.sampleRate == sr) "✓ ${sr / 1000} kHz" else "${sr / 1000} kHz",
                                palette = palette,
                                enabled = true
                            ) { draft = draft.copy(sampleRate = sr) }
                        }
                        listOf(128, 256, 512).forEach { buf ->
                            MiniBtn(
                                text = if (draft.bufferFrames == buf) "✓ $buf buf" else "$buf buf",
                                palette = palette,
                                enabled = true
                            ) { draft = draft.copy(bufferFrames = buf) }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LatencyMode.entries.forEach { mode ->
                            val active = draft.latencyMode == mode
                            MiniBtn(
                                text = if (active) "✓ ${mode.label}" else mode.label,
                                palette = palette,
                                enabled = true
                            ) { draft = draft.copy(latencyMode = mode) }
                        }
                    }
                    Text(
                        text = "XRuns/Underruns: ${draft.xrunsCount} • Perfil: ${draft.sampleRate} Hz / ${draft.bufferFrames} frames",
                        color = palette.textMuted,
                        fontSize = 12.sp
                    )
                    Text("PLACA DE ÁUDIO", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(outputDevices, key = { it.first }) { (devId, devLabel) ->
                            val active = draft.outputDeviceId == devId
                            if (active) {
                                Button(onClick = {
                                    draft = draft.copy(outputDeviceId = devId, outputDeviceName = devLabel)
                                    prefs.edit()
                                        .putInt("audio_output_device_id", devId)
                                        .putString("audio_output_device_name", devLabel)
                                        .apply()
                                    if (engineReady) {
                                        runCatching { nativeSetOutputDevice(devId) }
                                    }
                                }) { Text(devLabel, maxLines = 1) }
                            } else {
                                OutlinedButton(onClick = {
                                    draft = draft.copy(outputDeviceId = devId, outputDeviceName = devLabel)
                                    prefs.edit()
                                        .putInt("audio_output_device_id", devId)
                                        .putString("audio_output_device_name", devLabel)
                                        .apply()
                                    if (engineReady) {
                                        runCatching { nativeSetOutputDevice(devId) }
                                    }
                                }) { Text(devLabel, maxLines = 1) }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.surface)
                        .border(1.dp, palette.border.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("CONTROLADOR MIDI & PALCO", color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text(midiStatus, color = palette.textPrimary, fontSize = 12.sp)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Canal:", color = palette.textMuted, fontSize = 12.sp)
                        MiniBtn(
                            text = if (draft.midiChannelFilter == 0) "✓ OMNI" else "OMNI",
                            palette = palette,
                            enabled = true
                        ) { draft = draft.copy(midiChannelFilter = 0) }
                        MiniBtn("-", palette, true) {
                            val next = if (draft.midiChannelFilter <= 1) 0 else draft.midiChannelFilter - 1
                            draft = draft.copy(midiChannelFilter = next)
                        }
                        Text(
                            text = if (draft.midiChannelFilter == 0) "OMNI" else "CH ${draft.midiChannelFilter}",
                            color = palette.accent,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        MiniBtn("+", palette, true) {
                            val next = (draft.midiChannelFilter + 1).coerceAtMost(16)
                            draft = draft.copy(midiChannelFilter = next)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Transposição:", color = palette.textMuted, fontSize = 12.sp)
                        MiniBtn("-1", palette, true) {
                            draft = draft.copy(transposeSemitones = (draft.transposeSemitones - 1).coerceIn(-12, 12))
                        }
                        Text("${draft.transposeSemitones} st", color = palette.textPrimary, fontFamily = FontFamily.Monospace)
                        MiniBtn("+1", palette, true) {
                            draft = draft.copy(transposeSemitones = (draft.transposeSemitones + 1).coerceIn(-12, 12))
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Velocidade:", color = palette.textMuted, fontSize = 12.sp)
                        VelocityCurve.entries.forEach { curve ->
                            val active = draft.velocityCurve == curve
                            MiniBtn(if (active) "✓ ${curve.label}" else curve.label, palette, true) {
                                draft = draft.copy(velocityCurve = curve)
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onRescanMidi) { Text("Reescanear USB/OTG") }
                        OutlinedButton(onClick = onPanicMidi) { Text("MIDI Panic") }
                    }
                }

                Spacer(modifier = Modifier.weight(1f))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onClose) { Text("Cancelar") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        onSave(draft)
                        onClose()
                    }) { Text("Aplicar & Salvar") }
                }
            }
        }
    }

    private fun loadSf2IntoLayer(layer: Int, path: String, presetIndex: Int, persist: Boolean = true) {
        if (getLayer(layer) == null || path.isBlank()) return
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            updateLayer(layer) { it.copy(presetName = "SF2 ausente", presetCount = 0) }
            return
        }
        val ok = runCatching { nativeLoadSoundFont(layer, path, presetIndex) }.getOrDefault(false)
        if (!ok) {
            updateLayer(layer) { it.copy(presetName = "Erro SF2", presetCount = 0) }
            return
        }
        val count = runCatching { nativeGetPresetCount(layer) }.getOrDefault(0).coerceAtLeast(0)
        val safeIdx = if (count > 0) presetIndex.coerceIn(0, count - 1) else 0
        val name = if (count > 0) {
            runCatching { nativeGetPresetName(layer, safeIdx) }.getOrDefault("").ifBlank { "Preset $safeIdx" }
        } else {
            "Sem presets"
        }
        if (persist) {
            prefs.edit()
                .putString(layerPrefsPrefix(layer) + "_path", path)
                .putInt(layerPrefsPrefix(layer) + "_preset", safeIdx)
                .apply()
        }
        updateLayer(layer) {
            it.copy(
                sf2Path = path,
                presetIndex = safeIdx,
                presetCount = count,
                presetName = name
            )
        }
    }

    private fun applyPresetToLayer(layer: Int, presetIndex: Int) {
        val current = getLayer(layer) ?: return
        if (current.presetCount <= 0) return
        val safeIdx = presetIndex.coerceIn(0, current.presetCount - 1)
        nativeSetLayerPreset(layer, safeIdx)
        val name = nativeGetPresetName(layer, safeIdx).ifBlank { "Preset $safeIdx" }
        prefs.edit().putInt(layerPrefsPrefix(layer) + "_preset", safeIdx).apply()
        updateLayer(layer) { it.copy(presetIndex = safeIdx, presetName = name) }
    }

    private fun layerPrefsPrefix(index: Int): String = if (index < 4) "l$index" else "module_${index - 4}"

    private fun getLayer(index: Int): LayerUiState? =
        if (index in 0..3) layersState.getOrNull(index) else moduleLayersState.getOrNull(index - 4)

    private fun updateLayer(index: Int, transform: (LayerUiState) -> LayerUiState) {
        if (index in 0..3 && index in layersState.indices) layersState[index] = transform(layersState[index])
        else if (index in 4..11 && index - 4 in moduleLayersState.indices) moduleLayersState[index - 4] = transform(moduleLayersState[index - 4])
    }

    private fun setupMidi() {
        val mgr = getSystemService(Context.MIDI_SERVICE) as? MidiManager ?: return
        midiManager = mgr
        mgr.registerDeviceCallback(
            MidiManager.TRANSPORT_MIDI_BYTE_STREAM,
            { cmd -> mainHandler.post(cmd) },
            deviceCallback
        )
        refreshMidiDevices()
    }

    private fun refreshMidiDevices() {
        val mgr = midiManager ?: return
        closeMidiResources()
        val infos = mgr.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM)
        if (infos.isEmpty()) {
            midiStatusState.value = "MIDI: aguardando USB/OTG"
            return
        }
        infos.forEach { openMidiDevice(it) }
    }

    private fun openMidiDevice(info: MidiDeviceInfo) {
        val mgr = midiManager ?: return
        if (info.outputPortCount <= 0) return
        mgr.openDevice(info, { device ->
            if (device == null) return@openDevice
            openDevices.add(device)
            val port = device.openOutputPort(0)
            if (port != null) {
                openPorts.add(port)
                port.connect(midiReceiver)
            }
            val name = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "Teclado MIDI"
            mainHandler.post { midiStatusState.value = "MIDI conectado: $name" }
        }, mainHandler)
    }

    private fun closeMidiResources() {
        openPorts.forEach { runCatching { it.close() } }
        openPorts.clear()
        openDevices.forEach { runCatching { it.close() } }
        openDevices.clear()
    }

    override fun onDestroy() {
        activeDownloadReceiver?.let { rec ->
            runCatching { unregisterReceiver(rec) }
            activeDownloadReceiver = null
        }
        if (::autoArranger.isInitialized) autoArranger.close()
        nativeSetArrangerParts(arrangerDrumPartCache, arrangerBassPartCache, false)
        nativeAllNotesOff()
        midiManager?.unregisterDeviceCallback(deviceCallback)
        closeMidiResources()
        super.onDestroy()
    }

    external fun nativeInitEngine(): Boolean
    external fun nativeSetOutputDevice(deviceId: Int)
    external fun nativeLoadSoundFont(layer: Int, path: String, presetIndex: Int): Boolean
    external fun nativeSetLayerPreset(layer: Int, presetIndex: Int)
    external fun nativeSetLayerVolume(layer: Int, volume: Float)
    external fun nativeSetEq(lowDb: Float, midDb: Float, highDb: Float)
    external fun nativeSetFxMix(reverb: Float, chorus: Float, delay: Float)
    external fun nativeSetCompGain(gain: Float)
    external fun nativeSetSampleRate(sampleRate: Int)
    external fun nativePushMidi(status: Int, data1: Int, data2: Int)
    external fun nativeSetMidiChannel(ch: Int)
    external fun nativeSetPolyphonyLimit(limit: Int)
    external fun nativeSetAudioProfile(interp: Int, velCurve: Int)
    external fun nativeSetLayerMix(layer: Int, vol: Float, rev: Float, cho: Float, dly: Float)
    external fun nativeSetCrossfadeSamples(samples: Int)
    external fun nativeSetReverbParams(roomSize: Float, damping: Float, wet: Float)
    external fun nativeSetLayerEnabled(layer: Int, enabled: Boolean)
    external fun nativeSetLiveGroup(group: Int)
    external fun nativeSetArrangerParts(drumPart: Int, bassPart: Int, active: Boolean)
    external fun nativeSetSustain(down: Boolean)
    external fun nativeNoteOn(note: Int, velocity: Int)
    external fun nativeNoteOff(note: Int)
    external fun nativeNoteOnLayer(layer: Int, note: Int, velocity: Int)
    external fun nativeNoteOffLayer(layer: Int, note: Int)
    external fun nativeAllNotesOff()
    external fun nativeGetXRuns(): Int
    external fun nativeGetPresetCount(layer: Int): Int
    external fun nativeGetPresetName(layer: Int, index: Int): String

    companion object {
        init {
            System.loadLibrary("teclastm")
        }
    }

    private fun seedCategoryPresets() {
        val prefs = getSharedPreferences("tm_audio_presets", MODE_PRIVATE)
        if (prefs.getBoolean("seeded_v1", false)) return
        val defaults = listOf(
            listOf("Piano", "0.0", "0.5", "1.5", "0.28", "0.10", "0.08", "1.05", "48000"),
            listOf("Strings", "1.0", "0.0", "2.0", "0.55", "0.35", "0.20", "1.00", "48000"),
            listOf("Pads", "1.5", "-0.5", "1.0", "0.70", "0.45", "0.35", "0.95", "48000"),
            listOf("Orgao", "2.5", "1.5", "2.0", "0.32", "0.40", "0.12", "1.15", "48000"),
            listOf("Synth", "0.5", "1.0", "2.5", "0.40", "0.30", "0.30", "1.05", "48000")
        )
        val ed = prefs.edit()
        for (row in defaults) {
            val n = row[0]
            ed.putFloat("${n}_low", row[1].toFloat()).putFloat("${n}_mid", row[2].toFloat()).putFloat("${n}_high", row[3].toFloat())
            ed.putFloat("${n}_rev", row[4].toFloat()).putFloat("${n}_cho", row[5].toFloat()).putFloat("${n}_dly", row[6].toFloat())
            ed.putFloat("${n}_comp", row[7].toFloat()).putInt("${n}_sr", row[8].toInt())
        }
        ed.putString("active_preset", "Piano").putBoolean("seeded_v1", true).apply()
    }

    private fun restoreAudioSettings(polyLimit: Int = 64, interp: Int = 1, velCurve: Int = 1) {
        seedCategoryPresets()
        val prefs = getSharedPreferences("tm_audio_presets", MODE_PRIVATE)
        val name = prefs.getString("active_preset", "Piano") ?: "Piano"
        val low = prefs.getFloat("${name}_low", 0f)
        val mid = prefs.getFloat("${name}_mid", 0f)
        val high = prefs.getFloat("${name}_high", 0f)
        val rev = prefs.getFloat("${name}_rev", 0.3f)
        val cho = prefs.getFloat("${name}_cho", 0.2f)
        val dly = prefs.getFloat("${name}_dly", 0.15f)
        val comp = prefs.getFloat("${name}_comp", 1f)
        val sr = prefs.getInt("${name}_sr", 48000)
        runCatching {
            nativeSetEq(low, mid, high)
            nativeSetFxMix(rev, cho, dly)
            nativeSetCompGain(comp)
            nativeSetSampleRate(sr)
            nativeSetPolyphonyLimit(polyLimit)
            nativeSetAudioProfile(interp, velCurve)
        }
    }

    @Composable
    private fun Sf2LibraryDialog(
        layerIndex: Int,
        layer: LayerUiState,
        palette: StagePalette,
        onDismiss: () -> Unit,
        onPickNewSf2: () -> Unit,
        onOpenLibrarySheet: () -> Unit,
        onPreviewPreset: (Int) -> Unit,
        onApplyPreset: (Int) -> Unit
    ) {
        val presetCount = layer.presetCount.coerceAtLeast(0)
        var selectedIdx by remember(layerIndex, layer.presetIndex) {
            mutableStateOf(layer.presetIndex.coerceAtLeast(0))
        }

        Dialog(onDismissRequest = onDismiss) {
            Surface(
                color = palette.surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Biblioteca SF2 • Canal L${layerIndex + 1}", color = palette.textPrimary)
                    Text(
                        text = "Arquivo: ${layer.sf2Path?.substringAfterLast('/') ?: "Nenhum SF2 carregado"}",
                        color = palette.textMuted
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenLibrarySheet) { Text("Livraria") }
                        OutlinedButton(onClick = onPickNewSf2) { Text("Importar SF2") }
                        OutlinedButton(
                            enabled = presetCount > 0,
                            onClick = { onPreviewPreset(selectedIdx) }
                        ) { Text("Prévia") }
                    }
                    if (presetCount == 0) {
                        Text(
                            text = if (layer.presetName.isNotBlank()) "Atual: ${layer.presetName}" else "Importe um arquivo .sf2 para listar os timbres.",
                            color = palette.textMuted
                        )
                    } else {
                        LazyColumn(modifier = Modifier.weight(1f, fill = true)) {
                            items(count = presetCount) { idx ->
                                val active = idx == selectedIdx
                                val label = if (idx == layer.presetIndex && layer.presetName.isNotBlank()) {
                                    "${idx + 1}. ${layer.presetName}"
                                } else {
                                    "Preset ${idx + 1}"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedIdx = idx
                                            onPreviewPreset(idx)
                                        }
                                        .padding(vertical = 8.dp, horizontal = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) palette.accent else palette.textPrimary
                                    )
                                    if (active) Text("ATIVO", color = palette.accent)
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = onDismiss) { Text("Cancelar") }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            enabled = presetCount > 0,
                            onClick = {
                                onApplyPreset(selectedIdx)
                                onDismiss()
                            }
                        ) { Text("Selecionar no Fader") }
                    }
                }
            }
        }
    }

    private fun startApkDownload(context: Context, apkUrl: String, fileName: String) {
        activeDownloadReceiver?.let { prev ->
            runCatching { context.unregisterReceiver(prev) }
            activeDownloadReceiver = null
        }

        val destDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return
        val destFile = File(destDir, fileName)
        if (destFile.exists()) runCatching { destFile.delete() }

        val uri = runCatching { Uri.parse(apkUrl) }.getOrNull() ?: return
        val request = DownloadManager.Request(uri)
            .setTitle(fileName)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)

        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        val downloadId = runCatching { dm?.enqueue(request) }.getOrNull()

        if (downloadId == null || downloadId <= 0L) {
            openUrlInBrowser(context, apkUrl)
            return
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return
                runCatching { ctx.unregisterReceiver(this) }
                if (activeDownloadReceiver === this) activeDownloadReceiver = null

                val query = DownloadManager.Query().setFilterById(downloadId)
                val cursor = dm?.query(query)
                var status = DownloadManager.STATUS_FAILED
                cursor?.use {
                    if (it.moveToFirst()) {
                        status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    }
                }
                if (status != DownloadManager.STATUS_SUCCESSFUL || !destFile.exists() || destFile.length() <= 0L) {
                    openUrlInBrowser(ctx, apkUrl)
                    return
                }

                val contentUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", destFile)
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(contentUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { ctx.startActivity(installIntent) }.onFailure { openUrlInBrowser(ctx, apkUrl) }
            }
        }
        activeDownloadReceiver = receiver
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
    }
}

private fun getCurrentVersionCode(context: Context): Long {
    return runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(0L)
}

@Composable
private fun StageScreen(
    palette: StagePalette,
    visorStyle: VisorStyle = VisorStyle.OLED_PRO,
    onSelectVisor: (VisorStyle) -> Unit = {},
    onSelectTheme: (StageThemeId) -> Unit,
    audioStatus: String,
    midiStatus: String,
    selectedLayer: Int,
    layers: List<LayerUiState>,
    layerCcs: List<Int> = (7..18).toList(),
    moduleLayers: List<LayerUiState>,
    activeMainTab: Int,
    onSelectMainTab: (Int) -> Unit,
    moduleMasterVolume: Float,
    onModuleMasterVolumeChange: (Float) -> Unit,
    masterVolume: Float,
    onMasterVolumeChange: (Float) -> Unit,
    keyboardPreset: KeyboardPreset,
    onSelectKeyboardPreset: (KeyboardPreset) -> Unit,
    splitMode: Boolean,
    secondKeyboardVisible: Boolean,
    onToggleSecondKeyboard: () -> Unit,
    moduleOctave: Int,
    onChangeModuleOctave: (Int) -> Unit,
    onToggleSplitMode: () -> Unit,
    showKnobsRack: Boolean,
    onToggleKnobsRack: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenAudioMidi: () -> Unit,
    onSelectLayer: (Int) -> Unit,
    onToggleLayer: (Int, Boolean) -> Unit,
    onVolumeChange: (Int, Float) -> Unit,
    onUpdateKnob: (Int, String, Float) -> Unit,
    onPickSf2: (Int) -> Unit,
    onStepPreset: (Int, Int) -> Unit,
    onLearnLayerCc: (Int) -> Unit = {},
    onPanic: () -> Unit,
    onTestNote: (Int, Boolean) -> Unit,
    arrangerState: ArrangerUiState,
    onArrangerStyleChange: (ArrangerStyle) -> Unit,
    onArrangerTempoChange: (Int) -> Unit,
    onArrangerMeterChange: (Int) -> Unit,
    onArrangerDrumPatternChange: (Boolean, Int, Int, Int) -> Unit,
    onArrangerStart: (Boolean) -> Unit,
    onArrangerStop: () -> Unit,
    onArrangerFill: () -> Unit,
    onArrangerVariation: () -> Unit,
    onArrangerEnding: () -> Unit,
    onArrangerDrumPartChange: (Int) -> Unit,
    onArrangerBassPartChange: (Int) -> Unit,
    onArrangerDrumLevelChange: (Float) -> Unit,
    onArrangerBassLevelChange: (Float) -> Unit,
    onPickArrangerDrumSound: () -> Unit,
    onPickArrangerBassSound: () -> Unit
) {
    val activeLayer = if (activeMainTab == 0 || activeMainTab == 2) moduleLayers.getOrNull(selectedLayer - 4) ?: moduleLayers.firstOrNull() else layers.getOrNull(selectedLayer) ?: layers.firstOrNull()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bg, palette.surface.copy(alpha = 0.7f), palette.bg)))
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MiniBtn("MÓDULOS", palette, activeMainTab == 0) { onSelectMainTab(0) }
            MiniBtn("PALCO", palette, activeMainTab == 1) { onSelectMainTab(1) }
            MiniBtn("ARRANJO", palette, activeMainTab == 2) { onSelectMainTab(2) }
            MiniBtn("TIMBRES", palette, true, onOpenLibrary)
            MiniBtn("MIDI", palette, true, onOpenAudioMidi)
            MiniBtn(if (showKnobsRack) "FADERS ON" else "FADERS", palette, true, onToggleKnobsRack)
            MiniBtn(if (secondKeyboardVisible) "2º KB ON" else "2º TECLADO", palette, true, onToggleSecondKeyboard)
            KeyboardPresetButton(current = keyboardPreset, palette = palette, onSelect = onSelectKeyboardPreset)
            MiniBtn("−", palette, moduleOctave > -2) { onChangeModuleOctave(-1) }
            Text("${if (moduleOctave > 0) "+" else ""}${moduleOctave} OIT", color = palette.textPrimary, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            MiniBtn("+", palette, moduleOctave < 2) { onChangeModuleOctave(1) }
            MiniBtn(if (splitMode) "VS ON" else "VS", palette, true, onToggleSplitMode)
            MiniBtn("CIFRAS", palette, false) {}
            Box(Modifier.width(1.dp).height(22.dp).background(Color(0xFFB45353)))
            PanicMiniBtn(onPanic)
            ThemeExpandButton(
                current = palette.id,
                palette = palette,
                visorStyle = visorStyle,
                onSelectVisor = onSelectVisor,
                onSelect = onSelectTheme
            )
            Text(
                text = midiStatus.removePrefix("MIDI:").trim().ifBlank { "MIDI aguardando" },
                color = palette.textMuted,
                fontSize = 9.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 94.dp)
            )
            Text(
                text = audioStatus,
                color = palette.textMuted,
                fontSize = 8.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 58.dp)
            )
            MiniBtn("AJUSTES", palette, true, onOpenAudioMidi)
            MiniBtn("PAUSA", palette, false) {}
        }
        if (activeMainTab == 0) {
            ModuleFaderPanel(
                layers = moduleLayers, selectedLayer = selectedLayer, masterVolume = moduleMasterVolume,
                palette = palette, visorStyle = visorStyle, layerCcs = layerCcs,
                onSelectLayer = onSelectLayer, onToggleLayer = onToggleLayer, onVolumeChange = onVolumeChange,
                onPickSf2 = onPickSf2, onStepPreset = onStepPreset, onLearnLayerCc = onLearnLayerCc,
                onMasterVolumeChange = onModuleMasterVolumeChange, onPanic = onPanic,
                onOpenLibrary = onOpenLibrary, onOpenAudioMidi = onOpenAudioMidi,
                keyboardPreset = keyboardPreset, splitMode = splitMode,
                secondKeyboardVisible = secondKeyboardVisible, onToggleSecondKeyboard = onToggleSecondKeyboard,
                moduleOctave = moduleOctave, onChangeModuleOctave = onChangeModuleOctave, onTestNote = onTestNote
            )
        } else if (activeMainTab == 1) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (showKnobsRack) 0.56f else 0.64f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            layers.take(4).forEachIndexed { idx, layer ->
                MixerChannelColumn(
                    layer = layer,
                    ccNumber = layerCcs.getOrElse(idx) { 7 + idx },
                    isSelected = idx == selectedLayer,
                    palette = palette,
                    modifier = Modifier.width(82.dp).fillMaxHeight(),
                    onSelect = { onSelectLayer(idx) },
                    onToggle = { onToggleLayer(idx, !layer.enabled) },
                    onVolume = { vol -> onVolumeChange(idx, vol) },
                    onPickSf2 = { onPickSf2(idx) },
                    visorStyle = visorStyle,
                    onStepPreset = { delta -> onStepPreset(idx, delta) },
                    onLearnCc = { onLearnLayerCc(idx) }
                )
            }
            MasterFaderColumn(
                value = masterVolume,
                palette = palette,
                modifier = Modifier.width(68.dp).fillMaxHeight(),
                onValueChange = onMasterVolumeChange
            )
        }

        if (showKnobsRack && activeLayer != null) {
            KnobsConsoleBar(
                layer = activeLayer,
                palette = palette,
                onKnobChange = { kind, valFloat -> onUpdateKnob(activeLayer.index, kind, valFloat) }
            )
        }

        TeclasPianoSection(
            palette = palette,
            onNoteOn = { note, _ -> onTestNote(note, true) },
            onNoteOff = { note -> onTestNote(note, false) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (showKnobsRack) 0.32f else 0.36f),
            startMidiNote = keyboardPreset.startNote,
            whiteKeyCount = keyboardPreset.whiteKeys,
            splitEnabled = splitMode
        )

        }
        } else {
            ArrangerPanel(
                palette = palette,
                state = arrangerState,
                moduleLayers = moduleLayers,
                onStyleChange = onArrangerStyleChange,
                onTempoChange = onArrangerTempoChange,
                onMeterChange = onArrangerMeterChange,
                onDrumPatternChange = onArrangerDrumPatternChange,
                onStart = onArrangerStart,
                onStop = onArrangerStop,
                onFill = onArrangerFill,
                onVariation = onArrangerVariation,
                onEnding = onArrangerEnding,
                onDrumPartChange = onArrangerDrumPartChange,
                onBassPartChange = onArrangerBassPartChange,
                onDrumLevelChange = onArrangerDrumLevelChange,
                onBassLevelChange = onArrangerBassLevelChange,
                onPickDrumSound = onPickArrangerDrumSound,
                onPickBassSound = onPickArrangerBassSound
            )
        }
    }
}

@Composable
private fun ModuleFaderPanel(
    layers: List<LayerUiState>, selectedLayer: Int, masterVolume: Float, palette: StagePalette,
    visorStyle: VisorStyle, layerCcs: List<Int>, onSelectLayer: (Int) -> Unit,
    onToggleLayer: (Int, Boolean) -> Unit, onVolumeChange: (Int, Float) -> Unit,
    onPickSf2: (Int) -> Unit, onStepPreset: (Int, Int) -> Unit, onLearnLayerCc: (Int) -> Unit,
    onMasterVolumeChange: (Float) -> Unit, onPanic: () -> Unit,
    onOpenLibrary: () -> Unit, onOpenAudioMidi: () -> Unit,
    keyboardPreset: KeyboardPreset, splitMode: Boolean,
    secondKeyboardVisible: Boolean, onToggleSecondKeyboard: () -> Unit,
    moduleOctave: Int, onChangeModuleOctave: (Int) -> Unit, onTestNote: (Int, Boolean) -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val shiftedNote: (Int, Boolean) -> Unit = { note, down ->
            onTestNote((note + moduleOctave * 12).coerceIn(0, 127), down)
        }
        if (secondKeyboardVisible) {
            Row(Modifier.fillMaxWidth().weight(0.30f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                TeclasPianoSection(
                    palette = palette,
                    onNoteOn = { note, _ -> shiftedNote(note, true) },
                    onNoteOff = { note -> shiftedNote(note, false) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    startMidiNote = keyboardPreset.startNote,
                    whiteKeyCount = keyboardPreset.whiteKeys,
                    splitEnabled = splitMode
                )
                TeclasPianoSection(
                    palette = palette,
                    onNoteOn = { note, _ -> shiftedNote(note, true) },
                    onNoteOff = { note -> shiftedNote(note, false) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    startMidiNote = keyboardPreset.startNote + 12,
                    whiteKeyCount = keyboardPreset.whiteKeys,
                    splitEnabled = splitMode
                )
            }
        } else {
            TeclasPianoSection(
                palette = palette,
                onNoteOn = { note, _ -> shiftedNote(note, true) },
                onNoteOff = { note -> shiftedNote(note, false) },
                modifier = Modifier.fillMaxWidth().weight(0.30f),
                startMidiNote = keyboardPreset.startNote,
                whiteKeyCount = keyboardPreset.whiteKeys,
                splitEnabled = splitMode
            )
        }
        Row(
            Modifier.fillMaxWidth().weight(0.70f),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            layers.take(8).forEach { layer ->
                val idx = layer.index
                MixerChannelColumn(
                    layer = layer, ccNumber = layerCcs.getOrElse(idx) { 7 + idx },
                    isSelected = idx == selectedLayer, palette = palette,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onSelect = { onSelectLayer(idx) }, onToggle = { onToggleLayer(idx, !layer.enabled) },
                    onVolume = { onVolumeChange(idx, it) }, onPickSf2 = { onPickSf2(idx) },
                    visorStyle = visorStyle, onStepPreset = { onStepPreset(idx, it) },
                    onLearnCc = { onLearnLayerCc(idx) },
                    channelTitle = "CH ${(idx - 3).toString().padStart(1, '0')}"
                )
            }
            MasterFaderColumn(
                value = masterVolume, palette = palette,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onValueChange = onMasterVolumeChange
            )
        }
    }
}

@Composable
private fun KnobsConsoleBar(
    layer: LayerUiState,
    palette: StagePalette,
    onKnobChange: (String, Float) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "L${layer.index + 1}",
            color = palette.accent,
            fontWeight = FontWeight.ExtraBold,
            style = MaterialTheme.typography.labelMedium
        )
        TeclasKnobControl("PAN", layer.pan, 0.5f, { onKnobChange("pan", it) })
        TeclasKnobControl("CUT", layer.cutoff, 0f, { onKnobChange("cutoff", it) })
        TeclasKnobControl("RES", layer.resonance, 0f, { onKnobChange("res", it) })
        TeclasKnobControl("REV", layer.reverb, 0f, { onKnobChange("reverb", it) })
        TeclasKnobControl("CHO", layer.chorus, 0f, { onKnobChange("chorus", it) })
    }
}

@Composable
private fun RotaryKnob(
    label: String,
    value: Float,
    accent: Color,
    palette: StagePalette,
    onChange: (Float) -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.pointerInput(label) {
            detectVerticalDragGestures { change, dragAmount ->
                change.consume()
                val next = (value - dragAmount / 120f).coerceIn(0f, 1f)
                onChange(next)
            }
        }
    ) {
        Canvas(modifier = Modifier.size(34.dp)) {
            val sweep = 240f
            val startAngle = 150f
            val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = palette.surfaceAlt,
                startAngle = startAngle,
                sweepAngle = sweep,
                useCenter = false,
                style = stroke
            )
            drawArc(
                color = accent,
                startAngle = startAngle,
                sweepAngle = sweep * value.coerceIn(0f, 1f),
                useCenter = false,
                style = stroke
            )
            val rad = Math.toRadians((startAngle + sweep * value).toDouble())
            val r = size.minDimension * 0.34f
            drawLine(
                color = Color.White,
                start = center,
                end = Offset(center.x + (kotlin.math.cos(rad) * r).toFloat(), center.y + (kotlin.math.sin(rad) * r).toFloat()),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        Text(label, color = palette.textMuted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MasterFaderColumn(
    value: Float,
    palette: StagePalette,
    modifier: Modifier,
    onValueChange: (Float) -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceAlt)
            .border(1.dp, palette.accentSecondary.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("MASTER", color = palette.accentSecondary, fontWeight = FontWeight.ExtraBold, fontSize = 9.sp)
        MasterRingControl(value = value, accent = palette.accentSecondary, onValueChange = onValueChange)
        Text("${(value * 100).toInt()}%", color = palette.textPrimary, style = MaterialTheme.typography.labelSmall)
        Text("LEVEL", color = palette.textMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun KeyboardPresetButton(
    current: KeyboardPreset,
    palette: StagePalette,
    onSelect: (KeyboardPreset) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        MiniBtn(current.label, palette, true) { expanded = true }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = palette.surface
        ) {
            KeyboardPreset.entries.forEach { preset ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (preset == current) "✓ ${preset.label}" else preset.label,
                            color = if (preset == current) palette.accent else palette.textPrimary
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(preset)
                    }
                )
            }
        }
    }
}

@Composable
private fun PanicMiniBtn(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF35191D))
            .border(1.dp, Color(0xFFE05260), RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text("PANIC", color = Color(0xFFFF8A92), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun InstrumentCategoryIcon(category: String, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val sw = 1.7.dp.toPx()
        when (category) {
            "PIANO" -> {
                drawRoundRect(tint, topLeft = Offset(w * 0.08f, h * 0.22f), size = androidx.compose.ui.geometry.Size(w * 0.84f, h * 0.62f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                for (i in 1..6) drawLine(Color(0xFF101820), Offset(w * (0.08f + i * 0.12f), h * 0.25f), Offset(w * (0.08f + i * 0.12f), h * 0.81f), sw)
                for (i in 0..4) drawLine(Color(0xFF101820), Offset(w * (0.17f + i * 0.12f), h * 0.24f), Offset(w * (0.17f + i * 0.12f), h * 0.52f), sw * 2.2f)
            }
            "GUITAR" -> {
                drawCircle(tint, radius = w * 0.25f, center = Offset(w * 0.36f, h * 0.66f), style = Stroke(sw))
                drawCircle(tint, radius = w * 0.18f, center = Offset(w * 0.60f, h * 0.55f), style = Stroke(sw))
                drawLine(tint, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.90f, h * 0.08f), sw * 2f, cap = StrokeCap.Round)
                drawLine(tint, Offset(w * 0.47f, h * 0.54f), Offset(w * 0.87f, h * 0.12f), sw * 0.7f)
            }
            "ORGAN" -> {
                drawLine(tint, Offset(w * 0.12f, h * 0.82f), Offset(w * 0.88f, h * 0.82f), sw * 2f)
                for (i in 0..4) {
                    val x = w * (0.18f + i * 0.16f)
                    drawLine(tint, Offset(x, h * 0.76f), Offset(x, h * (0.18f + (i % 2) * 0.08f)), sw * 2f, cap = StrokeCap.Round)
                }
            }
            "PAD" -> {
                drawCircle(tint, radius = w * 0.38f, style = Stroke(sw), center = Offset(w * 0.5f, h * 0.5f))
                drawCircle(tint.copy(alpha = 0.65f), radius = w * 0.23f, style = Stroke(sw), center = Offset(w * 0.5f, h * 0.5f))
                drawCircle(tint, radius = w * 0.07f, center = Offset(w * 0.5f, h * 0.5f))
            }
            "STRINGS" -> {
                for (i in 0..4) {
                    val y = h * (0.18f + i * 0.15f)
                    drawLine(tint, Offset(w * 0.12f, y), Offset(w * 0.88f, y + h * 0.08f), sw)
                }
                drawLine(Color.White, Offset(w * 0.30f, h * 0.06f), Offset(w * 0.70f, h * 0.94f), sw * 1.6f, cap = StrokeCap.Round)
            }
            else -> {
                drawRoundRect(tint, topLeft = Offset(w * 0.12f, h * 0.16f), size = androidx.compose.ui.geometry.Size(w * 0.76f, h * 0.68f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()), style = Stroke(sw))
                for (i in 0..2) {
                    val x = w * (0.30f + i * 0.20f)
                    drawLine(tint, Offset(x, h * 0.28f), Offset(x, h * 0.72f), sw)
                }
            }
        }
    }
}

@Composable
private fun MasterRingControl(value: Float, accent: Color, onValueChange: (Float) -> Unit) {
    val level = value.coerceIn(0f, 1f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .pointerInput(level) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    onValueChange((level - dragAmount / 110f).coerceIn(0f, 1f))
                }
            }
    ) {
        Canvas(Modifier.size(48.dp)) {
            val stroke = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
            val start = 135f
            val sweep = 270f
            drawCircle(Color(0xFF11171C), radius = size.minDimension * 0.46f)
            drawArc(Color(0xFF39434B), start, sweep, false, style = stroke)
            drawArc(accent, start, sweep * level, false, style = stroke)
            val angle = Math.toRadians((start + sweep * level).toDouble())
            val radius = size.minDimension * 0.36f
            val peak = Offset(center.x + kotlin.math.cos(angle).toFloat() * radius, center.y + kotlin.math.sin(angle).toFloat() * radius)
            drawCircle(Color.White, radius = 2.4.dp.toPx(), center = peak)
            drawLine(Color.White.copy(alpha = 0.9f), center, Offset(center.x + kotlin.math.cos(angle).toFloat() * size.minDimension * 0.22f, center.y + kotlin.math.sin(angle).toFloat() * size.minDimension * 0.22f), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

@Composable
private fun MixerChannelColumn(
    layer: LayerUiState,
    ccNumber: Int,
    isSelected: Boolean,
    palette: StagePalette,
    modifier: Modifier,
    onSelect: () -> Unit,
    onToggle: () -> Unit,
    onVolume: (Float) -> Unit,
    onPickSf2: () -> Unit,
    visorStyle: VisorStyle = VisorStyle.OLED_PRO,
    onStepPreset: (Int) -> Unit,
    onLearnCc: () -> Unit = {},
    channelTitle: String? = null
) {
    val hasSound = layer.presetCount > 0 || layer.sf2Path != null ||
        (layer.presetName.isNotBlank() && !layer.presetName.equals("Sem SF2", ignoreCase = true))
    val isAudible = layer.enabled && hasSound
    val borderColor = if (isSelected) palette.accent else palette.border.copy(alpha = 0.45f)
    val timbre = layer.presetName.lowercase()
    val category = when {
        "piano" in timbre || "keys" in timbre -> "PIANO"
        "guitar" in timbre || "viol" in timbre -> "GUITAR"
        "organ" in timbre -> "ORGAN"
        "pad" in timbre || "synth" in timbre -> "PAD"
        "string" in timbre || "orchestra" in timbre || "violin" in timbre -> "STRINGS"
        else -> "KEYS"
    }
    Column(
        modifier = modifier
            .alpha(if (isAudible) 1f else 0.56f)
            .clip(RoundedCornerShape(9.dp))
            .background(if (isSelected) Color(0xFF252D34) else Color(0xFF1E242B))
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(9.dp))
            .clickable { onSelect() }
            .padding(horizontal = 3.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceEvenly
    ) {
        Text(
            channelTitle ?: "CH ${layer.index + 1}",
            color = if (isSelected) Color(0xFF25B8E6) else palette.textPrimary,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false
        )
        InstrumentCategoryIcon(
            category = category,
            tint = if (isAudible) Color(0xFF19C37D) else palette.textMuted
        )
        ChannelOledVisor(
            layer = layer,
            ccNumber = ccNumber,
            visorStyle = visorStyle,
            palette = palette,
            isSelected = isSelected,
            onVolumeChange = onVolume,
            onLearnCc = onLearnCc,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        )
        CompactVolumeKnob(
            value = layer.volume,
            enabled = isAudible,
            onChange = onVolume
        )
        Text(
            "${(layer.volume.coerceIn(0f, 1f) * 100).toInt()}%",
            color = Color(0xFF19C37D),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            MiniBtn("−", palette, layer.presetCount > 0) { onStepPreset(-1) }
            MiniBtn("+", palette, layer.presetCount > 0) { onStepPreset(1) }
        }
        MiniBtn("SF2", palette, true, onPickSf2)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(5.dp))
                .background(if (isAudible) Color(0xFF12372B) else Color(0xFF30363D))
                .border(1.dp, if (isAudible) Color(0xFF19C37D) else palette.border, RoundedCornerShape(5.dp))
                .clickable { onToggle() }
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                when {
                    !layer.enabled -> "MUTE"
                    !hasSound -> "SEM TIMBRE"
                    else -> "ON"
                },
                color = if (isAudible) Color(0xFF19C37D) else palette.textMuted,
                fontSize = 7.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CompactVolumeKnob(
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit
) {
    val current = value.coerceIn(0f, 1f)
    val led = if (enabled) Color(0xFF19C37D) else Color(0xFF46515A)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.pointerInput(enabled, current) {
            detectVerticalDragGestures { change, dragAmount ->
                change.consume()
                onChange((current - dragAmount / 105f).coerceIn(0f, 1f))
            }
        }
    ) {
        Canvas(Modifier.size(42.dp)) {
            val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color(0xFF11171C), radius = size.minDimension * 0.46f)
            drawCircle(Color(0xFF303A42), radius = size.minDimension * 0.39f)
            drawArc(
                color = Color(0xFF46515A),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                style = stroke
            )
            drawArc(
                color = led,
                startAngle = 135f,
                sweepAngle = 270f * current,
                useCenter = false,
                style = stroke
            )
            for (i in 0..10) {
                val angle = Math.toRadians((135f + i * 27f).toDouble())
                val r1 = size.minDimension * 0.47f
                val r2 = size.minDimension * 0.42f
                drawLine(
                    color = Color(0xFF9AA5AD).copy(alpha = 0.75f),
                    start = Offset(center.x + kotlin.math.cos(angle).toFloat() * r1, center.y + kotlin.math.sin(angle).toFloat() * r1),
                    end = Offset(center.x + kotlin.math.cos(angle).toFloat() * r2, center.y + kotlin.math.sin(angle).toFloat() * r2),
                    strokeWidth = 0.8.dp.toPx()
                )
            }
            val angle = Math.toRadians((135f + 270f * current).toDouble())
            val radius = size.minDimension * 0.27f
            drawLine(
                color = Color.White,
                start = center,
                end = Offset(center.x + kotlin.math.cos(angle).toFloat() * radius, center.y + kotlin.math.sin(angle).toFloat() * radius),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun ChannelOledVisor(
    layer: LayerUiState,
    ccNumber: Int,
    visorStyle: VisorStyle,
    palette: StagePalette,
    isSelected: Boolean,
    onVolumeChange: (Float) -> Unit,
    onLearnCc: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vol = layer.volume.coerceIn(0f, 1f)
    val pct = (vol * 100).toInt()
    val borderColor = when (visorStyle) {
        VisorStyle.OLED_PRO -> if (isSelected) palette.accent else palette.border.copy(alpha = 0.7f)
        VisorStyle.VU_ANALOG -> Color(0xFFD97706)
        VisorStyle.NEON_BAR -> palette.accentSecondary
        VisorStyle.MINIMAL_LCD -> palette.textMuted.copy(alpha = 0.65f)
    }
    val bgColor = when (visorStyle) {
        VisorStyle.OLED_PRO -> Color(0xFF070A10)
        VisorStyle.VU_ANALOG -> Color(0xFF1A1207)
        VisorStyle.NEON_BAR -> palette.bg.copy(alpha = 0.95f)
        VisorStyle.MINIMAL_LCD -> Color(0xFF111827)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .pointerInput(onVolumeChange) {
                var dragVol = layer.volume.coerceIn(0f, 1f)
                detectVerticalDragGestures(
                    onDragStart = { dragVol = layer.volume.coerceIn(0f, 1f) },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        dragVol = (dragVol - (dragAmount / 180f)).coerceIn(0f, 1f)
                        onVolumeChange(dragVol)
                    }
                )
            }
            .padding(6.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = layer.presetName.ifBlank { "Sem SF2" },
                color = if (layer.enabled) palette.textPrimary else palette.textMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "$pct%",
                color = palette.accent,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(palette.surface.copy(alpha = 0.75f))
                .pointerInput(layer.index, vol) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                        onVolumeChange(ratio)
                    }
                }
                .pointerInput(layer.index, vol) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val delta = -dragAmount / 90f
                        val target = (vol + delta).coerceIn(0f, 1f)
                        val smooth = vol + (target - vol) * 0.65f
                        onVolumeChange(smooth.coerceIn(0f, 1f))
                    }
                }
        ) {
            when (visorStyle) {
                VisorStyle.OLED_PRO -> {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val segs = 12
                        val activeSegs = (vol * segs).toInt()
                        repeat(segs) { i ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (i < activeSegs) palette.accent else palette.surfaceAlt.copy(alpha = 0.4f))
                            )
                        }
                    }
                }
                VisorStyle.VU_ANALOG -> {
                    Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp)) {
                        val w = size.width
                        val h = size.height
                        drawLine(Color(0xFF4B5563), Offset(0f, h * 0.9f), Offset(w, h * 0.9f), 2f)
                        drawLine(Color(0xFFF59E0B), Offset(0f, h * 0.9f), Offset(w * vol, h * 0.18f), 4f, StrokeCap.Round)
                    }
                }
                VisorStyle.NEON_BAR -> {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(vol.coerceAtLeast(0.03f))
                            .background(Brush.horizontalGradient(listOf(palette.accentSecondary, palette.accent, palette.glow)))
                    )
                }
                VisorStyle.MINIMAL_LCD -> {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(vol.coerceAtLeast(0.03f))
                            .background(palette.textPrimary.copy(alpha = 0.85f))
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (layer.presetCount > 0) "${layer.presetIndex + 1}/${layer.presetCount}" else "--",
                color = palette.textMuted,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "CC$ccNumber",
                color = palette.accentSecondary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { onLearnCc() }
            )
        }
    }
}

@Composable
private fun VerticalFader(
    value: Float,
    accent: Color,
    glow: Color,
    trackColor: Color,
    onValueChange: (Float) -> Unit,
    height: Dp
) {
    Box(
        modifier = Modifier
            .width(34.dp)
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(trackColor)
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val ratio = 1f - (offset.y / size.height.coerceAtLeast(1).toFloat())
                    onValueChange(ratio.coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    val delta = -dragAmount / size.height.coerceAtLeast(1)
                    val target = (value + delta).coerceIn(0f, 1f)
                    val smooth = value + (target - value) * 0.65f
                    onValueChange(smooth.coerceIn(0f, 1f))
                }
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(value.coerceIn(0.02f, 1f))
                .background(Brush.verticalGradient(listOf(accent, glow)))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .align(Alignment.BottomCenter)
                .offset(y = -(height * value.coerceIn(0f, 1f)).coerceAtMost(height - 8.dp))
                .background(Color.White)
        )
    }
}

@Composable
private fun MiniBtn(text: String, palette: StagePalette, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (enabled) palette.surfaceAlt else palette.bg)
            .border(1.dp, if (enabled) palette.accent.copy(alpha = 0.7f) else palette.border.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (enabled) palette.textPrimary else palette.textMuted,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ThemeExpandButton(
    current: StageThemeId,
    palette: StagePalette,
    visorStyle: VisorStyle = VisorStyle.OLED_PRO,
    onSelectVisor: (VisorStyle) -> Unit = {},
    onSelect: (StageThemeId) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(10.dp),
            color = palette.surface,
            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.75f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
                Text(
                    text = "TEMAS",
                    color = palette.accent,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = current.label,
                    color = palette.textPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = palette.surface
        ) {
            StageThemeId.entries.forEach { themeId ->
                val selected = themeId == current
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (selected) "✓ ${themeId.label}" else themeId.label,
                            color = if (selected) palette.accent else palette.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(themeId)
                    }
                )
            }
            HorizontalDivider(color = palette.border.copy(alpha = 0.35f))
            DropdownMenuItem(
                enabled = false,
                text = { Text("MODELO DO VISOR", color = palette.accentSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                onClick = {}
            )
            VisorStyle.entries.forEach { style ->
                val selected = style == visorStyle
                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (selected) "✓ ${style.label}" else style.label,
                            color = if (selected) palette.accentSecondary else palette.textPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelectVisor(style)
                    }
                )
            }
        }
    }
}

private data class RemoteUpdateInfo(
    val versionCode: Long,
    val versionName: String,
    val apkUrl: String,
    val notes: String
)

private suspend fun fetchRemoteUpdate(url: String): RemoteUpdateInfo? = withContext(Dispatchers.IO) {
    try {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Cache-Control", "no-cache")
        }
        val raw = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val obj = JSONObject(raw)
        RemoteUpdateInfo(
            versionCode = obj.optLong("versionCode", 0L),
            versionName = obj.optString("versionName", ""),
            apkUrl = obj.optString("apkUrl", ""),
            notes = obj.optString("notes", "")
        )
    } catch (_: Exception) {
        null
    }
}

private fun openUrlInBrowser(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
}

@Composable
fun TeclasKnobControl(
    label: String,
    value: Float,
    defaultValue: Float = 0.5f,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val latestValue by rememberUpdatedState(value.coerceIn(0f, 1f))
    val latestChange by rememberUpdatedState(onValueChange)
    val sweep = 270f
    val startAngle = 135f

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .sizeIn(minWidth = 64.dp, minHeight = 76.dp)
            .pointerInput(label) {
                detectTapGestures(
                    onDoubleTap = { latestChange(defaultValue.coerceIn(0f, 1f)) }
                )
            }
            .pointerInput(label) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    val next = (latestValue - (dragAmount / 140f)).coerceIn(0f, 1f)
                    latestChange(next)
                }
            }
    ) {
        Canvas(modifier = Modifier.size(52.dp)) {
            val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Color(0xFF233044), startAngle, sweep, false, style = stroke)
            drawArc(Color(0xFF2CE6FF), startAngle, sweep * latestValue, false, style = stroke)
        }
        Spacer(Modifier.height(4.dp))
        Text(text = label)
    }
}
