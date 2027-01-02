package az.pdr.wallaudition.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import az.pdr.wallaudition.R

// Calm neutral identity: the wallpaper's colors are the hero, the chrome stays
// quiet. Olive accent chosen by the owner 2027-01-01 from visual options.
// Font: IBM Plex Sans Arabic (OFL 1.1, docs/IBM-Plex-OFL.txt).
private val Accent = Color(0xFF8FAE6B)

@Immutable
data class DecisionPalette(
    val keep: Color,
    val onKeep: Color,
    val maybe: Color,
    val onMaybe: Color,
    val reject: Color,
    val onReject: Color,
    val overlayScrim: Color,
    val overlayPanel: Color,
    val onOverlay: Color,
    val accentOnOverlay: Color,
)

private val DarkDecisionPalette = DecisionPalette(
    keep = Color(0xFF5D8040),
    onKeep = Color(0xFFF3F8EC),
    maybe = Color(0xFF9C7B3B),
    onMaybe = Color(0xFFFDF8EC),
    reject = Color(0xFF944743),
    onReject = Color(0xFFFDF2F1),
    overlayScrim = Color(0xFF101210).copy(alpha = 0.62f),
    overlayPanel = Color(0xFF171A16).copy(alpha = 0.88f),
    onOverlay = Color(0xFFF0F2EE),
    accentOnOverlay = Color(0xFFBBD994),
)

private val LightDecisionPalette = DecisionPalette(
    keep = Color(0xFF43632C),
    onKeep = Color(0xFFFFFFFF),
    maybe = Color(0xFF856426),
    onMaybe = Color(0xFFFFFFFF),
    reject = Color(0xFF8A3834),
    onReject = Color(0xFFFFFFFF),
    overlayScrim = Color(0xFF101210).copy(alpha = 0.62f),
    overlayPanel = Color(0xFF171A16).copy(alpha = 0.88f),
    onOverlay = Color(0xFFF0F2EE),
    accentOnOverlay = Color(0xFFBBD994),
)

val LocalDecisionPalette = staticCompositionLocalOf { DarkDecisionPalette }

val MaterialTheme.decisionPalette: DecisionPalette
    @Composable get() = LocalDecisionPalette.current

private val DarkColors = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF101210),
    primaryContainer = Color(0xFF33451F),
    onPrimaryContainer = Color(0xFFD6E8BE),
    secondary = Color(0xFFB9C7A8),
    onSecondary = Color(0xFF24301A),
    secondaryContainer = Color(0xFF3A4630),
    onSecondaryContainer = Color(0xFFDCE8CC),
    tertiary = Color(0xFFC9BFA8),
    onTertiary = Color(0xFF332E20),
    tertiaryContainer = Color(0xFF4A4433),
    onTertiaryContainer = Color(0xFFEBE2CC),
    background = Color(0xFF101210),
    onBackground = Color(0xFFE8EAE6),
    surface = Color(0xFF1A1C1A),
    onSurface = Color(0xFFE8EAE6),
    surfaceVariant = Color(0xFF2A2E28),
    onSurfaceVariant = Color(0xFFC4C9BE),
    outline = Color(0xFF8A9182),
    outlineVariant = Color(0xFF454A40),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF4C6B34),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCEAC8),
    onPrimaryContainer = Color(0xFF202B17),
    secondary = Color(0xFF56654A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE3EAD9),
    onSecondaryContainer = Color(0xFF222D18),
    tertiary = Color(0xFF6B6248),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFECE6D6),
    onTertiaryContainer = Color(0xFF2F2A1D),
    background = Color(0xFFF5F6F3),
    onBackground = Color(0xFF181A17),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF181A17),
    surfaceVariant = Color(0xFFE6E9E1),
    onSurfaceVariant = Color(0xFF43483E),
    outline = Color(0xFF747B6D),
    outlineVariant = Color(0xFFC8CEC2),
)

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
    val decisionPalette = if (darkTheme) DarkDecisionPalette else LightDecisionPalette
    CompositionLocalProvider(LocalDecisionPalette provides decisionPalette) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = AppTypography,
            content = content,
        )
    }
}
