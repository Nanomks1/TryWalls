package az.pdr.wallaudition.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.TagRules
import az.pdr.wallaudition.tags.WallpaperTag

@Composable
internal fun TargetSelectorRow(
    selected: ScreenTarget,
    onSelect: (ScreenTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val targets = listOf(ScreenTarget.SHARED, ScreenTarget.HOME, ScreenTarget.LOCK)
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        targets.forEachIndexed { index, target ->
            SegmentedButton(
                selected = selected == target,
                onClick = { onSelect(target) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = targets.size),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("target_segment_${target.name.lowercase()}"),
            ) {
                Text(
                    text = TagLabelHelper.targetLabel(context, target),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagPickerDialog(
    tags: List<WallpaperTag>,
    activeTagIds: Set<String>,
    onToggleTag: (String) -> Unit,
    onAddCustomTag: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var showCreate by remember { mutableStateOf(false) }

    if (showCreate) {
        CreateTagDialog(
            existingNames = tags.map { TagLabelHelper.tagLabel(context, it) } + tags.map { it.name },
            onConfirm = { name ->
                onAddCustomTag(name)
                showCreate = false
            },
            onDismiss = { showCreate = false },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tags_picker_title)) },
        text = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                tags.forEach { tag ->
                    val selected = tag.id in activeTagIds
                    FilterChip(
                        selected = selected,
                        onClick = { onToggleTag(tag.id) },
                        label = {
                            Text(
                                text = TagLabelHelper.tagLabel(context, tag),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tag_chip_${tag.id}"),
                    )
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = { showCreate = true },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("tag_picker_add_button"),
            ) {
                Text(stringResource(R.string.tags_add_new))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("tag_picker_done_button"),
            ) {
                Text(stringResource(R.string.editor_done))
            }
        },
    )
}

@Composable
internal fun CreateTagDialog(
    existingNames: Collection<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val validated = TagRules.validateNewName(input, existingNames)
    val showError = input.isNotBlank() && validated == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tags_add_new)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= TagRules.MAX_TAG_LENGTH) input = it },
                singleLine = true,
                label = { Text(stringResource(R.string.tags_name_hint)) },
                isError = showError,
                supportingText = if (showError) {
                    { Text(stringResource(R.string.tags_duplicate_error)) }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_tag_input"),
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { validated?.let(onConfirm) },
                enabled = validated != null,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("create_tag_confirm_button"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
    )
}

@Composable
internal fun RenameTagDialog(
    currentName: String,
    existingNames: Collection<String>,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf(currentName) }
    val validated = TagRules.validateNewName(input, existingNames, excludeName = currentName)
    val showError = input.isNotBlank() && validated == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tags_rename_title)) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= TagRules.MAX_TAG_LENGTH) input = it },
                singleLine = true,
                label = { Text(stringResource(R.string.tags_name_hint)) },
                isError = showError,
                supportingText = if (showError) {
                    { Text(stringResource(R.string.tags_duplicate_error)) }
                } else {
                    null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_tag_input"),
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { validated?.let(onConfirm) },
                enabled = validated != null,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("rename_tag_confirm_button"),
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
    )
}

@Composable
internal fun DeleteTagConfirmDialog(
    tagName: String,
    linkedCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tags_delete_title)) },
        text = {
            Text(
                text = stringResource(R.string.tags_delete_message, tagName, linkedCount),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("delete_tag_confirm_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}
