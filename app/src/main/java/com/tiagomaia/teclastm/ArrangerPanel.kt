package com.tiagomaia.teclastm

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

data class ArrangerUiState(
    val style: ArrangerStyle = ArrangerStyle.POP,
    val bpm: Int = 110,
    val meterNumerator: Int = 4,
    val customPatternEnabled: Boolean = false,
    val kickMask: Int = 0,
    val snareMask: Int = 0,
    val hatMask: Int = 0,
    val playing: Boolean = false,
    val drumPart: Int = 10,
    val bassPart: Int = 11,
    val drumLevel: Float = 1f,
    val bassLevel: Float = 0.85f,
    val chordLabel: String = "C"
)

@Composable
fun ArrangerPanel(
    palette: StagePalette,
    state: ArrangerUiState,
    moduleLayers: List<LayerUiState>,
    onStyleChange: (ArrangerStyle) -> Unit,
    onTempoChange: (Int) -> Unit,
    onMeterChange: (Int) -> Unit,
    onDrumPatternChange: (Boolean, Int, Int, Int) -> Unit,
    onStart: (Boolean) -> Unit,
    onStop: () -> Unit,
    onFill: () -> Unit,
    onVariation: () -> Unit,
    onEnding: () -> Unit,
    onDrumPartChange: (Int) -> Unit,
    onBassPartChange: (Int) -> Unit,
    onDrumLevelChange: (Float) -> Unit,
    onBassLevelChange: (Float) -> Unit,
    onPickDrumSound: () -> Unit,
    onPickBassSound: () -> Unit
) {
    val editorMasks = if (state.customPatternEnabled) Triple(state.kickMask, state.snareMask, state.hatMask) else defaultDrumMasks(state.style)
    val editorSteps = state.meterNumerator * 4
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("ARRANJADOR AUTOMÁTICO", color = palette.accent, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                Text(if (state.playing) "TOCANDO • ${state.chordLabel}" else "PARADO • ACORDE ${state.chordLabel}", color = palette.textMuted, fontSize = 10.sp)
            }
            Text("${state.meterNumerator}/4", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }

        ArrangerCard(palette, "COMPASSO") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ArrangerButton("3/4", palette, state.meterNumerator == 3, Modifier.weight(1f)) { onMeterChange(3) }
                ArrangerButton("4/4", palette, state.meterNumerator == 4, Modifier.weight(1f)) { onMeterChange(4) }
            }
        }

        ArrangerCard(palette, "ANDAMENTO") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                ArrangerButton("−5", palette) { onTempoChange(state.bpm - 5) }
                ArrangerButton("−1", palette) { onTempoChange(state.bpm - 1) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.bpm.toString(), color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                    Text("BPM", color = palette.textMuted, fontSize = 9.sp)
                }
                ArrangerButton("+1", palette) { onTempoChange(state.bpm + 1) }
                ArrangerButton("+5", palette) { onTempoChange(state.bpm + 5) }
            }
        }

        ArrangerCard(palette, "ESTILO DE RITMO") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ArrangerStyle.values().toList().take(4).forEach { style ->
                        ArrangerButton(style.title, palette, state.style == style, Modifier.weight(1f)) { onStyleChange(style) }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ArrangerStyle.entries.drop(4).forEach { style ->
                        ArrangerButton(style.title, palette, state.style == style, Modifier.weight(1f)) { onStyleChange(style) }
                    }
                }
            }
        }

        ArrangerCard(palette, "TRANSPORTE E SEÇÕES") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ArrangerButton("INTRO + PLAY", palette, false, Modifier.weight(1.4f), enabled = !state.playing) { onStart(true) }
                ArrangerButton("PLAY", palette, state.playing, Modifier.weight(1f), enabled = !state.playing) { onStart(false) }
                ArrangerButton("STOP", palette, false, Modifier.weight(0.8f), danger = true, enabled = state.playing) { onStop() }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ArrangerButton("FILL / VIRADA", palette, false, Modifier.weight(1.2f), enabled = state.playing) { onFill() }
                ArrangerButton("VARIAÇÃO A/B", palette, false, Modifier.weight(1f)) { onVariation() }
                ArrangerButton("ENDING", palette, false, Modifier.weight(0.8f), enabled = state.playing) { onEnding() }
            }
        }

        ArrangerCard(palette, "EDITOR DE BATERIA • 16 PASSOS") {
            Text(
                if (state.customPatternEnabled) "PADRÃO PERSONALIZADO ATIVO" else "PADRÃO DO ESTILO • toque nos passos para personalizar",
                color = if (state.customPatternEnabled) palette.accent else palette.textMuted,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold
            )
            DrumStepRow("BUMBO", editorMasks.first, editorSteps, palette) { step ->
                onDrumPatternChange(true, editorMasks.first xor (1 shl step), editorMasks.second, editorMasks.third)
            }
            DrumStepRow("CAIXA", editorMasks.second, editorSteps, palette) { step ->
                onDrumPatternChange(true, editorMasks.first, editorMasks.second xor (1 shl step), editorMasks.third)
            }
            DrumStepRow("CHIMBAL", editorMasks.third, editorSteps, palette) { step ->
                onDrumPatternChange(true, editorMasks.first, editorMasks.second, editorMasks.third xor (1 shl step))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ArrangerButton("RESTAURAR PADRÃO DO ESTILO", palette, false) {
                    onDrumPatternChange(false, 0, 0, 0)
                }
            }
        }

        ArrangerPartCard("BATERIA", state.drumPart, state.drumLevel, moduleLayers.firstOrNull { it.index == state.drumPart }, palette, onDrumPartChange, onDrumLevelChange, onPickDrumSound)
        ArrangerPartCard("BAIXO AUTOMÁTICO", state.bassPart, state.bassLevel, moduleLayers.firstOrNull { it.index == state.bassPart }, palette, onBassPartChange, onBassLevelChange, onPickBassSound)
        Text(
            "A bateria e o baixo usam SoundFonts carregados nas PARTs escolhidas. Toque acordes no teclado ou envie-os por MIDI para guiar a linha de baixo.",
            color = palette.textMuted,
            fontSize = 10.sp
        )
    }
}

