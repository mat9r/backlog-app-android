package it.backlog.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import it.backlog.core.Stato

@Immutable
data class StatusColors(val fg: Color, val bg: Color)

@Immutable
data class Palette(
    val todo: StatusColors, val play: StatusColors, val done: StatusColors, val drop: StatusColors,
    val star: Color, val danger: Color, val muted: Color, val line: Color,
) {
    fun of(s: Stato) = when (s) { Stato.DA_GIOCARE -> todo; Stato.IN_CORSO -> play; Stato.GIOCATO -> done; Stato.ABBANDONATO -> drop }
}

private val LightPal = Palette(
    StatusColors(Color(0xFF5F6880), Color(0xFFE3E6EE)), StatusColors(Color(0xFFA96000), Color(0xFFFBE9CC)),
    StatusColors(Color(0xFF17804C), Color(0xFFD6F0E2)), StatusColors(Color(0xFF9B3B5A), Color(0xFFF6DDE5)),
    Color(0xFFE3A008), Color(0xFFC23A3A), Color(0xFF5B6377), Color(0xFFD0D5E1),
)
private val DarkPal = Palette(
    StatusColors(Color(0xFFA6ADC2), Color(0xFF262A37)), StatusColors(Color(0xFFF3B45A), Color(0xFF3A2B14)),
    StatusColors(Color(0xFF62D69D), Color(0xFF143224)), StatusColors(Color(0xFFF08AA9), Color(0xFF3A1A25)),
    Color(0xFFF6C34D), Color(0xFFFF7D7D), Color(0xFF9BA2B6), Color(0xFF2A2E3C),
)

val LocalPalette = staticCompositionLocalOf { LightPal }

@Composable
fun BacklogTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFF8191FF), onPrimary = Color(0xFF0C0E16), background = Color(0xFF0F1117), onBackground = Color(0xFFE9EBF3),
        surface = Color(0xFF1B1E29), onSurface = Color(0xFFE9EBF3), surfaceVariant = Color(0xFF161923), onSurfaceVariant = Color(0xFF9BA2B6),
        surfaceContainer = Color(0xFF1B1E29), outline = Color(0xFF2A2E3C), secondaryContainer = Color(0xFF2A3166), onSecondaryContainer = Color(0xFFDDE1FF),
    ) else lightColorScheme(
        primary = Color(0xFF3A4CD6), onPrimary = Color.White, background = Color(0xFFE8EBF1), onBackground = Color(0xFF161A25),
        surface = Color.White, onSurface = Color(0xFF161A25), surfaceVariant = Color(0xFFDDE1EA), onSurfaceVariant = Color(0xFF5B6377),
        surfaceContainer = Color.White, outline = Color(0xFFD0D5E1), secondaryContainer = Color(0xFFDDE1FF), onSecondaryContainer = Color(0xFF1B2470),
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides if (dark) DarkPal else LightPal) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
