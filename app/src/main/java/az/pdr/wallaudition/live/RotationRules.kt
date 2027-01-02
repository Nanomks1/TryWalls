package az.pdr.wallaudition.live

import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.sorting.ScreenTarget
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/** High-level permanent wallpaper mode (separate from temporary live auditioning). */
enum class RotationMode {
    OFF,
    STATIC_SCHEDULE,
    LIVE_SHARED,
}

enum class RotationPeriod {
    DAY,
    NIGHT,
}

enum class RotationSourceType {
    SINGLE_IMAGE,
    TAGS,
    SUBFOLDER,
    FOLLOW_HOME,
}

enum class TagMatchMode {
    ANY,
    ALL,
}

enum class RotationOrder {
    SHUFFLE_NO_REPEAT,
    SEQUENTIAL,
}

/**
 * Rule defining what wallpaper pool feeds one of the 4 independent slots
 * (HOME/LOCK x DAY/NIGHT). Also tracks lastAppliedUri and a bounded non-repeat
 * history so rotation avoids immediate repeats across JobScheduler wakes.
 */
data class RotationSlotRule(
    val target: ScreenTarget,
    val period: RotationPeriod,
    val sourceType: RotationSourceType = if (target == ScreenTarget.LOCK) {
        RotationSourceType.FOLLOW_HOME
    } else {
        RotationSourceType.SINGLE_IMAGE
    },
    val singleUri: String = "",
    val singleFingerprint: String = "",
    val singleName: String = "",
    val tagIds: Set<String> = emptySet(),
    val tagMatchMode: TagMatchMode = TagMatchMode.ANY,
    val subfolderRootUri: String = "",
    val subfolderId: String = "",
    val subfolderName: String = "",
    val lastAppliedUri: String = "",
    val lastAppliedSignature: String = "",
    val recentHistory: List<String> = emptyList(),
    val updatedAt: Long = 0L,
) {
    val slotKey: String get() = "${target.name}_${period.name}"

    val isConfigured: Boolean
        get() = when (sourceType) {
            RotationSourceType.SINGLE_IMAGE -> singleUri.isNotEmpty()
            RotationSourceType.TAGS -> tagIds.isNotEmpty()
            RotationSourceType.SUBFOLDER -> subfolderRootUri.isNotEmpty() && subfolderId.isNotEmpty()
            RotationSourceType.FOLLOW_HOME -> true
        }
}

data class RotationConfig(
    val mode: RotationMode = RotationMode.OFF,
    val intervalMinutes: Int = DEFAULT_INTERVAL_MINUTES,
    val order: RotationOrder = RotationOrder.SHUFFLE_NO_REPEAT,
    val dayStartMinuteOfDay: Int = DEFAULT_DAY_START_MINUTES,
    val nightStartMinuteOfDay: Int = DEFAULT_NIGHT_START_MINUTES,
    val excludeRejected: Boolean = true,
    val keepOnly: Boolean = false,
    val applySavedEdits: Boolean = true,
    val mergeHomeAndLock: Boolean = false,
    val autoTopContrast: Boolean = false,
) {
    fun clamped(): RotationConfig = copy(
        intervalMinutes = ALLOWED_INTERVAL_MINUTES.firstOrNull { it == intervalMinutes } ?: DEFAULT_INTERVAL_MINUTES,
        dayStartMinuteOfDay = dayStartMinuteOfDay.coerceIn(0, 1439),
        nightStartMinuteOfDay = nightStartMinuteOfDay.coerceIn(0, 1439),
    )

    companion object {
        const val DEFAULT_INTERVAL_MINUTES = 180
        const val DEFAULT_DAY_START_MINUTES = 7 * 60
        const val DEFAULT_NIGHT_START_MINUTES = 19 * 60
        val ALLOWED_INTERVAL_MINUTES = listOf(0, 60, 180, 360, 720, 1440)
    }
}

data class RotationCandidate(
    val uriString: String,
    val fingerprint: String,
    val name: String,
    val decision: Decision?,
    val tagIds: Set<String> = emptySet(),
)

data class RotationPickResult(
    val candidate: RotationCandidate,
    val updatedHistory: List<String>,
)

/**
 * DST-safe local-time window math for Day/Night boundary switching.
 * Supports normal windows (e.g. 07:00 -> 19:00) and midnight-crossing windows
 * (e.g. 20:00 -> 06:00 or 06:00 -> 01:00).
 */