@Composable
private fun DrumStepRow(
    label: String,
    mask: Int,
    stepCount: Int,
    palette: StagePalette,
    onToggle: (Int) -> Unit
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = palette.textMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(54.dp))
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            (0 until stepCount).forEach { step ->
                val active = (mask and (1 shl step)) != 0
                Column(
                    Modifier.width(23.dp).height(27.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (active) palette.accent.copy(alpha = 0.28f) else palette.surfaceAlt)
                        .border(1.dp, if (active) palette.accent else palette.border.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                        .clickable { onToggle(step) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text((step + 1).toString(), color = if (active) palette.accent else palette.textMuted, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ArrangerPartCard(
    title: String,
    part: Int,
    level: Float,
    layer: LayerUiState?,
    palette: StagePalette,
    onPartChange: (Int) -> Unit,
    onLevelChange: (Float) -> Unit,
    onPickSound: () -> Unit
) {
    ArrangerCard(palette, title) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("PART ${part - 3} • ${layer?.presetName ?: "Sem timbre"}", color = palette.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            ArrangerButton("CARREGAR SF2", palette, false) { onPickSound() }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            (4..11).forEach { index ->
                ArrangerButton("CH${index - 3}", palette, part == index, Modifier.weight(1f)) { onPartChange(index) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("VOLUME", color = palette.textMuted, fontSize = 10.sp)
            ArrangerButton("−", palette) { onLevelChange((level - 0.05f).coerceAtLeast(0f)) }
            Text("${(level * 100).toInt()}%", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            ArrangerButton("+", palette) { onLevelChange((level + 0.05f).coerceAtMost(1f)) }
        }
    }
}

@Composable
private fun ArrangerCard(palette: StagePalette, title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, palette.border.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
            .padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(title, color = palette.accent, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
        content()
    }
}

@Composable
private fun ArrangerButton(
    label: String,
    palette: StagePalette,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val fill = when {
        selected -> palette.accent.copy(alpha = 0.22f)
        danger -> palette.danger.copy(alpha = 0.12f)
        else -> palette.surfaceAlt
    }
    val textColor = when {
        !enabled -> palette.textMuted.copy(alpha = 0.4f)
        danger -> palette.danger
        selected -> palette.accent
        else -> palette.textPrimary
    }
    Row(
        modifier.clip(RoundedCornerShape(8.dp))
            .background(fill)
            .border(1.dp, if (selected) palette.accent else palette.border.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(label, color = textColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
