package com.tiagomaia.teclastm

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class StageThemeId(val label: String) {
    NEON("Neon"),
    ANALOG("Rack"),
    STUDIO("Dia"),
    TM_PRO("TM Pro"),
    FM_CLASSIC("FM 80s"),
    RETRO_WS("Retro WS"),
    STAGE_EP("Stage EP"),
    FLAGSHIP_BLK("Flagship")
}

data class StagePalette(
    val id: StageThemeId,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val accent: Color,
    val accentSecondary: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val danger: Color,
    val colorScheme: ColorScheme
)

private fun darkScheme(paletteBg: Color, paletteSurface: Color, accent: Color, secondary: Color, text: Color): ColorScheme =
    darkColorScheme(
        primary = accent,
        secondary = secondary,
        background = paletteBg,
        surface = paletteSurface,
        onPrimary = Color(0xFF0A0C10),
        onBackground = text,
        onSurface = text
    )

private fun lightScheme(paletteBg: Color, paletteSurface: Color, accent: Color, secondary: Color, text: Color): ColorScheme =
    lightColorScheme(
        primary = accent,
        secondary = secondary,
        background = paletteBg,
        surface = paletteSurface,
        onPrimary = Color(0xFFFFFFFF),
        onBackground = text,
        onSurface = text
    )

object StageThemes {
    val Neon = StagePalette(
        id = StageThemeId.NEON,
        bg = Color(0xFF090C14),
        surface = Color(0xFF121826),
        surfaceAlt = Color(0xFF192236),
        border = Color(0xFF283754),
        accent = Color(0xFF00E5FF),
        accentSecondary = Color(0xFFFFB020),
        textPrimary = Color(0xFFF3F7FF),
        textMuted = Color(0xFF8FA3BF),
        danger = Color(0xFFFF4D6D),
        colorScheme = darkScheme(Color(0xFF090C14), Color(0xFF121826), Color(0xFF00E5FF), Color(0xFFFFB020), Color(0xFFF3F7FF))
    )

    val Analog = StagePalette(
        id = StageThemeId.ANALOG,
        bg = Color(0xFF14110F),
        surface = Color(0xFF221C18),
        surfaceAlt = Color(0xFF2E2520),
        border = Color(0xFF4A3B32),
        accent = Color(0xFFE08A3C),
        accentSecondary = Color(0xFF4ADE80),
        textPrimary = Color(0xFFFAF3EB),
        textMuted = Color(0xFFB8A696),
        danger = Color(0xFFEF4444),
        colorScheme = darkScheme(Color(0xFF14110F), Color(0xFF221C18), Color(0xFFE08A3C), Color(0xFF4ADE80), Color(0xFFFAF3EB))
    )

    val Studio = StagePalette(
        id = StageThemeId.STUDIO,
        bg = Color(0xFFF2F5F9),
        surface = Color(0xFFFFFFFF),
        surfaceAlt = Color(0xFFE6ECF5),
        border = Color(0xFFCBD5E1),
        accent = Color(0xFF1D4ED8),
        accentSecondary = Color(0xFF0EA5E9),
        textPrimary = Color(0xFF0F172A),
        textMuted = Color(0xFF475569),
        danger = Color(0xFFDC2626),
        colorScheme = lightScheme(Color(0xFFF2F5F9), Color(0xFFFFFFFF), Color(0xFF1D4ED8), Color(0xFF0EA5E9), Color(0xFF0F172A))
    )

    val TmPro = StagePalette(
        id = StageThemeId.TM_PRO,
        bg = Color(0xFF0B0D12),
        surface = Color(0xFF151A24),
        surfaceAlt = Color(0xFF1E2636),
        border = Color(0xFF334155),
        accent = Color(0xFF8B5CF6),
        accentSecondary = Color(0xFF22D3EE),
        textPrimary = Color(0xFFF8FAFC),
        textMuted = Color(0xFF94A3B8),
        danger = Color(0xFFF43F5E),
        colorScheme = darkScheme(Color(0xFF0B0D12), Color(0xFF151A24), Color(0xFF8B5CF6), Color(0xFF22D3EE), Color(0xFFF8FAFC))
    )

