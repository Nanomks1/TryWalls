package az.pdr.wallaudition.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import az.pdr.wallaudition.library.SubfolderInfo
import az.pdr.wallaudition.library.Wallpaper
import az.pdr.wallaudition.live.RotationSlotRule
import az.pdr.wallaudition.live.RotationSourceType
import az.pdr.wallaudition.live.TagMatchMode
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.WallpaperTag
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

/**
 * In-theme modal dialog configuring the source for one of the 4 rotation slots:
 * Single image, Tags (ANY/ALL), Subfolder (including excluded folders), or Follow Home.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SlotSourcePickerDialog(
    slotTitle: String,
    initialRule: RotationSlotRule,
    allowFollowHome: Boolean,
    wallpapers: List<Wallpaper>,
    keyOf: (Wallpaper) -> String,
    tags: List<WallpaperTag>,
    subfolders: List<SubfolderInfo>,
    onSave: (RotationSlotRule) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var sourceType by remember(initialRule) { mutableStateOf(initialRule.sourceType) }
    var singleUri by remember(initialRule) { mutableStateOf(initialRule.singleUri) }
    var singleFp by remember(initialRule) { mutableStateOf(initialRule.singleFingerprint) }
    var singleName by remember(initialRule) { mutableStateOf(initialRule.singleName) }
    var selectedTags by remember(initialRule) { mutableStateOf(initialRule.tagIds) }
    var matchMode by remember(initialRule) { mutableStateOf(initialRule.tagMatchMode) }
    var selectedRootUri by remember(initialRule) { mutableStateOf(initialRule.subfolderRootUri) }
    var selectedSubId by remember(initialRule) { mutableStateOf(initialRule.subfolderId) }
    var selectedSubName by remember(initialRule) { mutableStateOf(initialRule.subfolderName) }
    var imageSearch by remember { mutableStateOf("") }

    val availableTypes = remember(allowFollowHome) {
        if (allowFollowHome) {
            listOf(
                RotationSourceType.FOLLOW_HOME,
                RotationSourceType.SINGLE_IMAGE,
                RotationSourceType.TAGS,
                RotationSourceType.SUBFOLDER,
            )
        } else {
            listOf(
                RotationSourceType.SINGLE_IMAGE,
                RotationSourceType.TAGS,
                RotationSourceType.SUBFOLDER,
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.auto_picker_title, slotTitle),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    availableTypes.forEach { type ->
                        val labelRes = when (type) {
                            RotationSourceType.SINGLE_IMAGE -> R.string.auto_source_single
                            RotationSourceType.TAGS -> R.string.auto_source_tags
                            RotationSourceType.SUBFOLDER -> R.string.auto_source_subfolder
                            RotationSourceType.FOLLOW_HOME -> R.string.auto_source_follow_home
                        }
                        FilterChip(
                            selected = sourceType == type,
                            onClick = { sourceType = type },
                            label = { Text(stringResource(labelRes), maxLines = 1) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("slot_source_type_${type.name.lowercase()}"),
                        )
                    }
                }

                when (sourceType) {
                    RotationSourceType.FOLLOW_HOME -> {
                        Text(
                            text = stringResource(R.string.auto_source_follow_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    RotationSourceType.SINGLE_IMAGE -> {
                        if (singleName.isNotEmpty()) {
                            Text(
                                text = singleName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedTextField(
                            value = imageSearch,
                            onValueChange = { imageSearch = it },
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.auto_picker_search_hint)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val filtered = remember(wallpapers, imageSearch) {
                            val q = imageSearch.trim().lowercase()
                            if (q.isEmpty()) wallpapers.take(60)
                            else wallpapers.filter { it.name.lowercase().contains(q) }.take(60)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(filtered, key = { it.uri.toString() }) { wp ->
                                val isPicked = singleUri == wp.uri.toString()
                                val borderColor = if (isPicked) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                                Column(
                                    modifier = Modifier
                                        .width(84.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(if (isPicked) 2.dp else 1.dp, borderColor, RoundedCornerShape(10.dp))
                                        .clickable {
                                            singleUri = wp.uri.toString()
                                            singleFp = keyOf(wp)
                                            singleName = wp.name
                                        }
                                        .padding(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    AsyncImage(
                                        model = remember(wp.uri) {
                                            ImageRequest.Builder(context).data(wp.uri).size(220).build()
                                        },
                                        contentDescription = wp.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(0.6f)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    )
                                    Text(
                                        text = wp.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    RotationSourceType.TAGS -> {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            listOf(TagMatchMode.ANY, TagMatchMode.ALL).forEachIndexed { idx, mode ->
                                SegmentedButton(
                                    selected = matchMode == mode,
                                    onClick = { matchMode = mode },
                                    shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (mode == TagMatchMode.ANY) R.string.auto_tag_match_any
                                            else R.string.auto_tag_match_all,
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        if (tags.isEmpty()) {
                            Text(
                                text = stringResource(R.string.auto_picker_no_tags),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                tags.forEach { tag ->
                                    val checked = tag.id in selectedTags
                                    FilterChip(
                                        selected = checked,
                                        onClick = {
                                            selectedTags = if (checked) selectedTags - tag.id else selectedTags + tag.id
                                        },
                                        label = { Text(TagLabelHelper.tagLabel(context, tag), maxLines = 1) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    )
                                }
                            }
                        }
                    }

                    RotationSourceType.SUBFOLDER -> {
                        if (subfolders.isEmpty()) {
                            Text(
                                text = stringResource(R.string.auto_picker_no_subfolders),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                subfolders.forEach { sub ->
                                    val isSelected = selectedRootUri == sub.rootUri.toString() &&
                                        selectedSubId == sub.subfolderId
                                    val bg = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(bg)
                                            .clickable {
                                                selectedRootUri = sub.rootUri.toString()
                                                selectedSubId = sub.subfolderId
                                                selectedSubName = sub.displayName
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = sub.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (sub.excluded) {
                                                Text(
                                                    text = stringResource(R.string.auto_slot_excluded_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            }
                                        }
                                        Text(
                                            text = sub.imageCount.toString(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                TextButton(
                    onClick = {
                        onSave(
                            initialRule.copy(
                                sourceType = if (initialRule.target == ScreenTarget.LOCK && allowFollowHome) {
                                    RotationSourceType.FOLLOW_HOME
                                } else {
                                    RotationSourceType.SINGLE_IMAGE
                                },
                                singleUri = "",
                                singleFingerprint = "",
                                singleName = "",
                                tagIds = emptySet(),
                                subfolderRootUri = "",
                                subfolderId = "",
                                subfolderName = "",
                                lastAppliedUri = "",
                                lastAppliedSignature = "",
                                recentHistory = emptyList(),
                            ),
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.auto_picker_clear))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val updated = initialRule.copy(
                        sourceType = sourceType,
                        singleUri = if (sourceType == RotationSourceType.SINGLE_IMAGE) singleUri else "",
                        singleFingerprint = if (sourceType == RotationSourceType.SINGLE_IMAGE) singleFp else "",
                        singleName = if (sourceType == RotationSourceType.SINGLE_IMAGE) singleName else "",
                        tagIds = if (sourceType == RotationSourceType.TAGS) selectedTags else emptySet(),
                        tagMatchMode = matchMode,
                        subfolderRootUri = if (sourceType == RotationSourceType.SUBFOLDER) selectedRootUri else "",
                        subfolderId = if (sourceType == RotationSourceType.SUBFOLDER) selectedSubId else "",
                        subfolderName = if (sourceType == RotationSourceType.SUBFOLDER) selectedSubName else "",
                        lastAppliedUri = "",
                        lastAppliedSignature = "",
                        recentHistory = emptyList(),
                    )
                    onSave(updated)
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("slot_picker_save_button"),
            ) {
                Text(stringResource(R.string.auto_picker_save))
            }
        },
    )
}
