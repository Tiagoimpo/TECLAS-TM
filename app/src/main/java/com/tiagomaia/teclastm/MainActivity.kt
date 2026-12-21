package com.tiagomaia.teclastm

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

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
            LaunchedEffect(Unit) {
                scope.launch {
                    runCatching { sfLibrary.scanDownloadsSf2() }
                    sfLibrary.listAll()
                }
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
                        val currentCode = runCatching {
                            ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toInt()
                        }.getOrDefault(0)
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

                    libraryLayer?.let { idx ->
                        val targetLayer = layersState.getOrNull(idx)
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
                            libraryLayer = idx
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
            .background(Brush.verticalGradient(listOf(palette.bg, palette.surface.copy(alpha = 0.7f), palette.bg)))
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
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
                text = audioStatus,
                color = palette.textMuted,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = midiStatus,
                color = palette.textMuted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.weight(1f))
            MiniBtn(
                text = "PANIC",
                palette = palette,
                enabled = true,
                onClick = onPanic
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.45f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            layers.take(4).forEachIndexed { idx, layer ->
                val isSel = idx == selectedLayer
                MixerChannelColumn(
                    layer = layer,
                    isSelected = isSel,
                    palette = palette,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    onSelect = { onSelectLayer(idx) },
                    onToggle = { onToggleLayer(idx, !layer.enabled) },
                    onVolume = { vol -> onVolumeChange(idx, vol) },
                    onPickSf2 = { onPickSf2(idx) },
                    onStepPreset = { delta -> onStepPreset(idx, delta) }
                )
            }
        }

        TeclasPianoSection(
            palette = palette,
            onNoteOn = { note, _ -> onTestNote(note, true) },
            onNoteOff = { note -> onTestNote(note, false) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(0.55f),
            startMidiNote = 48,
            whiteKeyCount = 22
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
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "L${layer.index + 1}",
            color = if (isSelected) palette.accent else palette.textPrimary,
            fontWeight = FontWeight.ExtraBold
        )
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
            Text(
                if (layer.enabled) "ON" else "MUTE",
                color = if (layer.enabled) palette.accentSecondary else palette.textMuted,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VerticalFader(
                value = layer.volume,
                accent = palette.accent,
                glow = palette.glow,
                trackColor = palette.bg,
                onValueChange = onVolume,
                height = 110.dp
            )
            LedMeter(
                level = if (layer.enabled) layer.volume else 0f,
                accent = palette.accentSecondary,
                danger = palette.danger,
                height = 110.dp
            )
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
            Box(
                modifier = Modifier
                    .size(width = 14.dp, height = 22.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (layer.enabled) palette.accentSecondary else palette.bg)
                    .clickable { onToggle() }
            )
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
        Text(
            text,
            color = if (enabled) palette.textPrimary else palette.textMuted,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
    }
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

private data class RemoteUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String
)

private suspend fun fetchRemoteUpdate(url: String): RemoteUpdateInfo? = withContext(Dispatchers.IO) {
    try {
        val raw = URL(url).readText()
        val obj = JSONObject(raw)
        RemoteUpdateInfo(
            versionCode = obj.optInt("versionCode", 0),
            versionName = obj.optString("versionName", ""),
            apkUrl = obj.optString("apkUrl", ""),
            notes = obj.optString("notes", "")
        )
    } catch (_: Exception) {
        null
    }
}

private fun startApkDownload(context: Context, apkUrl: String, fileName: String) {
    val request = DownloadManager.Request(Uri.parse(apkUrl))
        .setTitle(fileName)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
        .setAllowedOverMetered(true)
        .setAllowedOverRoaming(true)

    val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val downloadId = dm.enqueue(request)

    val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (id != downloadId) return
            runCatching { ctx.unregisterReceiver(this) }
            val file = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), fileName)
            if (!file.exists()) return
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { ctx.startActivity(installIntent) }
        }
    }
    ContextCompat.registerReceiver(
        context,
        receiver,
        IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
        ContextCompat.RECEIVER_EXPORTED
    )
}

@Composable
private fun Sf2LibraryDialog(
    layerIndex: Int,
    layer: LayerUiState,
    palette: StagePalette,
    onDismiss: () -> Unit,
    onPickNewSf2: () -> Unit,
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
                        items(presetCount) { idx ->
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
