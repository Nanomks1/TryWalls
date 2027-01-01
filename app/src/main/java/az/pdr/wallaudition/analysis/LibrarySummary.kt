package az.pdr.wallaudition.analysis

import az.pdr.wallaudition.sorting.Decision

data class LibrarySummaryStats(
    val totalCount: Int,
    val keepCount: Int,
    val maybeCount: Int,
    val rejectCount: Int,
    val undecidedCount: Int,
    val analyzedCount: Int,
    val lowQualityCount: Int,
    val needsTopDimCount: Int,
    val exactGroupCount: Int,
    val similarGroupCount: Int,
    val redundantDuplicateCount: Int,
    val potentialSavingsBytes: Long,
)

data class SummaryItemInput(
    val uriString: String,
    val sizeBytes: Long,
    val decision: Decision?,
    val analysis: WallpaperAnalysis?,
)

/**
 * Pure read-only library statistics calculator computing potential savings
 * strictly over the UNION of rejected URIs and redundant duplicate URIs so
 * no file's size is ever double-counted.
 */
object LibrarySummaryCalculator {
    fun compute(
        items: List<SummaryItemInput>,
        duplicateReport: DuplicateReport,
    ): LibrarySummaryStats {
        var keep = 0
        var maybe = 0
        var reject = 0
        var undecided = 0
        var analyzed = 0
        var lowQuality = 0
        var needsDim = 0
        val savingsUris = HashSet<String>()
        var savingsBytes = 0L

        val redundantUris = duplicateReport.redundantUris
        for (item in items) {
            when (item.decision) {
                Decision.KEEP -> keep++
                Decision.MAYBE -> maybe++
                Decision.REJECT -> {
                    reject++
                    if (savingsUris.add(item.uriString)) {
                        savingsBytes += item.sizeBytes.coerceAtLeast(0L)
                    }
                }
                null -> undecided++
            }
            if (item.uriString in redundantUris && savingsUris.add(item.uriString)) {
                savingsBytes += item.sizeBytes.coerceAtLeast(0L)
            }
            val meta = item.analysis
            if (meta != null) {
                analyzed++
                if (meta.isLowQuality) lowQuality++
                if (meta.needsTopDim) needsDim++
            }
        }

        return LibrarySummaryStats(
            totalCount = items.size,
            keepCount = keep,
            maybeCount = maybe,
            rejectCount = reject,
            undecidedCount = undecided,
            analyzedCount = analyzed,
            lowQualityCount = lowQuality,
            needsTopDimCount = needsDim,
            exactGroupCount = duplicateReport.exactGroups.size,
            similarGroupCount = duplicateReport.similarGroups.size,
            redundantDuplicateCount = redundantUris.size,
            potentialSavingsBytes = savingsBytes,
        )
    }

    fun formatMegabytes(bytes: Long): String {
        val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
        return if (mb >= 100.0) "${mb.toInt()} MB" else "${"%.1f".format(mb)} MB"
    }
}
