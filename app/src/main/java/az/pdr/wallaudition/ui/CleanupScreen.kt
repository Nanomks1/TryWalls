package az.pdr.wallaudition.ui

import android.net.Uri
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import az.pdr.wallaudition.analysis.DuplicateReport
import az.pdr.wallaudition.analysis.LibrarySummaryCalculator
import az.pdr.wallaudition.cleanup.BatchOperationResult
import az.pdr.wallaudition.cleanup.CleanupPlanner
import az.pdr.wallaudition.cleanup.CleanupScope
import az.pdr.wallaudition.cleanup.SafFileOperations
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.Decision
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.launch

/**
 * Safe batch cleanup for Rejected and redundant Duplicate wallpapers:
 * - Archive (_WallAudition_Rejected) is the primary safe default.
 * - Permanent delete requires a second explicit confirmation dialog showing
 *   the exact file count and megabytes.
 * - Never mutates files without persisted SAF write permission on owning roots.
 */
@Composable
internal fun CleanupScreen(
    wallpapers: List<Wallpaper>,
    roots: List<Uri>,
    keyOf: (Wallpaper) -> String,
    decisionOf: (Wallpaper) -> Decision?,
    duplicateReport: DuplicateReport,
    onRequestWritePermission: () -> Unit,
    onFilesChanged: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var cleanupScope by remember { mutableStateOf(CleanupScope.BOTH) }
    var isRunning by remember { mutableStateOf(false) }
    var cancelRequested by remember { mutableStateOf(false) }
    var progressDone by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<Pair<Boolean, BatchOperationResult>?>(null) }

    BackHandler(enabled = !isRunning, onBack = onClose)

    val byUri = remember(wallpapers) { wallpapers.associateBy { it.uri.toString() } }
    val allMarked = remember(wallpapers, duplicateReport) {
        CleanupPlanner.markCleanupItems(
            uriAndMeta = wallpapers.map { Triple(it.uri.toString(), it.name, it.sizeBytes) },
            fingerprintOf = { uriStr -> byUri[uriStr]?.let(keyOf).orEmpty() },
            decisionOf = { uriStr -> byUri[uriStr]?.let(decisionOf) },
            duplicateReport = duplicateReport,
        )
    }
    val candidates = remember(allMarked, cleanupScope) {
        CleanupPlanner.buildCandidates(allMarked, cleanupScope)
    }

    val selectedMap = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(candidates) {
        selectedMap.clear()
        candidates.forEach { selectedMap[it.uriString] = true }
    }

    val selectedItems = candidates.filter { selectedMap[it.uriString] == true }
    val summary = CleanupPlanner.summarize(selectedItems)
    val missingWriteRoots = remember(roots, wallpapers) {
        roots.filter { !SafFileOperations.hasWritePermission(context, it) }
    }

    fun runBatch(permanentDelete: Boolean) {
        val targetWallpapers = selectedItems.mapNotNull { byUri[it.uriString] }
        if (targetWallpapers.isEmpty()) return
        isRunning = true
        cancelRequested = false
        progressDone = 0
        progressTotal = targetWallpapers.size
        lastResult = null
        scope.launch {
            val result = if (permanentDelete) {
                SafFileOperations.deleteFiles(
                    context = context,
                    items = targetWallpapers,
                    roots = roots,
                    shouldStop = { cancelRequested },
                    onProgress = { done, total ->
                        progressDone = done
                        progressTotal = total
                    },
                )
            } else {
                SafFileOperations.archiveFiles(
                    context = context,
                    items = targetWallpapers,
                    roots = roots,
                    shouldStop = { cancelRequested },
                    onProgress = { done, total ->
                        progressDone = done
                        progressTotal = total
                    },
                )
            }
            isRunning = false
            lastResult = permanentDelete to result
            if (result.succeededUris.isNotEmpty()) {
                onFilesChanged()
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.cleanup_delete_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        R.string.cleanup_delete_confirm_message,
                        summary.count,
                        LibrarySummaryCalculator.formatMegabytes(summary.totalBytes),
                    ),
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        runBatch(permanentDelete = true)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cleanup_delete_confirm_button"),
                ) {
                    Text(
                        text = stringResource(R.string.cleanup_delete_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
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
                text = stringResource(R.string.cleanup_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onClose,
                enabled = !isRunning,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("cleanup_back_button"),
            ) {
                Text(stringResource(R.string.library_back))
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                CleanupScope.entries.forEachIndexed { idx, entry ->
                    SegmentedButton(
                        selected = cleanupScope == entry,
                        onClick = { if (!isRunning) cleanupScope = entry },
                        shape = SegmentedButtonDefaults.itemShape(idx, CleanupScope.entries.size),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("cleanup_scope_${entry.name.lowercase()}"),
                    ) {
                        Text(
                            text = stringResource(
                                when (entry) {
                                    CleanupScope.REJECTED_ONLY -> R.string.cleanup_scope_rejected
                                    CleanupScope.DUPLICATES_ONLY -> R.string.cleanup_scope_duplicates
                                    CleanupScope.BOTH -> R.string.cleanup_scope_both
                                },
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (missingWriteRoots.isNotEmpty()) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.cleanup_write_perm_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        OutlinedButton(
                            onClick = onRequestWritePermission,
                            enabled = !isRunning,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cleanup_grant_write_button"),
                        ) {
                            Text(stringResource(R.string.cleanup_grant_write_action))
                        }
                    }
                }
            }

            lastResult?.let { (wasDelete, res) ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (res.failedCount > 0) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(
                            if (wasDelete) R.string.cleanup_result_deleted else R.string.cleanup_result_archived,
                            res.succeededUris.size,
                            res.failedCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (res.failedCount > 0) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (isRunning) {
                val fraction = if (progressTotal > 0) {
                    (progressDone.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.cleanup_progress, progressDone, progressTotal),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        TextButton(
                            onClick = { cancelRequested = true },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("cleanup_stop_button"),
                        ) {
                            Text(stringResource(R.string.cleanup_stop_action))
                        }
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.cleanup_selected_summary,
                        summary.count,
                        LibrarySummaryCalculator.formatMegabytes(summary.totalBytes),
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Row {
                    TextButton(
                        onClick = { candidates.forEach { selectedMap[it.uriString] = true } },
                        enabled = !isRunning && candidates.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.cleanup_select_all))
                    }
                    TextButton(
                        onClick = { candidates.forEach { selectedMap[it.uriString] = false } },
                        enabled = !isRunning && candidates.isNotEmpty(),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.smart_filters_clear))
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            CenteredMessage(text = stringResource(R.string.cleanup_empty))
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                items(candidates, key = { it.uriString }) { item ->
                    val checked = selectedMap[item.uriString] == true
                    val wp = byUri[item.uriString]
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surface)
                            .clickable(enabled = !isRunning) { selectedMap[item.uriString] = !checked }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { if (!isRunning) selectedMap[item.uriString] = it },
                        )
                        if (wp != null) {
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .aspectRatio(0.65f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                AsyncImage(
                                    model = remember(wp.uri) {
                                        ImageRequest.Builder(context).data(wp.uri).size(140).build()
                                    },
                                    contentDescription = item.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val reason = buildString {
                                if (item.isRejected) append(stringResource(R.string.cleanup_reason_rejected))
                                if (item.isRejected && item.isRedundantDuplicate) append(" · ")
                                if (item.isRedundantDuplicate) append(stringResource(R.string.cleanup_reason_duplicate))
                                append(" · ")
                                append(LibrarySummaryCalculator.formatMegabytes(item.sizeBytes))
                            }
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.cleanup_archive_note, CleanupPlanner.ARCHIVE_FOLDER_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = { runBatch(permanentDelete = false) },
                    enabled = !isRunning && selectedItems.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cleanup_archive_button"),
                ) {
                    Text(stringResource(R.string.cleanup_archive_action), maxLines = 1)
                }
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    enabled = !isRunning && selectedItems.isNotEmpty(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("cleanup_delete_button"),
                ) {
                    Text(stringResource(R.string.cleanup_delete_action), maxLines = 1)
                }
            }
        }
    }
}
