package az.pdr.wallaudition.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import az.pdr.wallaudition.R
import az.pdr.wallaudition.live.DayNightPair
import az.pdr.wallaudition.live.EngineMode

/**
 * Settings card for the quiet permanent Day/Night automatic live wallpaper mode.
 * The optional top-bar contrast scrim is OFF by default and strictly scoped
 * to permanent Day/Night mode so auditioning previews stay 100% honest.
 */
@Composable
internal fun DayNightSettingsCard(
    pair: DayNightPair,
    engineMode: EngineMode,
    permanentTopContrast: Boolean,
    availableUris: Set<String>,
    onToggleTopContrast: (Boolean) -> Unit,
    onClearDay: () -> Unit,
    onClearNight: () -> Unit,
    onActivateDayNight: () -> Unit,
    onReturnToAudition: () -> Unit,
) {
    val isDayNightActive = engineMode == EngineMode.DAY_NIGHT
    val dayMissing = pair.hasDay && pair.dayUri !in availableUris
    val nightMissing = pair.hasNight && pair.nightUri !in availableUris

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
                text = stringResource(R.string.day_night_card_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.day_night_card_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SlotRow(
                label = stringResource(R.string.day_night_slot_day),
                value = if (pair.hasDay) pair.dayName.ifBlank { pair.dayUri } else stringResource(R.string.day_night_unset),
                isMissing = dayMissing,
                hasValue = pair.hasDay,
                onClear = onClearDay,
                clearTag = "day_night_clear_day_button",
            )
            SlotRow(
                label = stringResource(R.string.day_night_slot_night),
                value = if (pair.hasNight) pair.nightName.ifBlank { pair.nightUri } else stringResource(R.string.day_night_unset),
                isMissing = nightMissing,
                hasValue = pair.hasNight,
                onClear = onClearNight,
                clearTag = "day_night_clear_night_button",
            )

            if (isDayNightActive) {
                OutlinedButton(
                    onClick = onReturnToAudition,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("day_night_return_audition_button"),
                ) {
                    Text(stringResource(R.string.day_night_return_audition))
                }
            } else {
                Button(
                    onClick = onActivateDayNight,
                    enabled = !pair.isEmpty,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("day_night_activate_button"),
                ) {
                    Text(stringResource(R.string.day_night_activate_action))
                }
            }

            SettingsSwitchRow(
                title = stringResource(R.string.day_night_top_contrast_title),
                checked = permanentTopContrast,
                onCheckedChange = onToggleTopContrast,
                testTag = "day_night_top_contrast_switch",
            )
            Text(
                text = stringResource(R.string.day_night_top_contrast_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SlotRow(
    label: String,
    value: String,
    isMissing: Boolean,
    hasValue: Boolean,
    onClear: () -> Unit,
    clearTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = if (isMissing) stringResource(R.string.day_night_missing_file, value) else value,
                style = MaterialTheme.typography.bodySmall,
                color = if (isMissing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hasValue) {
            TextButton(
                onClick = onClear,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(clearTag),
            ) {
                Text(stringResource(R.string.smart_filters_clear))
            }
        }
    }
}
