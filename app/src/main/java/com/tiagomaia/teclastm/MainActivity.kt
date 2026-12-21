package com.tiagomaia.teclastm

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

data class LayerUiState(
    val index: Int,
    val enabled: Boolean = true,
    val volume: Float = 0.85f,
    val presetIndex: Int = 0,
    val presetCount: Int = 0,
    val presetName: String = "Sem SF2",
    val sf2Path: String? = null
)

class MainActivity : ComponentActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var midiManager: MidiManager? = null
    private val openDevices = mutableListOf<MidiDevice>()
    private val openPorts = mutableListOf<MidiOutputPort>()

    private var engineReady = false
    private var pendingPickLayer = 0

    private val layersState = mutableStateListOf<LayerUiState>()
    private val selectedLayerState = mutableIntStateOf(0)
    private val midiStatusState = mutableStateOf("MIDI: aguardando USB/OTG")
    private val audioStatusState = mutableStateOf("Audio: iniciando")
    private val themeIdState = mutableStateOf(StageThemeId.NEON)

    private val prefs by lazy {
        getSharedPreferences("teclas_tm_prefs", Context.MODE_PRIVATE)
    }

    private val midiReceiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            if (count <= 0) return
            val status = msg[offset].toInt() and 0xFF
            val cmd = status and 0xF0
            val d1 = if (offset + 1 < offset + count) (msg[offset + 1].toInt() and 0x7F) else 0
            val d2 = if (offset + 2 < offset + count) (msg[offset + 2].toInt() and 0x7F) else 0

            when (cmd) {
                0x90 -> {
                    if (d2 == 0) nativeNoteOff(d1) else nativeNoteOn(d1, d2)
                }
                0x80 -> nativeNoteOff(d1)
                0xB0 -> {
                    when (d1) {
                        64 -> nativeSetSustain(d2 >= 64)
                        7 -> {
                            val layer = selectedLayerState.intValue
                            val vol = d2 / 127f
                            nativeSetLayerVolume(layer, vol)
                            mainHandler.post { updateLayer(layer) { it.copy(volume = vol) } }
                        }
                        120, 123 -> nativeAllNotesOff()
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
        val copiedPath = Sf2Storage.copyUriToLayerSf2(this, uri, layer)
        if (copiedPath != null) {
            loadSf2IntoLayer(layer, copiedPath, 0)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repeat(4) { idx ->
            val enabled = prefs.getBoolean("l${idx}_enabled", idx < 2)
            val vol = prefs.getFloat("l${idx}_vol", 0.85f)
            val preset = prefs.getInt("l${idx}_preset", 0)
            val savedPath = prefs.getString("l${idx}_path", null)?.takeIf { File(it).exists() }
            layersState.add(
                LayerUiState(
                    index = idx,
                    enabled = enabled,
                    volume = vol,
                    presetIndex = preset,
                    sf2Path = savedPath,
                    presetName = if (savedPath != null) "Carregando..." else "Sem SF2"
                )
            )
        }

        val savedTheme = prefs.getString("theme_id", StageThemeId.NEON.name)
        themeIdState.value = runCatching { StageThemeId.valueOf(savedTheme ?: "") }.getOrDefault(StageThemeId.NEON)

        engineReady = nativeInitEngine()
        audioStatusState.value = if (engineReady) "Audio: OK" else "Audio: ERRO"

        layersState.forEach { state ->
            nativeSetLayerEnabled(state.index, state.enabled)
            nativeSetLayerVolume(state.index, state.volume)
            if (state.sf2Path != null && engineReady) {
                loadSf2IntoLayer(state.index, state.sf2Path, state.presetIndex, persist = false)
            }
        }

        setupMidi()

        setContent {
            val palette = StageThemes.byId(themeIdState.value)
            TeclasTmTheme(palette = palette) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = palette.bg
                ) {
                    StageScreen(
                        palette = palette,
                        onSelectTheme = { id ->
                            themeIdState.value = id
                            prefs.edit().putString("theme_id", id.name).apply()
                        },
                        audioStatus = audioStatusState.value,
                        midiStatus = midiStatusState.value,
                        selectedLayer = selectedLayerState.intValue,
                        layers = layersState,
                        onSelectLayer = { selectedLayerState.intValue = it },
                        onToggleLayer = { idx, enabled ->
                            nativeSetLayerEnabled(idx, enabled)
                            prefs.edit().putBoolean("l${idx}_enabled", enabled).apply()
                            updateLayer(idx) { it.copy(enabled = enabled) }
                        },
                        onVolumeChange = { idx, vol ->
                            nativeSetLayerVolume(idx, vol)
                            prefs.edit().putFloat("l${idx}_vol", vol).apply()
                            updateLayer(idx) { it.copy(volume = vol) }
                        },
                        onPickSf2 = { idx ->
                            pendingPickLayer = idx
                            pickSf2Launcher.launch(arrayOf("*/*"))
                        },
                        onStepPreset = { idx, delta ->
                            val current = layersState.getOrNull(idx) ?: return@StageScreen
                            if (current.presetCount > 0) {
                                val next = (current.presetIndex + delta + current.presetCount) % current.presetCount
                                applyPresetToLayer(idx, next)
                            }
                        },
                        onPanic = { nativeAllNotesOff() },
                        onTestNote = { note, down ->
                            if (down) nativeNoteOn(note, 100) else nativeNoteOff(note)
                        }
                    )
                }
            }
        }
    }

    private fun loadSf2IntoLayer(layer: Int, path: String, presetIndex: Int, persist: Boolean = true) {
        val ok = nativeLoadSoundFont(layer, path, presetIndex)
        if (!ok) {
            updateLayer(layer) { it.copy(presetName = "Erro SF2", presetCount = 0) }
            return
        }
        val count = nativeGetPresetCount(layer).coerceAtLeast(0)
        val safeIdx = if (count > 0) presetIndex.coerceIn(0, count - 1) else 0
        val name = if (count > 0) nativeGetPresetName(layer, safeIdx).ifBlank { "Preset $safeIdx" } else "Sem presets"

        if (persist) {
            prefs.edit()
                .putString("l${layer}_path", path)
                .putInt("l${layer}_preset", safeIdx)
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
        val current = layersState.getOrNull(layer) ?: return
        if (current.presetCount <= 0) return
        val safeIdx = presetIndex.coerceIn(0, current.presetCount - 1)
        nativeSetLayerPreset(layer, safeIdx)
        val name = nativeGetPresetName(layer, safeIdx).ifBlank { "Preset $safeIdx" }
        prefs.edit().putInt("l${layer}_preset", safeIdx).apply()
        updateLayer(layer) { it.copy(presetIndex = safeIdx, presetName = name) }
    }

    private fun updateLayer(index: Int, transform: (LayerUiState) -> LayerUiState) {
        if (index in layersState.indices) {
            layersState[index] = transform(layersState[index])
        }
    }

    private fun setupMidi() {
        val mgr = getSystemService(Context.MIDI_SERVICE) as? MidiManager ?: return
        midiManager = mgr
        mgr.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, { cmd -> mainHandler.post(cmd) }, deviceCallback)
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
        nativeAllNotesOff()
        midiManager?.unregisterDeviceCallback(deviceCallback)
        closeMidiResources()
        super.onDestroy()
    }

    external fun nativeInitEngine(): Boolean
    external fun nativeLoadSoundFont(layer: Int, path: String, presetIndex: Int): Boolean
    external fun nativeSetLayerPreset(layer: Int, presetIndex: Int)
    external fun nativeSetLayerVolume(layer: Int, volume: Float)
    external fun nativeSetLayerEnabled(layer: Int, enabled: Boolean)
    external fun nativeSetSustain(down: Boolean)
    external fun nativeNoteOn(note: Int, velocity: Int)
    external fun nativeNoteOff(note: Int)
    external fun nativeAllNotesOff()
    external fun nativeGetPresetCount(layer: Int): Int
    external fun nativeGetPresetName(layer: Int, index: Int): String

    companion object {
        init {
            System.loadLibrary("teclastm")
        }
    }
}

