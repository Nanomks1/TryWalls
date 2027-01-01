package az.pdr.wallaudition.analysis

enum class DuplicateKind { EXACT, SIMILAR }

data class DuplicateCandidate(
    val uriString: String,
    val fingerprint: String,
    val sizeBytes: Long,
    val analysis: WallpaperAnalysis?,
)

data class DuplicateGroup(
    val kind: DuplicateKind,
    val bestUriString: String,
    val members: List<DuplicateCandidate>,
) {
    /** Bytes occupied by redundant (non-Best) copies in this group. */
    val redundantBytes: Long
        get() = members
            .filter { it.uriString != bestUriString }
            .sumOf { it.sizeBytes.coerceAtLeast(0L) }
}

data class DuplicateReport(
    val exactGroups: List<DuplicateGroup>,
    val similarGroups: List<DuplicateGroup>,
) {
    val allGroups: List<DuplicateGroup> get() = exactGroups + similarGroups

    /** Unique URIs of all non-Best duplicate copies (never double-counted). */
    val redundantUris: Set<String> by lazy {
        buildSet {
            for (group in allGroups) {
                for (m in group.members) {
                    if (m.uriString != group.bestUriString) add(m.uriString)
                }
            }
        }
    }
}

/**
 * Disjoint exact-then-visual duplicate grouper:
 * 1) Groups exact byte/fingerprint matches first and elects ONE Best copy
 *    (highest pixel count, then largest file size).
 * 2) Runs visual similarity (dHash + triple guard) strictly across distinct
 *    exact-group representatives so no photo is ever double-listed across
 *    both Exact and Similar sections.
 */
object DuplicateFinder {
    fun findDuplicates(
        items: List<DuplicateCandidate>,
        sensitivity: SimilaritySensitivity,
    ): DuplicateReport {
        if (items.size <= 1) return DuplicateReport(emptyList(), emptyList())

        val exactBuckets = linkedMapOf<String, MutableList<DuplicateCandidate>>()
        val representatives = mutableListOf<DuplicateCandidate>()

        for (item in items) {
            if (item.fingerprint.isNotEmpty()) {
                exactBuckets.getOrPut(item.fingerprint) { mutableListOf() }.add(item)
            } else {
                representatives.add(item)
            }
        }

        val exactGroups = mutableListOf<DuplicateGroup>()
        for (members in exactBuckets.values) {
            val ranked = rankBestFirst(members)
            representatives.add(ranked.first())
            if (ranked.size > 1) {
                exactGroups.add(
                    DuplicateGroup(
                        kind = DuplicateKind.EXACT,
                        bestUriString = ranked.first().uriString,
                        members = ranked,
                    ),
                )
            }
        }

        // Union-Find visual clustering strictly over distinct representatives with valid analysis.
        val analyzable = representatives.filter { it.analysis != null }
        val parent = IntArray(analyzable.size) { it }
        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (parent[c] != r) {
                val p = parent[c]
                parent[c] = r
                c = p
            }
            return r
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        for (i in analyzable.indices) {
            val ai = analyzable[i].analysis ?: continue
            if (ai.dHashVariance < PerceptualHash.MIN_VARIANCE_FOR_MATCH) continue
            for (j in i + 1 until analyzable.size) {
                val aj = analyzable[j].analysis ?: continue
                if (PerceptualHash.areVisuallySimilar(ai, aj, sensitivity)) {
                    union(i, j)
                }
            }
        }

        val clusters = linkedMapOf<Int, MutableList<DuplicateCandidate>>()
        for (i in analyzable.indices) {
            clusters.getOrPut(find(i)) { mutableListOf() }.add(analyzable[i])
        }

        val similarGroups = clusters.values
            .filter { it.size > 1 }
            .map { members ->
                val ranked = rankBestFirst(members)
                DuplicateGroup(
                    kind = DuplicateKind.SIMILAR,
                    bestUriString = ranked.first().uriString,
                    members = ranked,
                )
            }

        return DuplicateReport(
            exactGroups = exactGroups.sortedByDescending { it.redundantBytes },
            similarGroups = similarGroups.sortedByDescending { it.redundantBytes },
        )
    }

    private fun rankBestFirst(members: List<DuplicateCandidate>): List<DuplicateCandidate> =
        members.sortedWith(
            compareByDescending<DuplicateCandidate> { it.analysis?.pixelCount ?: 0L }
                .thenByDescending { it.sizeBytes }
                .thenBy { it.uriString },
        )
}