    // Inspirado em modulos FM classicos dos anos 80 (grafite, azul-aco, LED ciano/ambar)
    val FmClassic = StagePalette(
        id = StageThemeId.FM_CLASSIC,
        bg = Color(0xFF10151C),
        surface = Color(0xFF1A222D),
        surfaceAlt = Color(0xFF243040),
        border = Color(0xFF3B4F66),
        accent = Color(0xFF38BDF8),
        accentSecondary = Color(0xFFFBBF24),
        textPrimary = Color(0xFFE6EEF8),
        textMuted = Color(0xFF93A6BD),
        danger = Color(0xFFFB7185),
        colorScheme = darkScheme(Color(0xFF10151C), Color(0xFF1A222D), Color(0xFF38BDF8), Color(0xFFFBBF24), Color(0xFFE6EEF8))
    )

    // Inspirado em workstations retro (cinza-areia metalico, detalhes laranja/vermelho)
    val RetroWs = StagePalette(
        id = StageThemeId.RETRO_WS,
        bg = Color(0xFFD8D2C7),
        surface = Color(0xFFE9E4DA),
        surfaceAlt = Color(0xFFDDD6C8),
        border = Color(0xFF9C9282),
        accent = Color(0xFFD9480F),
        accentSecondary = Color(0xFF2B2D42),
        textPrimary = Color(0xFF1C1B18),
        textMuted = Color(0xFF5A554C),
        danger = Color(0xFFB91C1C),
        colorScheme = lightScheme(Color(0xFFD8D2C7), Color(0xFFE9E4DA), Color(0xFFD9480F), Color(0xFF2B2D42), Color(0xFF1C1B18))
    )

    // Inspirado em pianos eletricos de palco (preto acetinado, madeira/cobre, LED verde)
    val StageEp = StagePalette(
        id = StageThemeId.STAGE_EP,
        bg = Color(0xFF120E0C),
        surface = Color(0xFF211915),
        surfaceAlt = Color(0xFF2F231D),
        border = Color(0xFF5C4030),
        accent = Color(0xFFC87D4B),
        accentSecondary = Color(0xFF34D399),
        textPrimary = Color(0xFFF7EFE8),
        textMuted = Color(0xFFC4B0A2),
        danger = Color(0xFFF87171),
        colorScheme = darkScheme(Color(0xFF120E0C), Color(0xFF211915), Color(0xFFC87D4B), Color(0xFF34D399), Color(0xFFF7EFE8))
    )

    // Inspirado em consoles flagship modernos (preto fosco, titanio, azul-eletrico/magenta)
    val FlagshipBlk = StagePalette(
        id = StageThemeId.FLAGSHIP_BLK,
        bg = Color(0xFF070709),
        surface = Color(0xFF111216),
        surfaceAlt = Color(0xFF1A1C22),
        border = Color(0xFF3A3F4B),
        accent = Color(0xFF3B82F6),
        accentSecondary = Color(0xFFEC4899),
        textPrimary = Color(0xFFFAFAFC),
        textMuted = Color(0xFFA1A1AA),
        danger = Color(0xFFEF4444),
        colorScheme = darkScheme(Color(0xFF070709), Color(0xFF111216), Color(0xFF3B82F6), Color(0xFFEC4899), Color(0xFFFAFAFC))
    )

    fun byId(id: StageThemeId): StagePalette = when (id) {
        StageThemeId.NEON -> Neon
        StageThemeId.ANALOG -> Analog
        StageThemeId.STUDIO -> Studio
        StageThemeId.TM_PRO -> TmPro
        StageThemeId.FM_CLASSIC -> FmClassic
        StageThemeId.RETRO_WS -> RetroWs
        StageThemeId.STAGE_EP -> StageEp
        StageThemeId.FLAGSHIP_BLK -> FlagshipBlk
    }
}

@Composable
fun TeclasTmTheme(
    palette: StagePalette,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = palette.colorScheme,
        content = content
    )
}
