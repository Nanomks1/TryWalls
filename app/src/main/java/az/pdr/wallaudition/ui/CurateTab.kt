package az.pdr.wallaudition.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.analysis.DuplicateCandidate
import az.pdr.wallaudition.analysis.DuplicateFinder
import az.pdr.wallaudition.analysis.DuplicateReport
import az.pdr.wallaudition.analysis.LibrarySummaryCalculator
import az.pdr.wallaudition.analysis.SimilaritySensitivity
import az.pdr.wallaudition.analysis.SummaryItemInput
import az.pdr.wallaudition.analysis.WallpaperAnalysis
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import az.pdr.wallaudition.ui.theme.decisionPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Calm architectural "Curate" tab surfacing every Phase 4/5 triage tool
 * one tap away: overview stats + olive distribution bar + MB savings,
 * Tournament, Duplicates & Similar, and Safe Cleanup.
 */
@Composable
internal fun CurateTab(
    wallpapers: List<Wallpaper>,
    tournamentEligibleCount: Int,
    keyOf: (Wallpaper) -> String,
    decisionOf: (Wallpaper) -> Decision?,
    analysisMap: Map<String, WallpaperAnalysis>,
    sensitivity: SimilaritySensitivity,
    onOpenTournament: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenCleanup: (DuplicateReport) -> Unit,
) {
    val palette = MaterialTheme.decisionPalette
    var report by remember { mutableStateOf(DuplicateReport(emptyList(), emptyList())) }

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

    val summary = remember(wallpapers, analysisMap, report) {
        LibrarySummaryCalculator.compute(
            items = wallpapers.map { item ->
                SummaryItemInput(
                    uriString = item.uri.toString(),
                    sizeBytes = item.sizeBytes,
                    decision = decisionOf(item),
                    analysis = analysisMap[item.uri.toString()],
                )
            },
            duplicateReport = report,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.curate_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                    CurateStatTile(stringResource(R.string.decision_keep), summary.keepCount, Modifier.weight(1f))
                    CurateStatTile(stringResource(R.string.decision_maybe), summary.maybeCount, Modifier.weight(1f))
                    CurateStatTile(stringResource(R.string.decision_reject), summary.rejectCount, Modifier.weight(1f))
                    CurateStatTile(stringResource(R.string.filter_undecided), summary.undecidedCount, Modifier.weight(1f))
                }

                // Calm flat olive/amber/rose distribution bar
                val total = summary.totalCount.coerceAtLeast(1).toFloat()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (summary.keepCount > 0) {
                        Box(
                            modifier = Modifier
                                .weight(summary.keepCount / total)
                                .fillMaxHeight()
                                .background(palette.keep),
                        )
                    }
                    if (summary.maybeCount > 0) {
                        Box(
                            modifier = Modifier
                                .weight(summary.maybeCount / total)
                                .fillMaxHeight()
                                .background(palette.maybe),
                        )
                    }
                    if (summary.rejectCount > 0) {
                        Box(
                            modifier = Modifier
                                .weight(summary.rejectCount / total)
                                .fillMaxHeight()
                                .background(palette.reject),
                        )
                    }
                    if (summary.undecidedCount > 0) {
                        Box(
                            modifier = Modifier
                                .weight(summary.undecidedCount / total)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        )
                    }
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
            }
        }

        CurateTaskCard(
            title = stringResource(R.string.tournament_button),
            subtitle = if (tournamentEligibleCount >= 2) {
                stringResource(R.string.curate_tournament_desc)
            } else {
                stringResource(R.string.curate_need_two)
            },
            actionLabel = stringResource(R.string.curate_open_action),
            enabled = tournamentEligibleCount >= 2,
            testTag = "curate_tournament_button",
            onClick = onOpenTournament,
        )

        CurateTaskCard(
            title = stringResource(R.string.curate_duplicates_title),
            subtitle = stringResource(
                R.string.curate_duplicates_desc,
                report.exactGroups.size,
                report.similarGroups.size,
            ),
            actionLabel = stringResource(R.string.curate_open_action),
            enabled = wallpapers.isNotEmpty(),
            testTag = "curate_duplicates_button",
            onClick = onOpenDuplicates,
        )

        CurateTaskCard(
            title = stringResource(R.string.curate_cleanup_title),
            subtitle = stringResource(R.string.curate_cleanup_desc),
            actionLabel = stringResource(R.string.cleanup_open_action),
            enabled = wallpapers.isNotEmpty(),
            testTag = "curate_cleanup_button",
            onClick = { onOpenCleanup(report) },
        )
    }
}

@Composable
private fun CurateStatTile(
    label: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CurateTaskCard(
    title: String,
    subtitle: String,
    actionLabel: String,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(testTag),
            ) {
                Text(text = actionLabel, maxLines = 1)
            }
        }
    }
}
