package com.tiagomaia.teclastm

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TeclasPianoSection(
    palette: StagePalette,
    onNoteOn: (Int, Int) -> Unit,
    onNoteOff: (Int) -> Unit,
    modifier: Modifier = Modifier,
    startMidiNote: Int = 48,
    whiteKeyCount: Int = 22,
    splitEnabled: Boolean = false,
    splitMidiNote: Int = startMidiNote + 14,
    onPitchBendChange: (Float) -> Unit = {},
    onModWheelChange: (Float) -> Unit = {}
) {
    var pitchValue by remember { mutableFloatStateOf(0.5f) }
    var modValue by remember { mutableFloatStateOf(0.15f) }
    val activeNotes = remember { mutableStateListOf<Int>() }

    DisposableEffect(Unit) {
        onDispose {
            activeNotes.toList().forEach { note -> onNoteOff(note) }
            activeNotes.clear()
        }
    }

    val whiteNotes = remember(startMidiNote, whiteKeyCount) {
        val semitonesInOctave = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val result = IntArray(whiteKeyCount)
        var octaveBase = (startMidiNote / 12) * 12
        var idxInOctave = semitonesInOctave.indexOf(startMidiNote % 12).coerceAtLeast(0)
        for (i in 0 until whiteKeyCount) {
            result[i] = octaveBase + semitonesInOctave[idxInOctave]
            idxInOctave++
            if (idxInOctave >= semitonesInOctave.size) {
                idxInOctave = 0
                octaveBase += 12
            }
        }
        result
    }
    val noteNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    fun rebuildActiveNotes(pointerNotes: Map<PointerId, Int>) {
        activeNotes.clear()
        pointerNotes.values.distinct().forEach { activeNotes.add(it) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF0D111D))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.surface.copy(alpha = 0.85f))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PianoControlStrip(
                label = "PITCH",
                value = pitchValue,
                accent = palette.accent,
                onChange = { ratio ->
                    pitchValue = ratio
                    onPitchBendChange((ratio * 2f) - 1f)
                },
                modifier = Modifier.weight(1f)
            )
            val lastNote = activeNotes.lastOrNull()
            Text(
                text = lastNote?.let { "${noteNames[it % 12]}${(it / 12) - 1}" } ?: "--",
                color = if (lastNote != null) palette.accent else palette.textMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
            )
            PianoControlStrip(
                label = "MOD",
                value = modValue,
                accent = palette.border,
                onChange = { ratio ->
                    modValue = ratio
                    onModWheelChange(ratio)
                },
                modifier = Modifier.weight(1f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF070A12))
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(startMidiNote, whiteKeyCount) {
                        awaitPointerEventScope {
                            val pointerNotes = mutableMapOf<PointerId, Int>()
                            while (true) {
                                val event = awaitPointerEvent()
                                val wKey = size.width / whiteKeyCount.toFloat()
                                val blackHeight = size.height * 0.56f
                                val blackWidth = wKey * 0.62f

                                fun hitTest(pos: Offset): Int {
                                    if (pos.y <= blackHeight) {
                                        for (i in 0 until whiteKeyCount - 1) {
                                            val n = whiteNotes[i]
                                            val mod = n % 12
                                            if (mod != 4 && mod != 11) {
                                                val center = (i + 1) * wKey
                                                val left = center - blackWidth / 2f
                                                if (pos.x in left..(left + blackWidth)) {
                                                    return n + 1
                                                }
                                            }
                                        }
                                    }
                                    val wIdx = (pos.x / wKey).toInt().coerceIn(0, whiteKeyCount - 1)
                                    return whiteNotes[wIdx]
                                }

                                var changed = false
                                for (change in event.changes) {
                                    val id = change.id
                                    val isReleased = !change.pressed ||
                                        event.type == PointerEventType.Release ||
                                        event.type == PointerEventType.Exit

                                    if (isReleased) {
                                        val prevNote = pointerNotes.remove(id)
                                        if (prevNote != null) {
                                            changed = true
                                            if (prevNote !in pointerNotes.values) {
                                                onNoteOff(prevNote)
                                            }
                                        }
                                        change.consume()
                                    } else {
                                        val hitNote = hitTest(change.position)
                                        val prevNote = pointerNotes[id]
                                        if (prevNote != hitNote) {
                                            changed = true
                                            if (prevNote != null) {
                                                pointerNotes.remove(id)
                                                if (prevNote !in pointerNotes.values) {
                                                    onNoteOff(prevNote)
                                                }
                                            }
                                            pointerNotes[id] = hitNote
                                            onNoteOn(hitNote, 100)
                                        }
                                        change.consume()
                                    }
                                }

                                if (changed) {
                                    rebuildActiveNotes(pointerNotes)
                                }
                            }
                        }
                    }
            ) {
                val whiteW = size.width / whiteKeyCount.toFloat()
                val whiteH = size.height
                val labelBandH = 26.dp.toPx()

                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(palette.accent, palette.border, palette.accent)
                    ),
                    topLeft = Offset.Zero,
                    size = Size(size.width, 4.dp.toPx())
                )

                for (i in 0 until whiteKeyCount) {
                    val note = whiteNotes[i]
                    val isActive = note in activeNotes
                    val x = i * whiteW
                    drawRect(
                        color = if (isActive) palette.accent.copy(alpha = 0.85f) else Color(0xFFF1F5F9),
                        topLeft = Offset(x + 0.5f, 4.dp.toPx()),
                        size = Size((whiteW - 1f).coerceAtLeast(1f), whiteH - 4.dp.toPx())
                    )
                    drawRect(
                        color = if (isActive) palette.border.copy(alpha = 0.4f) else Color(0xFFE2E8F0),
                        topLeft = Offset(x + 0.5f, (whiteH - labelBandH).coerceAtLeast(4.dp.toPx())),
                        size = Size((whiteW - 1f).coerceAtLeast(1f), labelBandH)
                    )
                }

                val blackW = whiteW * 0.62f
                val blackH = (whiteH * 0.56f).coerceAtLeast(0f)
                for (i in 0 until whiteKeyCount - 1) {
                    val note = whiteNotes[i]
                    val mod = note % 12
                    if (mod != 4 && mod != 11) {
                        val bNote = note + 1
                        val isActive = bNote in activeNotes
                        val center = (i + 1) * whiteW
                        val left = center - blackW / 2f
                        drawRoundRect(
                            color = if (isActive) palette.accent else Color(0xFF0F172A),
                            topLeft = Offset(left, 4.dp.toPx()),
                            size = Size(blackW, blackH),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                        )
                    }
                }

                if (splitEnabled) {
                    val splitIdx = whiteNotes.indexOfFirst { it >= splitMidiNote }.takeIf { it > 0 }
                    if (splitIdx != null) {
                        val splitX = splitIdx * whiteW
                        drawLine(
                            color = palette.accentSecondary,
                            start = Offset(splitX, 0f),
                            end = Offset(splitX, whiteH),
                            strokeWidth = 3.dp.toPx()
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(26.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                whiteNotes.forEach { note ->
                    val name = "${noteNames[note % 12]}${(note / 12) - 1}"
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = name,
                            color = Color(0xFF334155),
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PianoControlStrip(
    label: String,
    value: Float,
    accent: Color,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            color = Color(0xFF94A3B8),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(10.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xFF1A2234))
                .pointerInput(label) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onChange(ratio)
                    }
                }
                .pointerInput(label) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val ratio = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onChange(ratio)
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(value.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.55f), accent)))
            )
        }
    }
}
