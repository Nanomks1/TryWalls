package az.pdr.wallaudition.live

import az.pdr.wallaudition.sorting.ScreenTarget

/** Operating mode for WallAuditionWallpaperService. */
enum class EngineMode {
    /** Temporary auditioning session driven by the floating bar. */
    AUDITION,

    /** Quiet permanent Day/Night wallpaper following the system dark/light theme (no floating bar). */
    LIVE_SHARED,

    /** Legacy alias kept strictly for reading older SharedPreferences values (migrates to LIVE_SHARED). */
    DAY_NIGHT,
}

data class DayNightPair(
    val target: ScreenTarget = ScreenTarget.SHARED,
    val dayUri: String = "",
    val dayFingerprint: String = "",
    val dayName: String = "",
    val nightUri: String = "",
    val nightFingerprint: String = "",
    val nightName: String = "",
) {
    val hasDay: Boolean get() = dayUri.isNotEmpty()
    val hasNight: Boolean get() = nightUri.isNotEmpty()
    val isComplete: Boolean get() = hasDay && hasNight
    val isEmpty: Boolean get() = !hasDay && !hasNight
}

data class ResolvedDayNightSlot(
    val uriString: String,
    val fingerprint: String,
    val isNightSlot: Boolean,
    val usedFallbackSlot: Boolean,
)

/**
 * Pure selection logic for Day/Night automatic live wallpaper switching:
 * - Picks night wallpaper when system dark mode is active, day otherwise.
 * - Falls back gracefully to the other configured slot when one file is unset
 *   or missing on disk so the screen never goes blank.
 */
object DayNightRules {
    fun resolveSlot(
        pair: DayNightPair,
        isSystemDark: Boolean,
        availableUris: Set<String>? = null,
    ): ResolvedDayNightSlot? {
        fun isUsable(uri: String): Boolean =
            uri.isNotEmpty() && (availableUris == null || uri in availableUris)

        val dayOk = isUsable(pair.dayUri)
        val nightOk = isUsable(pair.nightUri)

        return when {
            isSystemDark && nightOk -> ResolvedDayNightSlot(pair.nightUri, pair.nightFingerprint, true, false)
            !isSystemDark && dayOk -> ResolvedDayNightSlot(pair.dayUri, pair.dayFingerprint, false, false)
            isSystemDark && dayOk -> ResolvedDayNightSlot(pair.dayUri, pair.dayFingerprint, false, true)
            !isSystemDark && nightOk -> ResolvedDayNightSlot(pair.nightUri, pair.nightFingerprint, true, true)
            else -> null
        }
    }

    /** Re-links stored Day/Night URIs by fingerprint after restoring a backup on a new device. */
    fun relinkPairByFingerprint(
        pair: DayNightPair,
        uriByFingerprint: Map<String, String>,
    ): DayNightPair {
        val newDayUri = if (pair.dayFingerprint.isNotEmpty()) {
            uriByFingerprint[pair.dayFingerprint] ?: pair.dayUri
        } else {
            pair.dayUri
        }
        val newNightUri = if (pair.nightFingerprint.isNotEmpty()) {
            uriByFingerprint[pair.nightFingerprint] ?: pair.nightUri
        } else {
            pair.nightUri
        }
        return pair.copy(dayUri = newDayUri, nightUri = newNightUri)
    }
}
