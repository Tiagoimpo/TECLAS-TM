cd ~/TECLAS-TM && TARGET=$(grep -rl "object StageThemes" app/src/main/ 2>/dev/null | head -n 1); test -n "$TARGET" || TARGET="app/src/main/java/com/tiagomaia/teclastm/StageTheme.kt"; mkdir -p "$(dirname "$TARGET")" && cat << 'EOF' > "$TARGET"
package com.tiagomaia.teclastm

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class StageLayoutMode {
    MIXER_FADERS,
    RACK_STRIPS,
    STAGE_DECK,
    STUDIO_BENCH
}

enum class StageThemeId(val label: String, val layout: StageLayoutMode) {
    NEON("Neon", StageLayoutMode.MIXER_FADERS),
    ANALOG("Rack", StageLayoutMode.RACK_STRIPS),
    STUDIO("Dia", StageLayoutMode.STUDIO_BENCH),
    TM_PRO("TM Pro", StageLayoutMode.STAGE_DECK),
    FM_CLASSIC("FM 80s", StageLayoutMode.RACK_STRIPS),
    RETRO_WS("Retro WS", StageLayoutMode.STUDIO_BENCH),
    STAGE_EP("Stage EP", StageLayoutMode.STAGE_DECK),
    FLAGSHIP_BLK("Flagship", StageLayoutMode.MIXER_FADERS)
}

data class StagePalette(
    val id: StageThemeId,
    val bg: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val glow: Color,
    val accent: Color,
    val accentSecondary: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val danger: Color,
    val colorScheme: ColorScheme
)

private fun darkScheme(bg: Color, surface: Color, accent: Color, secondary: Color, text: Color): ColorScheme =
    darkColorScheme(
        primary = accent,
        secondary = secondary,
        background = bg,
        surface = surface,
        onPrimary = Color(0xFF07090D),
        onBackground = text,
        onSurface = text
    )

private fun lightScheme(bg: Color, surface: Color, accent: Color, secondary: Color, text: Color): ColorScheme =
    lightColorScheme(
        primary = accent,
        secondary = secondary,
        background = bg,
        surface = surface,
        onPrimary = Color(0xFFFFFFFF),
        onBackground = text,
        onSurface = text
    )

object StageThemes {
    val Neon = StagePalette(
        id = StageThemeId.NEON,
        bg = Color(0xFF050811),
        surface = Color(0xFF0D1424),
        surfaceAlt = Color(0xFF142038),
        border = Color(0xFF00E5FF),
        glow = Color(0x5500E5FF),
        accent = Color(0xFF00E5FF),
        accentSecondary = Color(0xFFFF2A85),
        textPrimary = Color(0xFFF4FAFF),
        textMuted = Color(0xFF8AA4C8),
        danger = Color(0xFFFF3B5C),
        colorScheme = darkScheme(Color(0xFF050811), Color(0xFF0D1424), Color(0xFF00E5FF), Color(0xFFFF2A85), Color(0xFFF4FAFF))
    )

    val Analog = StagePalette(
        id = StageThemeId.ANALOG,
        bg = Color(0xFF120E0C),
        surface = Color(0xFF1E1714),
        surfaceAlt = Color(0xFF2B211C),
        border = Color(0xFFD9822B),
        glow = Color(0x44D9822B),
        accent = Color(0xFFF59E0B),
        accentSecondary = Color(0xFF22C55E),
        textPrimary = Color(0xFFFEF3E7),
        textMuted = Color(0xFFBBA590),
        danger = Color(0xFFEF4444),
        colorScheme = darkScheme(Color(0xFF120E0C), Color(0xFF1E1714), Color(0xFFF59E0B), Color(0xFF22C55E), Color(0xFFFEF3E7))
    )

    val Studio = StagePalette(
        id = StageThemeId.STUDIO,
        bg = Color(0xFFEEF2F7),
        surface = Color(0xFFFFFFFF),
        surfaceAlt = Color(0xFFE2E8F0),
        border = Color(0xFF94A3B8),
        glow = Color(0x221D4ED8),
        accent = Color(0xFF1D4ED8),
        accentSecondary = Color(0xFF0284C7),
        textPrimary = Color(0xFF0F172A),
        textMuted = Color(0xFF475569),
        danger = Color(0xFFDC2626),
        colorScheme = lightScheme(Color(0xFFEEF2F7), Color(0xFFFFFFFF), Color(0xFF1D4ED8), Color(0xFF0284C7), Color(0xFF0F172A))
    )