@Composable
private fun StageScreen(
    palette: StagePalette,
    onSelectTheme: (StageThemeId) -> Unit,
    audioStatus: String,
    midiStatus: String,
    selectedLayer: Int,
    layers: List<LayerUiState>,
    onSelectLayer: (Int) -> Unit,
    onToggleLayer: (Int, Boolean) -> Unit,
    onVolumeChange: (Int, Float) -> Unit,
    onPickSf2: (Int) -> Unit,
    onStepPreset: (Int, Int) -> Unit,
    onPanic: () -> Unit,
    onTestNote: (Int, Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.bg)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(StageThemeId.entries) { id ->
                FilterChip(
                    selected = id == palette.id,
                    onClick = { onSelectTheme(id) },
                    label = { Text(id.label) }
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("TECLAS-TM • $audioStatus", style = MaterialTheme.typography.titleMedium)
                Text(midiStatus, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = onPanic) { Text("PANIC") }
        }

        layers.forEach { layer ->
            val isSelected = layer.index == selectedLayer
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = if (isSelected) palette.surfaceAlt else palette.surface),
                border = BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.accent else palette.border)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectLayer(layer.index) },
                            label = { Text("L${layer.index + 1}${if (isSelected) "*" else ""}") }
                        )
                        Switch(
                            checked = layer.enabled,
                            onCheckedChange = { onToggleLayer(layer.index, it) }
                        )
                        Slider(
                            value = layer.volume,
                            onValueChange = { onVolumeChange(layer.index, it) },
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onPickSf2(layer.index) }) { Text("SF2") }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (layer.presetCount > 0)
                                "${layer.presetIndex + 1}/${layer.presetCount}: ${layer.presetName}"
                            else
                                layer.presetName,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onStepPreset(layer.index, -1) },
                                enabled = layer.presetCount > 0
                            ) { Text("-") }
                            OutlinedButton(
                                onClick = { onStepPreset(layer.index, 1) },
                                enabled = layer.presetCount > 0
                            ) { Text("+") }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("C4" to 60, "D4" to 62, "E4" to 64, "G4" to 67).forEach { (label, note) ->
                Button(
                    onClick = {
                        onTestNote(note, true)
                        mainHandlerPostOff(note, onTestNote)
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(label) }
            }
        }
    }
}

private fun mainHandlerPostOff(note: Int, onTestNote: (Int, Boolean) -> Unit) {
    Handler(Looper.getMainLooper()).postDelayed({ onTestNote(note, false) }, 260L)
}
