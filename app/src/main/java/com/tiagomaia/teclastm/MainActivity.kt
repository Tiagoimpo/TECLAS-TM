package com.tiagomaia.teclastm

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {

    private external fun nativeInitEngine(): Boolean
    private external fun nativeLoadSoundFont(layer: Int, path: String, presetIndex: Int): Boolean
    private external fun nativeSetLayerPreset(layer: Int, presetIndex: Int)
    private external fun nativeSetLayerVolume(layer: Int, volume: Float)
    private external fun nativeSetLayerEnabled(layer: Int, enabled: Boolean)
    private external fun nativeSetSustain(down: Boolean)
    private external fun nativeNoteOn(note: Int, velocity: Int)
    private external fun nativeNoteOff(note: Int)
    private external fun nativeAllNotesOff()

    companion object {
        init {
            System.loadLibrary("teclastm")
        }
    }

    private var midiManager: MidiManager? = null
    private val openDevices = mutableListOf<MidiDevice>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeLayerState = mutableIntStateOf(0)
    private var midiStatusState = mutableStateOf("MIDI: aguardando USB/OTG")
    private val layerVolumes = mutableStateListOf(0.85f, 0.65f, 0.50f, 0.0f)
    private val layerEnabled = mutableStateListOf(true, true, false, false)

    private val midiCallback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(device: MidiDeviceInfo) {
            openMidiDevice(device)
        }

        override fun onDeviceRemoved(device: MidiDeviceInfo) {
            mainHandler.post { midiStatusState.value = "MIDI desconectado" }
        }
    }

    private val midiReceiver = object : MidiReceiver() {
        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
            var i = offset
            val end = offset + count
            while (i < end) {
                val status = msg[i].toInt() and 0xFF
                if (status == 0xF8 || status == 0xFE) {
                    i += 1
                    continue
                }
                val cmd = status and 0xF0
                val channel = status and 0x0F

                when (cmd) {
                    0x90 -> {
                        if (i + 2 >= end) break
                        val note = msg[i + 1].toInt() and 0x7F
                        val vel = msg[i + 2].toInt() and 0x7F
                        if (vel == 0) nativeNoteOff(note) else nativeNoteOn(note, vel)
                        i += 3
                    }
                    0x80 -> {
                        if (i + 2 >= end) break
                        val note = msg[i + 1].toInt() and 0x7F
                        nativeNoteOff(note)
                        i += 3
                    }
                    0xB0 -> {
                        if (i + 2 >= end) break
                        val cc = msg[i + 1].toInt() and 0x7F
                        val val7 = msg[i + 2].toInt() and 0x7F
                        handleControlChange(channel, cc, val7)
                        i += 3
                    }
                    0xC0 -> {
                        if (i + 1 >= end) break
                        val program = msg[i + 1].toInt() and 0x7F
                        val targetLayer = channel.coerceIn(0, 3)
                        nativeSetLayerPreset(targetLayer, program)
                        i += 2
                    }
                    else -> i += 1
                }
            }
        }
    }

    private fun handleControlChange(channel: Int, cc: Int, value7: Int) {
        val norm = value7 / 127f
        when (cc) {
            64 -> nativeSetSustain(value7 >= 64)
            7, 11 -> {
                val targetLayer = if (channel in 0..3) channel else activeLayerState.intValue
                layerVolumes[targetLayer] = norm
                nativeSetLayerVolume(targetLayer, norm)
            }
            in 20..23 -> {
                val layer = cc - 20
                layerVolumes[layer] = norm
                nativeSetLayerVolume(layer, norm)
            }
            120, 123 -> nativeAllNotesOff()
        }
    }

    private fun openMidiDevice(info: MidiDeviceInfo) {
        val mgr = midiManager ?: return
        if (info.outputPortCount <= 0) return
        mgr.openDevice(info, { device ->
            if (device == null) return@openDevice
            openDevices.add(device)
            val port = device.openOutputPort(0)
            port?.connect(midiReceiver)
            val name = info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "Teclado MIDI"
            mainHandler.post { midiStatusState.value = "MIDI conectado: $name" }
        }, mainHandler)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ok = nativeInitEngine()
        for (i in 0 until 4) {
            nativeSetLayerVolume(i, layerVolumes[i])
            nativeSetLayerEnabled(i, layerEnabled[i])
        }

        midiManager = getSystemService(Context.MIDI_SERVICE) as? MidiManager
        midiManager?.let { mgr ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mgr.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, mainHandler::post, midiCallback)
                mgr.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM).forEach { openMidiDevice(it) }
            } else {
                @Suppress("DEPRECATION")
                mgr.registerDeviceCallback(midiCallback, mainHandler)
                @Suppress("DEPRECATION")
                mgr.devices.forEach { openMidiDevice(it) }
            }
        }

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StageScreen(
                        engineReady = ok,
                        midiStatus = midiStatusState.value,
                        activeLayer = activeLayerState.intValue,
                        onSelectLayer = { activeLayerState.intValue = it },
                        volumes = layerVolumes,
                        enabled = layerEnabled,
                        onVolumeChange = { idx, v ->
                            layerVolumes[idx] = v
                            nativeSetLayerVolume(idx, v)
                        },
                        onToggleLayer = { idx, on ->
                            layerEnabled[idx] = on
                            nativeSetLayerEnabled(idx, on)
                        },
                        onNoteOn = { note -> nativeNoteOn(note, 100) },
                        onNoteOff = { note -> nativeNoteOff(note) },
                        onPanic = { nativeAllNotesOff() }
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        openDevices.forEach { runCatching { it.close() } }
        openDevices.clear()
        midiManager?.unregisterDeviceCallback(midiCallback)
        nativeAllNotesOff()
        super.onDestroy()
    }
}

@Composable
private fun StageScreen(
    engineReady: Boolean,
    midiStatus: String,
    activeLayer: Int,
    onSelectLayer: (Int) -> Unit,
    volumes: List<Float>,
    enabled: List<Boolean>,
    onVolumeChange: (Int, Float) -> Unit,
    onToggleLayer: (Int, Boolean) -> Unit,
    onNoteOn: (Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    onPanic: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TECLAS-TM • Audio: ${if (engineReady) "OK" else "ERRO"}",
                style = MaterialTheme.typography.titleMedium
            )
            Button(onClick = onPanic) { Text("PANIC") }
        }

        Text(text = midiStatus, style = MaterialTheme.typography.bodyMedium)

        for (i in 0 until 4) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = { onSelectLayer(i) }) {
                    Text(if (activeLayer == i) "L${i + 1}*" else "L${i + 1}")
                }
                Switch(
                    checked = enabled[i],
                    onCheckedChange = { onToggleLayer(i, it) }
                )
                Slider(
                    value = volumes[i],
                    onValueChange = { onVolumeChange(i, it) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(60 to "C4", 62 to "D4", 64 to "E4", 67 to "G4").forEach { (note, label) ->
                Button(
                    onClick = {
                        onNoteOn(note)
                        onNoteOff(note)
                    }
                ) {
                    Text(label)
                }
            }
        }
    }
}
