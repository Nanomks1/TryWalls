package az.pdr.wallaudition.live

/**
 * Color update mode for the live wallpaper engine:
 * - FAST (default): swap bitmaps immediately without calling notifyColorsChanged(),
 *   avoiding distracting launcher clock/accent flicker during rapid sorting.
 * - HONEST: trigger system color extraction after pausing, strictly respecting
 *   Android's 1-second minimum throttle.
 */
enum class ColorUpdateMode { FAST, HONEST }

/** Horizontal home-screen paging behavior for the live wallpaper. */
enum class ScrollMode { CENTERED, SCROLLING }

object LiveSessionLogic {
    const val MIN_COLOR_UPDATE_INTERVAL_MS = 1100L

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
