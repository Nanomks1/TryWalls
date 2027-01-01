package az.pdr.wallaudition.live

/**
 * Color update mode for the live wallpaper engine:
 * - HONEST (default): trigger system color extraction after pausing, strictly
 *   respecting Android's 1-second minimum throttle so status-bar text adapts
 *   truthfully to bright and dark wallpapers.
 * - FAST: swap bitmaps immediately without calling notifyColorsChanged(),
 *   avoiding launcher accent flicker during rapid browsing.
 */
enum class ColorUpdateMode { FAST, HONEST }

/** Horizontal home-screen paging behavior for the live wallpaper. */
enum class ScrollMode { CENTERED, SCROLLING }

/** Scale preset for the floating session bar. */
enum class FloatingBarSize { COMPACT, NORMAL, LARGE }

/** User-customizable appearance and memory settings for the floating bar. */
data class FloatingBarSettings(
    val opacity: Float = DEFAULT_OPACITY,
    val size: FloatingBarSize = FloatingBarSize.NORMAL,
    val showUtilityRow: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val lastX: Int = -1,
    val lastY: Int = -1,
    val lastCollapsed: Boolean = false,
) {
    fun clamped(): FloatingBarSettings = copy(
        opacity = opacity.coerceIn(MIN_OPACITY, MAX_OPACITY),
    )

    companion object {
        const val MIN_OPACITY = 0.30f
        const val MAX_OPACITY = 1.00f
        const val DEFAULT_OPACITY = 0.90f
    }
}

object LiveSessionLogic {
    const val MIN_COLOR_UPDATE_INTERVAL_MS = 1100L
    const val PEEK_DURATION_MS = 3000L
    val DEFAULT_COLOR_MODE: ColorUpdateMode = ColorUpdateMode.HONEST

    fun wrapIndex(index: Int, size: Int): Int {
        if (size <= 0) return -1
        val mod = index % size
        return if (mod < 0) mod + size else mod
    }

    fun nextIndex(current: Int, size: Int): Int {
        if (size <= 0) return -1
        return wrapIndex(current + 1, size)
    }

    fun previousIndex(current: Int, size: Int): Int {
        if (size <= 0) return -1
        return wrapIndex(current - 1, size)
    }
}

/**
 * Tracks last WallpaperService.notifyColorsChanged() timestamp so Honest mode
 * never exceeds Android's 1-second system color update throttle.
 */
class ColorUpdateThrottle(
    private val minIntervalMs: Long = LiveSessionLogic.MIN_COLOR_UPDATE_INTERVAL_MS,
) {
    private var lastEmittedMs: Long = -1L

    fun delayUntilAllowedMs(nowMs: Long): Long {
        if (lastEmittedMs < 0L) return 0L
        val elapsed = nowMs - lastEmittedMs
        return (minIntervalMs - elapsed).coerceAtLeast(0L)
    }

    fun canEmitNow(nowMs: Long): Boolean = delayUntilAllowedMs(nowMs) == 0L

    fun markEmitted(nowMs: Long) {
        lastEmittedMs = nowMs
    }

    fun reset() {
        lastEmittedMs = -1L
    }
}
