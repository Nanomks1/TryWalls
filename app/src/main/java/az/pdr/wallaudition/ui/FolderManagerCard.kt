package az.pdr.wallaudition.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.library.SubfolderInfo

/**
 * Multi-folder & subfolder exclusion management section used inside Settings.
 * Removing a folder only removes it from WallAudition's scan list; files and
 * fingerprint-keyed decisions/edits/tags remain completely untouched.
 */
@Composable
internal fun FolderManagerCard(
    folders: List<WallAuditionDatabase.FolderRecord>,
    inaccessibleRoots: List<Uri>,
    subfolders: List<SubfolderInfo>,
    nestedWarningVisible: Boolean,
    onDismissNestedWarning: () -> Unit,
    onAddFolder: () -> Unit,
    onRemoveFolder: (Uri) -> Unit,
    onToggleSubfolderExcluded: (SubfolderInfo, Boolean) -> Unit,
) {
    var folderToRemove by remember { mutableStateOf<WallAuditionDatabase.FolderRecord?>(null) }

    folderToRemove?.let { target ->
        AlertDialog(
            onDismissRequest = { folderToRemove = null },
            title = { Text(stringResource(R.string.folder_remove_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.folder_remove_message,
                        target.displayName.ifEmpty { target.uri.lastPathSegment.orEmpty() },
                    ),
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { folderToRemove = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemoveFolder(target.uri)
                        folderToRemove = null
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("folder_remove_confirm_button"),
                ) {
                    Text(
                        text = stringResource(R.string.folder_remove_action),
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
                text = stringResource(R.string.settings_section_folders),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            if (nestedWarningVisible) {
                Text(
                    text = stringResource(R.string.folder_nested_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = onDismissNestedWarning,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.live_dismiss))
                }
            }

            if (folders.isEmpty()) {
                Text(
                    text = stringResource(R.string.library_no_folder),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                folders.forEach { folder ->
                    val missing = folder.uri in inaccessibleRoots
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = folder.displayName.ifEmpty { folder.uri.lastPathSegment.orEmpty() },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (missing) {
                                Text(
                                    text = stringResource(R.string.folder_inaccessible_hint),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        TextButton(
                            onClick = { folderToRemove = folder },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.folder_remove_action),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onAddFolder,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_add_folder_button"),
            ) {
                Text(stringResource(R.string.folder_add_action))
            }

            if (subfolders.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.subfolders_title),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    text = stringResource(R.string.subfolders_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                subfolders.forEach { sub ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${sub.displayName} (${sub.imageCount})",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Switch(
                            checked = !sub.excluded,
                            onCheckedChange = { included ->
                                onToggleSubfolderExcluded(sub, !included)
                            },
                        )
                    }
                }
            }
        }
    }
}
