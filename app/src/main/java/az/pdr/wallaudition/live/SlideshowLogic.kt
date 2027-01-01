package az.pdr.wallaudition.live

enum class SlideshowStatus { OFF, PLAYING, PAUSED }

data class SlideshowConfig(
    val intervalSeconds: Int = DEFAULT_INTERVAL_SECONDS,
    val pauseOnBarTouch: Boolean = true,
    val pauseOnEdit: Boolean = true,
    val pauseOnDecision: Boolean = false,
) {
    fun clamped(): SlideshowConfig = copy(
        intervalSeconds = intervalSeconds.coerceIn(MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS),
    )

    val intervalMs: Long get() = clamped().intervalSeconds * 1000L

    companion object {
        const val MIN_INTERVAL_SECONDS = 2
        const val MAX_INTERVAL_SECONDS = 10
        const val DEFAULT_INTERVAL_SECONDS = 4
    }
}

/**
 * Pure state-transition rules for the live wallpaper slideshow so edge cases
 * (single wallpaper, screen locked/hidden, edit drawer opened, decision made)
 * behave predictably and are JVM unit-testable.
 */
object SlideshowRules {
    fun canPlay(itemCount: Int): Boolean = itemCount > 1

    fun toggle(current: SlideshowStatus, itemCount: Int): SlideshowStatus {
        if (!canPlay(itemCount)) return SlideshowStatus.OFF
        return when (current) {
            SlideshowStatus.PLAYING -> SlideshowStatus.PAUSED
            SlideshowStatus.OFF, SlideshowStatus.PAUSED -> SlideshowStatus.PLAYING
        }
    }

    fun onVisibilityChanged(current: SlideshowStatus, visible: Boolean): SlideshowStatus {
        if (current == SlideshowStatus.OFF) return SlideshowStatus.OFF
        // Pause while hidden to save battery; on unlock stay paused only if user paused,
        // otherwise resume with a full fresh countdown interval.
        return if (!visible) SlideshowStatus.PAUSED else current
    }

    fun onBarTouched(current: SlideshowStatus, config: SlideshowConfig): SlideshowStatus =
        if (current == SlideshowStatus.PLAYING && config.pauseOnBarTouch) {
            SlideshowStatus.PAUSED
        } else {
            current
        }

    fun onDrawerOpened(current: SlideshowStatus, config: SlideshowConfig): SlideshowStatus =
        if (current == SlideshowStatus.PLAYING && config.pauseOnEdit) {
            SlideshowStatus.PAUSED
        } else {
            current
        }

    fun onDecisionMade(current: SlideshowStatus, config: SlideshowConfig): SlideshowStatus =
        if (current == SlideshowStatus.PLAYING && config.pauseOnDecision) {
            SlideshowStatus.PAUSED
        } else {
            current
        }
}
