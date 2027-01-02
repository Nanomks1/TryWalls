package az.pdr.wallaudition.cleanup

import az.pdr.wallaudition.analysis.DuplicateReport
import az.pdr.wallaudition.sorting.Decision

enum class CleanupScope { REJECTED_ONLY, DUPLICATES_ONLY, BOTH }

data class CleanupItem(
    val uriString: String,
    val name: String,
    val fingerprint: String,
    val sizeBytes: Long,
    val isRejected: Boolean,
    val isRedundantDuplicate: Boolean,
    val isBestDuplicateCopy: Boolean,
)

data class CleanupSummary(
    val count: Int,
    val totalBytes: Long,
)

/**
 * Pure cleanup planning helpers:
 * - Deduplicates by URI so a file that is both REJECT and a redundant
 *   duplicate appears and counts exactly once.
 * - Protects Best duplicate copies unless the user explicitly marked them REJECT.
 * - Generates collision-safe filenames (_1, _2, ...) for archive/copy targets.
 */
object CleanupPlanner {
    const val ARCHIVE_FOLDER_NAME = "_WallAudition_Rejected"

    fun buildCandidates(
        items: List<CleanupItem>,
        scope: CleanupScope,
    ): List<CleanupItem> {
        val seen = HashSet<String>()
        val result = mutableListOf<CleanupItem>()
        for (item in items) {
            if (!seen.add(item.uriString)) continue
            val matches = when (scope) {
                CleanupScope.REJECTED_ONLY -> item.isRejected
                CleanupScope.DUPLICATES_ONLY -> item.isRedundantDuplicate && !item.isBestDuplicateCopy
                CleanupScope.BOTH -> item.isRejected || (item.isRedundantDuplicate && !item.isBestDuplicateCopy)
            }
            if (matches) result.add(item)
        }
        return result.sortedByDescending { it.sizeBytes }
    }

    fun summarize(selected: List<CleanupItem>): CleanupSummary {
        val seen = HashSet<String>()
        var count = 0
        var bytes = 0L
        for (item in selected) {
            if (seen.add(item.uriString)) {
                count++
                bytes += item.sizeBytes.coerceAtLeast(0L)
            }
        }
        return CleanupSummary(count = count, totalBytes = bytes)
    }

    fun uniqueTargetName(desiredName: String, existingNames: Set<String>): String {
        val normalizedExisting = existingNames.mapTo(HashSet()) { it.lowercase() }
        if (desiredName.lowercase() !in normalizedExisting) return desiredName
        val dot = desiredName.lastIndexOf('.')
        val base = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        var counter = 1
        while (true) {
            val candidate = "${base}_$counter$ext"
            if (candidate.lowercase() !in normalizedExisting) return candidate
            counter++
        }
    }

    fun markCleanupItems(
        uriAndMeta: List<Triple<String, String, Long>>,
        fingerprintOf: (String) -> String,
        decisionOf: (String) -> Decision?,
        duplicateReport: DuplicateReport,
    ): List<CleanupItem> {
        val redundantUris = duplicateReport.redundantUris
        val bestUris = duplicateReport.allGroups.mapTo(HashSet()) { it.bestUriString }
        return uriAndMeta.map { (uri, name, size) ->
            val fp = fingerprintOf(uri)
            CleanupItem(
                uriString = uri,
                name = name,
                fingerprint = fp,
                sizeBytes = size,
                isRejected = decisionOf(uri) == Decision.REJECT,
                isRedundantDuplicate = uri in redundantUris,
                isBestDuplicateCopy = uri in bestUris,
            )
        }
    }
}