object DayNightWindowMath {
    private const val MINUTES_PER_DAY = 1440

    fun periodAt(
        minuteOfDay: Int,
        dayStartMinute: Int,
        nightStartMinute: Int,
    ): RotationPeriod {
        val m = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val d = ((dayStartMinute % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val n = ((nightStartMinute % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        if (d == n) return RotationPeriod.DAY
        return if (d < n) {
            if (m in d until n) RotationPeriod.DAY else RotationPeriod.NIGHT
        } else {
            // Day spans midnight (e.g., Day starts 20:00, Night starts 06:00).
            if (m >= d || m < n) RotationPeriod.DAY else RotationPeriod.NIGHT
        }
    }

    fun currentPeriod(
        nowMillis: Long,
        dayStartMinute: Int,
        nightStartMinute: Int,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): RotationPeriod {
        val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return periodAt(minuteOfDay, dayStartMinute, nightStartMinute)
    }

    /**
     * Returns milliseconds until the next local-time Day or Night transition.
     * Guaranteed strictly positive (minimum 1_000 ms) so JobScheduler always
     * receives a valid future minimum latency.
     */
    fun nextBoundaryDelayMs(
        nowMillis: Long,
        dayStartMinute: Int,
        nightStartMinute: Int,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): Long {
        val targets = listOf(dayStartMinute, nightStartMinute)
            .map { ((it % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY }
            .distinct()
        var best = Long.MAX_VALUE
        for (minute in targets) {
            val h = minute / 60
            val m = minute % 60
            val candidate = Calendar.getInstance(timeZone).apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, h)
                set(Calendar.MINUTE, m)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= nowMillis + 1_000L) {
                    add(Calendar.DAY_OF_YEAR, 1)
                    // Re-apply local clock hour/minute after DST boundary cross.
                    set(Calendar.HOUR_OF_DAY, h)
                    set(Calendar.MINUTE, m)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
            }
            val delay = candidate.timeInMillis - nowMillis
            if (delay > 0L && delay < best) {
                best = delay
            }
        }
        return if (best == Long.MAX_VALUE) 60 * 60 * 1_000L else best.coerceAtLeast(1_000L)
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        val h = clamped / 60
        val m = clamped % 60
        return String.format(Locale.US, "%02d:%02d", h, m)
    }
}

/**
 * Pure filtering, fallback, and non-repeating picker logic for all 4 rotation slots.
 */
object RotationPicker {
    private const val MAX_HISTORY_SIZE = 200

    fun slotKey(target: ScreenTarget, period: RotationPeriod): String =
        "${target.name}_${period.name}"

    fun defaultRules(): Map<String, RotationSlotRule> = linkedMapOf(
        slotKey(ScreenTarget.HOME, RotationPeriod.DAY) to RotationSlotRule(ScreenTarget.HOME, RotationPeriod.DAY),
        slotKey(ScreenTarget.HOME, RotationPeriod.NIGHT) to RotationSlotRule(ScreenTarget.HOME, RotationPeriod.NIGHT),
        slotKey(ScreenTarget.LOCK, RotationPeriod.DAY) to RotationSlotRule(ScreenTarget.LOCK, RotationPeriod.DAY, RotationSourceType.FOLLOW_HOME),
        slotKey(ScreenTarget.LOCK, RotationPeriod.NIGHT) to RotationSlotRule(ScreenTarget.LOCK, RotationPeriod.NIGHT, RotationSourceType.FOLLOW_HOME),
    )

    fun effectiveRule(
        target: ScreenTarget,
        period: RotationPeriod,
        rules: Map<String, RotationSlotRule>,
        mergeHomeAndLock: Boolean,
    ): RotationSlotRule {
        val homeRule = rules[slotKey(ScreenTarget.HOME, period)]
            ?: RotationSlotRule(ScreenTarget.HOME, period)
        if (target == ScreenTarget.HOME || mergeHomeAndLock) {
            return homeRule
        }
        val lockRule = rules[slotKey(ScreenTarget.LOCK, period)]
            ?: RotationSlotRule(ScreenTarget.LOCK, period, RotationSourceType.FOLLOW_HOME)
        return if (lockRule.sourceType == RotationSourceType.FOLLOW_HOME) homeRule else lockRule
    }

    fun filterLibraryCandidates(
        rule: RotationSlotRule,
        libraryCandidates: List<RotationCandidate>,
        excludeRejected: Boolean,
        keepOnly: Boolean,
    ): List<RotationCandidate> {
        val base = when (rule.sourceType) {
            RotationSourceType.SINGLE_IMAGE -> {
                if (rule.singleUri.isEmpty()) return emptyList()
                val match = libraryCandidates.firstOrNull { it.uriString == rule.singleUri }
                    ?: if (rule.singleFingerprint.isNotEmpty()) {
                        libraryCandidates.firstOrNull { it.fingerprint == rule.singleFingerprint }
                    } else {
                        null
                    }
                listOfNotNull(match)
            }
            RotationSourceType.TAGS -> {
                if (rule.tagIds.isEmpty()) return emptyList()
                libraryCandidates.filter { candidate ->
                    when (rule.tagMatchMode) {
                        TagMatchMode.ANY -> rule.tagIds.any { it in candidate.tagIds }
                        TagMatchMode.ALL -> rule.tagIds.all { it in candidate.tagIds }
                    }
                }
            }
            RotationSourceType.SUBFOLDER,
            RotationSourceType.FOLLOW_HOME -> emptyList()
        }
        return applyProtectionFilters(base, excludeRejected, keepOnly)
    }

    fun applyProtectionFilters(
        candidates: List<RotationCandidate>,
        excludeRejected: Boolean,
        keepOnly: Boolean,
    ): List<RotationCandidate> {
        if (candidates.isEmpty()) return emptyList()
        return candidates.filter { c ->
            when {
                keepOnly -> c.decision == Decision.KEEP
                excludeRejected -> c.decision != Decision.REJECT
                else -> true
            }
        }
    }

    fun pickNext(
        candidates: List<RotationCandidate>,
        order: RotationOrder,
        lastAppliedUri: String,
        recentHistory: List<String>,
        randomIndexProvider: (Int) -> Int = { size -> Random.nextInt(size) },
    ): RotationPickResult? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) {
            val only = candidates.first()
            return RotationPickResult(only, listOf(only.uriString))
        }

        return when (order) {
            RotationOrder.SEQUENTIAL -> {
                val sorted = candidates.sortedBy { it.name.lowercase(Locale.ROOT) }
                val prevIdx = sorted.indexOfFirst { it.uriString == lastAppliedUri }
                val nextIdx = if (prevIdx >= 0) (prevIdx + 1) % sorted.size else 0
                val chosen = sorted[nextIdx]
                val nextHistory = (recentHistory + chosen.uriString).takeLast(MAX_HISTORY_SIZE)
                RotationPickResult(chosen, nextHistory)
            }
            RotationOrder.SHUFFLE_NO_REPEAT -> {
                val historySet = recentHistory.toSet()
                var unseen = candidates.filter { it.uriString !in historySet }
                val resetCycle = unseen.isEmpty()
                if (resetCycle) {
                    unseen = candidates.filter { it.uriString != lastAppliedUri }.ifEmpty { candidates }
                }
                val idx = randomIndexProvider(unseen.size).coerceIn(0, unseen.size - 1)
                val chosen = unseen[idx]
                val baseHistory = if (resetCycle) emptyList() else recentHistory
                val nextHistory = (baseHistory + chosen.uriString).takeLast(MAX_HISTORY_SIZE)
                RotationPickResult(chosen, nextHistory)
            }
        }
    }

    fun buildApplySignature(
        uriString: String,
        editSignature: String,
        scrimApplied: Boolean,
    ): String = "$uriString|$editSignature|${if (scrimApplied) "S1" else "S0"}"

    fun relinkRule(
        rule: RotationSlotRule,
        uriByFingerprint: Map<String, String>,
        subfolderByName: Map<String, Pair<String, String>>,
    ): RotationSlotRule {
        val newSingleUri = if (rule.singleFingerprint.isNotEmpty()) {
            uriByFingerprint[rule.singleFingerprint] ?: rule.singleUri
        } else {
            rule.singleUri
        }
        val subfolderMatch = if (rule.subfolderName.isNotEmpty()) {
            subfolderByName[rule.subfolderName.lowercase(Locale.ROOT)]
        } else {
            null
        }
        return rule.copy(
            singleUri = newSingleUri,
            subfolderRootUri = subfolderMatch?.first ?: rule.subfolderRootUri,
            subfolderId = subfolderMatch?.second ?: rule.subfolderId,
        )
    }
}
