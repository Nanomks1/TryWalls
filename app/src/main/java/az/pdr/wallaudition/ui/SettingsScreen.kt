package az.pdr.wallaudition.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.analysis.SimilaritySensitivity
import az.pdr.wallaudition.backup.BackupPayload
import az.pdr.wallaudition.data.WallAuditionDatabase
import az.pdr.wallaudition.library.SubfolderInfo
import az.pdr.wallaudition.live.ColorUpdateMode
import az.pdr.wallaudition.live.DayNightPair
import az.pdr.wallaudition.live.FloatingBarSettings
import az.pdr.wallaudition.live.FloatingBarSize
import az.pdr.wallaudition.live.ScrollMode
import az.pdr.wallaudition.live.SlideshowConfig
import az.pdr.wallaudition.settings.AppSettings
import az.pdr.wallaudition.sorting.OverlayMode
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.WallpaperTag
import kotlin.math.roundToInt

/**
 * Calm Material 3 Settings screen unifying every user-configurable option:
 * Slideshow, Live Session Defaults, Floating Bar, In-App Viewer, Tags
 * Management (presets + custom CRUD), and safe Reset Defaults.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    settings: AppSettings,
    folders: List<WallAuditionDatabase.FolderRecord>,
    inaccessibleRoots: List<Uri>,
    subfolders: List<SubfolderInfo>,
    nestedFolderWarning: Boolean,
    tags: List<WallpaperTag>,
    wallpaperTags: Map<String, Set<String>>,
    openAddTagImmediately: Boolean = false,
    onDismissNestedWarning: () -> Unit,
    onAddFolder: () -> Unit,
    onRemoveFolder: (Uri) -> Unit,
    onToggleSubfolderExcluded: (SubfolderInfo, Boolean) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onResetBarPosition: () -> Unit,
    onResetDefaults: () -> Unit,
    onCreateTag: (String) -> Unit,
    onRenameTag: (String, String) -> Unit,
    onDeleteTag: (String) -> Unit,
    dayNightPair: DayNightPair = DayNightPair(),
    availableWallpaperUris: Set<String> = emptySet(),
    backupPendingPreview: BackupPayload? = null,
    backupStatusMessage: String? = null,
    backupStatusIsError: Boolean = false,
    onClearDaySlot: () -> Unit = {},
    onClearNightSlot: () -> Unit = {},
    onActivateDayNight: () -> Unit = {},
    onReturnToAudition: () -> Unit = {},
    onExportBackup: () -> Unit = {},
    onPickBackupToImport: () -> Unit = {},
    onConfirmBackupImport: (Boolean) -> Unit = {},
    onDismissBackupPreview: () -> Unit = {},
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var showCreateTag by remember { mutableStateOf(openAddTagImmediately) }
    var tagToRename by remember { mutableStateOf<WallpaperTag?>(null) }
    var tagToDelete by remember { mutableStateOf<WallpaperTag?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(openAddTagImmediately) {
        if (openAddTagImmediately) showCreateTag = true
    }

    BackHandler(onBack = onClose)

    val allNames = remember(tags) {
        tags.map { TagLabelHelper.tagLabel(context, it) } + tags.map { it.name }
    }

    if (showCreateTag) {
        CreateTagDialog(
            existingNames = allNames,
            onConfirm = { name ->
                onCreateTag(name)
                showCreateTag = false
            },
            onDismiss = { showCreateTag = false },
        )
    }
    tagToRename?.let { target ->
        RenameTagDialog(
            currentName = target.name,
            existingNames = allNames,
            onConfirm = { newName ->
                onRenameTag(target.id, newName)
                tagToRename = null
            },
            onDismiss = { tagToRename = null },
        )
    }
    tagToDelete?.let { target ->
        val linkedCount = wallpaperTags.values.count { target.id in it }
        DeleteTagConfirmDialog(
            tagName = target.name,
            linkedCount = linkedCount,
            onConfirm = {
                onDeleteTag(target.id)
                tagToDelete = null
            },
            onDismiss = { tagToDelete = null },
        )
    }
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.settings_reset_title)) },
            text = { Text(stringResource(R.string.settings_reset_message)) },
            dismissButton = {
                TextButton(
                    onClick = { showResetConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onResetDefaults()
                        showResetConfirm = false
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_reset_confirm_button"),
                ) {
                    Text(
                        text = stringResource(R.string.settings_reset_action),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onClose,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("settings_back_button"),
            ) {
                Text(stringResource(R.string.library_back))
            }
        }

        // 0. Folders & subfolder exclusions
        FolderManagerCard(
            folders = folders,
            inaccessibleRoots = inaccessibleRoots,
            subfolders = subfolders,
            nestedWarningVisible = nestedFolderWarning,
            onDismissNestedWarning = onDismissNestedWarning,
            onAddFolder = onAddFolder,
            onRemoveFolder = onRemoveFolder,
            onToggleSubfolderExcluded = onToggleSubfolderExcluded,
        )

        // 0.5 Analysis & Duplicates
        SettingsSectionCard(title = stringResource(R.string.settings_section_analysis)) {
            Text(
                text = stringResource(R.string.settings_similarity_label),
                style = MaterialTheme.typography.bodyMedium,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SimilaritySensitivity.entries.forEachIndexed { idx, sens ->
                    SegmentedButton(
                        selected = settings.similaritySensitivity == sens,
                        onClick = { onUpdateSettings { it.copy(similaritySensitivity = sens) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, SimilaritySensitivity.entries.size),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                when (sens) {
                                    SimilaritySensitivity.STRICT -> R.string.similarity_strict
                                    SimilaritySensitivity.BALANCED -> R.string.similarity_balanced
                                    SimilaritySensitivity.FLEXIBLE -> R.string.similarity_flexible
                                },
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            SettingsSwitchRow(
                title = stringResource(R.string.settings_auto_analyze),
                checked = settings.autoAnalyzeInBackground,
                onCheckedChange = { checked ->
                    onUpdateSettings { it.copy(autoAnalyzeInBackground = checked) }
                },
                testTag = "settings_auto_analyze_switch",
            )
        }

        // 1. Slideshow
        SettingsSectionCard(title = stringResource(R.string.settings_section_slideshow)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_slideshow_interval),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = stringResource(R.string.settings_seconds, settings.slideshow.intervalSeconds),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Slider(
                value = settings.slideshow.intervalSeconds.toFloat(),
                onValueChange = { value ->
                    val secs = value.roundToInt()
                        .coerceIn(SlideshowConfig.MIN_INTERVAL_SECONDS, SlideshowConfig.MAX_INTERVAL_SECONDS)
                    onUpdateSettings { it.copy(slideshow = it.slideshow.copy(intervalSeconds = secs)) }
                },
                valueRange = SlideshowConfig.MIN_INTERVAL_SECONDS.toFloat()..SlideshowConfig.MAX_INTERVAL_SECONDS.toFloat(),
                steps = SlideshowConfig.MAX_INTERVAL_SECONDS - SlideshowConfig.MIN_INTERVAL_SECONDS - 1,
                modifier = Modifier.testTag("settings_slideshow_slider"),
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_pause_touch),
                checked = settings.slideshow.pauseOnBarTouch,
                onCheckedChange = { checked ->
                    onUpdateSettings { it.copy(slideshow = it.slideshow.copy(pauseOnBarTouch = checked)) }
                },
                testTag = "settings_pause_touch_switch",
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_pause_edit),
                checked = settings.slideshow.pauseOnEdit,
                onCheckedChange = { checked ->
                    onUpdateSettings { it.copy(slideshow = it.slideshow.copy(pauseOnEdit = checked)) }
                },
                testTag = "settings_pause_edit_switch",
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_pause_decision),
                checked = settings.slideshow.pauseOnDecision,
                onCheckedChange = { checked ->
                    onUpdateSettings { it.copy(slideshow = it.slideshow.copy(pauseOnDecision = checked)) }
                },
                testTag = "settings_pause_decision_switch",
            )
        }

        // 2. Live Session Defaults
        SettingsSectionCard(title = stringResource(R.string.settings_section_live)) {
            Text(
                text = stringResource(R.string.settings_default_target),
                style = MaterialTheme.typography.bodyMedium,
            )
            TargetSelectorRow(
                selected = settings.defaultTarget,
                onSelect = { target -> onUpdateSettings { it.copy(defaultTarget = target) } },
            )
            Text(
                text = stringResource(R.string.settings_color_mode),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(ColorUpdateMode.HONEST, ColorUpdateMode.FAST).forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = settings.colorMode == mode,
                        onClick = { onUpdateSettings { it.copy(colorMode = mode) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, 2),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (mode == ColorUpdateMode.HONEST) R.string.live_color_honest else R.string.live_color_fast,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.settings_scroll_mode),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(ScrollMode.CENTERED, ScrollMode.SCROLLING).forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = settings.scrollMode == mode,
                        onClick = { onUpdateSettings { it.copy(scrollMode = mode) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, 2),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (mode == ScrollMode.CENTERED) R.string.live_scroll_centered else R.string.live_scroll_moving,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // 3. Floating Bar
        SettingsSectionCard(title = stringResource(R.string.settings_section_bar)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(
                        R.string.live_bar_opacity,
                        (settings.bar.opacity * 100f).roundToInt(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Slider(
                value = settings.bar.opacity,
                onValueChange = { v ->
                    onUpdateSettings { it.copy(bar = it.bar.copy(opacity = v).clamped()) }
                },
                valueRange = FloatingBarSettings.MIN_OPACITY..FloatingBarSettings.MAX_OPACITY,
                modifier = Modifier.testTag("settings_bar_opacity_slider"),
            )
            Text(
                text = stringResource(R.string.settings_bar_size),
                style = MaterialTheme.typography.bodyMedium,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                FloatingBarSize.entries.forEachIndexed { idx, size ->
                    SegmentedButton(
                        selected = settings.bar.size == size,
                        onClick = { onUpdateSettings { it.copy(bar = it.bar.copy(size = size)) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, 3),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                when (size) {
                                    FloatingBarSize.COMPACT -> R.string.live_bar_size_compact
                                    FloatingBarSize.NORMAL -> R.string.live_bar_size_normal
                                    FloatingBarSize.LARGE -> R.string.live_bar_size_large
                                },
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            SettingsSwitchRow(
                title = stringResource(R.string.settings_two_rows),
                checked = settings.bar.showUtilityRow,
                onCheckedChange = { checked ->
                    onUpdateSettings { it.copy(bar = it.bar.copy(showUtilityRow = checked)) }
                },
                testTag = "settings_two_rows_switch",
            )
            SettingsSwitchRow(
                title = stringResource(R.string.settings_haptics),
                checked = settings.bar.hapticsEnabled,
                onCheckedChange = { checked ->
                    onUpdateSettings { it.copy(bar = it.bar.copy(hapticsEnabled = checked)) }
                },
                testTag = "settings_haptics_switch",
            )
            OutlinedButton(
                onClick = onResetBarPosition,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_reset_bar_pos_button"),
            ) {
                Text(stringResource(R.string.settings_reset_bar_position))
            }
        }

        // 4. In-App Viewer
        SettingsSectionCard(title = stringResource(R.string.settings_section_viewer)) {
            Text(
                text = stringResource(R.string.settings_default_overlay),
                style = MaterialTheme.typography.bodyMedium,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(OverlayMode.HOME, OverlayMode.LOCK, OverlayMode.NONE).forEachIndexed { idx, mode ->
                    SegmentedButton(
                        selected = settings.defaultOverlayMode == mode,
                        onClick = { onUpdateSettings { it.copy(defaultOverlayMode = mode) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, 3),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(
                                when (mode) {
                                    OverlayMode.HOME -> R.string.overlay_home
                                    OverlayMode.LOCK -> R.string.overlay_lock
                                    OverlayMode.NONE -> R.string.overlay_none
                                },
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(
                text = stringResource(R.string.settings_grid_density),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf(4, 5).forEachIndexed { idx, cols ->
                    SegmentedButton(
                        selected = settings.defaultGridColumns == cols,
                        onClick = { onUpdateSettings { it.copy(defaultGridColumns = cols) } },
                        shape = SegmentedButtonDefaults.itemShape(idx, 2),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(if (cols == 4) "4×5" else "5×6")
                    }
                }
            }
        }

        // 5. Tags Management
        SettingsSectionCard(title = stringResource(R.string.tags_title)) {
            Text(
                text = stringResource(R.string.settings_tags_presets_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tags.filter { it.isPreset }.forEach { tag ->
                    AssistChip(
                        onClick = {},
                        enabled = false,
                        label = { Text(TagLabelHelper.tagLabel(context, tag)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
            }
            val customTags = tags.filter { !it.isPreset }
            if (customTags.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.settings_tags_custom_label),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 6.dp),
                )
                customTags.forEach { tag ->
                    val count = wallpaperTags.values.count { tag.id in it }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${tag.name} ($count)",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row {
                            TextButton(
                                onClick = { tagToRename = tag },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(R.string.action_rename))
                            }
                            TextButton(
                                onClick = { tagToDelete = tag },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_delete),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { showCreateTag = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("settings_add_tag_button"),
            ) {
                Text(stringResource(R.string.tags_add_new))
            }
        }

        // 5.5 Permanent Day/Night Live Wallpaper Mode
        DayNightSettingsCard(
            pair = dayNightPair,
            engineMode = settings.engineMode,
            permanentTopContrast = settings.permanentTopContrast,
            availableUris = availableWallpaperUris,
            onToggleTopContrast = { enabled ->
                onUpdateSettings { it.copy(permanentTopContrast = enabled) }
            },
            onClearDay = onClearDaySlot,
            onClearNight = onClearNightSlot,
            onActivateDayNight = onActivateDayNight,
            onReturnToAudition = onReturnToAudition,
        )

        // 5.8 Backup & Restore
        BackupRestoreCard(
            pendingPreview = backupPendingPreview,
            statusMessage = backupStatusMessage,
            statusIsError = backupStatusIsError,
            onExportBackup = onExportBackup,
            onPickBackupToImport = onPickBackupToImport,
            onConfirmImport = onConfirmBackupImport,
            onDismissPreview = onDismissBackupPreview,
        )

        // 6. Reset defaults
        OutlinedButton(
            onClick = { showResetConfirm = true },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(top = 4.dp, bottom = 16.dp)
                .testTag("settings_reset_defaults_button"),
        ) {
            Text(
                text = stringResource(R.string.settings_reset_action),
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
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
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            content()
        }
    }
}
