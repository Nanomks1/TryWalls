package az.pdr.wallaudition.live

/**
 * Pure luminance and Android wallpaper color-hint math.
 * Focuses on the top strip of the image (behind the status bar, clock, and
 * launcher search bar) so bright-sky / dark-ground wallpapers accurately tell
 * Android to switch status-bar icons to dark text.
 */
object WallpaperColorsMath {
    const val TOP_STRIP_FRACTION = 0.18f
    const val LIGHT_TEXT_THRESHOLD = 0.44
    const val DARK_TEXT_THRESHOLD = 0.56

    /** Relative WCAG luminance (0.0 = pure black, 1.0 = pure white) for sRGB 0..255 channels. */
    fun relativeLuminance(r: Int, g: Int, b: Int): Double {
        val rl = r.coerceIn(0, 255) / 255.0
        val gl = g.coerceIn(0, 255) / 255.0
        val bl = b.coerceIn(0, 255) / 255.0
        return 0.2126 * rl + 0.7152 * gl + 0.0722 * bl
    }

    /** Computes average luminance from packed ARGB integers. */
    fun averageLuminance(argbPixels: IntArray): Double {
        if (argbPixels.isEmpty()) return 0.0
        var sum = 0.0
        for (pixel in argbPixels) {
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            sum += relativeLuminance(r, g, b)
        }
        return sum / argbPixels.size
    }

    /**
     * Resolves whether HINT_SUPPORTS_DARK_TEXT should be set using hysteresis
     * on the top strip's average luminance:
     * - >= 0.56: force dark text ON (bright sky / fog behind white status icons).
     * - <= 0.44: force dark text OFF (dark top behind bright snow/ground).
     * - 0.44..0.56: preserve Android's default hint.
     */
    fun resolveSupportsDarkText(
        topLuminance: Double,
        systemHint: Boolean,
    ): Boolean = when {
        topLuminance >= DARK_TEXT_THRESHOLD -> true
        topLuminance <= LIGHT_TEXT_THRESHOLD -> false
        else -> systemHint
    }

    /** Updates a bitmask of WallpaperColors hints cleanly with the dark-text decision. */
    fun applyDarkTextHint(
        baseHints: Int,
        darkTextFlag: Int,
        topLuminance: Double,
    ): Int {
        val systemHint = (baseHints and darkTextFlag) != 0
        val shouldUseDarkText = resolveSupportsDarkText(topLuminance, systemHint)
        return if (shouldUseDarkText) {
            baseHints or darkTextFlag
        } else {
            baseHints and darkTextFlag.inv()
        }
    }
}
