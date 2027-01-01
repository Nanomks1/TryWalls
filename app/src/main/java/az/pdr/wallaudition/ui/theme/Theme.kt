package az.pdr.wallaudition.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Calm neutral identity: the wallpaper's colors are the hero, the chrome stays
// quiet. One accent for decision actions. Final accent/font are the owner's
// taste call, shown as visual options during phase 0.
private val Accent = Color(0xFF8FAE6B)

private val DarkColors = darkColorScheme(
    primary = Accent,
    background = Color(0xFF101210),
    surface = Color(0xFF1A1C1A),
    onBackground = Color(0xFFE8EAE6),
    onSurface = Color(0xFFE8EAE6),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4C6B34),
    background = Color(0xFFF4F5F2),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1A1C1A),
    onSurface = Color(0xFF1A1C1A),
)

@Composable
fun WallAuditionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
