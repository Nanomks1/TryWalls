package az.pdr.wallaudition.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.analysis.LibrarySummaryCalculator
import az.pdr.wallaudition.analysis.WallpaperAnalysis
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.sorting.ScreenTarget

/**
 * Reusable Winner Tools dialog shown from Tournament Champion or SortingPagerScreen:
 * - File details (name, EXIF-corrected resolution, size in MB)
 * - Apply as static wallpaper (Both / Home / Lock, respecting separate edits)
 * - Save a standalone edited copy without touching the original
 * - Copy or Move to remembered favorites folder (Copy is default)
 * - Native Share
 * - Assign as Day or Night slot for automatic Day/Night wallpaper mode
 */
@Composable
internal fun WinnerToolsDialog(
    wallpaper: Wallpaper,
    analysis: WallpaperAnalysis?,
    favoritesFolderUri: String,
    isBusy: Boolean,
    onApplyStatic: (ScreenTarget) -> Unit,
    onSaveEditedCopy: () -> Unit,
    onCopyOrMoveToFavorites: (moveInsteadOfCopy: Boolean) -> Unit,
    onPickFavoritesFolder: () -> Unit,
    onShare: () -> Unit,
    onSetAsDay: () -> Unit,
    onSetAsNight: () -> Unit,
    onDismiss: () -> Unit,
) {
    var moveInsteadOfCopy by remember { mutableStateOf(false) }

    val favLabel = remember(favoritesFolderUri) {
        if (favoritesFolderUri.isBlank()) {
            ""
        } else {
            runCatching {
                val uri = Uri.parse(favoritesFolderUri)
                val docId = DocumentsContract.getTreeDocumentId(uri)
                docId.substringAfter(':').substringAfterLast('/').ifBlank { docId }
            }.getOrDefault(favoritesFolderUri)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = {
            Text(
                text = stringResource(R.string.winner_tools_title),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = wallpaper.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildString {
                    if (analysis != null && analysis.width > 0 && analysis.height > 0) {
                        append("${analysis.width}×${analysis.height} · ")
                    }
                    append(LibrarySummaryCalculator.formatMegabytes(wallpaper.sizeBytes))
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.winner_apply_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Button(
                        onClick = { onApplyStatic(ScreenTarget.SHARED) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_apply_both_button"),
                    ) {
                        Text(stringResource(R.string.target_shared), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onApplyStatic(ScreenTarget.HOME) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_apply_home_button"),
                    ) {
                        Text(stringResource(R.string.target_home), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onApplyStatic(ScreenTarget.LOCK) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_apply_lock_button"),
                    ) {
                        Text(stringResource(R.string.target_lock), maxLines = 1)
                    }
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onSaveEditedCopy,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_save_copy_button"),
                    ) {
                        Text(stringResource(R.string.winner_save_copy), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onShare,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_share_button"),
                    ) {
                        Text(stringResource(R.string.winner_share), maxLines = 1)
                    }
                }

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.winner_favorites_section),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (favLabel.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.winner_favorites_current, favLabel),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SettingsSwitchRow(
                    title = stringResource(R.string.winner_move_instead_of_copy),
                    checked = moveInsteadOfCopy,
                    onCheckedChange = { moveInsteadOfCopy = it },
                    testTag = "winner_move_switch",
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onCopyOrMoveToFavorites(moveInsteadOfCopy) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_favorites_action_button"),
                    ) {
                        Text(
                            text = stringResource(
                                if (moveInsteadOfCopy) R.string.winner_move_action else R.string.winner_copy_action,
                            ),
                            maxLines = 1,
                        )
                    }
                    OutlinedButton(
                        onClick = onPickFavoritesFolder,
                        enabled = !isBusy,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("winner_pick_favorites_button"),
                    ) {
                        Text(stringResource(R.string.winner_change_folder), maxLines = 1)
                    }
                }

                HorizontalDivider()

                Text(
                    text = stringResource(R.string.day_night_card_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onSetAsDay,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_set_day_button"),
                    ) {
                        Text(stringResource(R.string.day_night_set_day), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onSetAsNight,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("winner_set_night_button"),
                    ) {
                        Text(stringResource(R.string.day_night_set_night), maxLines = 1)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.library_back))
            }
        },
    )
}
