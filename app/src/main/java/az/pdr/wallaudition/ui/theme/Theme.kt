package az.pdr.wallaudition.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import az.pdr.wallaudition.R

// Calm neutral identity: the wallpaper's colors are the hero, the chrome stays
// quiet. Olive accent chosen by the owner 2027-01-01 from visual options
// (calm olive over stage blue and warm amber). Font: IBM Plex Sans Arabic, his call 2027-01-01.
private val Accent = Color(0xFF8FAE6B)

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF101210),
    background = Color(0xFF101210),
    surface = Color(0xFF1A1C1A),
    onBackground = Color(0xFFE8EAE6),
    onSurface = Color(0xFFE8EAE6),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4C6B34),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFF4F5F2),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1A1C1A),
    onSurface = Color(0xFF1A1C1A),
)

// IBM Plex Sans Arabic (OFL 1.1, license in docs/IBM-Plex-OFL.txt),
// chosen by the owner 2027-01-01. Covers Arabic and Latin in one family.
private val PlexArabic = FontFamily(
    Font(R.font.ibm_plex_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_arabic_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_arabic_semibold, FontWeight.SemiBold),
    Font(R.font.ibm_plex_sans_arabic_bold, FontWeight.Bold),
)

private val AppTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.withPlex(),
        displayMedium = base.displayMedium.withPlex(),
        displaySmall = base.displaySmall.withPlex(),
        headlineLarge = base.headlineLarge.withPlex(),
        headlineMedium = base.headlineMedium.withPlex(),
        headlineSmall = base.headlineSmall.withPlex(),
        titleLarge = base.titleLarge.withPlex(),
        titleMedium = base.titleMedium.withPlex(),
        titleSmall = base.titleSmall.withPlex(),
        bodyLarge = base.bodyLarge.withPlex(),
        bodyMedium = base.bodyMedium.withPlex(),
        bodySmall = base.bodySmall.withPlex(),
        labelLarge = base.labelLarge.withPlex(),
        labelMedium = base.labelMedium.withPlex(),
        labelSmall = base.labelSmall.withPlex(),
    )
}

private fun TextStyle.withPlex(): TextStyle = copy(fontFamily = PlexArabic)

@Composable
fun WallAuditionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}
