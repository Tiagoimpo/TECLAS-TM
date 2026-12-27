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
import android.util.Log
import android.widget.Toast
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
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    private val layerMidiCc = IntArray(8) { i -> 7 + i }
    private var masterVolumeCache: Float = 0.9f
    private val layerCcState = mutableStateListOf(7, 8, 9, 10, 11, 12, 13, 14)
    private var midiLearnLayerIndex: Int? = null
    private val openDevices = mutableListOf<MidiDevice>()
    private val openPorts = mutableListOf<MidiOutputPort>()
    private var engineReady = false
    private var pendingPickLayer = 0
    private val libraryImportingState = mutableStateOf(false)
    private val libraryImportStatusState = mutableStateOf("")
    private val libraryRefreshSignalState = mutableIntStateOf(0)
    private var activeDownloadReceiver: BroadcastReceiver? = null
    private val layersState = mutableStateListOf<LayerUiState>()
    private val selectedLayerState = mutableIntStateOf(0)
    private val midiStatusState = mutableStateOf("MIDI: aguardando USB/OTG")
    private val audioStatusState = mutableStateOf("Audio: iniciando")
    private val themeIdState = mutableStateOf(StageThemeId.NEON)
    private val audioMidiConfigState = mutableStateOf(AudioMidiConfig())
    private val prefs by lazy {
        getSharedPreferences("teclas_tm_prefs", Context.MODE_PRIVATE)
    }

    // Preserve the exact transposed key used at note-on. If the transpose
    // setting changes while a key is held, note-off must still release that key.
    private val midiHeldNotesLock = Any()
    private val midiHeldNotes = HashMap<Int, java.util.ArrayDeque<Int>>()

    // MIDI input is a byte stream: messages may be split across callbacks or
    // use Running Status. Keep parser state between onSend calls.
    private val midiParserLock = Any()
    private var midiRunningStatus = 0
    private var midiPendingStatus = 0
    private var midiPendingData1 = -1
    private val liveChordLock = Any()
    // Separate note ownership prevents a MIDI release from silencing the same
    // pitch that is still held on the on-screen keyboard (and vice versa).
    private val liveHeldNotesBySource = mutableMapOf<Int, MutableMap<Int, Int>>()
    private val liveChordLabelState = mutableStateOf("—")
    private val noteNames = arrayOf("C", "C♯", "D", "D♯", "E", "F", "F♯", "G", "G♯", "A", "A♯", "B")
    private val chordNoteNames = arrayOf("C", "D♭", "D", "E♭", "E", "F", "G♭", "G", "A♭", "A", "B♭", "B")
    private val liveChordDebounce = Runnable { publishLiveChord() }

    private fun updateLiveChord(note: Int, down: Boolean, source: Int) {
        val safeNote = note.coerceIn(0, 127)
        synchronized(liveChordLock) {
            val sourceNotes = liveHeldNotesBySource.getOrPut(source) { mutableMapOf() }
            if (down) {
                sourceNotes[safeNote] = (sourceNotes[safeNote] ?: 0) + 1
            } else {
                val remaining = (sourceNotes[safeNote] ?: 0) - 1
                if (remaining > 0) sourceNotes[safeNote] = remaining else sourceNotes.remove(safeNote)
                if (sourceNotes.isEmpty()) liveHeldNotesBySource.remove(source)
            }
        }
        // A 60 ms stability window rejects transient partial voicings while
        // keeping the display responsive to real chord changes.
        mainHandler.removeCallbacks(liveChordDebounce)
        mainHandler.postDelayed(liveChordDebounce, 60L)
    }

    private fun publishLiveChord() {
        val held = synchronized(liveChordLock) {
            liveHeldNotesBySource.values
                .flatMap { notes -> notes.filterValues { it > 0 }.keys }
                .distinct()
                .sorted()
        }
        if (held.isEmpty()) {
            liveChordLabelState.value = "—"
            return
        }
        if (held.size < 3) {
            liveChordLabelState.value = held.joinToString("-") { chordNoteNames[it % 12] }
            runCatching { nativeSetArrangerChord(held.first(), held.first(), 0) }
            return
        }

        val pitchClasses = held.map { it % 12 }.distinct().toSet()
        // Exact interval templates avoid misclassifying a minor third as major.
        // Candidate roots are tested independently of the bass note, so
        // inversions retain the correct chord quality.
        val qualities = listOf(
            Pair(setOf(0, 4, 7), 0), Pair(setOf(0, 3, 7), 1),
            Pair(setOf(0, 2, 7), 2), Pair(setOf(0, 5, 7), 3),
            Pair(setOf(0, 3, 6), 4), Pair(setOf(0, 4, 8), 5),
            Pair(setOf(0, 4, 7, 10), 6), Pair(setOf(0, 4, 7, 11), 7),
            Pair(setOf(0, 3, 7, 10), 8), Pair(setOf(0, 3, 7, 11), 9),
            Pair(setOf(0, 3, 6, 10), 10), Pair(setOf(0, 3, 6, 9), 11),
            Pair(setOf(0, 4, 7, 9), 12), Pair(setOf(0, 3, 7, 9), 13)
        )
        var found: Pair<Int, Int>? = null
        for (candidate in held) {
            val rootPc = candidate % 12
            val intervals = pitchClasses.map { (it - rootPc + 12) % 12 }.toSet()
            val match = qualities.firstOrNull { it.first == intervals }
            if (match != null) {
                found = Pair(candidate, match.second)
                break
            }
        }

        val bass = held.first()
        val root = found?.first ?: bass
        val quality = found?.second ?: 0
        val third = when (quality) {
            2 -> 2
            3 -> 5
            1, 4, 8, 9, 10, 11, 13 -> 3
            else -> 4
        }
        val fifth = when (quality) {
            4, 10, 11 -> 6
            5 -> 8
            else -> 7
        }
        val chordToneIntervals = mutableListOf(0, third, fifth)
        when (quality) {
            6, 8, 10 -> chordToneIntervals.add(10)
            7, 9 -> chordToneIntervals.add(11)
            11, 12, 13 -> chordToneIntervals.add(9)
        }
        val suffix = when (quality) {
            1 -> "m"; 2 -> "sus2"; 3 -> "sus4"; 4 -> "dim"; 5 -> "aug"; 6 -> "7"; 7 -> "maj7";
            8 -> "m7"; 9 -> "mMaj7"; 10 -> "m7b5"; 11 -> "dim7"; 12 -> "6"; 13 -> "m6"; else -> ""
        }
        val inversion = if (bass % 12 != root % 12) "/${chordNoteNames[bass % 12]}" else ""
        val chordNotes = chordToneIntervals.map { chordNoteNames[(root + it) % 12] }.distinct()
        liveChordLabelState.value = "${chordNoteNames[root % 12]}${suffix}${inversion} • ${chordNotes.joinToString("-")}"
        runCatching { nativeSetArrangerChord(root, bass, quality) }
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
            if (count <= 0 || offset < 0 || offset >= msg.size) return
            val end = (offset + count).coerceAtMost(msg.size)
            synchronized(midiParserLock) {
                for (index in offset until end) {
                    val value = msg[index].toInt() and 0xFF

                    // Real-time bytes may appear between any MIDI data bytes.
                    if (value >= 0xF8) continue

                    if ((value and 0x80) != 0) {
                        if (value in 0x80..0xEF) {
                            midiRunningStatus = value
                            midiPendingStatus = value
                            midiPendingData1 = -1
                        } else {
                            // System Common and SysEx cancel channel Running Status.
                            midiRunningStatus = 0
                            midiPendingStatus = 0
                            midiPendingData1 = -1
                        }
                        continue
                    }

                    if (midiPendingStatus == 0) {
                        if (midiRunningStatus == 0) continue
                        midiPendingStatus = midiRunningStatus
                    }

                    val command = midiPendingStatus and 0xF0
                    val oneDataByte = command == 0xC0 || command == 0xD0
                    if (midiPendingData1 < 0) {
                        midiPendingData1 = value and 0x7F
                        if (oneDataByte) {
                            handleMidiMessage(midiPendingStatus, midiPendingData1, 0)
                            midiPendingData1 = -1
                            midiPendingStatus = midiRunningStatus
                        }
                    } else {
                        handleMidiMessage(midiPendingStatus, midiPendingData1, value and 0x7F)
                        midiPendingData1 = -1
                        midiPendingStatus = midiRunningStatus
                    }
                }
            }
        }
    }

    private fun handleMidiMessage(status: Int, d1: Int, d2: Int) {
        val cmd = status and 0xF0
        val channel = (status and 0x0F) + 1
        val cfg = audioMidiConfigState.value
        if (cfg.midiChannelFilter in 1..16 && channel != cfg.midiChannelFilter) return

        when (cmd) {
            0x90 -> {
                val vel = if (d2 == 0) 0 else applyVelocityCurve(d2, cfg.velocityCurve)
                val note = if (vel == 0) {
                    synchronized(midiHeldNotesLock) {
                        val key = (channel shl 8) or d1
                        val held = midiHeldNotes[key]
                        val mapped = if (held != null && held.isNotEmpty()) held.removeFirst()
                            else (d1 + cfg.transposeSemitones).coerceIn(0, 127)
                        if (held != null && held.isEmpty()) midiHeldNotes.remove(key)
                        mapped
                    }
                } else {
                    val mapped = (d1 + cfg.transposeSemitones).coerceIn(0, 127)
                    synchronized(midiHeldNotesLock) {
                        val key = (channel shl 8) or d1
                        midiHeldNotes.getOrPut(key) { java.util.ArrayDeque() }.addLast(mapped)
                    }
                    mapped
                }
                runCatching { nativePushMidi(status, note, vel) }
                updateLiveChord(note, vel > 0, source = 0)
            }
            0x80 -> {
                val note = synchronized(midiHeldNotesLock) {
                    val key = (channel shl 8) or d1
                    val held = midiHeldNotes[key]
                    val mapped = if (held != null && held.isNotEmpty()) held.removeFirst()
                        else (d1 + cfg.transposeSemitones).coerceIn(0, 127)
                    if (held != null && held.isEmpty()) midiHeldNotes.remove(key)
                    mapped
                }
                runCatching { nativePushMidi(status, note, 0) }
                updateLiveChord(note, false, source = 0)
            }
            0xE0 -> runCatching { nativePushMidi(status, d1, d2) }
            0xB0 -> {
                when (d1) {
                    64 -> runCatching { nativePushMidi(status, d1, d2) }
                    120, 123 -> {
                        runCatching { nativePushMidi(status, d1, 0) }
                        synchronized(midiHeldNotesLock) { midiHeldNotes.clear() }
                    }
                    else -> {
                        runCatching { nativePushMidi(status, d1, d2) }
                        val vol = (d2 / 127f).coerceIn(0f, 1f)
                        val learnIdx = midiLearnLayerIndex
                        if (learnIdx != null && learnIdx in 0..7) {
                            layerMidiCc[learnIdx] = d1
                            midiLearnLayerIndex = null
                            prefs.edit().putInt("l${learnIdx}_cc", d1).apply()
                            val master = masterVolumeCache
                            nativeSetLayerVolume(learnIdx, vol * master)
                            mainHandler.post {
                                if (learnIdx in layerCcState.indices) layerCcState[learnIdx] = d1
                                updateLayer(learnIdx) { it.copy(volume = vol) }
                            }
                        } else {
                            var matched = false
                            for (i in 0..7) {
                                if (d1 == layerMidiCc[i]) {
                                    matched = true
                                    val master = masterVolumeCache
                                    nativeSetLayerVolume(i, vol * master)
                                    mainHandler.post { updateLayer(i) { it.copy(volume = vol) } }
                                }
                            }
                            if (!matched && d1 == 7) {
                                val layer = selectedLayerState.intValue
                                val master = masterVolumeCache
                                nativeSetLayerVolume(layer, vol * master)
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
            // Polyphonic and channel aftertouch are parsed without corrupting
            // the byte stream. Native pressure handling is added separately.
            0xA0, 0xD0 -> Unit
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

    private val pickFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri == null) {
            libraryImportingState.value = false
            libraryImportStatusState.value = "Seleção de pasta cancelada."
            return@registerForActivityResult
        }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            contentResolver.takePersistableUriPermission(uri, flags)
        } catch (error: Exception) {
            Log.e("TECLAS-TM-Library", "Não foi possível guardar permissão da pasta: $uri", error)
            libraryImportStatusState.value = "Sem permissão para acessar a pasta: ${error.localizedMessage ?: "acesso negado"}"
            libraryImportingState.value = false
            return@registerForActivityResult
        }
        libraryImportingState.value = true
        libraryImportStatusState.value = "Lendo pasta e subpastas..."
        ioScope.launch {
            try {
                val result = SoundFontLibrary(this@MainActivity).importFromTreeUri(uri) { count ->
                    mainHandler.post {
                        libraryImportStatusState.value = "Lendo pasta e subpastas... $count arquivo(s) SF2/WAV encontrado(s)"
                    }
                }
                withContext(Dispatchers.Main) {
                    libraryRefreshSignalState.intValue++
                    libraryImportStatusState.value = when {
                        result.imported == 0 && result.discovered == 0 -> "Nenhum arquivo SF2/WAV encontrado na pasta"
                        result.failures.isNotEmpty() -> "${result.imported} importado(s); ${result.failures.size} falha(s): ${result.failures.first()}"
                        else -> "${result.imported} timbre(s) importado(s)"
                    }
                    libraryImportingState.value = false
                }
            } catch (error: Exception) {
                Log.e("TECLAS-TM-Library", "Falha ao ler pasta SAF: $uri", error)
                withContext(Dispatchers.Main) {
                    libraryRefreshSignalState.intValue++
                    libraryImportStatusState.value = "Falha ao ler pasta: ${error.localizedMessage ?: error.javaClass.simpleName}"
                    libraryImportingState.value = false
                }
            }
        }
    }

    private val pickSf2Launcher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) {
            libraryImportingState.value = false
            libraryImportStatusState.value = "Seleção de arquivo cancelada."
            return@registerForActivityResult
        }
        val layer = pendingPickLayer
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (error: Exception) {
            Log.e("TECLAS-TM-Library", "Sem permissão persistente para arquivo: $uri", error)
            libraryImportStatusState.value = "Sem permissão para ler o arquivo selecionado: ${error.localizedMessage ?: "acesso negado"}"
            libraryImportingState.value = false
            return@registerForActivityResult
        }
        libraryImportingState.value = true
        libraryImportStatusState.value = "Importando arquivo selecionado..."
        updateLayer(layer) { it.copy(presetName = "Importando arquivo...") }
        ioScope.launch {
            try {
                val entry = SoundFontLibrary(this@MainActivity).importFromUri(uri)
                    ?: throw IllegalArgumentException("O arquivo não é um SF2 válido ou WAV legível.")
                withContext(Dispatchers.Main) {
                    libraryRefreshSignalState.intValue++
                    if (entry.filePath.endsWith(".sf2", ignoreCase = true)) {
                        loadSf2IntoLayer(layer, entry.filePath, 0)
                    } else {
                        libraryImportStatusState.value = "WAV importado para a Biblioteca. Reprodução WAV ainda não está ligada ao motor SF2."
                    }
                    libraryImportStatusState.value = if (entry.filePath.endsWith(".sf2", ignoreCase = true)) {
                        "1 timbre importado: ${entry.title}"
                    } else {
                        "1 arquivo WAV importado e indexado: ${entry.title}. Reprodução WAV ainda não está ligada ao motor."
                    }
                    libraryImportingState.value = false
                }
            } catch (error: Exception) {
                Log.e("TECLAS-TM-Library", "Falha ao importar arquivo SAF: $uri", error)
                withContext(Dispatchers.Main) {
                    libraryImportStatusState.value = "Falha ao importar arquivo: ${error.localizedMessage ?: error.javaClass.simpleName}"
                    updateLayer(layer) { it.copy(presetName = "Falha na importação", presetCount = 0) }
                    libraryImportingState.value = false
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
        for (i in 0..3) {
            val cc = prefs.getInt("l${i}_cc", 7 + i)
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

        repeat(8) { idx ->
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
        val savedTheme = prefs.getString("theme_id", StageThemeId.NEON.name)
        themeIdState.value = runCatching { StageThemeId.valueOf(savedTheme ?: "") }.getOrDefault(StageThemeId.NEON)

        val cfg = audioMidiConfigState.value
        engineReady = runCatching { nativeInitEngine() }.getOrDefault(false)
        runCatching { restoreAudioSettings(velCurve = curveToNativeMode(cfg.velocityCurve)) }
        applyEngineConfig(cfg, reinitIfNeeded = false)

        // Factory GM SoundFont is installed into the app library on first launch.
        val factorySoundFont = runCatching {
            SoundFontLibrary(this).ensureFactorySoundFont()?.filePath
        }.getOrNull()
        if (engineReady && !factorySoundFont.isNullOrBlank()) {
            runCatching {
                if (v2Init(cfg.sampleRate.toDouble(), 128)) {
                    v2LoadSf2(factorySoundFont)
                }
            }
        }

        audioStatusState.value = if (engineReady) "Audio: ${cfg.sampleRate / 1000}k/${cfg.bufferFrames}" else "Audio: ERRO"
        layersState.forEach { state ->
            runCatching {
                nativeSetLayerEnabled(state.index, state.enabled)
                nativeSetLayerVolume(state.index, state.volume * masterVolumeCache)
                nativeSetLayerPan(state.index, state.pan)
                nativeSetLayerMix(state.index, state.volume * masterVolumeCache, state.reverb, state.chorus, 0.15f)
            }
            if (state.sf2Path != null && engineReady) {
                loadSf2IntoLayer(state.index, state.sf2Path, state.presetIndex, persist = false)
            }
        }
        setupMidi()

        setContent {
            val palette = StageThemes.byId(themeIdState.value)
            val sfLibrary = remember { SoundFontLibrary(this@MainActivity) }
            val scope = rememberCoroutineScope()
            var libraryItems by remember { mutableStateOf<List<SoundFontEntry>>(emptyList()) }
            var selectedLibraryId by remember { mutableStateOf<String?>(null) }
            var libraryPresetNames by remember { mutableStateOf<List<String>>(emptyList()) }
            var libraryPresetEntryId by remember { mutableStateOf<String?>(null) }
            var showLibrarySheet by remember { mutableStateOf(false) }
            var libraryImporting by libraryImportingState
            var libraryImportStatus by libraryImportStatusState
            LaunchedEffect(libraryImportStatus, libraryImporting) {
                val message = libraryImportStatus
                if (message.isNotBlank() && !libraryImporting) {
                    kotlinx.coroutines.delay(3500)
                    if (libraryImportStatus == message) libraryImportStatus = ""
                }
            }
            var showAudioMidiSheet by remember { mutableStateOf(false) }
            var showArrangerSheet by remember { mutableStateOf(false) }
            var arrangerPlaying by remember { mutableStateOf(false) }
            var arrangerBpm by remember { mutableIntStateOf(72) }
            var arrangerStyle by remember { mutableIntStateOf(0) }
            var arrangerSection by remember { mutableIntStateOf(1) }
            var arrangerDensity by remember { mutableIntStateOf(55) }
            var arrangerLoopBars by remember { mutableIntStateOf(4) }
            var arrangerBassLock by remember { mutableStateOf(true) }
            var arrangerBar by remember { mutableIntStateOf(0) }
            var arrangerStep by remember { mutableIntStateOf(0) }
            val tapTimes = remember { mutableStateListOf<Long>() }

            LaunchedEffect(arrangerPlaying, arrangerBpm, arrangerStyle, arrangerSection, arrangerDensity, arrangerLoopBars, arrangerBassLock) {
                nativeConfigureArranger(arrangerPlaying, arrangerBpm, arrangerStyle, arrangerSection, arrangerDensity, arrangerLoopBars, arrangerBassLock)
            }
            LaunchedEffect(showArrangerSheet, arrangerPlaying) {
                while (showArrangerSheet && arrangerPlaying) {
                    arrangerBar = runCatching { nativeGetArrangerPosition() }.getOrDefault(arrangerBar)
                    arrangerStep = runCatching { nativeGetArrangerStep() }.getOrDefault(arrangerStep)
                    kotlinx.coroutines.delay(80)
                }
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
            var showKnobsRack by remember { mutableStateOf(true) }
            var visorStyle by remember {
                val savedVisor = prefs.getString("visor_style", VisorStyle.OLED_PRO.name)
                mutableStateOf(runCatching { VisorStyle.valueOf(savedVisor ?: "") }.getOrDefault(VisorStyle.OLED_PRO))
            }

            LaunchedEffect(Unit) {
                for (i in 0..3) {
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
                scope.launch { libraryRefreshSignalState.intValue++ }
            }

            LaunchedEffect(libraryRefreshSignalState.intValue) {
                libraryItems = withContext(Dispatchers.IO) {
                    runCatching { sfLibrary.listAll() }.getOrDefault(emptyList())
                }
            }

            LaunchedEffect(Unit) {
                runCatching { sfLibrary.ensureFactorySoundFont() }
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
                                    startApkDownload(ctx, info.apkUrl, "Piano-Sf2-TM-${info.versionName}.apk")
                                }) { Text("Atualizar") }
                            },
                            dismissButton = {
                                TextButton(onClick = { pendingUpdate = null }) { Text("Depois") }
                            }
                        )
                    }

                    if (showArrangerSheet) {
                        ArrangerSheet(
                            palette = palette,
                            playing = arrangerPlaying,
                            bpm = arrangerBpm,
                            style = arrangerStyle,
                            section = arrangerSection,
                            density = arrangerDensity,
                            loopBars = arrangerLoopBars,
                            bassLock = arrangerBassLock,
                            bar = arrangerBar,
                            step = arrangerStep,
                            chordLabel = liveChordLabelState.value,
                            onPlay = { arrangerPlaying = !arrangerPlaying },
                            onBpm = { arrangerBpm = it.coerceIn(45, 180) },
                            onStyle = { arrangerStyle = it.coerceIn(0, 4); arrangerPlaying = false },
                            onSection = { arrangerSection = it.coerceIn(0, 7) },
                            onDensity = { arrangerDensity = it.coerceIn(0, 100) },
                            onLoopBars = { arrangerLoopBars = it.coerceIn(1, 8) },
                            onBassLock = { arrangerBassLock = it },
                            onTap = {
                                val now = System.currentTimeMillis()
                                tapTimes.add(now)
                                while (tapTimes.size > 4) tapTimes.removeAt(0)
                                if (tapTimes.size >= 2) {
                                    val intervals = tapTimes.zipWithNext { a, b -> b - a }.filter { it in 250L..2000L }
                                    if (intervals.isNotEmpty()) arrangerBpm = (60000.0 / intervals.average()).toInt().coerceIn(45, 180)
                                }
                            },
                            onPanic = {
                                arrangerPlaying = false
                                runCatching { nativeAllNotesOff() }
                            },
                            onClose = { showArrangerSheet = false }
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
                                    layersState.forEach { state ->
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
                                    if (!libraryImporting) {
                                        libraryImporting = true
                                        libraryImportStatus = "Escolha uma pasta para procurar timbres..."
                                        pickFolderLauncher.launch(null)
                                    }
                                },
                                onPickFile = {
                                    if (!libraryImporting) pickSf2Launcher.launch(arrayOf("*/*"))
                                },
                                isImporting = libraryImporting,
                                importProgressText = libraryImportStatus,
                                onToggleFavorite = { entry ->
                                    scope.launch {
                                        runCatching { sfLibrary.toggleFavorite(entry.id) }
                                        refreshLibrary()
                                    }
                                },
                                expandedPresetNames = libraryPresetNames,
                                expandedEntryId = libraryPresetEntryId,
                                onSelect = { entry ->
                                    selectedLibraryId = entry.id
                                    if (entry.filePath.endsWith(".wav", ignoreCase = true)) {
                                        libraryImportStatus = "WAV indexado na Biblioteca. O motor atual carrega SF2; reprodução de WAV ainda não está implementada."
                                    } else {
                                        val targetLayer = selectedLayerState.intValue
                                        loadSf2IntoLayer(targetLayer, entry.filePath, 0)
                                        val count = layersState.getOrNull(targetLayer)?.presetCount ?: 0
                                        libraryPresetEntryId = if (count > 1) entry.id else null
                                        libraryPresetNames = if (count > 1) {
                                            (0 until count).map { index ->
                                                runCatching { nativeGetPresetName(targetLayer, index) }.getOrDefault("").ifBlank { "Preset $index" }
                                            }
                                        } else emptyList()
                                    }
                                },
                                onSelectPreset = { index ->
                                    val targetLayer = selectedLayerState.intValue
                                    applyPresetToLayer(targetLayer, index)
                                },
                                onLoadPresetAndReturn = { index ->
                                    val targetLayer = selectedLayerState.intValue
                                    if (applyPresetToLayer(targetLayer, index)) {
                                        val entry = libraryItems.firstOrNull { it.id == libraryPresetEntryId }
                                        if (entry != null) scope.launch(Dispatchers.IO) { runCatching { sfLibrary.markUsed(entry.id) } }
                                        showLibrarySheet = false
                                        refreshLibrary()
                                    }
                                },
                                onLoadAndReturn = { entry ->
                                    selectedLibraryId = entry.id
                                    if (entry.filePath.endsWith(".wav", ignoreCase = true)) {
                                        libraryImportStatus = "WAV está importado e indexado; a reprodução WAV ainda não está disponível no motor."
                                    } else {
                                        val targetLayer = selectedLayerState.intValue
                                        val chosenIndex = if (libraryPresetEntryId == entry.id) {
                                            layersState.getOrNull(targetLayer)?.presetIndex ?: 0
                                        } else 0
                                        showLibrarySheet = false
                                        scope.launch(Dispatchers.IO) {
                                            runCatching { sfLibrary.markUsed(entry.id) }
                                            withContext(Dispatchers.Main) {
                                                loadSf2IntoLayer(targetLayer, entry.filePath, chosenIndex)
                                            }
                                            refreshLibrary()
                                        }
                                    }
                                },
                                onClose = { showLibrarySheet = false }
                            )
                        }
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
                                onOpenLibrarySheet = {
                                    libraryLayer = null
                                    refreshLibrary()
                                    showLibrarySheet = true
                                },
                                onPreviewPreset = { presetIdx ->
                                    applyPresetToLayer(idx, presetIdx)
                                },
                                onApplyPreset = { presetIdx ->
                                    applyPresetToLayer(idx, presetIdx)
                                },
                                onVolumeChange = { value ->
                                    updateLayer(idx) { it.copy(volume = value) }
                                    prefs.edit().putFloat("l${idx}_vol", value).apply()
                                    runCatching { nativeSetLayerVolume(idx, value * masterVolumeCache) }
                                },
                                onPanChange = { value ->
                                    updateLayer(idx) { it.copy(pan = value) }
                                    prefs.edit().putFloat("l${idx}_pan", value).apply()
                                    runCatching { nativeSetLayerPan(idx, value) }
                                },
                                onMute = {
                                    val enabled = !(layersState.getOrNull(idx)?.enabled ?: true)
                                    updateLayer(idx) { it.copy(enabled = enabled) }
                                    runCatching { nativeSetLayerEnabled(idx, enabled) }
                                },
                                onSolo = {
                                    layersState.forEach { state ->
                                        val enabled = state.index == idx
                                        updateLayer(state.index) { it.copy(enabled = enabled) }
                                        runCatching { nativeSetLayerEnabled(state.index, enabled) }
                                    }
                                },
                                onFx = {
                                    updateLayer(idx) { it.copy(reverb = if (it.reverb > 0f || it.chorus > 0f) 0f else 0.35f, chorus = if (it.reverb > 0f || it.chorus > 0f) 0f else 0.2f) }
                                    val state = layersState[idx]
                                    runCatching { nativeSetLayerMix(idx, state.volume * masterVolumeCache, state.reverb, state.chorus, 0.15f) }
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
                        onOpenLayerLibrary = { idx ->
                            selectedLayerState.intValue = idx
                            libraryLayer = null
                            libraryPresetEntryId = null
                            refreshLibrary()
                            showLibrarySheet = true
                        },
                        onOpenArranger = { showArrangerSheet = true },
                        chordLabel = liveChordLabelState.value,
                        onOpenAudioMidi = { showAudioMidiSheet = true },
                        onSelectLayer = { selectedLayerState.intValue = it },
                        onToggleLayer = { idx, enabled ->
                            nativeSetLayerEnabled(idx, enabled)
                            prefs.edit().putBoolean("l${idx}_enabled", enabled).apply()
                            updateLayer(idx) { it.copy(enabled = enabled) }
                        },
                        onVolumeChange = { idx, vol ->
                            nativeSetLayerVolume(idx, vol * masterVolumeCache)
                            prefs.edit().putFloat("l${idx}_vol", vol).apply()
                            updateLayer(idx) { it.copy(volume = vol) }
                        },
                        onUpdateKnob = { idx, kind, value ->
                            updateLayer(idx) { layer ->
                                val next = when (kind) {
                                    "pan" -> {
                                        prefs.edit().putFloat("l${idx}_pan", value).apply()
                                        layer.copy(pan = value)
                                    }
                                    "cutoff" -> {
                                        prefs.edit().putFloat("l${idx}_cutoff", value).apply()
                                        layer.copy(cutoff = value)
                                    }
                                    "res" -> {
                                        prefs.edit().putFloat("l${idx}_res", value).apply()
                                        layer.copy(resonance = value)
                                    }
                                    "reverb" -> {
                                        prefs.edit().putFloat("l${idx}_reverb", value).apply()
                                        layer.copy(reverb = value)
                                    }
                                    else -> {
                                        prefs.edit().putFloat("l${idx}_chorus", value).apply()
                                        layer.copy(chorus = value)
                                    }
                                }
                                if (kind == "pan") runCatching { nativeSetLayerPan(idx, next.pan) }
                                runCatching {
                                    nativeSetLayerMix(
                                        idx,
                                        next.volume * masterVolumeCache,
                                        next.reverb,
                                        next.chorus,
                                        0.15f
                                    )
                                }
                                next
                            }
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
                        onLearnLayerCc = { idx ->
                            midiLearnLayerIndex = if (midiLearnLayerIndex == idx) null else idx
                        },
                        onPanic = { nativeAllNotesOff() },
                        onTestNote = { note, down ->
                            val cfg = audioMidiConfigState.value
                            val transposed = (note + cfg.transposeSemitones).coerceIn(0, 127)
                            if (down) {
                                nativeNoteOn(transposed, applyVelocityCurve(100, cfg.velocityCurve))
                                updateLiveChord(transposed, true, source = 1)
                            } else {
                                nativeNoteOff(transposed)
                                updateLiveChord(transposed, false, source = 1)
                            }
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

    private fun showLayerSoundError(layer: Int, path: String, detail: String) {
        val message = "L${layer + 1}: falha ao carregar timbre — $detail"
        Log.e("TECLAS-TM-SF2", "slot=L${layer + 1} arquivo=$path sucesso=false erro=$detail")
        libraryImportStatusState.value = message
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        updateLayer(layer) { it.copy(presetName = "ERRO SF2", presetCount = 0) }
    }

    private fun loadSf2IntoLayer(layer: Int, path: String, presetIndex: Int, persist: Boolean = true) {
        if (layer !in layersState.indices || path.isBlank()) return
        val file = File(path)
        if (!file.exists() || !file.isFile || file.length() <= 0L) {
            showLayerSoundError(layer, path, "arquivo ausente ou vazio")
            return
        }
        val result = runCatching { nativeLoadSoundFont(layer, path, presetIndex) }
        if (result.isFailure || !result.getOrDefault(false)) {
            showLayerSoundError(layer, path, result.exceptionOrNull()?.localizedMessage ?: "SF2 inválido")
            return
        }
        val count = runCatching { nativeGetPresetCount(layer) }.getOrDefault(0).coerceAtLeast(0)
        if (count <= 0) {
            showLayerSoundError(layer, path, "nenhum preset válido encontrado")
            return
        }
        val safeIdx = presetIndex.coerceIn(0, count - 1)
        if (!runCatching { nativeSetLayerPreset(layer, safeIdx) }.getOrDefault(false)) {
            showLayerSoundError(layer, path, "falha ao selecionar bank/program")
            return
        }
        val name = runCatching { nativeGetPresetName(layer, safeIdx) }.getOrDefault("").ifBlank { "Preset $safeIdx" }
        if (persist) {
            prefs.edit().putString("l${layer}_path", path).putInt("l${layer}_preset", safeIdx).apply()
        }
        updateLayer(layer) {
            it.copy(sf2Path = path, presetIndex = safeIdx, presetCount = count, presetName = name)
        }
        Log.i("TECLAS-TM-SF2", "slot=L${layer + 1} arquivo=$path presetIndex=$safeIdx nome=$name presets=$count sucesso=true")
    }

    private fun applyPresetToLayer(layer: Int, presetIndex: Int): Boolean {
        val current = layersState.getOrNull(layer) ?: return false
        val path = current.sf2Path
        if (current.presetCount <= 0 || path.isNullOrBlank()) {
            showLayerSoundError(layer, path.orEmpty(), "nenhum SF2 ativo neste slot")
            return false
        }
        val safeIdx = presetIndex.coerceIn(0, current.presetCount - 1)
        if (!runCatching { nativeSetLayerPreset(layer, safeIdx) }.getOrDefault(false)) {
            showLayerSoundError(layer, path, "falha ao aplicar bank/program do preset $safeIdx")
            return false
        }
        val name = nativeGetPresetName(layer, safeIdx).ifBlank { "Preset $safeIdx" }
        prefs.edit().putInt("l${layer}_preset", safeIdx).apply()
        updateLayer(layer) { it.copy(presetIndex = safeIdx, presetName = name) }
        Log.i("TECLAS-TM-SF2", "slot=L${layer + 1} arquivo=$path presetIndex=$safeIdx nome=$name sucesso=true")
        return true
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
        activeDownloadReceiver?.let { rec ->
            runCatching { unregisterReceiver(rec) }
            activeDownloadReceiver = null
        }
        nativeAllNotesOff()
        midiManager?.unregisterDeviceCallback(deviceCallback)
        closeMidiResources()
        runCatching { v2Release() }
        super.onDestroy()
    }

    external fun nativeInitEngine(): Boolean
    external fun nativeSetOutputDevice(deviceId: Int)
    external fun nativeLoadSoundFont(layer: Int, path: String, presetIndex: Int): Boolean
    external fun nativeSetLayerPreset(layer: Int, presetIndex: Int): Boolean
    external fun nativeSetLayerVolume(layer: Int, volume: Float)
    external fun nativeSetLayerPan(layer: Int, pan: Float)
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
    external fun nativeSetSustain(down: Boolean)
    external fun nativeNoteOn(note: Int, velocity: Int)
    external fun nativeNoteOff(note: Int)
    external fun nativeAllNotesOff()
    external fun nativeGetXRuns(): Int
    external fun nativeGetPresetCount(layer: Int): Int
    external fun nativeGetPresetName(layer: Int, index: Int): String
    external fun v2Init(sampleRate: Double, polyphony: Int): Boolean
    external fun v2LoadSf2(sf2Path: String): Boolean
    external fun v2Release()
    external fun nativeConfigureArranger(playing: Boolean, bpm: Int, style: Int, section: Int, density: Int, loopBars: Int, bassLock: Boolean)
    external fun nativeSetArrangerChord(rootMidi: Int, bassMidi: Int, quality: Int)
    external fun nativeGetArrangerPosition(): Int
    external fun nativeGetArrangerStep(): Int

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
        onApplyPreset: (Int) -> Unit,
        onVolumeChange: (Float) -> Unit,
        onPanChange: (Float) -> Unit,
        onMute: () -> Unit,
        onSolo: () -> Unit,
        onFx: () -> Unit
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
                    Text("PALCO OLED • CANAL L${layerIndex + 1}", color = palette.textPrimary, fontWeight = FontWeight.ExtraBold)
                    Text(
                        text = "Arquivo: ${layer.sf2Path?.substringAfterLast('/') ?: "Nenhum SF2 carregado"}",
                        color = palette.textMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RotaryKnob("VOLUME", layer.volume, palette.accent, palette, onVolumeChange)
                        Box(
                            modifier = Modifier
                                .size(112.dp)
                                .clip(CircleShape)
                                .background(palette.bg)
                                .border(2.dp, palette.accent, CircleShape)
                                .clickable { onOpenLibrarySheet() },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("TIMBRE", color = palette.accent, fontWeight = FontWeight.ExtraBold)
                                Text("BIBLIOTECA", color = palette.textPrimary, fontSize = 9.sp)
                                Text("${presetCount} PRESETS", color = palette.textMuted, fontSize = 8.sp)
                            }
                        }
                        RotaryKnob("PAN", layer.pan, palette.accentSecondary, palette, onPanChange)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MiniBtn("TIMBRE / BIBLIOTECA", palette, true, onOpenLibrarySheet)
                        MiniBtn(if (layer.enabled) "MUTE" else "UNMUTE", palette, !layer.enabled, onMute)
                        MiniBtn("SOLO", palette, false, onSolo)
                        MiniBtn("FX", palette, layer.reverb > 0f || layer.chorus > 0f, onFx)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onPickNewSf2) { Text("IMPORTAR SF2") }
                        OutlinedButton(
                            enabled = presetCount > 0,
                            onClick = { onPreviewPreset(selectedIdx) }
                        ) { Text("PRÉVIA") }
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
    layerCcs: List<Int> = listOf(7, 8, 9, 10),
    masterVolume: Float,
    onMasterVolumeChange: (Float) -> Unit,
    keyboardPreset: KeyboardPreset,
    onSelectKeyboardPreset: (KeyboardPreset) -> Unit,
    splitMode: Boolean,
    onToggleSplitMode: () -> Unit,
    showKnobsRack: Boolean,
    onToggleKnobsRack: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenArranger: () -> Unit = {},
    chordLabel: String = "—",
    onOpenAudioMidi: () -> Unit,
    onSelectLayer: (Int) -> Unit,
    onToggleLayer: (Int, Boolean) -> Unit,
    onVolumeChange: (Int, Float) -> Unit,
    onUpdateKnob: (Int, String, Float) -> Unit,
    onPickSf2: (Int) -> Unit,
    onOpenLayerLibrary: (Int) -> Unit,
    onStepPreset: (Int, Int) -> Unit,
    onLearnLayerCc: (Int) -> Unit = {},
    onPanic: () -> Unit,
    onTestNote: (Int, Boolean) -> Unit
) {
    val activeLayer = layers.getOrNull(selectedLayer) ?: layers.firstOrNull()
    var showHomeMenu by remember { mutableStateOf(false) }
    var showSecondKeyboard by remember { mutableStateOf(false) }

    if (showHomeMenu) {
        Dialog(onDismissRequest = { showHomeMenu = false }) {
            Surface(
                color = palette.surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.75f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("HOME • CENTRAL DE CONTROLE", color = palette.accent, fontWeight = FontWeight.ExtraBold)
                        TextButton(onClick = { showHomeMenu = false }) { Text("FECHAR") }
                    }
                    Text("ÁUDIO", color = palette.accentSecondary, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniBtn("BIBLIOTECA", palette, true, onOpenLibrary)
                        MiniBtn("ARRANJADOR", palette, true, onOpenArranger)
                        MiniBtn("AUDIO / MIDI", palette, true, onOpenAudioMidi)
                    }
                    Text("TELA E TECLADO", color = palette.accentSecondary, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemeExpandButton(current = palette.id, palette = palette, visorStyle = visorStyle, onSelectVisor = onSelectVisor, onSelect = onSelectTheme)
                        KeyboardPresetButton(current = keyboardPreset, palette = palette, onSelect = onSelectKeyboardPreset)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniBtn(if (splitMode) "SPLIT ON" else "SPLIT", palette, true, onToggleSplitMode)
                        MiniBtn(if (showKnobsRack) "KNOBS ON" else "FADERS", palette, true, onToggleKnobsRack)
                        MiniBtn("2º TECLADO", palette, true) { showHomeMenu = false; showSecondKeyboard = true }
                    }
                    Text("SISTEMA", color = palette.accentSecondary, fontWeight = FontWeight.Bold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniBtn("PANIC", palette, true, onPanic)
                        Text(audioStatus, color = palette.textMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    Text(midiStatus, color = palette.textMuted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    if (showSecondKeyboard) {
        Dialog(onDismissRequest = { showSecondKeyboard = false }) {
            Surface(color = palette.surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, palette.accent)) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("2º TECLADO", color = palette.accent, fontWeight = FontWeight.ExtraBold)
                        TextButton(onClick = { showSecondKeyboard = false }) { Text("FECHAR") }
                    }
                    TeclasPianoSection(
                        palette = palette,
                        onNoteOn = { note, _ -> onTestNote(note, true) },
                        onNoteOff = { note -> onTestNote(note, false) },
                        modifier = Modifier.fillMaxWidth().height(150.dp),
                        startMidiNote = keyboardPreset.startNote,
                        whiteKeyCount = minOf(22, keyboardPreset.whiteKeys),
                        splitEnabled = false
                    )
                }
            }
        }
    }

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
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (showKnobsRack) 0.54f else 0.60f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            layers.take(8).forEachIndexed { idx, layer ->
                MixerChannelColumn(
                    layer = layer,
                    ccNumber = layerCcs.getOrElse(idx) { 7 + idx },
                    isSelected = idx == selectedLayer,
                    palette = palette,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    onSelect = { onSelectLayer(idx) },
                    onToggle = { onToggleLayer(idx, !layer.enabled) },
                    onVolume = { vol -> onVolumeChange(idx, vol) },
                    onPickSf2 = { onPickSf2(idx) },
                    onOpenLibrary = { onOpenLayerLibrary(idx) },
                    visorStyle = visorStyle,
                    onStepPreset = { delta -> onStepPreset(idx, delta) },
                    onLearnCc = { onLearnLayerCc(idx) }
                )
            }
            MasterFaderColumn(
                value = masterVolume,
                palette = palette,
                modifier = Modifier.width(68.dp).fillMaxHeight(),
                onValueChange = onMasterVolumeChange,
                onHome = { showHomeMenu = true },
                onSecondKeyboard = { showSecondKeyboard = true }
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
                .weight(if (showKnobsRack) 0.36f else 0.44f),
            startMidiNote = keyboardPreset.startNote,
            whiteKeyCount = keyboardPreset.whiteKeys,
            splitEnabled = splitMode
        )

    }
}

@Composable
private fun ArrangerSheet(
    palette: StagePalette,
    playing: Boolean,
    bpm: Int,
    style: Int,
    section: Int,
    density: Int,
    loopBars: Int,
    bassLock: Boolean,
    bar: Int,
    step: Int,
    chordLabel: String,
    onPlay: () -> Unit,
    onBpm: (Int) -> Unit,
    onStyle: (Int) -> Unit,
    onSection: (Int) -> Unit,
    onDensity: (Int) -> Unit,
    onLoopBars: (Int) -> Unit,
    onBassLock: (Boolean) -> Unit,
    onTap: () -> Unit,
    onPanic: () -> Unit,
    onClose: () -> Unit
) {
    val styles = listOf("Worship 4/4", "Worship 6/8", "Pop Worship", "Groove / Black Gospel", "Pentecostal Moderno")
    val sections = listOf("INTRO", "VERSE", "CHORUS", "BRIDGE", "FILL", "FILL IN", "BREAK", "ENDING")
    Dialog(onDismissRequest = onClose) {
        Surface(
            color = palette.surface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.75f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("ARRANJADOR INTELIGENTE", color = palette.accent, fontWeight = FontWeight.ExtraBold)
                    TextButton(onClick = onClose) { Text("FECHAR") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("BAR ${bar + 1} • MAIN_${if (section in 3..7) "B" else "A"} • ${sections[section]}", color = palette.textPrimary, fontWeight = FontWeight.Bold)
                        Text("ACORDE: $chordLabel", color = palette.accentSecondary, fontWeight = FontWeight.ExtraBold)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(11.dp).clip(CircleShape).background(if (playing && step % 2 == 0) Color(0xFF34D399) else palette.surfaceAlt))
                        Text("BEAT ${(step / 2) + 1}", color = palette.accentSecondary, fontWeight = FontWeight.Bold)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = onPlay) { Text(if (playing) "STOP" else "PLAY") }
                    OutlinedButton(onClick = { onBpm(bpm - 1) }) { Text("−") }
                    Text("$bpm BPM", color = palette.textPrimary, fontWeight = FontWeight.ExtraBold)
                    OutlinedButton(onClick = { onBpm(bpm + 1) }) { Text("+") }
                    OutlinedButton(onClick = onTap) { Text("TAP") }
                }
                Text("ESTILO", color = palette.accentSecondary, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    styles.forEachIndexed { index, name ->
                        MiniBtn(name, palette, style == index) { onStyle(index) }
                    }
                }
                Text("SEÇÃO", color = palette.accentSecondary, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    sections.forEachIndexed { index, name ->
                        MiniBtn(name, palette, section == index) { onSection(index) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("COMPASSOS: $loopBars", color = palette.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniBtn("− COMP", palette, true) { onLoopBars(loopBars - 1) }
                        MiniBtn("+ COMP", palette, true) { onLoopBars(loopBars + 1) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("DENSIDADE: $density%", color = palette.textPrimary)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MiniBtn("−", palette, true) { onDensity(density - 5) }
                        MiniBtn("+", palette, true) { onDensity(density + 5) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text(if (bassLock) "BASS LOCK: ON" else "BASS LOCK: OFF", color = palette.textPrimary)
                    MiniBtn("ALTERAR", palette, bassLock) { onBassLock(!bassLock) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onPanic, modifier = Modifier.weight(1f)) { Text("PANIC") }
                    Button(onClick = onClose, modifier = Modifier.weight(1f)) { Text("FECHAR") }
                }
            }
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
    onValueChange: (Float) -> Unit,
    onHome: () -> Unit,
    onSecondKeyboard: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surfaceAlt)
            .border(1.dp, palette.accentSecondary.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("MASTER", color = palette.accentSecondary, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelSmall)
        RotaryKnob("VOL", value, palette.accentSecondary, palette, onValueChange)
        Text("${(value * 100).toInt()}%", color = palette.textPrimary, style = MaterialTheme.typography.labelSmall)
        MiniBtn("HOME", palette, true, onHome)
        MiniBtn("2º", palette, true, onSecondKeyboard)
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
    onOpenLibrary: () -> Unit,
    visorStyle: VisorStyle = VisorStyle.OLED_PRO,
    onStepPreset: (Int) -> Unit,
    onLearnCc: () -> Unit = {}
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
        ChannelOledVisor(
            layer = layer,
            ccNumber = ccNumber,
            visorStyle = visorStyle,
            palette = palette,
            isSelected = isSelected,
            onVolumeChange = onVolume,
            onLearnCc = onLearnCc,
            onOpenLibrary = onOpenLibrary,
            modifier = Modifier.fillMaxWidth().height(54.dp)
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
private fun ChannelOledVisor(
    layer: LayerUiState,
    ccNumber: Int,
    visorStyle: VisorStyle,
    palette: StagePalette,
    isSelected: Boolean,
    onVolumeChange: (Float) -> Unit,
    onLearnCc: () -> Unit,
    onOpenLibrary: () -> Unit,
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
                modifier = Modifier.weight(1f).clickable { onOpenLibrary() }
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
                    text = current.label,
                    color = palette.textPrimary,
                    style = MaterialTheme.typography.labelLarge,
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
    val latestValue = rememberUpdatedState(value.coerceIn(0f, 1f))
    val latestChange = rememberUpdatedState(onValueChange)
    val sweep = 270f
    val startAngle = 135f

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .sizeIn(minWidth = 64.dp, minHeight = 76.dp)
            .pointerInput(label) {
                detectTapGestures(
                    onDoubleTap = { latestChange.value(defaultValue.coerceIn(0f, 1f)) }
                )
            }
            .pointerInput(label) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    val next = (latestValue.value - (dragAmount / 140f)).coerceIn(0f, 1f)
                    latestChange.value(next)
                }
            }
    ) {
        Canvas(modifier = Modifier.size(52.dp)) {
            val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            drawArc(Color(0xFF233044), startAngle, sweep, false, style = stroke)
            drawArc(Color(0xFF2CE6FF), startAngle, sweep * latestValue.value, false, style = stroke)
        }
        Spacer(Modifier.height(4.dp))
        Text(text = label)
    }
}
