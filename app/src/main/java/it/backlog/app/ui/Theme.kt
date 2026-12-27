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
    Color(0xFFE3A008), Color(0xFFC23A3A), Color(0xFF625A75), Color(0xFFD9D2E6),
)
private val DarkPal = Palette(
    StatusColors(Color(0xFFA6ADC2), Color(0xFF262A37)), StatusColors(Color(0xFFF3B45A), Color(0xFF3A2B14)),
    StatusColors(Color(0xFF62D69D), Color(0xFF143224)), StatusColors(Color(0xFFF08AA9), Color(0xFF3A1A25)),
    Color(0xFFF6C34D), Color(0xFFFF7D7D), Color(0xFFA9A1BC), Color(0xFF332C45),
)

val LocalPalette = staticCompositionLocalOf { LightPal }

@Composable
fun BacklogTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    // Viola, come l'icona: chiaro con sfondi leggermente lilla, scuro quasi nero con una punta di viola
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFFB69CFF), onPrimary = Color(0xFF240A57), primaryContainer = Color(0xFF4C2A9E), onPrimaryContainer = Color(0xFFEADDFF),
        secondary = Color(0xFFCDBEF5), onSecondary = Color(0xFF2E1F57),
        secondaryContainer = Color(0xFF3D2D6E), onSecondaryContainer = Color(0xFFEADDFF),
        tertiary = Color(0xFFF2B8D8), onTertiary = Color(0xFF4A1638),
        background = Color(0xFF110E18), onBackground = Color(0xFFEAE6F2),
        surface = Color(0xFF1C1826), onSurface = Color(0xFFEAE6F2), surfaceVariant = Color(0xFF191521), onSurfaceVariant = Color(0xFFA9A1BC),
        surfaceContainer = Color(0xFF1C1826), surfaceContainerLow = Color(0xFF17131F), surfaceContainerHigh = Color(0xFF241F31), surfaceContainerHighest = Color(0xFF2C2639),
        outline = Color(0xFF332C45), outlineVariant = Color(0xFF2A2439),
    ) else lightColorScheme(
        primary = Color(0xFF7C3AED), onPrimary = Color.White, primaryContainer = Color(0xFFEDE4FF), onPrimaryContainer = Color(0xFF2E1065),
        secondary = Color(0xFF6B5B95), onSecondary = Color.White,
        secondaryContainer = Color(0xFFEDE4FF), onSecondaryContainer = Color(0xFF2E1065),
        tertiary = Color(0xFFB4387A), onTertiary = Color.White,
        background = Color(0xFFF1EEF7), onBackground = Color(0xFF1B1626),
        surface = Color.White, onSurface = Color(0xFF1B1626), surfaceVariant = Color(0xFFE6E0F0), onSurfaceVariant = Color(0xFF625A75),
        surfaceContainer = Color.White, surfaceContainerLow = Color(0xFFF7F4FB), surfaceContainerHigh = Color(0xFFF4F0FA), surfaceContainerHighest = Color(0xFFECE6F5),
        outline = Color(0xFFD9D2E6), outlineVariant = Color(0xFFE6E0F0),
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalPalette provides if (dark) DarkPal else LightPal) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
