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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
        updateLayer(layer) { it.copy(presetName = "Importando SF2...") }
        ioScope.launch {
            val copiedPath = runCatching {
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
        val sfLibrary = remember { SoundFontLibrary(this@MainActivity) }
        val scope = rememberCoroutineScope()
        var showSfLibrary by remember { mutableStateOf(false) }
        var sfLibraryItems by remember { mutableStateOf<List<SoundFontEntry>>(emptyList()) }
        var selectedSfId by remember { mutableStateOf<String?>(null) }
        fun refreshLibrary(scan: Boolean) {
            scope.launch {
                if (scan) runCatching { sfLibrary.scanDownloadsSf2() }
                sfLibraryItems = sfLibrary.listAll()
            }
        }
        LaunchedEffect(Unit) { refreshLibrary(scan = true) }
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
        if (layer !in layersState.indices || path.isBlank()) return
        val file = java.io.File(path)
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
    val layout = palette.id.layout
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(palette.bg, palette.surface.copy(alpha = 0.7f), palette.bg)))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Barra superior compacta: botao de tema expansivel + status + PANIC
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ThemeExpandButton(
                current = palette.id,
                palette = palette,
                onSelect = onSelectTheme
            )
            Text(
                text = if (audioReady) "Audio: OK" else "Audio: ...",
                color = palette.textSecondary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
            Spacer(modifier = Modifier.weight(1f))
            MiniBtn(
                text = "PANIC",
                palette = palette,
                enabled = true,
                onClick = onPanic
            )
        }
            }
        }
        // Header de status + PANIC com glow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(if (layout == StageLayoutMode.RACK_STRIPS) 6.dp else 16.dp))
                .background(palette.surface)
                .border(1.dp, palette.border.copy(alpha = 0.7f), RoundedCornerShape(if (layout == StageLayoutMode.RACK_STRIPS) 6.dp else 16.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(palette.accentSecondary)
                    )
                    Text("TECLAS-TM • $audioStatus", color = palette.textPrimary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                }
                Text(midiStatus, color = palette.textMuted, style = MaterialTheme.typography.bodySmall)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.danger.copy(alpha = 0.18f))
                    .border(1.5.dp, palette.danger, RoundedCornerShape(10.dp))
                    .clickable { onPanic() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text("PANIC", color = palette.danger, fontWeight = FontWeight.ExtraBold)
            }
        }
        when (layout) {
            StageLayoutMode.MIXER_FADERS -> {
                // MESA DE SOM: 4 canais lado a lado com fader vertical + VU meter de LEDs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    layers.forEach { layer ->
                        val isSelected = layer.index == selectedLayer
                        MixerChannelColumn(
                            layer = layer,
                            isSelected = isSelected,
                            palette = palette,
                            modifier = Modifier.weight(1f),
                            onSelect = { onSelectLayer(layer.index) },
                            onToggle = { onToggleLayer(layer.index, !layer.enabled) },
                            onVolume = { onVolumeChange(layer.index, it) },
                            onPickSf2 = { onPickSf2(layer.index) },
                            onStepPreset = { d -> onStepPreset(layer.index, d) }
                        )
                    }
                }
            }
            StageLayoutMode.RACK_STRIPS -> {
                // RACK / MÓDULO: faixas horizontais encaixadas com LED retangular
                layers.forEach { layer ->
                    RackStripCard(
                        layer = layer,
                        isSelected = layer.index == selectedLayer,
                        palette = palette,
                        onSelect = { onSelectLayer(layer.index) },
                        onToggle = { onToggleLayer(layer.index, !layer.enabled) },
                        onVolume = { onVolumeChange(layer.index, it) },
                        onPickSf2 = { onPickSf2(layer.index) },
                        onStepPreset = { d -> onStepPreset(layer.index, d) }
                    )
                }
            }
            StageLayoutMode.STAGE_DECK -> {
                // PALCO: blocos largos com barra luminosa na base
                layers.forEach { layer ->
                    StageDeckCard(
                        layer = layer,
                        isSelected = layer.index == selectedLayer,
                        palette = palette,
                        onSelect = { onSelectLayer(layer.index) },
                        onToggle = { onToggleLayer(layer.index, !layer.enabled) },
                        onVolume = { onVolumeChange(layer.index, it) },
                        onPickSf2 = { onPickSf2(layer.index) },
                        onStepPreset = { d -> onStepPreset(layer.index, d) }
                    )
                }
            }
            StageLayoutMode.STUDIO_BENCH -> {
                // BANCADA DIURNA: grade limpa 2x2
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    layers.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            pair.forEach { layer ->
                                BenchTileCard(
                                    layer = layer,
                                    isSelected = layer.index == selectedLayer,
                                    palette = palette,
                                    modifier = Modifier.weight(1f),
                                    onSelect = { onSelectLayer(layer.index) },
                                    onToggle = { onToggleLayer(layer.index, !layer.enabled) },
                                    onVolume = { onVolumeChange(layer.index, it) },
                                    onPickSf2 = { onPickSf2(layer.index) },
                                    onStepPreset = { d -> onStepPreset(layer.index, d) }
                                )
                            }
                        }
                    }
                }
            }
        }
        // Piano virtual conectado ao tema e ao motor nativo
        TeclasPianoSection(
            palette = palette,
            onNoteOn = { note, _ -> onTestNote(note, true) },
            onNoteOff = { note -> onTestNote(note, false) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 128.dp, max = 165.dp)
        )
        }
    }
