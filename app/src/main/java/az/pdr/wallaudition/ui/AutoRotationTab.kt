package az.pdr.wallaudition.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import az.pdr.wallaudition.live.DayNightWindowMath
import az.pdr.wallaudition.live.RotationConfig
import az.pdr.wallaudition.live.RotationExecutor
import az.pdr.wallaudition.live.RotationMode
import az.pdr.wallaudition.live.RotationOrder
import az.pdr.wallaudition.live.RotationPeriod
import az.pdr.wallaudition.live.RotationPicker
import az.pdr.wallaudition.live.RotationSlotRule
import az.pdr.wallaudition.live.RotationSourceType
import az.pdr.wallaudition.live.SlotMatchSummary
import az.pdr.wallaudition.live.TagMatchMode
import az.pdr.wallaudition.sorting.ScreenTarget
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.WallpaperTag
import coil3.compose.AsyncImage
import coil3.request.ImageRequest

/**
 * Dedicated "Permanent" tab (tab 3):
 * - Active status card with Pause button.
 * - Mode switch: Off / Separate Home & Lock schedule / Live shared Day/Night.
 * - Local-time Day/Night window pickers (DST-safe, midnight-crossing safe).
 * - 4 independent slots (or 2 merged) with async match counts, missing-file
 *   warnings, Switch now, and Test Lock now.
 * - Interval, non-repeating order, rejection/keep/edit protections, and honest
 *   mode-aware top-bar contrast toggle.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun AutoRotationTab(
    config: RotationConfig,
    slotRules: Map<String, RotationSlotRule>,
    wallpapers: List<Wallpaper>,
    keyOf: (Wallpaper) -> String,
    tags: List<WallpaperTag>,
    subfolders: List<SubfolderInfo>,
    statusMessage: String?,
    onDismissStatus: () -> Unit,
    onSetMode: (RotationMode) -> Unit,
    onUpdateConfig: (RotationConfig) -> Unit,
    onSaveSlotRule: (RotationSlotRule) -> Unit,
    onApplyLiveWallpaper: () -> Unit,
    onSwitchSlotNow: (ScreenTarget, RotationPeriod) -> Unit,
    onTestLockNow: (RotationPeriod) -> Unit,
) {
    val context = LocalContext.current
    var editingSlot by remember { mutableStateOf<Pair<ScreenTarget, RotationPeriod>?>(null) }
    var pickingTimeFor by remember { mutableStateOf<RotationPeriod?>(null) }
    val matchSummaries = remember { mutableStateMapOf<String, SlotMatchSummary>() }

    // Async off-main-thread match count resolution for all 4 slots (including excluded subfolders!).
    LaunchedEffect(slotRules, config.excludeRejected, config.keepOnly, wallpapers.size) {
        for (rule in slotRules.values) {
            if (rule.sourceType == RotationSourceType.FOLLOW_HOME) {
                matchSummaries.remove(rule.slotKey)
                continue
            }
            matchSummaries[rule.slotKey] = RotationExecutor.countMatchesForSlot(context, rule, config)
        }
    }

    val currentPeriod = remember(config.dayStartMinuteOfDay, config.nightStartMinuteOfDay) {
        DayNightWindowMath.currentPeriod(
            nowMillis = System.currentTimeMillis(),
            dayStartMinute = config.dayStartMinuteOfDay,
            nightStartMinute = config.nightStartMinuteOfDay,
        )
    }

    pickingTimeFor?.let { period ->
        val initialMin = if (period == RotationPeriod.DAY) config.dayStartMinuteOfDay else config.nightStartMinuteOfDay
        val tpState = rememberTimePickerState(
            initialHour = initialMin / 60,
            initialMinute = initialMin % 60,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { pickingTimeFor = null },
            title = {
                Text(
                    stringResource(
                        if (period == RotationPeriod.DAY) R.string.auto_time_picker_day
                        else R.string.auto_time_picker_night,
                    ),
                )
            },
            text = {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = tpState)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pickingTimeFor = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val totalMin = tpState.hour * 60 + tpState.minute
                        onUpdateConfig(
                            if (period == RotationPeriod.DAY) {
                                config.copy(dayStartMinuteOfDay = totalMin)
                            } else {
                                config.copy(nightStartMinuteOfDay = totalMin)
                            },
                        )
                        pickingTimeFor = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.auto_picker_save))
                }
            },
        )
    }

    editingSlot?.let { (target, period) ->
        val slotKey = RotationPicker.slotKey(target, period)
        val initialRule = slotRules[slotKey] ?: RotationSlotRule(target, period)
        val title = stringResource(slotTitleRes(target, period, config.mergeHomeAndLock))
        SlotSourcePickerDialog(
            slotTitle = title,
            initialRule = initialRule,
            allowFollowHome = target == ScreenTarget.LOCK && !config.mergeHomeAndLock,
            wallpapers = wallpapers,
            keyOf = keyOf,
            tags = tags,
            subfolders = subfolders,
            onSave = { updated ->
                onSaveSlotRule(updated)
                editingSlot = null
            },
            onDismiss = { editingSlot = null },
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
            text = stringResource(R.string.auto_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )

        // 1. Active Status Card
        val nextTransitionLabel = remember(config.dayStartMinuteOfDay, config.nightStartMinuteOfDay) {
            if (currentPeriod == RotationPeriod.DAY) {
                DayNightWindowMath.formatMinuteOfDay(config.nightStartMinuteOfDay)
            } else {
                DayNightWindowMath.formatMinuteOfDay(config.dayStartMinuteOfDay)
            }
        }
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (config.mode == RotationMode.OFF) {
                    MaterialTheme.colorScheme.surface
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                },
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = when (config.mode) {
                        RotationMode.OFF -> stringResource(R.string.auto_status_off)
                        RotationMode.STATIC_SCHEDULE -> stringResource(R.string.auto_status_static, nextTransitionLabel)
                        RotationMode.LIVE_SHARED -> stringResource(R.string.auto_status_live)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (config.mode == RotationMode.OFF) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    modifier = Modifier.weight(1f),
                )
                if (config.mode != RotationMode.OFF) {
                    OutlinedButton(
                        onClick = { onSetMode(RotationMode.OFF) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("auto_pause_button"),
                    ) {
                        Text(stringResource(R.string.auto_pause_action), maxLines = 1)
                    }
                }
            }
        }

        if (!statusMessage.isNullOrBlank()) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onDismissStatus,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.live_dismiss))
                    }
                }
            }
        }

        // 2. Mode Switch Card
        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val modes = listOf(RotationMode.OFF, RotationMode.STATIC_SCHEDULE, RotationMode.LIVE_SHARED)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { idx, mode ->
                        val labelRes = when (mode) {
                            RotationMode.OFF -> R.string.auto_mode_off
                            RotationMode.STATIC_SCHEDULE -> R.string.auto_mode_static
                            RotationMode.LIVE_SHARED -> R.string.auto_mode_live
                        }
                        SegmentedButton(
                            selected = config.mode == mode,
                            onClick = { onSetMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("auto_mode_${mode.name.lowercase()}"),
                        ) {
                            Text(
                                text = stringResource(labelRes),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                when (config.mode) {
                    RotationMode.STATIC_SCHEDULE -> Text(
                        text = stringResource(R.string.auto_mode_static_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RotationMode.LIVE_SHARED -> {
                        Text(
                            text = stringResource(R.string.auto_mode_live_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = onApplyLiveWallpaper,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("auto_apply_live_button"),
                        ) {
                            Text(stringResource(R.string.auto_choose_live_wallpaper))
                        }
                    }
                    RotationMode.OFF -> Unit
                }
            }
        }

        // 3. Day / Night Window & Merge Card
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
                    text = stringResource(R.string.auto_window_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (config.mode == RotationMode.LIVE_SHARED) {
                    Text(
                        text = stringResource(R.string.auto_window_live_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { pickingTimeFor = RotationPeriod.DAY },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("auto_day_time_button"),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.auto_day_starts,
                                    DayNightWindowMath.formatMinuteOfDay(config.dayStartMinuteOfDay),
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { pickingTimeFor = RotationPeriod.NIGHT },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("auto_night_time_button"),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.auto_night_starts,
                                    DayNightWindowMath.formatMinuteOfDay(config.nightStartMinuteOfDay),
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                SettingsSwitchRow(
                    title = stringResource(R.string.auto_merge_home_lock),
                    checked = config.mergeHomeAndLock,
                    onCheckedChange = { onUpdateConfig(config.copy(mergeHomeAndLock = it)) },
                    testTag = "auto_merge_switch",
                )
            }
        }

        // 4. Independent Slot Cards (4 or 2 when merged)
        val slotsToShow = if (config.mergeHomeAndLock || config.mode == RotationMode.LIVE_SHARED) {
            listOf(
                ScreenTarget.HOME to RotationPeriod.DAY,
                ScreenTarget.HOME to RotationPeriod.NIGHT,
            )
        } else {
            listOf(
                ScreenTarget.HOME to RotationPeriod.DAY,
                ScreenTarget.HOME to RotationPeriod.NIGHT,
                ScreenTarget.LOCK to RotationPeriod.DAY,
                ScreenTarget.LOCK to RotationPeriod.NIGHT,
            )
        }

        slotsToShow.forEach { (target, period) ->
            val key = RotationPicker.slotKey(target, period)
            val rule = slotRules[key] ?: RotationSlotRule(target, period)
            val summary = matchSummaries[key]
            val excludedFolder = rule.sourceType == RotationSourceType.SUBFOLDER &&
                subfolders.any { it.rootUri.toString() == rule.subfolderRootUri && it.subfolderId == rule.subfolderId && it.excluded }

            RotationSlotCard(
                title = stringResource(slotTitleRes(target, period, config.mergeHomeAndLock || config.mode == RotationMode.LIVE_SHARED)),
                rule = rule,
                tags = tags,
                summary = summary,
                isExcludedSubfolder = excludedFolder,
                showTestLock = target == ScreenTarget.LOCK && config.mode != RotationMode.LIVE_SHARED,
                onEditSource = { editingSlot = target to period },
                onSwitchNow = { onSwitchSlotNow(target, period) },
                onTestLock = { onTestLockNow(period) },
            )
        }

        // 5. Rotation Speed, Order & Protection Card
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
                    text = stringResource(R.string.auto_schedule_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (config.mode != RotationMode.LIVE_SHARED) {
                    Text(
                        text = stringResource(R.string.auto_interval_label),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        RotationConfig.ALLOWED_INTERVAL_MINUTES.forEach { mins ->
                            val labelRes = when (mins) {
                                0 -> R.string.auto_interval_manual
                                60 -> R.string.auto_interval_1h
                                180 -> R.string.auto_interval_3h
                                360 -> R.string.auto_interval_6h
                                720 -> R.string.auto_interval_12h
                                else -> R.string.auto_interval_24h
                            }
                            FilterChip(
                                selected = config.intervalMinutes == mins,
                                onClick = { onUpdateConfig(config.copy(intervalMinutes = mins)) },
                                label = { Text(stringResource(labelRes), maxLines = 1) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }

                    Text(
                        text = stringResource(R.string.auto_order_label),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf(RotationOrder.SHUFFLE_NO_REPEAT, RotationOrder.SEQUENTIAL).forEachIndexed { idx, ord ->
                            SegmentedButton(
                                selected = config.order == ord,
                                onClick = { onUpdateConfig(config.copy(order = ord)) },
                                shape = SegmentedButtonDefaults.itemShape(idx, 2),
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (ord == RotationOrder.SHUFFLE_NO_REPEAT) R.string.auto_order_shuffle
                                        else R.string.auto_order_sequential,
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                SettingsSwitchRow(
                    title = stringResource(R.string.auto_exclude_rejected),
                    checked = config.excludeRejected,
                    onCheckedChange = { onUpdateConfig(config.copy(excludeRejected = it)) },
                    testTag = "auto_exclude_rejected_switch",
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.auto_keep_only),
                    checked = config.keepOnly,
                    onCheckedChange = { onUpdateConfig(config.copy(keepOnly = it)) },
                    testTag = "auto_keep_only_switch",
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.auto_apply_edits),
                    checked = config.applySavedEdits,
                    onCheckedChange = { onUpdateConfig(config.copy(applySavedEdits = it)) },
                    testTag = "auto_apply_edits_switch",
                )

                val isLiveMode = config.mode == RotationMode.LIVE_SHARED
                SettingsSwitchRow(
                    title = stringResource(
                        if (isLiveMode) R.string.auto_contrast_live_title
                        else R.string.auto_contrast_static_title,
                    ),
                    checked = config.autoTopContrast,
                    onCheckedChange = { onUpdateConfig(config.copy(autoTopContrast = it)) },
                    testTag = "auto_top_contrast_switch",
                )
                Text(
                    text = stringResource(
                        if (isLiveMode) R.string.auto_contrast_live_note
                        else R.string.auto_contrast_static_note,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RotationSlotCard(
    title: String,
    rule: RotationSlotRule,
    tags: List<WallpaperTag>,
    summary: SlotMatchSummary?,
    isExcludedSubfolder: Boolean,
    showTestLock: Boolean,
    onEditSource: () -> Unit,
    onSwitchNow: () -> Unit,
    onTestLock: () -> Unit,
) {
    val context = LocalContext.current
    val sourceLabel = when (rule.sourceType) {
        RotationSourceType.FOLLOW_HOME -> stringResource(R.string.auto_source_follow_home)
        RotationSourceType.SINGLE_IMAGE -> rule.singleName.ifEmpty { stringResource(R.string.day_night_unset) }
        RotationSourceType.TAGS -> {
            if (rule.tagIds.isEmpty()) {
                stringResource(R.string.auto_picker_no_tags)
            } else {
                val names = rule.tagIds.mapNotNull { id ->
                    tags.find { it.id == id }?.let { TagLabelHelper.tagLabel(context, it) }
                }
                val modeStr = if (rule.tagMatchMode == TagMatchMode.ALL) " & " else " / "
                names.joinToString(modeStr).ifEmpty { stringResource(R.string.auto_source_tags) }
            }
        }
        RotationSourceType.SUBFOLDER -> rule.subfolderName.ifEmpty { stringResource(R.string.day_night_unset) }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val thumbUri = summary?.previewUri?.takeIf { it.isNotEmpty() }
                    ?: rule.lastAppliedUri.takeIf { it.isNotEmpty() }
                    ?: rule.singleUri.takeIf { it.isNotEmpty() }
                Box(
                    modifier = Modifier
                        .width(48.dp)
                        .aspectRatio(0.6f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (thumbUri != null) {
                        AsyncImage(
                            model = remember(thumbUri) {
                                ImageRequest.Builder(context).data(thumbUri).size(160).build()
                            },
                            contentDescription = title,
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
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = sourceLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (rule.sourceType != RotationSourceType.FOLLOW_HOME && summary != null) {
                        val badgeText = when {
                            summary.missingSingleFile -> stringResource(R.string.auto_slot_missing)
                            summary.matchCount == 0 && rule.isConfigured -> stringResource(R.string.auto_slot_zero_match)
                            rule.isConfigured -> stringResource(R.string.auto_slot_count, summary.matchCount)
                            else -> ""
                        }
                        if (badgeText.isNotEmpty()) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (summary.missingSingleFile || summary.matchCount == 0) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                    }
                    if (isExcludedSubfolder) {
                        Text(
                            text = stringResource(R.string.auto_slot_excluded_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onEditSource,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("slot_edit_${rule.slotKey}"),
                ) {
                    Text(stringResource(R.string.auto_edit_source), maxLines = 1)
                }
                if (showTestLock) {
                    OutlinedButton(
                        onClick = onTestLock,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("slot_test_lock_${rule.period.name.lowercase()}"),
                    ) {
                        Text(
                            text = stringResource(R.string.auto_test_lock_now),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = onSwitchNow,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("slot_apply_${rule.slotKey}"),
                    ) {
                        Text(
                            text = stringResource(R.string.auto_apply_now),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private fun slotTitleRes(target: ScreenTarget, period: RotationPeriod, merged: Boolean): Int =
    when {
        merged && period == RotationPeriod.DAY -> R.string.auto_slot_shared_day
        merged -> R.string.auto_slot_shared_night
        target == ScreenTarget.LOCK && period == RotationPeriod.DAY -> R.string.auto_slot_lock_day
        target == ScreenTarget.LOCK -> R.string.auto_slot_lock_night
        period == RotationPeriod.DAY -> R.string.auto_slot_home_day
        else -> R.string.auto_slot_home_night
    }
