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
    TM_PRO("TM Pro")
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
        colorScheme = darkColorScheme(
            primary = Color(0xFF00E5FF),
            secondary = Color(0xFFFFB020),
            background = Color(0xFF090C14),
            surface = Color(0xFF121826),
            onPrimary = Color(0xFF041016),
            onBackground = Color(0xFFF3F7FF),
            onSurface = Color(0xFFF3F7FF)
        )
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
        colorScheme = darkColorScheme(
            primary = Color(0xFFE08A3C),
            secondary = Color(0xFF4ADE80),
            background = Color(0xFF14110F),
            surface = Color(0xFF221C18),
            onPrimary = Color(0xFF1B1006),
            onBackground = Color(0xFFFAF3EB),
            onSurface = Color(0xFFFAF3EB)
        )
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
        colorScheme = lightColorScheme(
            primary = Color(0xFF1D4ED8),
            secondary = Color(0xFF0EA5E9),
            background = Color(0xFFF2F5F9),
            surface = Color(0xFFFFFFFF),
            onPrimary = Color(0xFFFFFFFF),
            onBackground = Color(0xFF0F172A),
            onSurface = Color(0xFF0F172A)
        )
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
        colorScheme = darkColorScheme(
            primary = Color(0xFF8B5CF6),
            secondary = Color(0xFF22D3EE),
            background = Color(0xFF0B0D12),
            surface = Color(0xFF151A24),
            onPrimary = Color(0xFFFFFFFF),
            onBackground = Color(0xFFF8FAFC),
            onSurface = Color(0xFFF8FAFC)
        )
    )

    fun byId(id: StageThemeId): StagePalette = when (id) {
        StageThemeId.NEON -> Neon
        StageThemeId.ANALOG -> Analog
        StageThemeId.STUDIO -> Studio
        StageThemeId.TM_PRO -> TmPro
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