@Composable
private fun MixerChannelColumn(
    layer: LayerUiState,
    isSelected: Boolean,
    palette: StagePalette,
    modifier: Modifier,
    onSelect: () -> Unit,
    onToggle: () -> Unit,
    onVolume: (Float) -> Unit,
    onPickSf2: () -> Unit,
    onStepPreset: (Int) -> Unit
) {
    val borderColor = if (isSelected) palette.accent else palette.border.copy(alpha = 0.45f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSelected) palette.surfaceAlt else palette.surface)
            .border(if (isSelected) 2.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable { onSelect() }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("L${layer.index + 1}", color = if (isSelected) palette.accent else palette.textPrimary, fontWeight = FontWeight.ExtraBold)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(if (layer.enabled) palette.accentSecondary.copy(alpha = 0.25f) else palette.bg)
                .border(1.dp, if (layer.enabled) palette.accentSecondary else palette.border, RoundedCornerShape(6.dp))
                .clickable { onToggle() }
                .padding(vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(if (layer.enabled) "ON" else "MUTE", color = if (layer.enabled) palette.accentSecondary else palette.textMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
        }
        // Fader vertical + VU meter
        Row(
            modifier = Modifier.heightIn(min = 96.dp, max = 140.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VerticalFader(
                value = layer.volume,
                accent = palette.accent,
                glow = palette.glow,
                trackColor = palette.bg,
                onValueChange = onVolume,
                height = 150.dp
            )
            LedMeter(level = if (layer.enabled) layer.volume else 0f, accent = palette.accentSecondary, danger = palette.danger, height = 150.dp)
        }
        Text(
            text = if (layer.presetCount > 0) "${layer.presetIndex + 1}/${layer.presetCount}" else "--",
            color = palette.textMuted,
            style = MaterialTheme.typography.labelSmall
        )
        Text(
            text = layer.presetName,
            color = palette.textPrimary,
            maxLines = 1,
            style = MaterialTheme.typography.labelSmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MiniBtn("-", palette, layer.presetCount > 0) { onStepPreset(-1) }
            MiniBtn("+", palette, layer.presetCount > 0) { onStepPreset(1) }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(palette.accent.copy(alpha = 0.2f))
                .border(1.dp, palette.accent, RoundedCornerShape(8.dp))
                .clickable { onPickSf2() }
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("SF2", color = palette.accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        }
    }
}
@Composable
private fun RackStripCard(
    layer: LayerUiState,
    isSelected: Boolean,
    palette: StagePalette,
    onSelect: () -> Unit,
    onToggle: () -> Unit,
    onVolume: (Float) -> Unit,
    onPickSf2: () -> Unit,
    onStepPreset: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(4.dp))
            .background(if (isSelected) palette.surfaceAlt else palette.surface)
            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.accent else palette.border, RoundedCornerShape(4.dp))
            .clickable { onSelect() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.size(width = 14.dp, height = 22.dp).clip(RoundedCornerShape(2.dp)).background(if (layer.enabled) palette.accentSecondary else palette.bg).clickable { onToggle() })
            Text("RACK ${layer.index + 1}", color = palette.accent, fontWeight = FontWeight.Bold)
            Text(
                if (layer.presetCount > 0) "${layer.presetIndex + 1}/${layer.presetCount} • ${layer.presetName}" else layer.presetName,
                color = palette.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall
            )
            MiniBtn("-", palette, layer.presetCount > 0) { onStepPreset(-1) }
            MiniBtn("+", palette, layer.presetCount > 0) { onStepPreset(1) }
            MiniBtn("SF2", palette, true) { onPickSf2() }
        }
        Slider(value = layer.volume, onValueChange = onVolume)
    }
}
@Composable
private fun StageDeckCard(
    layer: LayerUiState,
    isSelected: Boolean,
    palette: StagePalette,
    onSelect: () -> Unit,
    onToggle: () -> Unit,
    onVolume: (Float) -> Unit,
    onPickSf2: () -> Unit,
    onStepPreset: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.horizontalGradient(listOf(palette.surface, palette.surfaceAlt)))
            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.accent else palette.border.copy(alpha = 0.6f), RoundedCornerShape(18.dp))
            .clickable { onSelect() }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Switch(checked = layer.enabled, onCheckedChange = { onToggle() })
            Text("DECK ${layer.index + 1}", color = palette.textPrimary, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            MiniBtn("-", palette, layer.presetCount > 0) { onStepPreset(-1) }
            MiniBtn("+", palette, layer.presetCount > 0) { onStepPreset(1) }
            MiniBtn("SF2", palette, true) { onPickSf2() }
        }
        Text(
            if (layer.presetCount > 0) "${layer.presetIndex + 1}/${layer.presetCount}: ${layer.presetName}" else layer.presetName,
            color = palette.accent,
            style = MaterialTheme.typography.bodySmall
        )
        Slider(value = layer.volume, onValueChange = onVolume)
    }
}
@Composable
private fun BenchTileCard(
    layer: LayerUiState,
    isSelected: Boolean,
    palette: StagePalette,
    modifier: Modifier,
    onSelect: () -> Unit,
    onToggle: () -> Unit,
    onVolume: (Float) -> Unit,
    onPickSf2: () -> Unit,
    onStepPreset: (Int) -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.accent else palette.border, RoundedCornerShape(12.dp))
            .clickable { onSelect() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("CH ${layer.index + 1}", color = palette.textPrimary, fontWeight = FontWeight.Bold)
            Switch(checked = layer.enabled, onCheckedChange = { onToggle() })
        }
        Text(
            if (layer.presetCount > 0) "${layer.presetIndex + 1}/${layer.presetCount}: ${layer.presetName}" else layer.presetName,
            color = palette.textMuted,
            maxLines = 1,
            style = MaterialTheme.typography.labelSmall
        )
        Slider(value = layer.volume, onValueChange = onVolume)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniBtn("-", palette, layer.presetCount > 0) { onStepPreset(-1) }
            MiniBtn("+", palette, layer.presetCount > 0) { onStepPreset(1) }
            MiniBtn("SF2", palette, true) { onPickSf2() }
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
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    val delta = -dragAmount / size.height.coerceAtLeast(1)
                    onValueChange((value + delta).coerceIn(0f, 1f))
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
private fun LedMeter(level: Float, accent: Color, danger: Color, height: Dp) {
    val segments = 12
    val lit = (level * segments).toInt().coerceIn(0, segments)
    Column(
        modifier = Modifier.height(height),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for (i in segments downTo 1) {
            val color = when {
                i > lit -> Color.DarkGray.copy(alpha = 0.35f)
                i >= 11 -> danger
                i >= 8 -> accent
                else -> Color(0xFF22C55E)
            }
            Box(
                modifier = Modifier
                    .width(8.dp)
                    .weight(1f)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color)
            )
        }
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
        Text(text, color = if (enabled) palette.textPrimary else palette.textMuted, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
    }
}
private fun mainHandlerPostOff(note: Int, onTestNote: (Int, Boolean) -> Unit) {
    Handler(Looper.getMainLooper()).postDelayed({ onTestNote(note, false) }, 260L)
}


@Composable
private fun ThemeExpandButton(
    current: StageThemeId,
    palette: StagePalette,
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
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(palette.accent)
                )
                Text(
                    text = "TEMA: ${current.label}",
                    color = palette.textPrimary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Text(
                    text = if (expanded) "▴" else "▾",
                    color = palette.accent,
                    style = MaterialTheme.typography.labelMedium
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
        }
    }
}
