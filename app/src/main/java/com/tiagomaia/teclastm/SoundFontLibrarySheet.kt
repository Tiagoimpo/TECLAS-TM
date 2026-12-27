package com.tiagomaia.teclastm

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class LibraryVisorStyle(val label: String) {
    WORKSTATION("Workstation"),
    DIGITAL_DESK("Mesa Digital"),
    VINTAGE_RACK("Rack Vintage"),
    RETRO_LCD("Visor LCD"),
    STAGE_PADS("Stage Pads")
}

private enum class LibrarySortMode(val label: String) {
    DEFAULT("Padrão"),
    NAME("Nome"),
    SIZE_DESC("Maior MB")
}

@Composable
fun SoundFontLibrarySheet(
    items: List<SoundFontEntry>,
    selectedId: String?,
    onScanDownloads: () -> Unit,
    onPickFile: () -> Unit,
    isImporting: Boolean = false,
    importProgressText: String = "",
    onToggleFavorite: (SoundFontEntry) -> Unit,
    onSelect: (SoundFontEntry) -> Unit,
    onLoadAndReturn: (SoundFontEntry) -> Unit,
    expandedPresetNames: List<String> = emptyList(),
    expandedEntryId: String? = null,
    onSelectPreset: (Int) -> Unit = {},
    onLoadPresetAndReturn: (Int) -> Unit = {},
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var visor by remember { mutableStateOf(LibraryVisorStyle.WORKSTATION) }
    var searchQuery by remember { mutableStateOf("") }
    var onlyFavorites by remember { mutableStateOf(false) }
    var sortMode by remember { mutableStateOf(LibrarySortMode.DEFAULT) }
    var selectedPresetIndex by remember(expandedEntryId) { mutableIntStateOf(0) }

    val visibleItems = remember(items, searchQuery, onlyFavorites, sortMode) {
        val q = searchQuery.trim().lowercase()
        val filtered = items.filter { entry ->
            val matchesFav = !onlyFavorites || entry.favorite
            val matchesQuery = q.isEmpty() ||
                entry.title.lowercase().contains(q) ||
                entry.filePath.lowercase().contains(q)
            matchesFav && matchesQuery
        }
        when (sortMode) {
            LibrarySortMode.DEFAULT -> filtered
            LibrarySortMode.NAME -> filtered.sortedBy { it.title.lowercase() }
            LibrarySortMode.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
        }
    }

    val selectedEntry = visibleItems.firstOrNull { it.id == selectedId }
        ?: items.firstOrNull { it.id == selectedId }
        ?: visibleItems.firstOrNull()

    val bgColor = when (visor) {
        LibraryVisorStyle.WORKSTATION -> Color(0xFF070B14)
        LibraryVisorStyle.DIGITAL_DESK -> Color(0xFF0A0F1A)
        LibraryVisorStyle.VINTAGE_RACK -> Color(0xFF14110F)
        LibraryVisorStyle.RETRO_LCD -> Color(0xFF132215)
        LibraryVisorStyle.STAGE_PADS -> Color(0xFF06060C)
    }

    val accentColor = when (visor) {
        LibraryVisorStyle.WORKSTATION -> Color(0xFF00E5FF)
        LibraryVisorStyle.DIGITAL_DESK -> Color(0xFF38BDF8)
        LibraryVisorStyle.VINTAGE_RACK -> Color(0xFFF59E0B)
        LibraryVisorStyle.RETRO_LCD -> Color(0xFFA3E635)
        LibraryVisorStyle.STAGE_PADS -> Color(0xFFA855F7)
    }

    val textFont = if (visor == LibraryVisorStyle.RETRO_LCD) FontFamily.Monospace else FontFamily.Default

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .statusBarsPadding()
            .displayCutoutPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = 0.05f))
                .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                    Text(
                        text = "BIBLIOTECA DE TIMBRES • ${visibleItems.size}/${items.size}",
                        color = if (visor == LibraryVisorStyle.RETRO_LCD) accentColor else Color.White,
                        fontFamily = textFont,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .heightIn(min = 48.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("✕ FECHAR", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onPickFile,
                    enabled = !isImporting,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.8f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = accentColor),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Text("ARQUIVO", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
                Button(
                    onClick = onScanDownloads,
                    enabled = !isImporting,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = Color.Black),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                ) {
                    Text("PASTA", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }

        if (importProgressText.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentColor.copy(alpha = 0.12f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isImporting) {
                    androidx.compose.material3.CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = accentColor,
                        strokeWidth = 2.dp
                    )
                }
                Text(
                    text = importProgressText,
                    color = if (visor == LibraryVisorStyle.RETRO_LCD) accentColor else Color.White,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LibraryVisorStyle.entries.forEach { style ->
                val active = style == visor
                Surface(
                    onClick = { visor = style },
                    shape = RoundedCornerShape(8.dp),
                    color = if (active) accentColor else Color.White.copy(alpha = 0.07f),
                    border = BorderStroke(
                        1.dp,
                        if (active) accentColor else Color.White.copy(alpha = 0.2f)
                    )
                ) {
                    Text(
                        text = style.label.uppercase(),
                        color = if (active) Color.Black else Color.White.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = if (style == LibraryVisorStyle.RETRO_LCD) FontFamily.Monospace else FontFamily.Default,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                singleLine = true,
                placeholder = {
                    Text("Buscar timbre ou .sf2...", color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp)
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = accentColor,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                    cursorColor = accentColor
                ),
                modifier = Modifier.weight(1f)
            )
            Surface(
                onClick = { onlyFavorites = !onlyFavorites },
                shape = RoundedCornerShape(8.dp),
                color = if (onlyFavorites) Color(0xFFFACC15).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                border = BorderStroke(
                    1.dp,
                    if (onlyFavorites) Color(0xFFFACC15) else Color.White.copy(alpha = 0.2f)
                )
            ) {
                Text(
                    text = if (onlyFavorites) "★ FAVS" else "☆ FAVS",
                    color = if (onlyFavorites) Color(0xFFFACC15) else Color.White.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                )
            }
            Surface(
                onClick = {
                    val modes = LibrarySortMode.entries
                    sortMode = modes[(modes.indexOf(sortMode) + 1) % modes.size]
                },
                shape = RoundedCornerShape(8.dp),
                color = Color.White.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
            ) {
                Text(
                    text = sortMode.label.uppercase(),
                    color = accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                )
            }
        }

        if (visibleItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = if (items.isEmpty()) "NENHUM .SF2 ENCONTRADO" else "NENHUM TIMBRE NO FILTRO",
                        color = accentColor,
                        fontFamily = textFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Text(
                        text = if (items.isEmpty()) {
                            "Toque em Buscar Downloads ou Importar .SF2 para carregar seus instrumentos."
                        } else {
                            "Limpe a busca ou desative o filtro de favoritos para ver todos os timbres."
                        },
                        color = Color.White.copy(alpha = 0.7f),
                        fontFamily = textFont,
                        fontSize = 12.sp
                    )
                    if (searchQuery.isNotEmpty() || onlyFavorites) {
                        TextButton(onClick = {
                            searchQuery = ""
                            onlyFavorites = false
                        }) {
                            Text("Limpar filtros", color = accentColor)
                        }
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    when (visor) {
                        LibraryVisorStyle.WORKSTATION -> WorkstationVisor(
                            items = visibleItems,
                            selectedId = selectedEntry?.id,
                            selectedEntry = selectedEntry,
                            accent = accentColor,
                            onSelect = onSelect,
                            onLoad = onLoadAndReturn,
                            onToggleFavorite = onToggleFavorite
                        )
                        LibraryVisorStyle.DIGITAL_DESK -> DigitalDeskVisor(
                            items = visibleItems,
                            selectedId = selectedEntry?.id,
                            accent = accentColor,
                            onSelect = onSelect,
                            onLoad = onLoadAndReturn,
                            onToggleFavorite = onToggleFavorite
                        )
                        LibraryVisorStyle.VINTAGE_RACK -> VintageRackVisor(
                            items = visibleItems,
                            selectedId = selectedEntry?.id,
                            accent = accentColor,
                            onSelect = onSelect,
                            onLoad = onLoadAndReturn,
                            onToggleFavorite = onToggleFavorite
                        )
                        LibraryVisorStyle.RETRO_LCD -> RetroLcdVisor(
                            items = visibleItems,
                            selectedId = selectedEntry?.id,
                            accent = accentColor,
                            onSelect = onSelect,
                            onLoad = onLoadAndReturn,
                            onToggleFavorite = onToggleFavorite
                        )
                        LibraryVisorStyle.STAGE_PADS -> StagePadsVisor(
                            items = visibleItems,
                            selectedId = selectedEntry?.id,
                            accent = accentColor,
                            onSelect = onSelect,
                            onLoad = onLoadAndReturn,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }
                if (expandedEntryId != null && expandedPresetNames.isNotEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("PRESETS INTERNOS • ${expandedPresetNames.size}", color = accentColor, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                            TextButton(onClick = { onLoadPresetAndReturn(selectedPresetIndex) }) {
                                Text("USAR E VOLTAR", color = accentColor, fontSize = 10.sp)
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(112.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            itemsIndexed(expandedPresetNames) { index, presetName ->
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.22f))
                                         .clickable { selectedPresetIndex = index; onSelectPreset(index) }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(String.format("%02d", index + 1), color = accentColor, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                    Text(presetName, color = Color.White, fontSize = 12.sp, modifier = Modifier.weight(1f).padding(start = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteStarButton(
    favorite: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    fontSize: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (favorite) "★" else "☆",
            color = if (favorite) activeColor else inactiveColor,
            fontSize = fontSize.sp
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun WorkstationVisor(
    items: List<SoundFontEntry>,
    selectedId: String?,
    selectedEntry: SoundFontEntry?,
    accent: Color,
    onSelect: (SoundFontEntry) -> Unit,
    onLoad: (SoundFontEntry) -> Unit,
    onToggleFavorite: (SoundFontEntry) -> Unit
) {
    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyColumn(
            modifier = Modifier
                .weight(0.66f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0D1424))
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            itemsIndexed(items, key = { _, e -> e.id }) { idx, entry ->
                val isSel = entry.id == selectedId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSel) accent.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.03f))
                        .border(1.dp, if (isSel) accent else Color.Transparent, RoundedCornerShape(8.dp))
                        .combinedClickable(
                            onClick = { onSelect(entry) },
                            onDoubleClick = { onLoad(entry) }
                        )
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = String.format("%02d", idx + 1),
                        color = if (isSel) accent else Color(0xFF64748B),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = entry.title,
                        color = Color.White,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FavoriteStarButton(
                        favorite = entry.favorite,
                        activeColor = Color(0xFFFACC15),
                        inactiveColor = Color(0xFF64748B),
                        fontSize = 16,
                        onClick = { onToggleFavorite(entry) }
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .weight(0.34f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF10192D), Color(0xFF0A101D))))
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("INSTRUMENTO", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = selectedEntry?.title ?: "Selecione um timbre",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (selectedEntry != null) {
                    val mb = selectedEntry.sizeBytes / (1024f * 1024f)
                    Text(
                        text = String.format("Tamanho: %.1f MB", mb),
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp
                    )
                    Text(
                        text = "Dica: toque 2x na lista ou clique abaixo para carregar no canal ativo.",
                        color = Color(0xFF64748B),
                        fontSize = 11.sp
                    )
                }
            }
            if (selectedEntry != null) {
                Button(
                    onClick = { onLoad(selectedEntry) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black)
                ) {
                    Text("CARREGAR NO PALCO", fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DigitalDeskVisor(
    items: List<SoundFontEntry>,
    selectedId: String?,
    accent: Color,
    onSelect: (SoundFontEntry) -> Unit,
    onLoad: (SoundFontEntry) -> Unit,
    onToggleFavorite: (SoundFontEntry) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items, key = { it.id }) { entry ->
            val isSel = entry.id == selectedId
            val mb = entry.sizeBytes / (1024f * 1024f)
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isSel) Color(0xFF14223A) else Color(0xFF0E1626))
                    .border(if (isSel) 2.dp else 1.dp, if (isSel) accent else Color(0xFF1E293B), RoundedCornerShape(10.dp))
                    .combinedClickable(
                        onClick = { onSelect(entry) },
                        onDoubleClick = { onLoad(entry) }
                    )
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (isSel) accent else Color(0xFF334155))
                    )
                    FavoriteStarButton(
                        favorite = entry.favorite,
                        activeColor = Color(0xFFFACC15),
                        inactiveColor = Color(0xFF64748B),
                        fontSize = 15,
                        onClick = { onToggleFavorite(entry) }
                    )
                }
                Text(
                    text = entry.title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = String.format("%.1f MB • SF2", mb),
                    color = accent.copy(alpha = 0.8f),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VintageRackVisor(
    items: List<SoundFontEntry>,
    selectedId: String?,
    accent: Color,
    onSelect: (SoundFontEntry) -> Unit,
    onLoad: (SoundFontEntry) -> Unit,
    onToggleFavorite: (SoundFontEntry) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(items, key = { _, e -> e.id }) { idx, entry ->
            val isSel = entry.id == selectedId
            val mb = entry.sizeBytes / (1024f * 1024f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isSel) Color(0xFF2B2118) else Color(0xFF1D1815))
                    .border(1.dp, if (isSel) accent else Color(0xFF3D3128), RoundedCornerShape(4.dp))
                    .combinedClickable(
                        onClick = { onSelect(entry) },
                        onDoubleClick = { onLoad(entry) }
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 6.dp, height = 18.dp)
                        .background(if (isSel) accent else Color(0xFF47392E))
                )
                Text(
                    text = String.format("RACK %02d", idx + 1),
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = entry.title,
                    color = Color(0xFFFEF3E7),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = String.format("%.1f MB", mb),
                    color = Color(0xFFBBA590),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
                FavoriteStarButton(
                    favorite = entry.favorite,
                    activeColor = accent,
                    inactiveColor = Color(0xFF786658),
                    fontSize = 16,
                    onClick = { onToggleFavorite(entry) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RetroLcdVisor(
    items: List<SoundFontEntry>,
    selectedId: String?,
    accent: Color,
    onSelect: (SoundFontEntry) -> Unit,
    onLoad: (SoundFontEntry) -> Unit,
    onToggleFavorite: (SoundFontEntry) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF1A2F1C))
            .border(2.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
            .padding(10.dp)
    ) {
        Text(
            text = "=== SOUND ROM BANK // TOTAL:${items.size} ===",
            color = accent,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            itemsIndexed(items, key = { _, e -> e.id }) { idx, entry ->
                val isSel = entry.id == selectedId
                val mb = entry.sizeBytes / (1024f * 1024f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSel) accent else Color.Transparent)
                        .combinedClickable(
                            onClick = { onSelect(entry) },
                            onDoubleClick = { onLoad(entry) }
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = String.format("%s %03d: %s", if (isSel) ">" else " ", idx + 1, entry.title),
                        color = if (isSel) Color(0xFF0E1A0F) else accent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 13.sp,
                        fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    FavoriteStarButton(
                        favorite = entry.favorite,
                        activeColor = if (isSel) Color(0xFF0E1A0F) else accent,
                        inactiveColor = if (isSel) Color(0xFF0E1A0F) else accent.copy(alpha = 0.75f),
                        fontSize = 13,
                        onClick = { onToggleFavorite(entry) }
                    )
                    Text(
                        text = String.format("%.1fM", mb),
                        color = if (isSel) Color(0xFF0E1A0F) else accent.copy(alpha = 0.8f),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StagePadsVisor(
    items: List<SoundFontEntry>,
    selectedId: String?,
    accent: Color,
    onSelect: (SoundFontEntry) -> Unit,
    onLoad: (SoundFontEntry) -> Unit,
    onToggleFavorite: (SoundFontEntry) -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(items, key = { it.id }) { entry ->
            val isSel = entry.id == selectedId
            val mb = entry.sizeBytes / (1024f * 1024f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(86.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (isSel) Brush.horizontalGradient(listOf(accent.copy(alpha = 0.35f), Color(0xFF1A102B)))
                        else Brush.horizontalGradient(listOf(Color(0xFF12101F), Color(0xFF0C0B16)))
                    )
                    .border(if (isSel) 2.dp else 1.dp, if (isSel) accent else Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .combinedClickable(
                        onClick = { onSelect(entry) },
                        onDoubleClick = { onLoad(entry) }
                    )
                    .padding(14.dp)
            ) {
                Column(modifier = Modifier.align(Alignment.CenterStart).padding(end = 28.dp)) {
                    Text(
                        text = entry.title,
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = String.format("%.1f MB • toque 2x p/ carregar", mb),
                        color = accent.copy(alpha = 0.85f),
                        fontSize = 11.sp
                    )
                }
                FavoriteStarButton(
                    favorite = entry.favorite,
                    activeColor = Color(0xFFFACC15),
                    inactiveColor = Color(0xFF64748B),
                    fontSize = 20,
                    onClick = { onToggleFavorite(entry) },
                    modifier = Modifier.align(Alignment.TopEnd)
                )
            }
        }
    }
}
