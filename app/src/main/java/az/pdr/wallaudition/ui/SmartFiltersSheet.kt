package az.pdr.wallaudition.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.analysis.BrightnessBucket
import az.pdr.wallaudition.analysis.ColorFamily
import az.pdr.wallaudition.analysis.OrientationBucket
import az.pdr.wallaudition.analysis.QualityFilter
import az.pdr.wallaudition.analysis.SmartFilterState
import az.pdr.wallaudition.tags.TagLabelHelper
import az.pdr.wallaudition.tags.WallpaperTag

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartFiltersDialog(
    state: SmartFilterState,
    matchCount: Int,
    analyzedCount: Int,
    totalCount: Int,
    tags: List<WallpaperTag> = emptyList(),
    selectedTagId: String? = null,
    onSelectTag: (String?) -> Unit = {},
    onChange: (SmartFilterState) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.smart_filters_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (tags.isNotEmpty()) {
                    SectionLabel(stringResource(R.string.tags_title))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ChipOption(stringResource(R.string.tags_filter_all), selectedTagId == null) {
                            onSelectTag(null)
                        }
                        tags.forEach { tag ->
                            ChipOption(
                                label = TagLabelHelper.tagLabel(context, tag),
                                selected = selectedTagId == tag.id,
                            ) {
                                onSelectTag(if (selectedTagId == tag.id) null else tag.id)
                            }
                        }
                    }
                }

                if (analyzedCount < totalCount) {
                    Text(
                        text = stringResource(R.string.analysis_partial_hint, analyzedCount, totalCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                SectionLabel(stringResource(R.string.filter_brightness_label))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChipOption(stringResource(R.string.filter_all), state.brightness == null) {
                        onChange(state.copy(brightness = null))
                    }
                    BrightnessBucket.entries.forEach { bucket ->
                        ChipOption(stringResource(bucket.labelRes()), state.brightness == bucket) {
                            onChange(state.copy(brightness = if (state.brightness == bucket) null else bucket))
                        }
                    }
                }

                SectionLabel(stringResource(R.string.filter_color_label))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChipOption(stringResource(R.string.filter_all), state.colorFamily == null) {
                        onChange(state.copy(colorFamily = null))
                    }
                    ColorFamily.entries.forEach { family ->
                        ChipOption(stringResource(family.labelRes()), state.colorFamily == family) {
                            onChange(state.copy(colorFamily = if (state.colorFamily == family) null else family))
                        }
                    }
                }

                SectionLabel(stringResource(R.string.filter_orientation_label))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChipOption(stringResource(R.string.filter_all), state.orientation == null) {
                        onChange(state.copy(orientation = null))
                    }
                    ChipOption(stringResource(R.string.orientation_portrait), state.orientation == OrientationBucket.PORTRAIT) {
                        onChange(state.copy(orientation = if (state.orientation == OrientationBucket.PORTRAIT) null else OrientationBucket.PORTRAIT))
                    }
                    ChipOption(stringResource(R.string.orientation_landscape), state.orientation == OrientationBucket.LANDSCAPE) {
                        onChange(state.copy(orientation = if (state.orientation == OrientationBucket.LANDSCAPE) null else OrientationBucket.LANDSCAPE))
                    }
                }

                SectionLabel(stringResource(R.string.filter_quality_label))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ChipOption(stringResource(R.string.filter_all), state.quality == QualityFilter.ALL) {
                        onChange(state.copy(quality = QualityFilter.ALL))
                    }
                    ChipOption(stringResource(R.string.quality_good), state.quality == QualityFilter.GOOD) {
                        onChange(state.copy(quality = QualityFilter.GOOD))
                    }
                    ChipOption(stringResource(R.string.quality_low), state.quality == QualityFilter.LOW_OR_CROP) {
                        onChange(state.copy(quality = QualityFilter.LOW_OR_CROP))
                    }
                }

                SectionLabel(stringResource(R.string.filter_contrast_label))
                FilterChip(
                    selected = state.needsTopDimOnly,
                    onClick = { onChange(state.copy(needsTopDimOnly = !state.needsTopDimOnly)) },
                    label = { Text(stringResource(R.string.filter_needs_dim)) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("filter_needs_dim_chip"),
                )
            }
        },
        dismissButton = {
            if (state.hasAnyActive) {
                TextButton(
                    onClick = onClear,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("smart_filters_clear_button"),
                ) {
                    Text(stringResource(R.string.smart_filters_clear))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("smart_filters_apply_button"),
            ) {
                Text(stringResource(R.string.smart_filters_show_count, matchCount))
            }
        },
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ChipOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}

internal fun BrightnessBucket.labelRes(): Int = when (this) {
    BrightnessBucket.DARK -> R.string.brightness_dark
    BrightnessBucket.MEDIUM -> R.string.brightness_medium
    BrightnessBucket.LIGHT -> R.string.brightness_light
}

internal fun ColorFamily.labelRes(): Int = when (this) {
    ColorFamily.WARM -> R.string.color_warm
    ColorFamily.AMBER -> R.string.color_amber
    ColorFamily.GREEN -> R.string.color_green
    ColorFamily.BLUE -> R.string.color_blue
    ColorFamily.PURPLE -> R.string.color_purple
    ColorFamily.NEUTRAL -> R.string.color_neutral
}
