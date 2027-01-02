package az.pdr.wallaudition.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.analysis.DuplicateCandidate
import az.pdr.wallaudition.analysis.DuplicateFinder
import az.pdr.wallaudition.analysis.DuplicateGroup
import az.pdr.wallaudition.analysis.DuplicateReport
import az.pdr.wallaudition.analysis.LibrarySummaryCalculator
import az.pdr.wallaudition.analysis.SimilaritySensitivity
import az.pdr.wallaudition.analysis.SummaryItemInput
import az.pdr.wallaudition.analysis.WallpaperAnalysis
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Calm read-only Library Summary & Duplicates screen:
 * - Shows exact decision counts, analyzed progress, low-quality & contrast counts,
 *   and union-deduplicated potential MB savings (never deletes or moves files).
 * - Displays Exact duplicates first, then Visually Similar groups with Day/Night
 *   protection and a "Best" badge on the highest-resolution copy.
 */
@Composable
internal fun SummaryDuplicatesScreen(
    wallpapers: List<Wallpaper>,
    keyOf: (Wallpaper) -> String,
    decisionOf: (Wallpaper) -> Decision?,
    analysisMap: Map<String, WallpaperAnalysis>,
    sensitivity: SimilaritySensitivity,
    onOpenGroupInViewer: (List<Wallpaper>, Int) -> Unit,
    onOpenCleanup: (DuplicateReport) -> Unit = {},
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var report by remember { mutableStateOf<DuplicateReport?>(null) }

    BackHandler(onBack = onClose)

    val byUri = remember(wallpapers) { wallpapers.associateBy { it.uri.toString() } }

    LaunchedEffect(wallpapers, analysisMap, sensitivity) {
        val computed = withContext(Dispatchers.Default) {
            val candidates = wallpapers.map { item ->
                DuplicateCandidate(
                    uriString = item.uri.toString(),
                    fingerprint = keyOf(item),
                    sizeBytes = item.sizeBytes,
                    analysis = analysisMap[item.uri.toString()],
                )
            }
            DuplicateFinder.findDuplicates(candidates, sensitivity)
        }
        report = computed
    }

    val currentReport = report ?: DuplicateReport(emptyList(), emptyList())
    val summary = remember(wallpapers, analysisMap, currentReport) {
        LibrarySummaryCalculator.compute(
            items = wallpapers.map { item ->
                SummaryItemInput(
                    uriString = item.uri.toString(),
                    sizeBytes = item.sizeBytes,
                    decision = decisionOf(item),
                    analysis = analysisMap[item.uri.toString()],
                )
            },
            duplicateReport = currentReport,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.summary_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onClose,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("summary_back_button"),
            ) {
                Text(stringResource(R.string.library_back))
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.summary_overview_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            StatBox(stringResource(R.string.decision_keep), summary.keepCount.toString(), Modifier.weight(1f))
                            StatBox(stringResource(R.string.decision_maybe), summary.maybeCount.toString(), Modifier.weight(1f))
                            StatBox(stringResource(R.string.decision_reject), summary.rejectCount.toString(), Modifier.weight(1f))
                            StatBox(stringResource(R.string.filter_undecided), summary.undecidedCount.toString(), Modifier.weight(1f))
                        }
                        Text(
                            text = stringResource(
                                R.string.summary_analysis_status,
                                summary.analyzedCount,
                                summary.totalCount,
                                summary.lowQualityCount,
                                summary.needsTopDimCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(
                                R.string.summary_potential_savings,
                                LibrarySummaryCalculator.formatMegabytes(summary.potentialSavingsBytes),
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        OutlinedButton(
                            onClick = { onOpenCleanup(currentReport) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("summary_open_cleanup_button"),
                        ) {
                            Text(stringResource(R.string.cleanup_open_action))
                        }
                    }
                }
            }

            if (currentReport.exactGroups.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.duplicates_exact_section, currentReport.exactGroups.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                items(currentReport.exactGroups) { group ->
                    DuplicateGroupCard(
                        group = group,
                        byUri = byUri,
                        onMemberClick = { items, idx -> onOpenGroupInViewer(items, idx) },
                    )
                }
            }

            if (currentReport.similarGroups.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.duplicates_similar_section, currentReport.similarGroups.size),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                items(currentReport.similarGroups) { group ->
                    DuplicateGroupCard(
                        group = group,
                        byUri = byUri,
                        onMemberClick = { items, idx -> onOpenGroupInViewer(items, idx) },
                    )
                }
            }

            if (report != null && currentReport.allGroups.isEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.duplicates_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatBox(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DuplicateGroupCard(
    group: DuplicateGroup,
    byUri: Map<String, Wallpaper>,
    onMemberClick: (List<Wallpaper>, Int) -> Unit,
) {
    val context = LocalContext.current
    val resolvedItems = remember(group, byUri) {
        group.members.mapNotNull { byUri[it.uriString] }
    }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(
                    R.string.duplicates_group_header,
                    group.members.size,
                    LibrarySummaryCalculator.formatMegabytes(group.redundantBytes),
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(group.members.size) { index ->
                    val member = group.members[index]
                    val wp = byUri[member.uriString] ?: return@items
                    val isBest = member.uriString == group.bestUriString
                    Column(
                        modifier = Modifier
                            .width(104.dp)
                            .clickable {
                                val targetIdx = resolvedItems.indexOfFirst { it.uri == wp.uri }.coerceAtLeast(0)
                                onMemberClick(resolvedItems, targetIdx)
                            },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.6f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            AsyncImage(
                                model = remember(wp.uri) {
                                    ImageRequest.Builder(context).data(wp.uri).size(260).build()
                                },
                                contentDescription = wp.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (isBest) {
                                Text(
                                    text = stringResource(R.string.duplicates_best_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primary)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        val metaText = buildString {
                            val a = member.analysis
                            if (a != null && a.width > 0 && a.height > 0) {
                                append("${a.width}×${a.height}")
                            } else {
                                append(wp.name)
                            }
                        }
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = LibrarySummaryCalculator.formatMegabytes(member.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