    val TmPro = StagePalette(
        id = StageThemeId.TM_PRO,
        bg = Color(0xFF090A12),
        surface = Color(0xFF131626),
        surfaceAlt = Color(0xFF1C2138),
        border = Color(0xFF8B5CF6),
        glow = Color(0x558B5CF6),
        accent = Color(0xFFA78BFA),
        accentSecondary = Color(0xFF22D3EE),
        textPrimary = Color(0xFFF8FAFC),
        textMuted = Color(0xFF94A3B8),
        danger = Color(0xFFF43F5E),
        colorScheme = darkScheme(Color(0xFF090A12), Color(0xFF131626), Color(0xFFA78BFA), Color(0xFF22D3EE), Color(0xFFF8FAFC))
    )

    val FmClassic = StagePalette(
        id = StageThemeId.FM_CLASSIC,
        bg = Color(0xFF0B111A),
        surface = Color(0xFF142030),
        surfaceAlt = Color(0xFF1D2E45),
        border = Color(0xFF38BDF8),
        glow = Color(0x4438BDF8),
        accent = Color(0xFF7DD3FC),
        accentSecondary = Color(0xFFFACC15),
        textPrimary = Color(0xFFE0F2FE),
        textMuted = Color(0xFF7DD3FC),
        danger = Color(0xFFFB7185),
        colorScheme = darkScheme(Color(0xFF0B111A), Color(0xFF142030), Color(0xFF7DD3FC), Color(0xFFFACC15), Color(0xFFE0F2FE))
    )

    val RetroWs = StagePalette(
        id = StageThemeId.RETRO_WS,
        bg = Color(0xFFD6D0C4),
        surface = Color(0xFFEAE5DA),
        surfaceAlt = Color(0xFFDCD5C7),
        border = Color(0xFF78716C),
        glow = Color(0x22EA580C),
        accent = Color(0xFFEA580C),
        accentSecondary = Color(0xFF1E293B),
        textPrimary = Color(0xFF1C1917),
        textMuted = Color(0xFF57534E),
        danger = Color(0xFFB91C1C),
        colorScheme = lightScheme(Color(0xFFD6D0C4), Color(0xFFEAE5DA), Color(0xFFEA580C), Color(0xFF1E293B), Color(0xFF1C1917))
    )

    val StageEp = StagePalette(
        id = StageThemeId.STAGE_EP,
        bg = Color(0xFF100B09),
        surface = Color(0xFF1D1410),
        surfaceAlt = Color(0xFF2B1D17),
        border = Color(0xFFD97706),
        glow = Color(0x44D97706),
        accent = Color(0xFFFBBF24),
        accentSecondary = Color(0xFF34D399),
        textPrimary = Color(0xFFFFFBEB),
        textMuted = Color(0xFFD6B89C),
        danger = Color(0xFFF87171),
        colorScheme = darkScheme(Color(0xFF100B09), Color(0xFF1D1410), Color(0xFFFBBF24), Color(0xFF34D399), Color(0xFFFFFBEB))
    )

    val FlagshipBlk = StagePalette(
        id = StageThemeId.FLAGSHIP_BLK,
        bg = Color(0xFF050507),
        surface = Color(0xFF0F1117),
        surfaceAlt = Color(0xFF181B24),
        border = Color(0xFF3B82F6),
        glow = Color(0x553B82F6),
        accent = Color(0xFF60A5FA),
        accentSecondary = Color(0xFFEC4899),
        textPrimary = Color(0xFFFAFAFC),
        textMuted = Color(0xFFA1A1AA),
        danger = Color(0xFFEF4444),
        colorScheme = darkScheme(Color(0xFF050507), Color(0xFF0F1117), Color(0xFF60A5FA), Color(0xFFEC4899), Color(0xFFFAFAFC))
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
EOF
git add "$TARGET" && git commit -m "Fix package casing in StageTheme.kt" && git push
