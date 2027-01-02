package az.pdr.wallaudition.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.backup.BackupPayload

/**
 * Settings card for offline JSON backup and restore of decisions, edits,
 * tags, and Day/Night pairs via system document pickers.
 * Always previews counts before import and requires explicit Merge vs Replace
 * (with a second confirmation dialog for Replace).
 */
@Composable
internal fun BackupRestoreCard(
    pendingPreview: BackupPayload?,
    statusMessage: String?,
    statusIsError: Boolean,
    onExportBackup: () -> Unit,
    onPickBackupToImport: () -> Unit,
    onConfirmImport: (replaceExisting: Boolean) -> Unit,
    onDismissPreview: () -> Unit,
) {
    var confirmReplace by remember { mutableStateOf(false) }

    if (pendingPreview != null && !confirmReplace) {
        AlertDialog(
            onDismissRequest = onDismissPreview,
            title = { Text(stringResource(R.string.backup_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (pendingPreview.schemaVersion >= 2) {
                            stringResource(
                                R.string.backup_preview_summary_v2,
                                pendingPreview.decisions.size,
                                pendingPreview.edits.size,
                                pendingPreview.customTagCount,
                                pendingPreview.rotationSlotRules.size,
                            )
                        } else {
                            stringResource(
                                R.string.backup_preview_summary,
                                pendingPreview.decisions.size,
                                pendingPreview.edits.size,
                                pendingPreview.customTagCount,
                                pendingPreview.dayNightPairs.size,
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.backup_preview_choice_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmReplace = true },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("backup_import_replace_button"),
                ) {
                    Text(
                        text = stringResource(R.string.backup_mode_replace),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onConfirmImport(false) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("backup_import_merge_button"),
                ) {
                    Text(stringResource(R.string.backup_mode_merge))
                }
            },
        )
    }

    if (pendingPreview != null && confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(stringResource(R.string.backup_replace_confirm_title)) },
            text = { Text(stringResource(R.string.backup_replace_confirm_message)) },
            dismissButton = {
                TextButton(
                    onClick = { confirmReplace = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmReplace = false
                        onConfirmImport(true)
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("backup_replace_final_confirm_button"),
                ) {
                    Text(
                        text = stringResource(R.string.backup_mode_replace),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
    }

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
                text = stringResource(R.string.backup_card_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.backup_card_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onExportBackup,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("backup_export_button"),
                ) {
                    Text(stringResource(R.string.backup_export_action), maxLines = 1)
                }
                OutlinedButton(
                    onClick = onPickBackupToImport,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("backup_import_button"),
                ) {
                    Text(stringResource(R.string.backup_import_action), maxLines = 1)
                }
            }
            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
